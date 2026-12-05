/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class LanSmbServersTest {
    private val phoneSubnet = Ipv4Subnet.of(ip("192.168.1.4") as Inet4Address, 24)

    private fun ip(text: String): InetAddress = InetAddress.getByName(text)

    private fun netbios(name: String, address: String) = NetbiosSmbServer(name, ip(address))

    private fun mdns(name: String, vararg addresses: String, hostName: String? = null, port: Int = 445) =
        MdnsSmbServer(name, hostName, addresses.map { ip(it) }, port)

    private fun server(name: String, address: String, host: String = name, port: Int? = null) =
        LanSmbServer(name, address, host, port)

    private fun merge(vararg findings: LanSmbServerFinding, subnet: Ipv4Subnet? = phoneSubnet) =
        mergeLanSmbServers(findings.toList(), subnet)

    @Test
    fun merge_netbiosOnly_hostIsNetbiosName() {
        assertEquals(listOf(server("DESKTOP-PC", "192.168.1.23")), merge(netbios("DESKTOP-PC", "192.168.1.23")))
    }

    @Test
    fun merge_netbiosTwice_oneRow() { // браузер сети и опрос адресов находят один и тот же
        val found = merge(netbios("NAS", "192.168.1.10"), netbios("NAS", "192.168.1.10"))
        assertEquals(listOf(server("NAS", "192.168.1.10")), found)
    }

    @Test
    fun merge_mdnsOnly_hostIsResolvableName() {
        val found = merge(mdns("Synology", "192.168.1.10", hostName = "ds920.local"))
        assertEquals(listOf(server("Synology", "192.168.1.10", host = "ds920.local")), found)
    }

    @Test
    fun merge_mdnsOnly_noResolvableName_hostIsAddress() {
        val found = merge(mdns("Synology", "192.168.1.10"))
        assertEquals(listOf(server("Synology", "192.168.1.10", host = "192.168.1.10")), found)
    }

    @Test
    fun merge_bothWays_netbiosNameWins_inAnyOrder() {
        val expected = listOf(server("MFTLRS-TEST", "192.168.1.5"))
        val mdns = mdns("mftlrs-test-mdns", "192.168.1.5", hostName = "vm.local")
        val netbios = netbios("MFTLRS-TEST", "192.168.1.5")
        assertEquals(expected, merge(mdns, netbios))
        assertEquals(expected, merge(netbios, mdns))
    }

    @Test
    fun merge_mdnsSeveralIpv4_joinsNetbiosAddress() { // у NAS два порта в одной сети, NetBIOS ответил со второго
        val found = merge(mdns("NAS", "192.168.1.10", "192.168.1.11"), netbios("NAS-NETBIOS", "192.168.1.11"))
        assertEquals(listOf(server("NAS-NETBIOS", "192.168.1.11")), found)
    }

    @Test
    fun merge_mdnsUpdates_oneRow_addressFromPhoneSubnet() { // VM: сначала адрес NAT, потом моста, потом только IPv6
        val found = merge(
            mdns("vm", "10.0.2.15", "fd17::1"),
            mdns("vm", "192.168.1.5", "fe80::1"),
            mdns("vm", "fe80::1"),
        )
        assertEquals(listOf(server("vm", "192.168.1.5", host = "192.168.1.5")), found)
    }

    @Test
    fun merge_mdnsUpdates_keepResolvableName() {
        val found = merge(mdns("vm", "192.168.1.5", hostName = "vm.local"), mdns("vm", "192.168.1.5"))
        assertEquals(listOf(server("vm", "192.168.1.5", host = "vm.local")), found)
    }

    @Test
    fun merge_mdnsOutsidePhoneSubnetOnly_stillShown() { // может быть доступен через маршрутизатор
        assertEquals(listOf(server("NAS", "10.8.0.2", host = "10.8.0.2")), merge(mdns("NAS", "10.8.0.2")))
    }

    @Test
    fun merge_subnetUnknown_firstIpv4() {
        val found = merge(mdns("vm", "10.0.2.15", "192.168.1.5"), subnet = null)
        assertEquals(listOf(server("vm", "10.0.2.15", host = "10.0.2.15")), found)
    }

    @Test
    fun merge_mdnsIpv6Only_keyIsHostName_orNoRow() {
        val withName = merge(mdns("Mac", "fe80::1", hostName = "mac.local"))
        assertEquals(listOf(server("Mac", "mac.local", host = "mac.local")), withName)

        assertEquals(emptyList<LanSmbServer>(), merge(mdns("Mac", "fe80::1")))
    }

    @Test
    fun merge_mdnsPrefersIpv4OverIpv6() {
        val found = merge(mdns("Mac", "fe80::1", "192.168.1.30"))
        assertEquals(listOf(server("Mac", "192.168.1.30", host = "192.168.1.30")), found)
    }

    @Test
    fun merge_mdnsPort_onlyIfNotDefault() {
        val found = merge(mdns("A", "192.168.1.2", port = 4455), mdns("B", "192.168.1.3"))
        assertEquals(
            listOf(server("A", "192.168.1.2", host = "192.168.1.2", port = 4455), server("B", "192.168.1.3", "192.168.1.3")),
            found,
        )
    }

    @Test
    fun merge_orderOfFirstFinding() {
        val found = merge(mdns("B", "192.168.1.3"), netbios("A", "192.168.1.2"), netbios("B-NETBIOS", "192.168.1.3"))
        assertEquals(listOf("192.168.1.3", "192.168.1.2"), found.map { it.address })
    }

    @Test
    fun rows_duringSearch_keepPrevious_updateFound_appendNew() {
        val previous = listOf(server("A", "192.168.1.2"), server("B", "192.168.1.3", host = "192.168.1.3"))
        val current = listOf(server("C", "192.168.1.4"), server("B-NETBIOS", "192.168.1.3"))
        assertEquals(
            listOf(server("A", "192.168.1.2"), server("B-NETBIOS", "192.168.1.3"), server("C", "192.168.1.4")),
            lanSmbServerRows(previous, current, isFinished = false),
        )
    }

    @Test
    fun rows_finished_dropNotFoundAgain() {
        val previous = listOf(server("A", "192.168.1.2"), server("B", "192.168.1.3"))
        val current = listOf(server("C", "192.168.1.4"), server("B", "192.168.1.3"))
        assertEquals(
            listOf(server("B", "192.168.1.3"), server("C", "192.168.1.4")),
            lanSmbServerRows(previous, current, isFinished = true),
        )
    }
}
