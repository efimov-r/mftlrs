/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class Ipv4SubnetTest {
    private fun ip(text: String): Inet4Address = InetAddress.getByName(text) as Inet4Address

    @Test
    fun of_networkAndText() {
        assertEquals("192.168.1.0/24", Ipv4Subnet.of(ip("192.168.1.37"), 24).toString())
        assertEquals("10.20.0.0/16", Ipv4Subnet.of(ip("10.20.30.40"), 16).toString())
        assertEquals("172.16.5.128/25", Ipv4Subnet.of(ip("172.16.5.200"), 25).toString())
    }

    @Test
    fun contains() {
        val subnet = Ipv4Subnet.of(ip("192.168.1.37"), 24)
        assertTrue(ip("192.168.1.1") in subnet)
        assertTrue(ip("192.168.1.255") in subnet)
        assertFalse(ip("192.168.0.10") in subnet)
        assertFalse(ip("10.0.0.1") in subnet)
    }

    @Test
    fun searchAddresses_wholeSmallSubnet() {
        val phone = ip("192.168.1.37")
        val addresses = Ipv4Subnet.of(phone, 24).searchAddresses(phone)
        assertEquals(254, addresses.size)
        assertEquals(ip("192.168.1.1"), addresses.first())
        assertEquals(ip("192.168.1.254"), addresses.last())

        val small = Ipv4Subnet.of(ip("172.16.5.200"), 25).searchAddresses(ip("172.16.5.200"))
        assertEquals(126, small.size)
        assertEquals(ip("172.16.5.129"), small.first())
    }

    @Test
    fun searchAddresses_largeSubnet_near_phone() {
        val phone = ip("10.20.30.40")
        val subnet = Ipv4Subnet.of(phone, 16)
        assertTrue(subnet.isLarge)
        val addresses = subnet.searchAddresses(phone)
        assertEquals(254, addresses.size)
        assertEquals(ip("10.20.30.1"), addresses.first())
        assertEquals(ip("10.20.30.254"), addresses.last())
    }

    @Test
    fun searchAddresses_singleAddress_near_phone() {
        val phone = ip("100.64.1.2")
        assertEquals(254, Ipv4Subnet.of(phone, 32).searchAddresses(phone).size)
        assertFalse(Ipv4Subnet.of(phone, 32).isLarge)
    }
}
