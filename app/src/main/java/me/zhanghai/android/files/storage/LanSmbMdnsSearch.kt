/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.annotation.SuppressLint
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import me.zhanghai.android.files.app.nsdManager
import me.zhanghai.android.files.log.Logger

private val log = Logger("SmbSearch")

// Поиск SMB-серверов через mDNS (DNS-SD, _smb._tcp) системным NsdManager — свой сокет не нужен. Только Android 14+:
// раньше в системе другая реализация NsdManager (службы разрешаются по одной), проверить её не на чем — там поиск
// только NetBIOS (владелец, 2026-12-06). Ищет, пока сбор не отменят. Ошибка или отказ системы — как «ничего не нашёл»:
// поток не бросает, поиск NetBIOS не задевает
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal object LanSmbMdnsSearch {
    private const val SERVICE_TYPE = "_smb._tcp"
    private const val LOCAL_SUFFIX = ".local"

    private val DIRECT_EXECUTOR = Executor { it.run() }

    fun search(): Flow<MdnsSmbServer> =
        channelFlow {
            val services = Channel<NsdServiceInfo>(Channel.UNLIMITED)
            val listener = DiscoveryListener(services)
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            log.d { "Поиск запущен" }
            try {
                for (service in services) { // службы разрешаются параллельно
                    launch { serviceUpdates(service).collect { info -> info.toServer()?.let { send(it) } } }
                }
            } finally {
                try {
                    nsdManager.stopServiceDiscovery(listener)
                } catch (e: IllegalArgumentException) {
                    // поиск не запустился — останавливать нечего
                }
                log.d { "Поиск остановлен" }
            }
        }
            .catch { log.w(it) { "Поиск через mDNS не удался" } }
            .flowOn(Dispatchers.IO)

    // Адреса службы и их изменения: приходят по частям ([gotchas.md], «mDNS: адреса службы…»)
    private fun serviceUpdates(service: NsdServiceInfo): Flow<NsdServiceInfo> =
        callbackFlow {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    log.w { "Адрес ${service.serviceName} не узнать, код $errorCode" }
                    close()
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    trySend(serviceInfo)
                }

                override fun onServiceLost() {}

                override fun onServiceInfoCallbackUnregistered() {}
            }
            nsdManager.registerServiceInfoCallback(service, DIRECT_EXECUTOR, callback)
            awaitClose {
                try {
                    nsdManager.unregisterServiceInfoCallback(callback)
                } catch (e: IllegalArgumentException) {
                    // регистрация не удалась — снимать нечего
                }
            }
        }

    // null — адреса нет. Имя .local проверяется резолвером системы — блокирующий вызов, поток не главный (flowOn)
    private fun NsdServiceInfo.toServer(): MdnsSmbServer? {
        val addresses = hostAddresses
        if (addresses.isEmpty()) return null

        val server = MdnsSmbServer(serviceName, resolvableHostName(hostNameOrNull(), addresses), addresses, port)
        log.d { "Найден ${server.name}: ${server.addresses}, имя ${server.hostName}, порт ${server.port}" }
        return server
    }

    // hostname официально есть с T Extensions 17, а это модуль, он обновляется отдельно от Android: на Android 15 метода
    // может не быть. Версию не проверяем: на 16 он уже работает. Без catch ошибка остановила бы весь поиск mDNS
    @SuppressLint("NewApi")
    private fun NsdServiceInfo.hostNameOrNull(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        return try {
            hostname
        } catch (e: NoSuchMethodError) {
            null
        }
    }

    // Имя .local, если телефон разрешает его в один из адресов сервера (не через VPN и мобильную сеть); иначе null —
    // в форму пойдёт адрес
    private fun resolvableHostName(hostName: String?, addresses: List<InetAddress>): String? {
        val name = hostName?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return null
        val localName = if (name.endsWith(LOCAL_SUFFIX, ignoreCase = true)) name else name + LOCAL_SUFFIX
        val resolved = try {
            InetAddress.getAllByName(localName)
        } catch (e: UnknownHostException) {
            return null
        }
        return localName.takeIf { resolved.any { it in addresses } }
    }

    private class DiscoveryListener(private val services: Channel<NsdServiceInfo>) : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            log.w { "Поиск не запустился, код $errorCode" }
            services.close()
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            services.trySend(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {} // список до конца поиска не сокращается

        override fun onDiscoveryStopped(serviceType: String) {}

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
    }
}
