/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import me.zhanghai.android.files.file.FileItem
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

// Разделы «Свойств» для форматов без своей вкладки upstream (PDF, документы, архивы, шрифты…): читатель формата в фоне
// собирает список полей, раздел показывает их строками FilePropertyItem. Текст поля собирается в Compose — ресурсы,
// числа, размеры и даты в формате языка интерфейса

internal fun interface FileInfoReader {
    suspend fun read(file: FileItem): List<InfoField>
}

internal class InfoField(
    val label: InfoText,
    val text: InfoText,
    val copyText: String? = null,
    val supportingText: InfoText? = null,
    val errorText: InfoText? = null,
    val isMonospace: Boolean = false,
    val location: Pair<Double, Double>? = null, // «На карте»
    val maxLines: Int = Int.MAX_VALUE,
)

internal sealed interface InfoText {
    data class Plain(val text: String) : InfoText

    // args — InfoText или числа и строки как есть
    class Res(@StringRes val res: Int, val args: List<Any>) : InfoText

    data class Number(val value: Long) : InfoText

    data class Decimal(val value: Double, val maxFractionDigits: Int) : InfoText

    data class Size(val bytes: Long) : InfoText

    data class Time(val instant: Instant) : InfoText

    data class Day(val date: LocalDate) : InfoText

    data class Span(val duration: Duration) : InfoText

    data class Language(val code: String) : InfoText

    data class Plural(@PluralsRes val res: Int, val count: Int) : InfoText

    class Join(val parts: List<InfoText>, val separator: InfoSeparator) : InfoText
}

internal enum class InfoSeparator { DOT, COMMA, DASH, LINES }

internal fun res(@StringRes res: Int, vararg args: Any): InfoText = InfoText.Res(res, args.toList())

// Строка с числом в нужной форме: «3 папки»
internal fun plural(@PluralsRes res: Int, count: Int): InfoText = InfoText.Plural(res, count)

internal fun plain(text: String): InfoText = InfoText.Plain(text)

internal fun field(
    @StringRes label: Int,
    text: InfoText,
    copyText: String? = null,
    supportingText: InfoText? = null,
    errorText: InfoText? = null,
    isMonospace: Boolean = false,
    location: Pair<Double, Double>? = null,
    maxLines: Int = Int.MAX_VALUE,
): InfoField = InfoField(res(label), text, copyText, supportingText, errorText, isMonospace, location, maxLines)

// Поле с текстом из файла, если он есть: копируется как есть
internal fun MutableList<InfoField>.addText(@StringRes label: Int, text: String?, isCopyable: Boolean = true) {
    val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return
    this += field(label, plain(value), copyText = if (isCopyable) value else null)
}

internal fun MutableList<InfoField>.addNumber(@StringRes label: Int, value: Long?) {
    value ?: return
    this += field(label, InfoText.Number(value))
}

internal fun MutableList<InfoField>.addTime(@StringRes label: Int, instant: Instant?) {
    instant ?: return
    this += field(label, InfoText.Time(instant))
}
