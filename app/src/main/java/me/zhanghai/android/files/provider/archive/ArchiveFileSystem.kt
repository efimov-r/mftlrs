/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.archive

import android.os.Parcel
import android.os.Parcelable
import java8.nio.charset.StandardCharsets
import java8.nio.file.ClosedFileSystemException
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import java8.nio.file.NotLinkException
import java8.nio.file.Path
import java8.nio.file.PathMatcher
import java8.nio.file.WatchService
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import java8.nio.file.attribute.UserPrincipalLookupService
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.archiver.ArchiveContent
import me.zhanghai.android.files.provider.archive.archiver.ArchiveListing
import me.zhanghai.android.files.provider.archive.archiver.ArchiveReader
import me.zhanghai.android.files.provider.archive.archiver.ReadArchive
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.ByteStringBuilder
import me.zhanghai.android.files.provider.common.ByteStringListPathCreator
import me.zhanghai.android.files.provider.common.IsDirectoryException
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.content.isContentPath
import me.zhanghai.android.files.settings.ArchiveNameEncodings
import me.zhanghai.android.libarchive.ArchiveException
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset

private val log = Logger("Archive")

internal class ArchiveFileSystem(
    private val provider: ArchiveFileSystemProvider,
    val archiveFile: Path
) : FileSystem(), ByteStringListPathCreator, Parcelable {
    val rootDirectory = ArchivePath(this, SEPARATOR_BYTE_STRING)

    init {
        if (!rootDirectory.isAbsolute) {
            throw AssertionError("Root directory $rootDirectory must be absolute")
        }
        if (rootDirectory.nameCount != 0) {
            throw AssertionError("Root directory $rootDirectory must contain no names")
        }
    }

    val defaultDirectory: ArchivePath
        get() = rootDirectory

    private val lock = Any()

    // Volatile: refresh() зовут с главного потока, а lock держит чтение оглавления — с молчащего сервера до таймаута
    @Volatile
    private var isOpen = true

    private var passwords = listOf<String>()

    @Volatile
    private var isRefreshNeeded = true

    // Каким был файл архива, когда прочитано оглавление
    private var archiveFileVersion: ArchiveFileVersion? = null

    private var content: ArchiveContent? = null

    // Имена в кодировке charset; nameEncoding — настройка, по которой она взята (ArchiveNameEncodings.getEncoding)
    private var listing: ArchiveListing? = null
    private var charset: Charset? = null
    private var nameEncoding: String? = null

    // Прежние кодировки, последняя — первой, не больше MAX_PAST_CHARSETS. Пути, взятые до смены, продолжают работать:
    // идущее извлечение закончится с прежними именами, а не с ошибкой «Файл не найден»
    private var pastCharsets = listOf<Charset>()

    // В архиве не указано, в какой кодировке имена: её можно выбрать
    @Volatile
    var isNameEncodingUnknown = false
        private set

    // Ссылки внутри пути разрешаются (resolveArchiveEntryPath); последняя часть — при followLinks
    @Throws(IOException::class)
    fun getEntry(path: Path, followLinks: Boolean): ReadArchive.Entry =
        synchronized(lock) {
            ensureEntriesLocked(path)
            getEntryLocked(path, followLinks)
        }

    @Throws(IOException::class)
    private fun getEntryLocked(path: Path, followLinks: Boolean): ReadArchive.Entry =
        withListingLocked { listing ->
            val entryPath = listing.resolveEntryPath(path, followLinks)
            listing.entries[entryPath] ?: throw NoSuchFileException(path.toString())
        }

    // Список с нынешними именами, а если пути в нём нет — с прежними
    @Throws(IOException::class)
    private fun <T> withListingLocked(block: (ArchiveListing) -> T): T {
        try {
            return block(listing!!)
        } catch (e: NoSuchFileException) {
            for (charset in pastCharsets) {
                try {
                    return block(content!!.listing(charset))
                } catch (_: NoSuchFileException) {
                    // Нет и там — ошибка нынешнего списка
                }
            }
            throw e
        }
    }

    @Throws(IOException::class)
    private fun ArchiveListing.resolveEntryPath(path: Path, followLinks: Boolean): Path =
        resolveArchiveEntryPath(path, followLinks) { entries[it] }

    // Путь, взятый до смены кодировки, — с нынешними именами; архив ещё не прочитан или такого пути не было — как есть
    fun toCurrentPath(path: ArchivePath): Path =
        synchronized(lock) {
            val content = content ?: return path
            updateListingLocked(content)
            if (path in listing!!.entries) return path
            pastCharsets.firstNotNullOfOrNull { content.translatePath(path, it, charset!!) } ?: path
        }

    // Для страницы выбора кодировки; null — кодировка известна. directory — папка на экране: примеры имён — из неё
    @Throws(IOException::class)
    fun readNameEncoding(directory: ArchivePath, sampleCount: Int): ArchiveNameEncoding? =
        synchronized(lock) {
            ensureEntriesLocked(directory)
            val content = content!!
            if (content.isCharsetKnown) return null
            ArchiveNameEncoding(
                choice = ArchiveNameEncodings.getChoice(archiveFile),
                autoCharset = content.autoCharset(ArchiveNameEncodings.languages),
                sampleNames = content.sampleNames(directory, charset!!, sampleCount),
            )
        }

    @Throws(IOException::class)
    fun newInputStream(file: Path, followLinks: Boolean): InputStream =
        synchronized(lock) {
            ensureEntriesLocked(file)
            val entry = getEntryLocked(file, followLinks)
            if (entry.isDirectory) {
                throw IsDirectoryException(file.toString())
            }
            val inputStream = try {
                ArchiveReader.newInputStream(archiveFile, passwords, entry)
            } catch (e: ArchiveException) {
                throw e.toFileSystemOrInterruptedIOException(file)
            } ?: throw NoSuchFileException(file.toString())
            ArchiveExceptionInputStream(inputStream, file)
        }

    @Throws(IOException::class)
    fun getDirectoryChildren(directory: Path): List<Path> {
        checkArchiveFile()
        return synchronized(lock) {
            ensureEntriesLocked(directory)
            withListingLocked { listing ->
                val entryPath = listing.resolveEntryPath(directory, true)
                val entry = listing.entries[entryPath] ?: throw NoSuchFileException(directory.toString())
                if (!entry.isDirectory) {
                    throw NotDirectoryException(directory.toString())
                }
                val children = listing.tree[entryPath]!!
                // Папка через ссылку: дети — по пути ссылки, а не цели, чтобы крошки и «Назад» остались на нём
                if (entryPath == directory) children else children.map { directory.resolve(it.fileName) }
            }
        }
    }

    // Оглавление живёт, пока путь архива есть в крошках, а файл архива за это время могли заменить или удалить: при
    // чтении папки (не каждого файла в ней) сверяем его размер и дату, другие — оглавление прочитается заново. Не под
    // lock: сервер может молчать до таймаута, и остальные чтения архива ждали бы вместе с этим
    @Throws(IOException::class)
    private fun checkArchiveFile() {
        (archiveFile as? ArchivePath)?.fileSystem?.checkArchiveFile()
        if (isRefreshNeeded) return // оглавление всё равно прочитается
        val version = try {
            readArchiveFileVersion()
        } catch (e: ArchiveFileNotFoundException) {
            isRefreshNeeded = true
            throw e
        }
        synchronized(lock) {
            if (version != archiveFileVersion) isRefreshNeeded = true
        }
    }

    // null — не сверяем: файл из другого приложения по ссылке content:// — даты у него нет, а атрибуты источник может и
    // не отдать
    @Throws(IOException::class)
    private fun readArchiveFileVersion(): ArchiveFileVersion? {
        if (archiveFile.isContentPath) return null
        val attributes = try {
            archiveFile.readAttributes(BasicFileAttributes::class.java)
        } catch (e: NoSuchFileException) {
            throw e as? ArchiveFileNotFoundException ?: ArchiveFileNotFoundException(archiveFile, e)
        }
        return ArchiveFileVersion(attributes.size(), attributes.lastModifiedTime())
    }

    @Throws(IOException::class)
    fun readSymbolicLink(link: Path): String =
        synchronized(lock) {
            ensureEntriesLocked(link)
            val entry = getEntryLocked(link, false)
            if (!entry.isSymbolicLink) {
                throw NotLinkException(link.toString())
            }
            entry.symbolicLinkTarget.orEmpty()
        }

    fun addPassword(password: String) {
        synchronized(lock) {
            if (!isOpen) {
                throw ClosedFileSystemException()
            }
            passwords += password
        }
    }

    // Подходит ли к файлу один из паролей: у зашифрованного читается начало, раньше libarchive пароль не проверяет. Не
    // подошёл ни один — ArchivePasswordRequiredException. Сама ссылка — не проверяется
    @Throws(IOException::class)
    fun checkPasswords(file: Path, passwords: List<String>) {
        val entry = getEntry(file, false)
        if (!entry.isEncrypted || entry.isDirectory || entry.isSymbolicLink) {
            return
        }
        try {
            ArchiveReader.newInputStream(archiveFile, passwords, entry)?.use { it.read() }
        } catch (e: ArchiveException) {
            throw e.toFileSystemOrInterruptedIOException(file)
        }
    }

    // Без lock: зовут с главного потока
    fun refresh() {
        if (!isOpen) {
            throw ClosedFileSystemException()
        }
        isRefreshNeeded = true
    }

    @Throws(IOException::class)
    private fun ensureEntriesLocked(file: Path) {
        if (!isOpen) {
            throw ClosedFileSystemException()
        }
        if (isRefreshNeeded) {
            isRefreshNeeded = false // до чтения: refresh() посреди него — прочитать ещё раз
            var isRead = false
            try {
                val version = readArchiveFileVersion() // до оглавления: заменят посреди чтения — увидит следующая сверка
                content = try {
                    ArchiveReader.readContent(archiveFile, passwords, rootDirectory)
                } catch (e: ArchiveException) {
                    throw e.toFileSystemOrInterruptedIOException(file)
                }
                listing = null
                archiveFileVersion = version
                isRead = true
            } finally {
                if (!isRead) isRefreshNeeded = true
            }
        }
        updateListingLocked(content!!)
    }

    // Имена — в нынешней кодировке: её могли сменить для этого архива или в настройках
    private fun updateListingLocked(content: ArchiveContent) {
        if (content.isCharsetKnown) {
            if (listing == null) {
                listing = content.listing(StandardCharsets.UTF_8)
                charset = null
                nameEncoding = null
                pastCharsets = emptyList()
                isNameEncodingUnknown = false
            }
            return
        }

        val encoding = ArchiveNameEncodings.getEncoding(archiveFile)
        if (listing != null && encoding == nameEncoding) return
        val charset = ArchiveNameEncodings.getCharset(encoding) ?: content.autoCharset(ArchiveNameEncodings.languages)
        log.i { "Имена в кодировке ${charset.name()} ($encoding): ${archiveFile.toLogString()}" }
        listing = content.listing(charset)
        pastCharsets = (listOfNotNull(this.charset) + pastCharsets).distinct().minus(charset).take(MAX_PAST_CHARSETS)
        content.retainListings(pastCharsets + charset)
        this.charset = charset
        nameEncoding = encoding
        isNameEncodingUnknown = true
    }

    override fun provider(): FileSystemProvider = provider

    override fun close() {
        synchronized(lock) {
            if (!isOpen) {
                return
            }
            provider.removeFileSystem(this)
            isRefreshNeeded = false
            content = null
            listing = null
            isOpen = false
        }
    }

    override fun isOpen(): Boolean = synchronized(lock) { isOpen }

    override fun isReadOnly(): Boolean = true

    override fun getSeparator(): String = SEPARATOR_STRING

    override fun getRootDirectories(): Iterable<Path> = listOf(rootDirectory)

    override fun getFileStores(): Iterable<FileStore> {
        // TODO
        throw UnsupportedOperationException()
    }

    override fun supportedFileAttributeViews(): Set<String> =
        ArchiveFileAttributeView.SUPPORTED_NAMES

    override fun getPath(first: String, vararg more: String): ArchivePath {
        val path = ByteStringBuilder(first.toByteString())
            .apply { more.forEach { append(SEPARATOR).append(it.toByteString()) } }
            .toByteString()
        return ArchivePath(this, path)
    }

    override fun getPath(first: ByteString, vararg more: ByteString): ArchivePath {
        val path = ByteStringBuilder(first)
            .apply { more.forEach { append(SEPARATOR).append(it) } }
            .toByteString()
        return ArchivePath(this, path)
    }

    override fun getPathMatcher(syntaxAndPattern: String): PathMatcher {
        throw UnsupportedOperationException()
    }

    override fun getUserPrincipalLookupService(): UserPrincipalLookupService {
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun newWatchService(): WatchService {
        // TODO
        throw UnsupportedOperationException()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (javaClass != other?.javaClass) {
            return false
        }
        other as ArchiveFileSystem
        return archiveFile == other.archiveFile
    }

    override fun hashCode(): Int = archiveFile.hashCode()

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeParcelable(archiveFile as Parcelable, flags)
    }

    // По чему видно, что файл архива — другой
    private data class ArchiveFileVersion(val size: Long, val lastModifiedTime: FileTime)

    companion object {
        const val SEPARATOR = '/'.code.toByte()
        private val SEPARATOR_BYTE_STRING = SEPARATOR.toByteString()
        private const val SEPARATOR_STRING = SEPARATOR.toInt().toChar().toString()

        private const val MAX_PAST_CHARSETS = 2 // у каждой — свой список, у большого архива это десятки мегабайт

        @JvmField
        val CREATOR = object : Parcelable.Creator<ArchiveFileSystem> {
            override fun createFromParcel(source: Parcel): ArchiveFileSystem {
                val archiveFile = source.readParcelable<Parcelable>(Path::class.java.classLoader)
                    as Path
                return ArchiveFileSystemProvider.getOrNewFileSystem(archiveFile)
            }

            override fun newArray(size: Int): Array<ArchiveFileSystem?> = arrayOfNulls(size)
        }
    }
}
