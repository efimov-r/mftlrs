/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.net.LinkAddress
import android.net.NetworkCapabilities
import android.util.Log
import me.zhanghai.android.files.app.connectivityManager
import me.zhanghai.android.files.util.getLocalAddress
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface

internal enum class PhoneNetworkType {
    WIFI,
    ETHERNET,
    HOTSPOT, // телефон, похоже, сам раздаёт Wi-Fi
    MOBILE, // только мобильная сеть
    NONE,
    UNKNOWN, // сеть не определили, но частный адрес у телефона есть
}

// Сеть телефона на момент проверки — для строки о сети в поиске SMB и подсказок к ошибке соединения. Берётся сеть, через
// которую идёт трафик mftlrs (activeNetwork: VPN по приложениям учтён); под VPN — Wi-Fi или кабель среди всех сетей.
// Точка доступа на самом телефоне — по имени интерфейса, без гарантии. Имени Wi-Fi нет: для него нужно разрешение на
// местоположение. Сама не обновляется — читается заново по «Обновить»
internal data class PhoneNetwork(
    val type: PhoneNetworkType,
    val address: Inet4Address?, // адрес телефона в локальной сети; UNKNOWN — любой частный адрес телефона
    val subnet: Ipv4Subnet?, // подсеть локальной сети; UNKNOWN — null
    val isVpnActive: Boolean,
    val isLanThroughVpn: Boolean, // VPN, похоже, забирает себе адреса локальной сети
    val privateDnsServerName: String?, // строгий частный DNS; автоматический — null: локальные имена он не прячет
) {
    // Адреса для поиска SMB; null — искать негде
    fun searchAddresses(): List<Inet4Address>? {
        val address = address ?: return null
        return (subnet ?: Ipv4Subnet.of(address, Ipv4Subnet.SEARCH_PREFIX_LENGTH)).searchAddresses(address)
    }

    companion object {
        private const val LOG_TAG = "PhoneNetwork"
        private const val PROBE_PORT = 9 // discard; соединение UDP пакетов не шлёт, только выбирает маршрут

        // Интерфейсы точки доступа у разных прошивок: ap0 (AOSP, MediaTek), swlan0 (Qualcomm, Samsung), softap0, wlan1
        private val HOTSPOT_INTERFACE_NAME = Regex("""(ap|swlan|softap)\d+|wlan[1-9]\d*""")

        // Сокет и список интерфейсов — не в главном потоке. Не бросает: чего не узнали — того нет
        fun read(): PhoneNetwork =
            try {
                readUnchecked()
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Не удалось определить сеть телефона", e)
                val address = InetAddress::class.getLocalAddress() as? Inet4Address
                PhoneNetwork(
                    if (address != null) PhoneNetworkType.UNKNOWN else PhoneNetworkType.NONE, address, null,
                    isVpnActive = false, isLanThroughVpn = false, privateDnsServerName = null,
                )
            }

        // Пойдёт ли запрос к адресу в VPN: ядро выбирает для него адрес VPN. Маршрут не выбран — скорее всего, VPN
        // его не пускает
        fun isRoutedThroughVpn(address: InetAddress): Boolean {
            val active = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(active) ?: return false
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
            val vpnAddresses = connectivityManager.getLinkProperties(active)?.linkAddresses.orEmpty().map { it.address }
            val source = routeSource(address) ?: return true
            return source in vpnAddresses
        }

        private fun readUnchecked(): PhoneNetwork {
            val active = connectivityManager.activeNetwork
            val activeCapabilities = active?.let { connectivityManager.getNetworkCapabilities(it) }
            val isVpnActive = activeCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val privateDnsServerName = active?.let { connectivityManager.getLinkProperties(it) }?.privateDnsServerName
            @Suppress("DEPRECATION") // замены для обычных приложений нет: underlyingNetworks им не отдаётся
            val networks = connectivityManager.allNetworks.mapNotNull { network ->
                connectivityManager.getNetworkCapabilities(network)
                    ?.takeUnless { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
                    ?.let { network to it }
            }
            val local = if (isVpnActive) {
                networks.firstOrNull { (_, capabilities) -> capabilities.isLocal() }
            } else {
                active?.let { network -> activeCapabilities?.takeIf { it.isLocal() }?.let { network to it } }
            }
            val localAddress = local?.let { (network, _) ->
                connectivityManager.getLinkProperties(network)?.linkAddresses
                    ?.firstNotNullOfOrNull { it.toLanAddress() }
            }
            val isMobile = activeCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ||
                (isVpnActive && networks.any { (_, c) -> c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) })

            fun lan(type: PhoneNetworkType, lanAddress: LanAddress): PhoneNetwork {
                val address = lanAddress.address
                val subnet = Ipv4Subnet.of(address, lanAddress.prefixLength)
                val isLanThroughVpn = isVpnActive &&
                    subnet.probeAddress(address)?.let { routeSource(it) != address } ?: false
                return PhoneNetwork(type, address, subnet, isVpnActive, isLanThroughVpn, privateDnsServerName)
            }

            if (local != null && localAddress != null) {
                val isEthernet = local.second.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) &&
                    !local.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                return lan(if (isEthernet) PhoneNetworkType.ETHERNET else PhoneNetworkType.WIFI, localAddress)
            }
            if (local == null) {
                findHotspotAddress()?.let { return lan(PhoneNetworkType.HOTSPOT, it) }
            }
            val type = when {
                local == null && active == null -> PhoneNetworkType.NONE
                local == null && isMobile -> PhoneNetworkType.MOBILE
                else -> null
            }
            if (type != null) return PhoneNetwork(type, null, null, isVpnActive, false, privateDnsServerName)
            val address = InetAddress::class.getLocalAddress() as? Inet4Address
            val fallbackType = when {
                address != null -> PhoneNetworkType.UNKNOWN
                isMobile -> PhoneNetworkType.MOBILE
                else -> PhoneNetworkType.NONE
            }
            return PhoneNetwork(fallbackType, address, null, isVpnActive, false, privateDnsServerName)
        }

        private fun NetworkCapabilities.isLocal(): Boolean =
            hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

        // Какой адрес телефона ядро выберет для запроса к address; null — маршрута нет
        private fun routeSource(address: InetAddress): InetAddress? =
            try {
                DatagramSocket().use { socket ->
                    socket.connect(InetSocketAddress(address, PROBE_PORT))
                    socket.localAddress?.takeUnless { it.isAnyLocalAddress }
                }
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Нет маршрута к $address", e)
                null
            }

        private fun findHotspotAddress(): LanAddress? {
            val interfaces = try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Не удалось получить интерфейсы", e)
                return null
            }
            return interfaces
                .filter { it.isUp && !it.isLoopback && HOTSPOT_INTERFACE_NAME.matches(it.name) }
                .flatMap { it.interfaceAddresses }
                .firstNotNullOfOrNull { interfaceAddress ->
                    (interfaceAddress.address as? Inet4Address)
                        ?.let { LanAddress(it, interfaceAddress.networkPrefixLength.toInt()) }
                }
        }

        private fun LinkAddress.toLanAddress(): LanAddress? =
            (address as? Inet4Address)?.let { LanAddress(it, prefixLength) }

        // Адрес в подсети для проверки маршрута — не сам телефон
        private fun Ipv4Subnet.probeAddress(phone: Inet4Address): Inet4Address? =
            searchAddresses(phone).firstOrNull { it != phone }
    }
}

// IPv4-адрес телефона в сети и длина префикса её подсети
private data class LanAddress(val address: Inet4Address, val prefixLength: Int)
