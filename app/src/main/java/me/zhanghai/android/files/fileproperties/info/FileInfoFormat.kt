/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import androidx.annotation.StringRes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isArchiveFile
import me.zhanghai.android.files.file.name

// Форматы с разделом в «Свойствах» сверх картинок, звука, видео и APK; у файла — не больше одного
internal enum class FileInfoFormat(@StringRes val titleRes: Int, val reader: FileInfoReader) {
    PDF(R.string.file_properties_pdf, PdfInfoReader),
    DOCUMENT(R.string.file_properties_document, OfficeInfoReader),
    BOOK(R.string.file_properties_book, BookInfoReader),
    TEXT(R.string.file_properties_text, TextInfoReader),
    ARCHIVE(R.string.file_properties_archive, ArchiveInfoReader),
    FONT(R.string.file_properties_font, FontInfoReader),
    TRACK(R.string.file_properties_track, TrackInfoReader),
    TORRENT(R.string.file_properties_torrent, TorrentInfoReader),
    CERTIFICATE(R.string.file_properties_certificate, CertificateInfoReader),
    DATABASE(R.string.file_properties_database, DatabaseInfoReader),
    CONTACTS(R.string.file_properties_contacts, ContactsInfoReader),
    CALENDAR(R.string.file_properties_calendar, CalendarInfoReader),
    EXECUTABLE(R.string.file_properties_executable, ElfInfoReader),
    SUBTITLES(R.string.file_properties_video_subtitles, SubtitleInfoReader),
    PLAYLIST(R.string.file_properties_playlist, PlaylistInfoReader),
}

// По расширению (у рабочей ссылки — цели) и MIME; только обычный файл. Архив — если ни один формат на основе ZIP его
// не забрал; текст — последним: у VCF, ICS, субтитров и плейлистов свои разделы
internal fun fileInfoFormat(file: FileItem): FileInfoFormat? {
    if (!file.attributes.isRegularFile) return null
    val extension = file.extension.lowercase().substringAfterLast('.')
    val mimeType = file.mimeType.value
    return when {
        extension == "pdf" || mimeType == "application/pdf" -> FileInfoFormat.PDF
        extension in OFFICE_EXTENSIONS -> FileInfoFormat.DOCUMENT
        extension in BOOK_EXTENSIONS || file.name.lowercase().endsWith(".fb2.zip") -> FileInfoFormat.BOOK
        extension in FONT_EXTENSIONS -> FileInfoFormat.FONT
        extension in TRACK_EXTENSIONS -> FileInfoFormat.TRACK
        extension == "torrent" -> FileInfoFormat.TORRENT
        extension in CERTIFICATE_EXTENSIONS -> FileInfoFormat.CERTIFICATE
        extension in DATABASE_EXTENSIONS -> FileInfoFormat.DATABASE
        extension in CONTACTS_EXTENSIONS -> FileInfoFormat.CONTACTS
        extension in CALENDAR_EXTENSIONS -> FileInfoFormat.CALENDAR
        extension in EXECUTABLE_EXTENSIONS || mimeType in EXECUTABLE_MIME_TYPES -> FileInfoFormat.EXECUTABLE
        extension in SUBTITLE_EXTENSIONS -> FileInfoFormat.SUBTITLES
        extension in PLAYLIST_EXTENSIONS -> FileInfoFormat.PLAYLIST
        extension in COMIC_EXTENSIONS || (file.isArchiveFile && !file.mimeType.isApk) -> FileInfoFormat.ARCHIVE
        mimeType.startsWith("text/") || mimeType in TEXT_MIME_TYPES || extension in TEXT_EXTENSIONS ->
            FileInfoFormat.TEXT
        else -> null
    }
}

internal val COMIC_EXTENSIONS = setOf("cbz", "cbr", "cb7", "cbt")

private val OFFICE_EXTENSIONS = setOf(
    "docx", "docm", "dotx", "xlsx", "xlsm", "xltx", "pptx", "pptm", "potx", "ppsx",
    "odt", "ott", "ods", "ots", "odp", "otp", "odg",
)

private val BOOK_EXTENSIONS = setOf("epub", "fb2", "fbz")

private val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc", "otc", "woff")

private val TRACK_EXTENSIONS = setOf("gpx", "kml", "kmz")

private val CERTIFICATE_EXTENSIONS = setOf("crt", "cer", "cert", "pem", "der", "p7b", "p7c")

private val DATABASE_EXTENSIONS = setOf("db", "sqlite", "sqlite3", "db3")

private val CONTACTS_EXTENSIONS = setOf("vcf", "vcard")

private val CALENDAR_EXTENSIONS = setOf("ics", "ical", "ifb")

private val EXECUTABLE_EXTENSIONS = setOf("so", "o", "ko", "elf", "axf")

private val EXECUTABLE_MIME_TYPES = setOf(
    "application/x-sharedlib", "application/x-executable", "application/x-elf", "application/x-object",
)

private val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa")

private val PLAYLIST_EXTENSIONS = setOf("m3u", "m3u8", "pls")

private val TEXT_MIME_TYPES = setOf(
    "application/json", "application/xml", "application/javascript", "application/x-javascript",
    "application/x-sh", "application/x-shellscript", "application/yaml", "application/x-yaml", "application/sql",
    "application/toml", "application/x-httpd-php", "application/x-python-code",
)

private val TEXT_EXTENSIONS = setOf(
    "txt", "md", "markdown", "log", "csv", "tsv", "json", "xml", "yaml", "yml", "toml", "ini", "conf", "cfg",
    "properties", "gradle", "kts", "kt", "java", "py", "js", "ts", "sh", "bat", "ps1", "c", "h", "cpp", "hpp", "cs",
    "go", "rs", "swift", "rb", "php", "sql", "html", "htm", "css", "tex", "nfo",
)
