/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java.net.Inet4Address
import java.net.InetAddress
import me.zhanghai.android.files.provider.smb.client.Authority

// Находка одного способа поиска SMB-серверов; один сервер может прийти несколькими способами и не по разу
internal sealed interface LanSmbServerFinding

internal data class NetbiosSmbServer(val name: String, val address: InetAddress) : LanSmbServerFinding

internal data class MdnsSmbServer(
    val name: String, // имя экземпляра службы: «NAS», «Synology DS920»
    val hostName: String?, // имя .local; null — телефон не разрешает его в адрес сервера
    val addresses: List<InetAddress>,
    val port: Int,
) : LanSmbServerFinding

// Строка поиска SMB: что видно и что идёт в форму
internal data class LanSmbServer(
    val name: String,
    val address: String, // IPv4-адрес, без него — имя .local; ключ строки
    val host: String, // в форму: имя NetBIOS, имя .local или IPv4-адрес
    val port: Int?, // null — порт SMB по умолчанию
)

// Находки → строки, одна на IPv4-адрес (у mDNS без IPv4 — на имя .local), в порядке первой находки. Найденный NetBIOS
// идёт в форму по имени NetBIOS, как до mDNS (имя разрешает jcifs); найденный только mDNS — по имени .local или адресу.
// Обновления одной службы mDNS (по имени экземпляра) — одна находка: адреса копятся, а приходят по частям и не все
// доступны (адреса других интерфейсов сервера: NAT виртуальной машины, Docker) — берётся адрес из NetBIOS, потом из
// подсети телефона (subnet; null — не знаем)
internal fun mergeLanSmbServers(findings: List<LanSmbServerFinding>, subnet: Ipv4Subnet?): List<LanSmbServer> {
    val netbiosAddresses = findings.filterIsInstance<NetbiosSmbServer>().mapTo(HashSet()) { it.address.text }
    val mdnsServices = LinkedHashMap<String, MdnsSmbServer>()
    for (finding in findings.filterIsInstance<MdnsSmbServer>()) {
        val previous = mdnsServices[finding.name]
        mdnsServices[finding.name] = previous?.let {
            finding.copy(addresses = (it.addresses + finding.addresses).distinct(), hostName = finding.hostName ?: it.hostName)
        } ?: finding
    }

    val groups = LinkedHashMap<String, LanSmbServerGroup>()
    for (finding in findings) {
        when (finding) {
            is NetbiosSmbServer -> {
                val group = groups.getOrPut(finding.address.text) { LanSmbServerGroup() }
                if (group.netbiosName == null) group.netbiosName = finding.name
            }
            is MdnsSmbServer -> {
                val service = mdnsServices.remove(finding.name) ?: continue // уже в строке — с первой находки
                val ipv4 = service.addresses.filterIsInstance<Inet4Address>()
                val address = ipv4.firstOrNull { it.text in netbiosAddresses }
                    ?: ipv4.firstOrNull { subnet != null && it in subnet }
                    ?: ipv4.firstOrNull()
                val key = address?.text ?: service.hostName ?: continue // только IPv6, имя не разрешается — не к чему
                groups.getOrPut(key) { LanSmbServerGroup() }.mdns = service
            }
        }
    }
    return groups.map { (key, group) -> group.toServer(key) }
}

// Строки во время нового поиска: прежние — на своих местах (обновлённые, если нашлись снова), новые — в конце; поиск
// закончился — остаются только найденные им
internal fun lanSmbServerRows(
    previous: List<LanSmbServer>,
    current: List<LanSmbServer>,
    isFinished: Boolean,
): List<LanSmbServer> {
    val currentByAddress = current.associateBy { it.address }
    val previousAddresses = previous.mapTo(HashSet()) { it.address }
    val kept = previous.mapNotNull { currentByAddress[it.address] ?: it.takeUnless { isFinished } }
    return kept + current.filter { it.address !in previousAddresses }
}

private val InetAddress.text: String
    get() = hostAddress.orEmpty()

private class LanSmbServerGroup {
    var netbiosName: String? = null
    var mdns: MdnsSmbServer? = null

    fun toServer(key: String): LanSmbServer {
        val netbiosName = netbiosName
        val mdns = mdns
        return LanSmbServer(
            name = netbiosName ?: mdns?.name ?: key,
            address = key,
            host = netbiosName ?: mdns?.hostName ?: key,
            port = mdns?.port?.takeIf { it != Authority.DEFAULT_PORT },
        )
    }
}
