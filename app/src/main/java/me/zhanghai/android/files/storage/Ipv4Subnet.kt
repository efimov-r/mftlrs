/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java.net.Inet4Address
import java.net.InetAddress

// IPv4-подсеть: адрес сети и длина префикса. Сеть телефона: поиск SMB по ней, «адрес не из сети телефона» в форме
internal data class Ipv4Subnet(val network: Int, val prefixLength: Int) {
    // Больше 254 адресов: ищем только среди соседних с телефоном
    val isLarge: Boolean
        get() = prefixLength < SEARCH_PREFIX_LENGTH

    operator fun contains(address: Inet4Address): Boolean = address.toInt() and mask(prefixLength) == network

    override fun toString(): String = "${network.toAddressString()}/$prefixLength"

    // Адреса для поиска: вся подсеть без адреса сети и широковещательного; подсеть больше /24 (или /31, /32) — /24
    // вокруг телефона, 254 адреса
    fun searchAddresses(phone: Inet4Address): List<Inet4Address> {
        val subnet = if (prefixLength in SEARCH_PREFIX_LENGTH..MAX_SEARCH_PREFIX_LENGTH) {
            this
        } else {
            of(phone, SEARCH_PREFIX_LENGTH)
        }
        val size = 1L shl (32 - subnet.prefixLength)
        return (1L until size - 1).map { (subnet.network + it.toInt()).toInet4Address() }
    }

    companion object {
        const val SEARCH_PREFIX_LENGTH = 24
        private const val MAX_SEARCH_PREFIX_LENGTH = 30

        fun of(address: Inet4Address, prefixLength: Int): Ipv4Subnet =
            Ipv4Subnet(address.toInt() and mask(prefixLength), prefixLength)
    }
}

private fun mask(prefixLength: Int): Int = if (prefixLength <= 0) 0 else -1 shl (32 - prefixLength.coerceAtMost(32))

private fun Inet4Address.toInt(): Int = address.fold(0) { value, byte -> (value shl 8) or (byte.toInt() and 0xFF) }

private fun Int.toInet4Address(): Inet4Address =
    InetAddress.getByAddress(
        byteArrayOf((this ushr 24).toByte(), (this ushr 16).toByte(), (this ushr 8).toByte(), toByte())
    ) as Inet4Address

private fun Int.toAddressString(): String =
    "${this ushr 24 and 0xFF}.${this ushr 16 and 0xFF}.${this ushr 8 and 0xFF}.${this and 0xFF}"
