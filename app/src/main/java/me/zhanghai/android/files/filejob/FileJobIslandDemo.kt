/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.log.Logger
import java.io.File
import java.util.Locale

private val log = Logger("IslandDemo")

// TODO(mftlrs): временно, этап 1 шага 9.2 (todo, пункт 17) — островок операций на поддельных строках, только debug;
// на этапе 2 строки дают настоящие операции, файл убрать. Вариант — строка в files/temp-island.txt в
// Android/data/<пакет>: adb shell "echo 3 > /sdcard/Android/data/<пакет>/files/temp-island.txt"; пусто — операций нет.
// Строки «живые»: доля и цифры меняются, как в уведомлении
internal object FileJobIslandDemo {
    private const val FILE_NAME = "temp-island.txt"
    private const val TICK_MILLIS = 500L

    private val RU = Locale.forLanguageTag("ru")

    private const val REOPEN_MILLIS = 4000L // закрытая ✕ строка возвращается: сценарий можно повторить

    private val closedMillis = mutableMapOf<Int, Long>()

    // Пока экран виден: вариант из файла, строки — раз в 0,5 с
    suspend fun run(context: Context) {
        val file = withContext(Dispatchers.IO) { File(context.getExternalFilesDir(null), FILE_NAME) }
        var variant: String? = null
        var startMillis = 0L
        while (true) {
            val newVariant = withContext(Dispatchers.IO) { runCatching { file.readText().trim() }.getOrDefault("") }
            if (newVariant != variant) {
                variant = newVariant
                startMillis = SystemClock.uptimeMillis()
                closedMillis.clear()
                log.d { "Вариант «$newVariant»" }
            }
            val nowMillis = SystemClock.uptimeMillis()
            closedMillis.values.removeAll { nowMillis - it >= REOPEN_MILLIS }
            val seconds = (nowMillis - startMillis) / 1000f
            FileJobService.setDemoProgresses(
                progresses(context, newVariant, seconds, startMillis).filterNot { it.id in closedMillis }
            )
            delay(TICK_MILLIS)
        }
    }

    fun onClose(id: Int) {
        closedMillis[id] = SystemClock.uptimeMillis()
    }

    private fun progresses(
        context: Context,
        variant: String,
        seconds: Float,
        startMillis: Long,
    ): List<FileJobProgress> =
        when (variant) {
            "1" -> listOf(copyOne(seconds))
            "1m" -> listOf(copyMany(seconds))
            "2" -> listOf(prepare(context, seconds))
            "3" -> listOf(waiting())
            "4" -> listOf(copyMany(0f).copy(fraction = 1f, text = null, result = FileJobResult.Done(0)))
            "5" -> listOf(copyMany(0f).copy(fraction = 1f, text = null, result = FileJobResult.Done(3)))
            "6" -> listOf(failed())
            "7" -> listOf(copyMany(seconds), delete(seconds))
            "8" -> listOf(copyMany(seconds), delete(seconds), extract(seconds))
            "9" -> listOf(copyMany(seconds), delete(seconds), extract(seconds), archive(seconds))
            "10" -> listOf(copyMany(seconds), delete(seconds), extract(seconds), archive(seconds), move(seconds))
            "11" -> listOf(copyMany(seconds).copy(repeatMillis = repeatMillis(seconds, startMillis)))
            "12" -> listOf(open(seconds))
            "13" -> when {
                seconds % 9f < 3f -> listOf(copyMany(seconds))
                seconds % 9f < 6f -> listOf(copyMany(seconds), delete(seconds))
                else -> emptyList()
            }
            else -> emptyList()
        }

    private fun copyOne(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 40f, 0.1f)
        return FileJobProgress(
            id = 1,
            title = "Копирование “Отпуск 2025.mp4” в “Download”",
            fraction = fraction,
            text = transferText(null, fraction, 154f, seconds),
        )
    }

    private fun copyMany(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 40f, 0.3f)
        val index = (fraction * 5).toInt().coerceAtMost(4) + 1
        return FileJobProgress(
            id = 2,
            title = "Копирование 5 файлов в “Download”",
            fraction = fraction,
            text = transferText("$index / 5", fraction, 154f, seconds),
        )
    }

    // Заголовок — что и куда, без числа файлов; число и размер растут в строке цифр (строки — настоящие, этап 2)
    private fun prepare(context: Context, seconds: Float): FileJobProgress {
        val count = 120 + (seconds * 37).toInt()
        val files = context.resources.getQuantityString(R.plurals.file_list_subtitle_file_count_format, count, count)
        val size = String.format(RU, "%.1f ГБ", count * 0.0011f)
        return FileJobProgress(
            id = 3,
            title = context.getString(R.string.file_job_island_prepare_copy_format, "Download"),
            fraction = null,
            text = TransferText.join(listOf(context.getString(R.string.file_job_island_preparing_format, files), size)),
        )
    }

    private fun waiting(): FileJobProgress =
        FileJobProgress(
            id = 2,
            title = "Копирование 5 файлов в “Download”",
            fraction = 0.47f,
            text = TransferText.join(listOf("3 / 5", "73 / 154 МБ", "Ждёт ответа")),
        )

    private fun failed(): FileJobProgress =
        FileJobProgress(
            id = 2,
            title = "Не удалось скопировать файлы в “Download”",
            fraction = 0.47f,
            text = "Не хватает места",
            result = FileJobResult.Failed,
        )

    private fun delete(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 30f, 0.2f)
        return FileJobProgress(
            id = 4,
            title = "Удаление 120 файлов",
            fraction = fraction,
            text = TransferText.join(listOf("${(fraction * 120).toInt()} / 120")),
        )
    }

    private fun extract(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 50f, 0.6f)
        val index = (fraction * 38).toInt().coerceAtMost(37) + 1
        return FileJobProgress(
            id = 5,
            title = "Извлечение 38 файлов в “Фото”",
            fraction = fraction,
            text = transferText("$index / 38", fraction, 512f, seconds),
        )
    }

    private fun archive(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 25f, 0.75f)
        val index = (fraction * 12).toInt().coerceAtMost(11) + 1
        return FileJobProgress(
            id = 6,
            title = "Сжатие 12 файлов в “backup.zip”",
            fraction = fraction,
            text = transferText("$index / 12", fraction, 48f, seconds),
        )
    }

    private fun move(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 10f, 0.4f)
        return FileJobProgress(
            id = 7,
            title = "Перемещение “Документы.pdf” в “Работа”",
            fraction = fraction,
            text = transferText(null, fraction, 3.4f, seconds),
        )
    }

    private fun open(seconds: Float): FileJobProgress {
        val fraction = cycle(seconds, 6f, 0f)
        return FileJobProgress(
            id = 8,
            title = "Открытие “Отчёт за год.docx”",
            fraction = fraction,
            text = TransferText.join(listOf("${megabytes(fraction * 3.4f)} / 3,4 МБ")),
        )
    }

    // Каждые 3 с — как будто ту же операцию запустили снова
    private fun repeatMillis(seconds: Float, startMillis: Long): Long =
        if (seconds < 1.5f) 0L else startMillis + ((seconds - 1.5f) / 3f).toLong() * 3000L + 1500L

    // Доля, которая растёт за period секунд и начинается заново
    private fun cycle(seconds: Float, period: Float, start: Float): Float = (start + seconds / period) % 1f

    // «2 / 5 · 73 / 154 МБ · 12,4 МБ/с · ещё 7 с» — как текст уведомления
    private fun transferText(files: String?, fraction: Float, totalMegabytes: Float, seconds: Float): String {
        val done = fraction * totalMegabytes
        val speed = listOf(12.4f, 11.8f, 13.1f, 12.0f)[seconds.toInt() % 4]
        val remaining = ((totalMegabytes - done) / speed).toInt() + 1
        val remainingText = if (remaining < 60) "$remaining с" else "${remaining / 60} мин ${remaining % 60} с"
        return TransferText.join(
            listOfNotNull(
                files,
                "${megabytes(done)} / ${megabytes(totalMegabytes)} МБ",
                "${megabytes(speed)} МБ/с",
                "ещё $remainingText",
            )
        )
    }

    private fun megabytes(value: Float): String =
        if (value < 10f) String.format(RU, "%.1f", value) else String.format(RU, "%.0f", value)
}
