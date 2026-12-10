/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

/**
 * Text of the transfer notification: parts joined by " · ", which may wrap only between parts, and the unit of two
 * sizes said once.
 */
internal object TransferText {
    private const val NO_BREAK_SPACE = ' '

    // The space before the dot doesn't break, so a wrapped line never starts with it.
    private const val SEPARATOR = "$NO_BREAK_SPACE· "

    fun join(parts: List<String>): String = parts.joinToString(SEPARATOR) { noBreak(it) }

    fun noBreak(text: String): String = text.replace(' ', NO_BREAK_SPACE)

    /**
     * "73 MB" with "154 MB" gives "73": the unit stays only after the second size. Different units ("900 MB" and
     * "1.2 GB") or a unit before the number keep [first] as is.
     */
    fun dropSharedUnit(first: String, second: String): String {
        val commonSuffix = first.commonSuffixWith(second)
        val unitStart = commonSuffix.indexOfFirst { it.isLetter() }
        if (unitStart == -1) {
            return first
        }
        val unit = commonSuffix.substring(unitStart)
        if (unit.any { it.isDigit() }) {
            return first
        }
        val firstNumber = first.removeSuffix(unit).trimEnd()
        val secondNumber = second.removeSuffix(unit).trimEnd()
        if (firstNumber.isEmpty() || secondNumber.isEmpty() || firstNumber.any { it.isLetter() }
            || secondNumber.any { it.isLetter() }) {
            return first
        }
        return firstNumber
    }
}
