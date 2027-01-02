/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.app.PendingIntent
import android.content.Intent
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Environment
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.annotation.AnyRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileVisitResult
import java8.nio.file.FileVisitor
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.SimpleFileVisitor
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.compat.mainExecutorCompat
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.getText
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isRemotePath
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.ArchivePasswordRequiredException
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.archiver.ArchiveWriter
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.AndroidFileTypeDetector
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.ByteStringBuilder
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixFileStore
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixPrincipal
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.provider.common.ProgressCopyOption
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.common.asByteStringListPath
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.createDirectories
import me.zhanghai.android.files.provider.common.createDirectory
import me.zhanghai.android.files.provider.common.createFile
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.common.getFileStore
import me.zhanghai.android.files.provider.common.getMode
import me.zhanghai.android.files.provider.common.getPath
import me.zhanghai.android.files.provider.common.isDirectory
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.resolveForeign
import me.zhanghai.android.files.provider.common.restoreSeLinuxContext
import me.zhanghai.android.files.provider.common.setGroup
import me.zhanghai.android.files.provider.common.setMode
import me.zhanghai.android.files.provider.common.setOwner
import me.zhanghai.android.files.provider.common.setSeLinuxContext
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toModeString
import me.zhanghai.android.files.provider.linux.isInStorageVolume
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.RootablePath
import me.zhanghai.android.files.provider.sftp.isSftpPath
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.createInstallPackageIntent
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.toEnumSet
import me.zhanghai.android.files.util.withChooser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream

private val log = Logger("FileJob")

fun FileJob.getString(@StringRes stringRes: Int): String {
    return service.getString(stringRes)
}

fun FileJob.getString(@StringRes stringRes: Int, vararg formatArguments: Any?): String {
    return service.getString(stringRes, *formatArguments)
}

fun FileJob.getQuantityString(@PluralsRes pluralRes: Int, quantity: Int): String {
    return service.getQuantityString(pluralRes, quantity)
}

fun FileJob.getQuantityString(
    @PluralsRes pluralRes: Int,
    quantity: Int,
    vararg formatArguments: Any?
): String {
    return service.getQuantityString(pluralRes, quantity, *formatArguments)
}

private fun FileJob.postNotification(
    title: CharSequence,
    text: CharSequence?,
    subText: CharSequence?,
    info: CharSequence?,
    max: Int,
    progress: Int,
    indeterminate: Boolean,
    showCancel: Boolean,
    // Expanded, the text may run longer, on its own lines.
    bigText: CharSequence? = text
) {
    showNotification { pauseText ->
        fileJobNotificationTemplate.createBuilder(service).apply {
            setContentTitle(title)
            setContentText(pauseText ?: text)
            setSubText(subText)
            setContentInfo(info)
            // Collapsed, the bar takes the place of the text, and nothing would say that the job is on pause.
            if (pauseText == null) {
                setProgress(max, progress, indeterminate)
            }
            val shownBigText = pauseText ?: bigText
            if (shownBigText != null) {
                setStyle(NotificationCompat.BigTextStyle().bigText(shownBigText))
            }
            // TODO
            //setContentIntent()
            if (pauseText != null) {
                addAction(
                    0, getString(R.string.file_job_stop_continue),
                    createPendingIntent(FileJobReceiver.createResumeIntent(id))
                )
            }
            if (showCancel) {
                addAction(
                    R.drawable.close_icon_white_24dp,
                    getString(if (pauseText != null) R.string.stop else android.R.string.cancel),
                    createPendingIntent(FileJobReceiver.createCancelIntent(id))
                )
            }
        }.build()
    }
}

private fun FileJob.createPendingIntent(intent: Intent): PendingIntent =
    PendingIntent.getBroadcast(
        service, id + 1, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

private const val PROGRESS_INTERVAL_MILLIS = 200L

private const val NOTIFICATION_INTERVAL_MILLIS = 500L

private fun FileJob.showToast(textRes: Int, duration: Int = Toast.LENGTH_SHORT) {
    service.mainExecutorCompat.execute {
        service.showToast(textRes, duration)
    }
}

private fun FileJob.showToast(text: CharSequence, duration: Int = Toast.LENGTH_SHORT) {
    service.mainExecutorCompat.execute {
        service.showToast(text, duration)
    }
}

private fun FileJob.getFileName(path: Path): String =
    if (path.isAbsolute && path.nameCount == 0) {
        path.fileSystem.separator
    } else {
        path.fileName.toString()
    }

// Имя для заголовка итоговой ошибки: у корня архива — имя архива без расширения, как у его копии
private fun FileJob.getSourceName(source: Path): String =
    if (source.isArchivePath) getTargetFileName(source).toString() else getFileName(source)

// «Не удалось скопировать “a.txt” в “Download”» или «Не удалось скопировать файлы в “Download”»
private fun FileJob.getTransferFailureTitle(
    sources: List<Path>,
    targetDirectory: Path,
    @StringRes oneRes: Int,
    @StringRes multipleRes: Int
): String =
    if (sources.size == 1) {
        getString(oneRes, getSourceName(sources.single()), getFileName(targetDirectory))
    } else {
        getString(multipleRes, getFileName(targetDirectory))
    }

private fun FileJob.getTargetFileName(source: Path): Path {
    if (source.isArchivePath) {
        val archiveFile = source.archiveFile.asByteStringListPath()
        val archiveRoot = archiveFile.createArchiveRootPath()
        if (source == archiveRoot) {
            return archiveFile.fileSystem.getPath(
                archiveFile.fileNameByteString!!.asFileName().baseName
            )
        }
    }
    return source.fileName
}

// The attributes for start path prefers following links, but falls back to not following.
// FileVisitResult returned from visitor may be ignored and always considered CONTINUE.
@Throws(IOException::class)
private fun FileJob.walkFileTreeForSettingAttributes(
    start: Path,
    recursive: Boolean,
    visitor: FileVisitor<in Path>
): Path {
    val attributes = try {
        start.readAttributes(BasicFileAttributes::class.java)
    } catch (ignored: IOException) {
        try {
            start.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (e: IOException) {
            visitor.visitFileFailed(start, e)
            return start
        }
    }
    if (!recursive || !attributes.isDirectory) {
        visitor.visitFile(start, attributes)
        return start
    }
    val directoryStream = try {
        start.newDirectoryStream()
    } catch (e: IOException) {
        visitor.visitFileFailed(start, e)
        return start
    }
    directoryStream.use {
        visitor.preVisitDirectory(start, attributes)
        try {
            directoryStream.forEach { Files.walkFileTree(it, visitor) }
        } catch (e: DirectoryIteratorException) {
            visitor.postVisitDirectory(start, e.cause)
            return start
        }
    }
    visitor.postVisitDirectory(start, null)
    return start
}

// Called between files, so that's where a job on pause stands; within a large file, see onTransferProgress.
@Throws(InterruptedIOException::class)
private fun FileJob.throwIfInterrupted() {
    awaitResume()
    // A file system or a library may have swallowed the interruption.
    if (Thread.interrupted() || isCanceled) {
        throw InterruptedIOException()
    }
}

// Between parts of a file. Nothing is thrown from here if the job is canceled on pause: a file system on root calls
// this from another thread, and each one checks for the interruption itself.
private fun FileJob.onTransferProgress(transferInfo: TransferInfo, size: Long, postNotification: () -> Unit) {
    transferInfo.addToTransferredSize(size)
    postNotification()
    if (awaitResume()) {
        // The time on pause must neither drag the speed down nor count as "no data".
        transferInfo.onTransferStart()
    }
}

@Throws(IOException::class)
private fun FileJob.scan(
    sources: List<Path>,
    @PluralsRes notificationTitleRes: Int,
    directoryTotals: DirectoryTotals<Path>? = null
): ScanInfo {
    val scanInfo = ScanInfo(directoryTotals)
    for (source in sources) {
        scanRecursively(source, scanInfo, notificationTitleRes)
    }
    postScanNotification(scanInfo, notificationTitleRes)
    return scanInfo
}

@Throws(IOException::class)
private fun FileJob.scanRecursively(
    source: Path,
    scanInfo: ScanInfo,
    @PluralsRes notificationTitleRes: Int
) {
    val directoryTotals = scanInfo.directoryTotals
    Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
        @Throws(IOException::class)
        override fun preVisitDirectory(
            directory: Path,
            attributes: BasicFileAttributes
        ): FileVisitResult {
            directoryTotals?.enter(scanInfo.fileCount, scanInfo.size)
            scanPath(attributes, scanInfo, notificationTitleRes)
            throwIfInterrupted()
            return FileVisitResult.CONTINUE
        }

        @Throws(IOException::class)
        override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
            scanPath(attributes, scanInfo, notificationTitleRes)
            throwIfInterrupted()
            return FileVisitResult.CONTINUE
        }

        @Throws(IOException::class)
        override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
            // TODO: Prompt retry, skip, skip-all or abort.
            return super.visitFileFailed(file, exception)
        }

        @Throws(IOException::class)
        override fun postVisitDirectory(
            directory: Path,
            exception: IOException?
        ): FileVisitResult {
            directoryTotals?.leave(directory, scanInfo.fileCount, scanInfo.size)
            return super.postVisitDirectory(directory, exception)
        }
    })
}

@Throws(IOException::class)
private fun FileJob.scan(source: Path, @PluralsRes notificationTitleRes: Int): ScanInfo {
    return scan(listOf(source), notificationTitleRes)
}

@Throws(IOException::class)
private fun FileJob.scan(
    source: Path,
    recursive: Boolean,
    @PluralsRes notificationTitleRes: Int
): ScanInfo {
    if (recursive) {
        return scan(source, notificationTitleRes)
    }
    val scanInfo = ScanInfo()
    val attributes = source.readAttributes(
        BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
    )
    scanPath(attributes, scanInfo, notificationTitleRes)
    throwIfInterrupted()
    return scanInfo
}

private fun FileJob.scanPath(
    attributes: BasicFileAttributes,
    scanInfo: ScanInfo,
    @PluralsRes notificationTitleRes: Int
) {
    scanInfo.incrementFileCount()
    scanInfo.addToSize(attributes.size())
    postScanNotification(scanInfo, notificationTitleRes)
}

private fun FileJob.postScanNotification(scanInfo: ScanInfo, @PluralsRes titleRes: Int) {
    if (!scanInfo.shouldPostNotification()) {
        return
    }
    val size = scanInfo.size.asFileSize().formatHumanReadable(service)
    val fileCount: Int = scanInfo.fileCount
    val title: String = getQuantityString(titleRes, fileCount, fileCount, size)
    postNotification(title, null, null, null, 0, 0, true, true)
    // On the island the title stays short, what and where, and the growing figures are below it.
    val fileCountText = getQuantityString(
        R.plurals.file_list_subtitle_file_count_format, fileCount, fileCount
    )
    showProgress(
        null, null, listOf(
            getString(R.string.file_job_island_preparing_format, fileCountText),
            scanInfo.size.asFileSize().formatHumanReadableShort(service)
        )
    )
}

// directoryTotals is only for jobs that may skip a whole directory: copying and moving.
private class ScanInfo(val directoryTotals: DirectoryTotals<Path>? = null) {
    var fileCount = 0
        private set
    var size = 0L
        private set

    private var lastNotificationTimeMillis = 0L

    fun incrementFileCount() {
        ++fileCount
    }

    fun addToSize(size: Long) {
        this.size += size
    }

    // Back to the figures before a source that couldn't be read to the end.
    fun rollBack(fileCount: Int, size: Long) {
        this.fileCount = fileCount
        this.size = size
        directoryTotals?.leaveAll()
    }

    fun shouldPostNotification(): Boolean {
        val currentTimeMillis = System.currentTimeMillis()
        return if (fileCount % 100 == 0
            || lastNotificationTimeMillis + NOTIFICATION_INTERVAL_MILLIS < currentTimeMillis) {
            lastNotificationTimeMillis = currentTimeMillis
            true
        } else {
            false
        }
    }
}

private fun FileJob.postTransferSizeNotification(
    transferInfo: TransferInfo,
    currentSource: Path,
    @StringRes titleOneRes: Int,
    @PluralsRes titleMultipleRes: Int
) {
    // Progress is posted when data comes; the tick keeps the speed and "no data" current when it doesn't.
    setProgressTick {
        if (transferInfo.speed.isTransferring) {
            postTransferSizeNotification(transferInfo, currentSource, titleOneRes, titleMultipleRes)
        }
    }
    refreshProgress = {
        transferInfo.postNextNotification()
        postTransferSizeNotification(transferInfo, currentSource, titleOneRes, titleMultipleRes)
    }
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    val fileCount = transferInfo.fileCount
    val target = transferInfo.target!!
    if (fileCount == 1) {
        val title = getString(titleOneRes, getFileName(currentSource), getFileName(target))
        postTransferSizeNotification(transferInfo, title, null)
    } else {
        val title = getQuantityString(titleMultipleRes, fileCount, fileCount, getFileName(target))
        val currentFileIndex = (transferInfo.transferredFileCount + 1)
            .coerceAtMost(fileCount)
        val fileCountText = getString(
            R.string.file_job_transfer_size_notification_text_multiple_format, currentFileIndex,
            fileCount
        )
        postTransferSizeNotification(transferInfo, title, fileCountText)
    }
}

private fun FileJob.postTransferSizeNotification(
    transferInfo: TransferInfo,
    title: String,
    fileCountText: String?
) {
    val fileCount = transferInfo.fileCount
    val size = transferInfo.size
    val transferredSize = transferInfo.transferredSize
    val sizeString = size.asFileSize().formatHumanReadableShort(service)
    val transferredSizeString = transferredSize.asFileSize().formatHumanReadableShort(service)
    val sizeText = getString(
        R.string.file_job_transfer_size_notification_text_one_format,
        TransferText.dropSharedUnit(transferredSizeString, sizeString), sizeString
    )
    val progressParts = listOfNotNull(fileCountText, sizeText)
    val speedTexts = if (transferInfo.isWaitingForAnswer) {
        TransferSpeedTexts(null, null, getString(R.string.file_job_transfer_waiting))
    } else {
        getTransferSpeedTexts(transferInfo.speed, size - transferredSize)
    }
    // Collapsed, one short line: how much and how long. Expanded, always two: what is done, then how it goes; each
    // line changes only in its figures, so the text doesn't jump between one line and two.
    val text = TransferText.join(listOfNotNull(sizeText, speedTexts.status ?: speedTexts.remaining))
    val speedLine = TransferText.join(
        speedTexts.status?.let { listOf(it) } ?: listOfNotNull(speedTexts.speed, speedTexts.remaining)
    )
    val progressLine = TransferText.join(progressParts)
    val bigText = if (speedLine.isEmpty()) progressLine else "$progressLine\n$speedLine"
    val max: Int
    val progress: Int
    if (size <= Int.MAX_VALUE) {
        max = size.toInt()
        progress = transferredSize.toInt()
    } else {
        var maxLong = size
        var progressLong = transferredSize
        while (maxLong > Int.MAX_VALUE) {
            maxLong /= 2
            progressLong /= 2
        }
        max = maxLong.toInt()
        progress = progressLong.toInt()
    }
    postNotification(title, text, null, null, max, progress, false, true, bigText)
    // After everything has been skipped the title would count 0 files, so the last one stays.
    if (fileCount > 0) {
        val fraction = if (size > 0) {
            transferredSize.toFloat() / size
        } else {
            transferInfo.transferredFileCount.toFloat() / fileCount
        }
        showProgress(
            title, fraction.coerceIn(0f, 1f), progressParts,
            speedTexts.status?.let { listOf(it) }
                ?: listOfNotNull(speedTexts.speed, speedTexts.remaining),
            transferInfo.transferredFileCount, fileCount
        )
    }
}

// After this long without data the speed gives way to "No data for …": the connection may have hung.
private const val TRANSFER_IDLE_NOTICE_MILLIS = 10_000L

// Either a status ("No data for …", "Waiting for your answer") or speed with remaining; all null while the speed is
// still being measured.
private class TransferSpeedTexts(val speed: String?, val remaining: String?, val status: String?)

// While a dialog waits for an answer, the notification says so instead of the speed or "no data" it froze at.
private inline fun <T> TransferInfo.awaitingAnswer(postNotification: () -> Unit, showDialog: () -> T): T {
    isWaitingForAnswer = true
    postNextNotification()
    postNotification()
    try {
        return showDialog()
    } finally {
        isWaitingForAnswer = false
        postNextNotification()
    }
}

private fun FileJob.getTransferSpeedTexts(
    speed: TransferSpeed,
    remainingBytes: Long
): TransferSpeedTexts {
    val nowMillis = SystemClock.elapsedRealtime()
    val idleMillis = speed.idleMillis(nowMillis)
    if (idleMillis >= TRANSFER_IDLE_NOTICE_MILLIS) {
        return TransferSpeedTexts(
            null, null,
            getString(R.string.file_job_transfer_idle_format, formatTransferDuration(idleMillis))
        )
    }
    val bytesPerSecond = speed.bytesPerSecond(nowMillis)
        ?: return TransferSpeedTexts(null, null, null)
    val speedText = getString(
        R.string.file_job_transfer_speed_format,
        bytesPerSecond.asFileSize().formatHumanReadableShort(service)
    )
    val remainingText = speed.remainingMillis(remainingBytes, nowMillis)?.let {
        getString(R.string.file_job_transfer_remaining_format, formatTransferDuration(it))
    }
    return TransferSpeedTexts(speedText, remainingText, null)
}

// "6 s", "2 min", "1 h 10 min" in the language of the app, by ICU.
private fun FileJob.formatTransferDuration(millis: Long): String {
    val duration = RoundedDuration.of(millis)
    val measures = buildList {
        if (duration.hours > 0) {
            add(Measure(duration.hours, MeasureUnit.HOUR))
        }
        if (duration.minutes > 0) {
            add(Measure(duration.minutes, MeasureUnit.MINUTE))
        }
        if (duration.seconds > 0 || isEmpty()) {
            add(Measure(duration.seconds, MeasureUnit.SECOND))
        }
    }
    val locale = service.resources.configuration.locales[0]
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT)
        .formatMeasures(*measures.toTypedArray())
}

private fun FileJob.postTransferCountNotification(
    transferInfo: TransferInfo,
    currentPath: Path,
    @StringRes titleOneRes: Int,
    @PluralsRes titleMultipleRes: Int
) {
    refreshProgress = {
        transferInfo.postNextNotification()
        postTransferCountNotification(transferInfo, currentPath, titleOneRes, titleMultipleRes)
    }
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    val title: String
    val text: String?
    val max: Int
    val progress: Int
    val indeterminate: Boolean
    val fileCount = transferInfo.fileCount
    if (fileCount == 1) {
        title = getString(titleOneRes, getFileName(currentPath))
        text = null
        max = 0
        progress = 0
        indeterminate = true
    } else {
        title = getQuantityString(titleMultipleRes, fileCount, fileCount)
        val transferredFileCount = transferInfo.transferredFileCount
        val currentFileIndex = (transferredFileCount + 1).coerceAtMost(fileCount)
        text = getString(
            R.string.file_job_transfer_count_notification_text_multiple_format, currentFileIndex,
            fileCount
        )
        max = fileCount
        progress = transferredFileCount
        indeterminate = false
    }
    postNotification(title, text, null, null, max, progress, indeterminate, true)
    if (fileCount > 0) {
        val fraction = if (indeterminate) null else (progress.toFloat() / max).coerceIn(0f, 1f)
        showProgress(
            title, fraction, listOfNotNull(text), doneCount = transferInfo.transferredFileCount,
            fileCount = fileCount
        )
    }
}

// At the end of a job. Files skipped last came too soon for a notification, and the title that stays with "Done" would
// still count them. If everything was skipped, there is nothing to count: the title is the one before counting.
private fun FileJob.postFinalNotification(
    transferInfo: TransferInfo,
    titleWithoutCount: String,
    postNotification: (Path) -> Unit
) {
    if (skippedCount == 0) {
        return
    }
    val lastPath = transferInfo.lastTransferredPath
    if (lastPath != null) {
        transferInfo.postNextNotification()
        postNotification(lastPath)
    } else if (transferInfo.scannedFileCount > 1) {
        showProgress(titleWithoutCount, 1f, emptyList())
    }
}

// Read from the notification ticker too, hence volatile.
private class TransferInfo(private val job: FileJob, scanInfo: ScanInfo, val target: Path?) {
    val scannedFileCount = scanInfo.fileCount

    // The last file the job is done with, not a skipped one: null if there were none.
    var lastTransferredPath: Path? = null
        private set

    @Volatile
    var fileCount: Int = scanInfo.fileCount
        private set
    @Volatile
    var transferredFileCount = 0
        private set
    @Volatile
    var size: Long = scanInfo.size
        private set
    @Volatile
    var transferredSize = 0L
        private set

    // Whether files come after the current one, which isn't counted as transferred yet: "apply to all" in error and
    // conflict dialogs means nothing for the last one.
    val hasMoreFiles: Boolean
        get() = hasMoreFilesBesides(0)

    // When deleting, the directories above the current file come after it, but nothing is asked about them if it's
    // skipped.
    fun hasMoreFilesBesides(directoryCount: Int): Boolean =
        fileCount - transferredFileCount - directoryCount > 1

    // Only bytes actually transferred, not files counted as done without copying (merged directories).
    val speed = TransferSpeed()

    // A conflict, error or other dialog waits for an answer: see awaitingAnswer.
    @Volatile
    var isWaitingForAnswer = false

    private val directoryTotals = scanInfo.directoryTotals

    // With the directory itself; null for a file.
    fun getDirectoryFileCount(path: Path): Int? = directoryTotals?.get(path)?.fileCount

    private var lastNotificationTimeMillis = 0L

    // The next notification isn't skipped as too soon: it shows a change of state, not just progress.
    @Synchronized
    fun postNextNotification() {
        lastNotificationTimeMillis = 0L
    }

    fun onTransferStart() {
        speed.onTransferStart(SystemClock.elapsedRealtime())
    }

    fun onTransferEnd() {
        speed.onTransferEnd(SystemClock.elapsedRealtime())
    }

    fun incrementTransferredFileCount(path: Path) {
        ++transferredFileCount
        lastTransferredPath = path
    }

    fun addTransferredFile(path: Path) {
        incrementTransferredFileCount(path)
        try {
            transferredSize += path.readAttributes(
                BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
            ).size()
        } catch (e: IOException) {
            log.d(e) { "Не прочитан размер ${path.toLogString()}" }
        }
    }

    // Renamed at once, a directory with everything in it. No bytes were transferred, so the speed stays as it was.
    fun addRenamedFile(path: Path, attributes: BasicFileAttributes) {
        val directoryTotal = directoryTotals?.get(path)
        transferredFileCount += directoryTotal?.fileCount ?: 1
        lastTransferredPath = path
        transferredSize += directoryTotal?.size ?: attributes.size()
    }

    // A directory goes with everything in it, as the walk doesn't enter a skipped one, but counts as one skipped file:
    // that's what the answer was about.
    fun skipFile(path: Path) {
        val directoryTotal = directoryTotals?.get(path)
        if (directoryTotal != null) {
            fileCount -= directoryTotal.fileCount
            size -= directoryTotal.size
            ++job.skippedCount
            return
        }
        skipFileIgnoringSize()
        try {
            size -= path.readAttributes(
                BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
            ).size()
        } catch (e: IOException) {
            log.d(e) { "Не прочитан размер ${path.toLogString()}" }
        }
    }

    fun skipFileIgnoringSize() {
        excludeFile()
        ++job.skippedCount
    }

    // The job has nothing to do with the file, unlike a file skipped by the answer in a dialog.
    fun excludeFile() {
        --fileCount
    }

    fun addToTransferredSize(size: Long) {
        transferredSize += size
        speed.add(size, SystemClock.elapsedRealtime())
    }

    // The speed keeps its bytes: they did go over the network, and a break before the retry restarts it anyway.
    fun rollBackTransferredSize(transferredSize: Long) {
        this.transferredSize = transferredSize
    }

    @Synchronized
    fun shouldPostNotification(): Boolean {
        val currentTimeMillis = System.currentTimeMillis()
        return if (lastNotificationTimeMillis + NOTIFICATION_INTERVAL_MILLIS < currentTimeMillis) {
            lastNotificationTimeMillis = currentTimeMillis
            true
        } else {
            false
        }
    }
}

// Blocks the job until the user answers in FileJobQuestionActivity or cancels the job.
@Throws(InterruptedIOException::class)
private fun <A : Any> FileJob.ask(
    page: FileJobQuestionPage<A>,
    notificationTitle: String,
    notificationText: String
): A =
    awaitAnswer {
        try {
            fileJobQuestions.ask(page, windowTaskId, notificationTitle, notificationText)
        } catch (e: InterruptedException) {
            throw InterruptedIOException().apply { initCause(e) }
        }
    }

@Throws(InterruptedIOException::class)
private fun FileJob.showPasswordDialog(question: FileJobPasswordQuestion): FileJobPasswordAction =
    ask(
        FileJobPasswordPage(question), getString(R.string.file_action_archive_password_title),
        getString(
            R.string.file_action_archive_password_message_format,
            getFileName(question.file.archiveFile)
        )
    )

// The notification shown instead while the app is in the background has no file row, so its title names the file.
@Throws(InterruptedIOException::class)
private fun FileJob.showErrorDialog(
    question: FileJobErrorQuestion,
    notificationTitle: String
): FileJobErrorAnswer =
    ask(FileJobErrorPage(question), notificationTitle, question.reason)

// For the icon in the error dialog. Falls back to the name if the attributes can't be read either.
private fun getErrorMimeType(path: Path): MimeType =
    try {
        getErrorMimeType(
            path, path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        )
    } catch (e: IOException) {
        log.d(e) { "Не прочитан тип ${path.toLogString()}" }
        MimeType.guessFromPath(path.toString())
    }

private fun getErrorMimeType(path: Path, attributes: BasicFileAttributes): MimeType =
    AndroidFileTypeDetector.getMimeType(path, attributes).asMimeType()

private fun getErrorMimeType(path: Path, isDirectory: Boolean): MimeType =
    if (isDirectory) MimeType.DIRECTORY else MimeType.guessFromPath(path.toString())

// What the job was changing the file to, under its name in the error dialog: a new name, mode, owner…
private fun getErrorNewValue(value: String): String = "→ $value"

// Why it failed, in plain words, for the error dialog showing path on its card. A reason that isn't
// in the dictionary is marked in the journal, which is where new ones come from.
private fun FileJob.getErrorReason(
    exception: IOException,
    path: Path?,
    targetDirectory: Path? = null
): String {
    val error = exception.toFileError(path?.toString(), targetDirectory?.toString())
    if (error.reason == FileErrorReason.OTHER) {
        log.w { "Окно ошибки: ошибка без понятной причины, ${exception.javaClass.simpleName}" }
    }
    return error.getText(service)
}

private fun FileJob.getReadOnlyFileStore(path: Path, exception: IOException): PosixFileStore? {
    if (exception !is ReadOnlyFileSystemException || !path.isLinuxPath) {
        return null
    }
    val fileStore = try {
        path.getFileStore() as PosixFileStore
    } catch (e: IOException) {
        log.d(e) { "Не узнать хранилище ${path.toLogString()}" }
        return null
    }
    return if (fileStore.isReadOnly) fileStore else null
}

@Throws(InterruptedIOException::class)
private fun FileJob.showConflictDialog(question: FileJobConflictQuestion): FileJobConflictAnswer =
    ask(
        FileJobConflictPage(question), getConflictNotificationTitle(question),
        getConflictNotificationText(question)
    )

private fun FileJob.getConflictNotificationTitle(question: FileJobConflictQuestion): String {
    if (!question.canMergeOrReplace) {
        return getString(
            question.type.getResourceId(
                R.string.file_job_failed_copy_one_format,
                R.string.file_job_failed_extract_one_format,
                R.string.file_job_failed_move_one_format
            ), getSourceName(question.sourceFile.path), getFileName(question.targetFile.path.parent)
        )
    }
    val titleRes = if (question.isMerge) {
        R.string.file_job_merge_title_format
    } else {
        R.string.file_job_replace_title_format
    }
    return getString(titleRes, getFileName(question.targetFile.path))
}

private fun FileJob.getConflictNotificationText(question: FileJobConflictQuestion): String {
    if (!question.canMergeOrReplace) {
        return getString(R.string.file_job_conflict_title_folder)
    }
    val textRes = if (question.isMerge) {
        question.type.getResourceId(
            R.string.file_job_merge_copy_message_format,
            R.string.file_job_merge_extract_message_format,
            R.string.file_job_merge_move_message_format
        )
    } else {
        R.string.file_job_replace_message_format
    }
    return getString(textRes, getFileName(question.targetFile.path.parent))
}

enum class CopyMoveType {
    COPY,
    EXTRACT,
    MOVE
}

fun CopyMoveType.getResourceId(
    @AnyRes copyRes: Int,
    @AnyRes extractRes: Int,
    @AnyRes moveRes: Int
): Int =
    when (this) {
        CopyMoveType.COPY -> copyRes
        CopyMoveType.EXTRACT -> extractRes
        CopyMoveType.MOVE -> moveRes
    }

private class ActionAllInfo(
    var merge: Boolean = false,
    var replace: Boolean = false,
    var skipMerge: Boolean = false,
    var skipReplace: Boolean = false,
    // All kinds of errors at once, as the checkbox promises: after a skipped file, moving a folder also fails to delete
    // the source folder, as it isn't empty.
    var skipErrors: Boolean = false
) {
    // Archives the user has no password for: their protected files are skipped without asking about each one.
    val archivesWithoutPassword = mutableSetOf<Path>()
}

class ArchiveFileJob(
    private val sources: List<Path>,
    private val archiveFile: Path,
    private val format: Int,
    private val filter: Int,
    private val password: String?
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_archive_format, getFileName(archiveFile))

    override val islandTitle: String
        get() = getString(R.string.file_job_island_prepare_archive_format, getFileName(archiveFile))

    override val repeatKey: Any
        get() = listOf(sources, archiveFile)

    override val createdFile: Path
        get() = archiveFile

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.ARCHIVE)

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(sources, R.plurals.file_job_archive_scan_notification_title_format)
        val channel = archiveFile.newByteChannel(
            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
        )
        var successful = false
        try {
            channel.use {
                ArchiveWriter(channel, format, filter, password).use { writer ->
                    val transferInfo = TransferInfo(this, scanInfo, archiveFile)
                    for (source in sources) {
                        val target = getTargetFileName(source)
                        archiveRecursively(source, writer, target, transferInfo)
                        throwIfInterrupted()
                    }
                }
            }
            successful = true
        } finally {
            if (!successful) {
                try {
                    archiveFile.deleteIfExists()
                } catch (e: IOException) {
                    log.d(e) { "Не удалён неполный архив ${archiveFile.toLogString()}" }
                } catch (e: UnsupportedOperationException) {
                    log.d(e) { "Не удалён неполный архив ${archiveFile.toLogString()}" }
                }
            }
        }
    }

    @Throws(IOException::class)
    private fun archiveRecursively(
        source: Path,
        writer: ArchiveWriter,
        target: Path,
        transferInfo: TransferInfo
    ) {
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                val directoryInTarget = target.resolveForeign(source.relativize(directory))
                archive(directory, writer, directoryInTarget, archiveFile, transferInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                val fileInTarget = target.resolveForeign(source.relativize(file))
                archive(file, writer, fileInTarget, archiveFile, transferInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.archive(
    file: Path,
    writer: ArchiveWriter,
    entryName: Path,
    archiveFile: Path,
    transferInfo: TransferInfo
) {
    try {
        transferInfo.onTransferStart()
        postArchiveNotification(transferInfo, file)
        try {
            writer.write(file, entryName, PROGRESS_INTERVAL_MILLIS) {
                onTransferProgress(transferInfo, it) { postArchiveNotification(transferInfo, file) }
            }
        } finally {
            transferInfo.onTransferEnd()
        }
        transferInfo.incrementTransferredFileCount(file)
        postArchiveNotification(transferInfo, file)
    } catch (e: InterruptedIOException) {
        throw e
    } catch (e: IOException) {
        log.w(e) { "Архивация ${file.toLogString()} → ${archiveFile.toLogString()}: ошибка" }
        val result = transferInfo.awaitingAnswer({ postArchiveNotification(transferInfo, file) }) {
            showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_archive),
                    name = getFileName(file),
                    mimeType = getErrorMimeType(file),
                    detail = getString(R.string.file_job_error_target_format, getFileName(archiveFile)),
                    reason = getErrorReason(e, file),
                    readOnlyFileStore = getReadOnlyFileStore(archiveFile, e),
                    canRetry = false,
                    canSkip = false
                ), getString(R.string.file_job_failed_archive_format, getFileName(archiveFile))
            )
        }
        when (result.action) {
            FileJobErrorAction.STOP -> throw InterruptedIOException()
            else -> throw AssertionError(result.action)
        }
    }
}

private fun FileJob.postArchiveNotification(transferInfo: TransferInfo, currentFile: Path) {
    postTransferSizeNotification(
        transferInfo, currentFile, R.string.file_job_archive_notification_title_one_format,
        R.plurals.file_job_archive_notification_title_multiple_format
    )
}

class CopyFileJob(internal val sources: List<Path>, private val targetDirectory: Path) : FileJob() {
    override val failureTitle: String
        get() = if (sources.all { it.isArchivePath }) {
            getTransferFailureTitle(
                sources, targetDirectory, R.string.file_job_failed_extract_one_format,
                R.string.file_job_failed_extract_multiple_format
            )
        } else {
            getTransferFailureTitle(
                sources, targetDirectory, R.string.file_job_failed_copy_one_format,
                R.string.file_job_failed_copy_multiple_format
            )
        }

    override val islandTitle: String
        get() = getString(
            if (sources.all { it.isArchivePath }) {
                R.string.file_job_island_prepare_extract_format
            } else {
                R.string.file_job_island_prepare_copy_format
            }, getFileName(targetDirectory)
        )

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(
            if (sources.all { it.isArchivePath }) FileJobStopKind.EXTRACT else FileJobStopKind.COPY,
            getFileName(targetDirectory)
        )

    override val repeatKey: Any
        get() = listOf(sources, targetDirectory)

    // One of several archives can't be read: that's a question, as the others can still be extracted. If it's the only
    // one, there is nothing else to do, and the job ends with the error.
    private val hasSeveralArchives: Boolean
        get() = sources.all { it.isArchivePath } && sources.distinctBy { it.archiveFile }.size > 1

    @Throws(IOException::class)
    override fun run() {
        val isExtract = sources.all { it.isArchivePath }
        val actionAllInfo = ActionAllInfo()
        val scanInfo: ScanInfo
        val scannedSources: List<Path>
        if (hasSeveralArchives) {
            scanInfo = ScanInfo(DirectoryTotals())
            scannedSources = scanArchives(scanInfo, actionAllInfo)
        } else {
            scanInfo = scan(
                sources, if (isExtract) {
                    R.plurals.file_job_extract_scan_notification_title_format
                } else {
                    R.plurals.file_job_copy_scan_notification_title_format
                }, DirectoryTotals()
            )
            scannedSources = sources
        }
        val transferInfo = TransferInfo(this, scanInfo, targetDirectory)
        for (source in scannedSources) {
            val target = if (source.parent == targetDirectory) {
                getTargetPathForDuplicate(source)
            } else {
                targetDirectory.resolveForeign(getTargetFileName(source))
            }
            copyRecursively(source, target, isExtract, transferInfo, actionAllInfo)
            throwIfInterrupted()
        }
        postFinalNotification(transferInfo, islandTitle) {
            val type = if (isExtract) CopyMoveType.EXTRACT else CopyMoveType.COPY
            postCopyMoveNotification(transferInfo, it, type)
        }
    }

    // Returns the sources to extract, without those in the archives skipped.
    @Throws(IOException::class)
    private fun scanArchives(scanInfo: ScanInfo, actionAllInfo: ActionAllInfo): List<Path> {
        val scannedSources = mutableListOf<Path>()
        val sourcesByArchive = sources.groupBy { it.archiveFile }
        var remainingArchiveCount = sourcesByArchive.size
        for ((archiveFile, archiveSources) in sourcesByArchive) {
            --remainingArchiveCount
            // What has been scanned is still to be extracted, and that may fail as well.
            val canSkipAll = remainingArchiveCount > 0 || scannedSources.isNotEmpty()
            if (scanArchive(archiveFile, archiveSources, canSkipAll, scanInfo, actionAllInfo)) {
                scannedSources += archiveSources
            }
        }
        postScanNotification(scanInfo, R.plurals.file_job_extract_scan_notification_title_format)
        return scannedSources
    }

    // Returns false if the archive is skipped.
    @Throws(IOException::class)
    private fun scanArchive(
        archiveFile: Path,
        archiveSources: List<Path>,
        canSkipAll: Boolean,
        scanInfo: ScanInfo,
        actionAllInfo: ActionAllInfo
    ): Boolean {
        val fileCount = scanInfo.fileCount
        val size = scanInfo.size
        while (true) {
            try {
                for (source in archiveSources) {
                    scanRecursively(
                        source, scanInfo, R.plurals.file_job_extract_scan_notification_title_format
                    )
                }
                return true
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                log.w(e) { "Подсчёт: не прочитан архив ${archiveFile.toLogString()}" }
                scanInfo.rollBack(fileCount, size)
                if (!actionAllInfo.skipErrors) {
                    // As in a transfer, the bar stands still and the notification says what the job waits for.
                    val waitingText = getString(R.string.file_job_transfer_waiting)
                    postNotification(islandTitle, waitingText, null, null, 1, 0, false, true)
                    showProgress(null, 0f, emptyList())
                    val result = showUnreadableDialog(archiveFile, false, e, canSkipAll)
                    postNotification(islandTitle, null, null, null, 0, 0, true, true)
                    showProgress(null, null, emptyList())
                    when (result.action) {
                        FileJobErrorAction.RETRY -> continue
                        FileJobErrorAction.SKIP ->
                            if (result.isAll) {
                                actionAllInfo.skipErrors = true
                            }
                        FileJobErrorAction.STOP -> throw InterruptedIOException()
                    }
                }
                ++skippedCount
                return false
            }
        }
    }

    // An archive that has been scanned can't be read any more: deleted, or the server is gone. Nothing in the path has
    // been extracted yet, so a directory is skipped with everything in it, at the root that's the whole archive. Returns
    // false to retry.
    @Throws(IOException::class)
    private fun skipUnreadable(
        path: Path,
        exception: IOException,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo
    ): Boolean {
        log.w(exception) { "Извлечение: не прочитано ${path.toLogString()}" }
        if (!actionAllInfo.skipErrors) {
            val directoryFileCount = transferInfo.getDirectoryFileCount(path)
            val isRoot = path.nameCount == 0
            val result = transferInfo.awaitingAnswer({
                postCopyMoveNotification(transferInfo, path, CopyMoveType.EXTRACT)
            }) {
                showUnreadableDialog(
                    if (isRoot) path.archiveFile else path, !isRoot && directoryFileCount != null,
                    exception, transferInfo.hasMoreFilesBesides((directoryFileCount ?: 1) - 1)
                )
            }
            when (result.action) {
                FileJobErrorAction.RETRY -> return false
                FileJobErrorAction.SKIP ->
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
        transferInfo.skipFile(path)
        postCopyMoveNotification(transferInfo, path, CopyMoveType.EXTRACT)
        return true
    }

    // path is an archive, or a file or directory in it. Its icon is by the name: a server may not answer.
    @Throws(InterruptedIOException::class)
    private fun showUnreadableDialog(
        path: Path,
        isDirectory: Boolean,
        exception: IOException,
        canSkipAll: Boolean
    ): FileJobErrorAnswer =
        showErrorDialog(
            FileJobErrorQuestion(
                title = getString(R.string.file_job_error_extract),
                name = getFileName(path),
                mimeType = getErrorMimeType(path, isDirectory),
                detail = getString(
                    R.string.file_job_error_target_format, targetDirectory.toUserFriendlyString()
                ),
                reason = getErrorReason(exception, path),
                canSkipAll = canSkipAll
            ), getString(
                R.string.file_job_failed_extract_one_format, getFileName(path),
                getFileName(targetDirectory)
            )
        )

    @Throws(IOException::class)
    private fun copyRecursively(
        source: Path,
        target: Path,
        isExtract: Boolean,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo
    ) {
        val targetDirectories = TargetDirectories(target)
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                val directoryInTarget = copy(
                    directory, targetDirectories.getTarget(directory), isExtract, transferInfo,
                    actionAllInfo
                )
                throwIfInterrupted()
                directoryInTarget ?: return FileVisitResult.SKIP_SUBTREE
                targetDirectories.enter(directoryInTarget)
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                copy(file, targetDirectories.getTarget(file), isExtract, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort when copying and for the only archive.
                if (!hasSeveralArchives || exception is InterruptedIOException) {
                    return super.visitFileFailed(file, exception)
                }
                if (!skipUnreadable(file, exception, transferInfo, actionAllInfo)) {
                    Files.walkFileTree(file, this)
                }
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                targetDirectories.leave()
                return super.postVisitDirectory(directory, exception)
            }
        })
    }

    // We do want to follow symbolic links here.
    private fun getTargetPathForDuplicate(source: Path): Path =
        getPathForDuplicate(source, source.isDirectory())
}

// The first free name like "a (1).txt" next to path, whose name is taken. The count goes at the end of the name of a
// directory, before the extension otherwise. Shared by copying into the same directory and creating links
// (createSymbolicLinks in file/SymbolicLinks.kt).
internal fun getPathForDuplicate(path: Path, isDirectory: Boolean): Path {
    path.asByteStringListPath()
    val fileName = path.fileNameByteString!!
    val countEndIndex = if (isDirectory) {
        fileName.length
    } else {
        fileName.asFileName().baseName.length
    }
    val countInfo = getDuplicateCountInfo(fileName, countEndIndex)
    var i = countInfo.count + 1
    while (i > 0) {
        val duplicateFileName = setDuplicateCount(fileName, countInfo, i)
        val duplicatePath = path.resolveSibling(duplicateFileName)
        if (!duplicatePath.exists(LinkOption.NOFOLLOW_LINKS)) {
            return duplicatePath
        }
        ++i
    }
    // Just leave it to conflict handling logic.
    return path
}

private fun getDuplicateCountInfo(fileName: ByteString, countEnd: Int): DuplicateCountInfo {
    while (true) {
        // /(?<=.) \(\d+\)$/
        var index = countEnd - 1
        // \)
        if (index < 0 || fileName[index] != ')'.code.toByte()) {
            break
        }
        --index
        // \d+
        val digitsEndInclusive = index
        while (index >= 0) {
            val b = fileName[index]
            if (b < '0'.code.toByte() || b > '9'.code.toByte()) {
                break
            }
            --index
        }
        if (index == digitsEndInclusive) {
            break
        }
        val countString = fileName.substring(index + 1, digitsEndInclusive + 1).toString()
        val count = try {
            countString.toInt()
        } catch (e: NumberFormatException) {
            break
        }
        // \(
        if (index < 0 || fileName[index] != '('.code.toByte()) {
            break
        }
        --index
        //
        if (index < 0 || fileName[index] != ' '.code.toByte()) {
            break
        }
        // (?<=.)
        if (index == 0) {
            break
        }
        return DuplicateCountInfo(index, countEnd, count)
    }
    return DuplicateCountInfo(countEnd, countEnd, 0)
}

private fun setDuplicateCount(
    fileName: ByteString,
    countInfo: DuplicateCountInfo,
    count: Int
): ByteString {
    return ByteStringBuilder(fileName.substring(0, countInfo.countStart))
        .append(" ($count)".toByteString())
        .append(fileName.substring(countInfo.countEnd))
        .toByteString()
}

private class DuplicateCountInfo(val countStart: Int, val countEnd: Int, val count: Int)

// Where the files being walked go. A directory may get another name in the conflict dialog, and its files must follow it
// instead of ending up in the existing one.
private class TargetDirectories(private val rootTarget: Path) {
    private val directories = ArrayDeque<Path>()

    fun getTarget(source: Path): Path =
        directories.lastOrNull()?.resolveForeign(source.fileName) ?: rootTarget

    fun enter(target: Path) {
        directories.addLast(target)
    }

    fun leave() {
        directories.removeLast()
    }
}

// Returns the actual target, which may have got another name in the conflict dialog, or null if skipped.
@Throws(IOException::class)
private fun FileJob.copy(
    source: Path,
    target: Path,
    isExtract: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
): Path? =
    copyOrMove(
        source, target, if (isExtract) CopyMoveType.EXTRACT else CopyMoveType.COPY, true, false,
        transferInfo, actionAllInfo
    )

class CreateFileJob(private val path: Path, private val createDirectory: Boolean) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_create_format, getFileName(path))

    override val repeatKey: Any
        get() = listOf(path, createDirectory)

    @Throws(IOException::class)
    override fun run() {
        create(path, createDirectory)
    }
}

@Throws(IOException::class)
private fun FileJob.create(path: Path, createDirectory: Boolean) {
    var retry: Boolean
    do {
        retry = false
        try {
            if (createDirectory) {
                path.createDirectory()
            } else {
                path.createFile()
            }
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Создание ${path.toLogString()}: ошибка" }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_create),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path, createDirectory),
                    detail = path.parent?.let {
                        getString(R.string.file_job_error_target_format, it.toUserFriendlyString())
                    },
                    reason = getErrorReason(e, null, path.parent),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkip = false
                ), getString(R.string.file_job_failed_create_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

// onDeleted, on the main thread: everything is deleted, nothing was skipped.
class DeleteFileJob(
    private val paths: List<Path>,
    private val onDeleted: (() -> Unit)? = null
) : FileJob() {
    override val failureTitle: String
        get() = if (paths.size == 1) {
            getString(R.string.file_job_failed_delete_one_format, getFileName(paths.single()))
        } else {
            getString(R.string.file_job_failed_delete_multiple)
        }

    override val islandTitle: String
        get() = getString(R.string.file_job_island_prepare_delete)

    // Stopped at once, without a question: the files not deleted yet are safe, there is nothing to lose.
    override val stopQuestion: FileJobStopQuestion?
        get() = null

    override val repeatKey: Any
        get() = paths

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(paths, R.plurals.file_job_delete_scan_notification_title_format)
        val transferInfo = TransferInfo(this, scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        paths.firstOrNull()?.let { postDeleteNotification(transferInfo, it) }
        for (path in paths) {
            deleteRecursively(path, transferInfo, actionAllInfo)
            throwIfInterrupted()
        }
        postFinalNotification(transferInfo, islandTitle) { postDeleteNotification(transferInfo, it) }
        if (onDeleted != null && skippedCount == 0) {
            mainExecutor.execute { onDeleted() }
        }
    }

    @Throws(IOException::class)
    private fun deleteRecursively(
        path: Path,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo
    ) {
        val sourceDirectories = SourceDirectories()
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                sourceDirectories.enter()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                delete(file, false, transferInfo, actionAllInfo, sourceDirectories)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                if (exception != null) {
                    throw exception
                }
                // With something skipped inside, the directory stays: that was the answer, not an error. It must not
                // even be tried: WebDAV and SAF delete a directory with everything in it, the skipped file too.
                val isKept = sourceDirectories.leave()
                if (!isKept) {
                    delete(directory, true, transferInfo, actionAllInfo, sourceDirectories)
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }
        })
    }
}

// If skipped, the directories above it stay too: see skipDelete.
@Throws(IOException::class)
private fun FileJob.delete(
    path: Path,
    isDirectory: Boolean,
    transferInfo: TransferInfo?,
    actionAllInfo: ActionAllInfo,
    sourceDirectories: SourceDirectories
) {
    var retry: Boolean
    do {
        retry = false
        try {
            path.delete()
            if (transferInfo != null) {
                transferInfo.incrementTransferredFileCount(path)
                postDeleteNotification(transferInfo, path)
            }
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Удаление ${path.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                skipDelete(path, transferInfo, sourceDirectories)
                return
            }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_delete),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path, isDirectory),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkipAll = transferInfo?.hasMoreFilesBesides(sourceDirectories.removableCount) ?: true
                ), getString(R.string.file_job_failed_delete_one_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    skipDelete(path, transferInfo, sourceDirectories)
                    return
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
}

private fun FileJob.skipDelete(
    path: Path,
    transferInfo: TransferInfo?,
    sourceDirectories: SourceDirectories
) {
    val keptDirectoryCount = sourceDirectories.keep()
    if (transferInfo != null) {
        transferInfo.skipFileIgnoringSize()
        repeat(keptDirectoryCount) { transferInfo.excludeFile() }
        postDeleteNotification(transferInfo, path)
    }
}

private fun FileJob.postDeleteNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_delete_notification_title_one_format,
        R.plurals.file_job_delete_notification_title_multiple_format
    )
}

class MoveFileJob(private val sources: List<Path>, private val targetDirectory: Path) : FileJob() {
    override val failureTitle: String
        get() = getTransferFailureTitle(
            sources, targetDirectory, R.string.file_job_failed_move_one_format,
            R.string.file_job_failed_move_multiple_format
        )

    override val islandTitle: String
        get() = getString(
            R.string.file_job_island_prepare_move_format, getFileName(targetDirectory)
        )

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.MOVE, getFileName(targetDirectory))

    override val repeatKey: Any
        get() = listOf(sources, targetDirectory)

    @Throws(IOException::class)
    override fun run() {
        val sourcesToMove = mutableListOf<Path>()
        for (source in sources) {
            val target = targetDirectory.resolveForeign(source.fileName)
            try {
                moveAtomically(source, target)
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                sourcesToMove.add(source)
            }
            throwIfInterrupted()
        }
        if (sourcesToMove.isEmpty()) {
            return
        }
        val scanInfo = scan(
            sourcesToMove, R.plurals.file_job_move_scan_notification_title_format, DirectoryTotals()
        )
        val transferInfo = TransferInfo(this, scanInfo, targetDirectory)
        val actionAllInfo = ActionAllInfo()
        for (source in sourcesToMove) {
            val target = targetDirectory.resolveForeign(source.fileName)
            moveRecursively(source, target, transferInfo, actionAllInfo)
            throwIfInterrupted()
        }
        postFinalNotification(transferInfo, islandTitle) {
            postCopyMoveNotification(transferInfo, it, CopyMoveType.MOVE)
        }
    }

    @Throws(IOException::class)
    private fun moveRecursively(
        source: Path,
        target: Path,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo
    ) {
        val targetDirectories = TargetDirectories(target)
        val sourceDirectories = SourceDirectories()
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                val directoryInTarget = targetDirectories.getTarget(directory)
                try {
                    moveAtomically(directory, directoryInTarget)
                    transferInfo.addRenamedFile(directory, attributes)
                    postCopyMoveNotification(transferInfo, directory, CopyMoveType.MOVE)
                    throwIfInterrupted()
                    return FileVisitResult.SKIP_SUBTREE
                } catch (e: InterruptedIOException) {
                    throw e
                } catch (e: IOException) {
                    log.d(e) { "Перенос копированием: ${directory.toLogString()} → ${directoryInTarget.toLogString()}" }
                }
                val copiedDirectory =
                    copyForMove(directory, directoryInTarget, transferInfo, actionAllInfo)
                throwIfInterrupted()
                if (copiedDirectory == null) {
                    sourceDirectories.keep()
                    return FileVisitResult.SKIP_SUBTREE
                }
                targetDirectories.enter(copiedDirectory)
                sourceDirectories.enter()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                val fileInTarget = targetDirectories.getTarget(file)
                try {
                    moveAtomically(file, fileInTarget)
                    transferInfo.addRenamedFile(file, attributes)
                    postCopyMoveNotification(transferInfo, file, CopyMoveType.MOVE)
                    throwIfInterrupted()
                    return FileVisitResult.CONTINUE
                } catch (e: InterruptedIOException) {
                    throw e
                } catch (e: IOException) {
                    log.d(e) { "Перенос копированием: ${file.toLogString()} → ${fileInTarget.toLogString()}" }
                }
                if (moveByCopy(file, fileInTarget, transferInfo, actionAllInfo) == null) {
                    sourceDirectories.keep()
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult? {
                if (exception != null) {
                    throw exception
                }
                targetDirectories.leave()
                // With something skipped inside, the directory stays: that was the answer, not an error.
                val isKept = sourceDirectories.leave()
                if (!isKept) {
                    delete(directory, true, null, actionAllInfo, sourceDirectories)
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.copyForMove(
    source: Path,
    target: Path,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
): Path? = copyOrMove(source, target, CopyMoveType.MOVE, true, true, transferInfo, actionAllInfo)

@Throws(IOException::class)
private fun FileJob.moveAtomically(source: Path, target: Path) {
    source.moveTo(target, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
}

@Throws(IOException::class)
private fun FileJob.moveByCopy(
    source: Path,
    target: Path,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
): Path? =
    copyOrMove(source, target, CopyMoveType.MOVE, false, true, transferInfo, actionAllInfo)

// Returns the actual target, or null if skipped.
// @see https://github.com/GNOME/nautilus/blob/master/src/nautilus-file-operations.c copy_move_file
@Throws(IOException::class)
private fun FileJob.copyOrMove(
    source: Path,
    target: Path,
    type: CopyMoveType,
    useCopy: Boolean,
    copyAttributes: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
): Path? {
    val targetParent = target.parent
    if (targetParent.startsWith(source)) {
        // Don't allow copy/move into the source itself.
        if (actionAllInfo.skipErrors) {
            transferInfo.skipFile(source)
            postCopyMoveNotification(transferInfo, source, type)
            return null
        }
        val result = transferInfo.awaitingAnswer({ postCopyMoveNotification(transferInfo, source, type) }) {
            showCopyMoveErrorDialog(
                source, getErrorMimeType(source), targetParent, type,
                getString(R.string.file_job_cannot_copy_move_into_itself_message), transferInfo, canRetry = false
            )
        }
        return when (result.action) {
            FileJobErrorAction.SKIP -> {
                if (result.isAll) {
                    actionAllInfo.skipErrors = true
                }
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                null
            }
            FileJobErrorAction.STOP -> throw InterruptedIOException()
            else -> throw AssertionError(result.action)
        }
    }
    if (source.startsWith(target)) {
        // Don't allow copy/move over the source itself or its ancestors.
        if (actionAllInfo.skipErrors) {
            transferInfo.skipFile(source)
            postCopyMoveNotification(transferInfo, source, type)
            return null
        }
        val result = transferInfo.awaitingAnswer({ postCopyMoveNotification(transferInfo, source, type) }) {
            showCopyMoveErrorDialog(
                source, getErrorMimeType(source), targetParent, type, getString(
                    type.getResourceId(
                        R.string.file_job_cannot_copy_over_itself_title,
                        R.string.file_job_cannot_extract_over_itself_title,
                        R.string.file_job_cannot_move_over_itself_title
                    )
                ), transferInfo, canRetry = false
            )
        }
        return when (result.action) {
            FileJobErrorAction.SKIP -> {
                if (result.isAll) {
                    actionAllInfo.skipErrors = true
                }
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                null
            }
            FileJobErrorAction.STOP -> throw InterruptedIOException()
            else -> throw AssertionError(result.action)
        }
    }
    var target = target
    var replaceExisting = false
    var isDirectory = false
    var retry: Boolean
    do {
        retry = false
        throwIfInterrupted()
        val options = mutableListOf<CopyOption>().apply {
            this += LinkOption.NOFOLLOW_LINKS
            if (copyAttributes) {
                this += StandardCopyOption.COPY_ATTRIBUTES
            }
            this += ProgressCopyOption(PROGRESS_INTERVAL_MILLIS) {
                onTransferProgress(transferInfo, it) {
                    postCopyMoveNotification(transferInfo, source, type)
                }
            }
        }.toTypedArray()
        try {
            transferInfo.onTransferStart()
            postCopyMoveNotification(transferInfo, source, type)
            val transferredSizeBeforeAttempt = transferInfo.transferredSize
            try {
                try {
                    if (!replaceExisting) {
                        if (useCopy) {
                            source.copyTo(target, *options)
                        } else {
                            source.moveTo(target, *options)
                        }
                    } else if (isDirectory) {
                        // Only the directory itself takes the place of the file, its contents come later.
                        source.copyTo(target, *options, StandardCopyOption.REPLACE_EXISTING)
                    } else if (useCopy) {
                        copyReplacing(source, target, options)
                    } else {
                        moveReplacing(source, target, options)
                    }
                } catch (e: UnsupportedOperationException) {
                    // SAF, FTP, WebDAV не умеют создавать ссылки — как обычная ошибка, а не обрыв всей операции
                    throw IOException(e.message, e)
                } catch (e: FileAlreadyExistsException) {
                    // To replace is the answer already: as another conflict, "replace all" would try forever.
                    throw if (replaceExisting) IOException(e.toString(), e) else e
                }
            } catch (e: Throwable) {
                // Bytes of a failed attempt aren't progress: a retry copies the file anew, a skip takes its whole
                // size off the total.
                transferInfo.rollBackTransferredSize(transferredSizeBeforeAttempt)
                throw e
            } finally {
                transferInfo.onTransferEnd()
            }
            transferInfo.incrementTransferredFileCount(source)
            postCopyMoveNotification(transferInfo, source, type)
        } catch (e: FileAlreadyExistsException) {
            val sourceFile = source.loadFileItem()
            val targetFile = target.loadFileItem()
            val question =
                FileJobConflictQuestion(sourceFile, targetFile, type, transferInfo.hasMoreFiles)
            val isMerge = question.isMerge
            isDirectory = sourceFile.attributesNoFollowLinks.isDirectory
            // A directory is never replaced with a file, so that is asked about even after "replace all".
            if (isMerge && actionAllInfo.merge) {
                transferInfo.addTransferredFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return target
            } else if (!isMerge && question.canMergeOrReplace && actionAllInfo.replace) {
                replaceExisting = true
                retry = true
                continue
            } else if ((isMerge && actionAllInfo.skipMerge)
                || (!isMerge && actionAllInfo.skipReplace)) {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return null
            }
            val result = transferInfo.awaitingAnswer({ postCopyMoveNotification(transferInfo, source, type) }) {
                showConflictDialog(question)
            }
            return when (result.action) {
                FileJobConflictAction.MERGE_OR_REPLACE -> {
                    if (result.isAll) {
                        if (isMerge) {
                            actionAllInfo.merge = true
                        } else {
                            actionAllInfo.replace = true
                        }
                    }
                    if (isMerge) {
                        transferInfo.addTransferredFile(source)
                        postCopyMoveNotification(transferInfo, source, type)
                        target
                    } else {
                        replaceExisting = true
                        retry = true
                        continue
                    }
                }
                FileJobConflictAction.RENAME -> {
                    target = target.resolveSibling(result.name)
                    retry = true
                    continue
                }
                FileJobConflictAction.SKIP -> {
                    if (result.isAll) {
                        if (isMerge) {
                            actionAllInfo.skipMerge = true
                        } else {
                            actionAllInfo.skipReplace = true
                        }
                    }
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    null
                }
                FileJobConflictAction.STOP -> throw InterruptedIOException()
            }
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: ArchivePasswordRequiredException) {
            val archiveFile = source.archiveFile
            if (archiveFile in actionAllInfo.archivesWithoutPassword || actionAllInfo.skipErrors) {
                log.d { "Нет пароля, пропущен ${source.toLogString()}" }
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return null
            }
            log.i { "Нужен пароль архива ${archiveFile.toLogString()}" }
            val action = transferInfo.awaitingAnswer({ postCopyMoveNotification(transferInfo, source, type) }) {
                showPasswordDialog(FileJobPasswordQuestion(source, needsOtherPassword = e.isIncorrect))
            }
            return when (action) {
                FileJobPasswordAction.CONTINUE -> {
                    retry = true
                    continue
                }
                FileJobPasswordAction.SKIP -> {
                    actionAllInfo.archivesWithoutPassword.add(archiveFile)
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    null
                }
                FileJobPasswordAction.STOP -> throw InterruptedIOException()
            }
        } catch (e: IOException) {
            log.w(e) { "${type.name} ${source.toLogString()} → ${target.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return null
            }
            // Ссылка: причину не угадываем (FUSE, vfat, SAF, сервер — «возможно, нельзя»), объясняем, что делать
            val sourceAttributes = try {
                source.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (e2: IOException) {
                log.d(e2) { "Не прочитан тип ${source.toLogString()}" }
                null
            }
            val sourceMimeType = if (sourceAttributes != null) {
                getErrorMimeType(source, sourceAttributes)
            } else {
                MimeType.guessFromPath(source.toString())
            }
            val hint = if (sourceAttributes != null && sourceAttributes.isSymbolicLink) {
                getString(R.string.file_job_symbolic_link_error_message_format, getFileName(targetParent))
            } else {
                null
            }
            val result = transferInfo.awaitingAnswer({ postCopyMoveNotification(transferInfo, source, type) }) {
                showCopyMoveErrorDialog(
                    source, sourceMimeType, targetParent, type,
                    getErrorReason(e, source, targetParent), transferInfo, hint,
                    getReadOnlyFileStore(target, e),
                    // The same name would be refused again.
                    canRetry = e.toFileError().reason != FileErrorReason.INVALID_NAME
                )
            }
            return when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    null
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
    return target
}

@Throws(InterruptedIOException::class)
private fun FileJob.showCopyMoveErrorDialog(
    source: Path,
    sourceMimeType: MimeType,
    targetParent: Path,
    type: CopyMoveType,
    reason: String,
    transferInfo: TransferInfo,
    hint: String? = null,
    readOnlyFileStore: PosixFileStore? = null,
    canRetry: Boolean = true
): FileJobErrorAnswer =
    showErrorDialog(
        FileJobErrorQuestion(
            title = getString(
                type.getResourceId(
                    R.string.file_job_error_copy,
                    R.string.file_job_error_extract,
                    R.string.file_job_error_move
                )
            ),
            name = getSourceName(source),
            mimeType = sourceMimeType,
            detail = getString(R.string.file_job_error_target_format, targetParent.toUserFriendlyString()),
            reason = reason,
            hint = hint,
            readOnlyFileStore = readOnlyFileStore,
            canRetry = canRetry,
            canSkipAll = transferInfo.hasMoreFiles
        ), getString(
            type.getResourceId(
                R.string.file_job_failed_copy_one_format,
                R.string.file_job_failed_extract_one_format,
                R.string.file_job_failed_move_one_format
            ), getSourceName(source), getFileName(targetParent)
        )
    )

private fun FileJob.postCopyMoveNotification(
    transferInfo: TransferInfo,
    currentSource: Path,
    type: CopyMoveType
) {
    postTransferSizeNotification(
        transferInfo, currentSource, type.getResourceId(
            R.string.file_job_copy_notification_title_one_format,
            R.string.file_job_extract_notification_title_one_format,
            R.string.file_job_move_notification_title_one_format
        ), type.getResourceId(
            R.plurals.file_job_copy_notification_title_multiple_format,
            R.plurals.file_job_extract_notification_title_multiple_format,
            R.plurals.file_job_move_notification_title_multiple_format
        )
    )
}

// A file in an archive is opened by another app as its copy in the cache.
abstract class OpenArchivedFileJob(protected val file: Path) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_open_format, getSourceName(file))

    override val islandTitle: String
        get() = getString(R.string.file_job_open_title_format, getSourceName(file))

    override val islandDelayMillis: Long
        get() = OPEN_SHOW_DELAY_MILLIS

    // Stopped at once, without a question: the file can be opened again.
    override val stopQuestion: FileJobStopQuestion?
        get() = null

    override val repeatKey: Any
        get() = file
}

class InstallApkJob(file: Path) : OpenArchivedFileJob(file) {
    override fun run() {
        open(
            file, islandTitle, R.string.file_install_apk_from_background_title_format,
            R.string.file_install_apk_from_background_text
        ) { file ->
            file.fileProviderUri.createInstallPackageIntent()
        }
    }
}

class OpenFileJob(
    file: Path,
    private val mimeType: MimeType,
    private val withChooser: Boolean
) : OpenArchivedFileJob(file) {
    // Tapped and then "Open with": not the same.
    override val repeatKey: Any
        get() = listOf(file, mimeType, withChooser)

    override fun run() {
        open(
            file, islandTitle, R.string.file_open_from_background_title_format,
            R.string.file_open_from_background_text
        ) { file ->
            file.fileProviderUri.createViewIntent(mimeType)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .apply { extraPath = file }
                .let { if (withChooser) it.withChooser() else it }
        }
    }
}

private val FileJob.cacheDirectory: File
    get() =
        service.externalCacheDir?.takeIf {
            Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
        } ?: service.cacheDir

@Throws(IOException::class)
private fun FileJob.open(
    file: Path,
    title: String,
    @StringRes readyTitleFormatRes: Int,
    @StringRes readyTextRes: Int,
    intentCreator: (Path) -> Intent
) {
    // Follows links, as opening does everywhere else.
    val scanInfo = ScanInfo().apply {
        incrementFileCount()
        addToSize(file.readAttributes(BasicFileAttributes::class.java).size())
    }
    val cacheDirectory = Paths.get(cacheDirectory.path, "open_cache")
    cacheDirectory.createDirectories()
    val targetFileName = getTargetFileName(file)
    val targetFile = cacheDirectory.resolveForeign(targetFileName)
    extractToOpen(file, targetFile, title, TransferInfo(this, scanInfo, cacheDirectory))
    throwIfInterrupted()
    FileJobOpener.open(
        FileJobOpening(
            id, windowTaskId, intentCreator(targetFile),
            getString(readyTitleFormatRes, targetFileName), getString(readyTextRes)
        )
    )
}

// Unlike copying, an error isn't a question but the end of the job: there is only one file, and opening it again is the
// retry. A password still has to be asked for.
@Throws(IOException::class)
private fun FileJob.extractToOpen(
    source: Path,
    target: Path,
    title: String,
    transferInfo: TransferInfo
) {
    while (true) {
        try {
            transferInfo.onTransferStart()
            postOpenNotification(transferInfo, title)
            try {
                source.copyTo(
                    target, StandardCopyOption.REPLACE_EXISTING,
                    ProgressCopyOption(PROGRESS_INTERVAL_MILLIS) {
                        transferInfo.addToTransferredSize(it)
                        postOpenNotification(transferInfo, title)
                    }
                )
            } finally {
                transferInfo.onTransferEnd()
            }
            return
        } catch (e: ArchivePasswordRequiredException) {
            log.i { "Нужен пароль архива ${source.archiveFile.toLogString()}" }
            transferInfo.rollBackTransferredSize(0)
            val action = transferInfo.awaitingAnswer({ postOpenNotification(transferInfo, title) }) {
                showPasswordDialog(
                    FileJobPasswordQuestion(
                        source, needsOtherPassword = e.isIncorrect, canSkip = false
                    )
                )
            }
            if (action != FileJobPasswordAction.CONTINUE) {
                throw InterruptedIOException()
            }
        }
    }
}

private fun FileJob.postOpenNotification(transferInfo: TransferInfo, title: String) {
    setProgressTick {
        if (transferInfo.speed.isTransferring) {
            postOpenNotification(transferInfo, title)
        }
    }
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    if (transferInfo.transferredSize > 0 || transferInfo.isWaitingForAnswer) {
        postTransferSizeNotification(transferInfo, title, null)
        return
    }
    // In tar.gz, and in 7z too, everything before the file is unpacked first, which may take long: neither a share done
    // nor "no data" would be true yet.
    val figures = listOf(
        getString(R.string.file_job_open_reading_archive),
        transferInfo.size.asFileSize().formatHumanReadableShort(service)
    )
    postNotification(title, TransferText.join(figures), null, null, 0, 0, true, true)
    showProgress(title, null, figures)
}

class RenameFileJob(private val path: Path, private val newName: String) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_rename_format, getFileName(path))

    override val repeatKey: Any
        get() = listOf(path, newName)

    @Throws(IOException::class)
    override fun run() {
        val newPath = path.resolveSibling(newName)
        rename(path, newPath)
    }
}

@Throws(IOException::class)
private fun FileJob.rename(path: Path, newPath: Path) {
    var retry: Boolean
    do {
        retry = false
        try {
            moveAtomically(path, newPath)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Переименование ${path.toLogString()} → ${newPath.toLogString()}: ошибка" }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_rename),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path),
                    detail = getErrorNewValue(getFileName(newPath)),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkip = false
                ), getString(R.string.file_job_failed_rename_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

class RestoreFileSeLinuxContextJob(
    private val path: Path,
    private val recursive: Boolean
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_restore_selinux_context_format, getFileName(path))

    override val islandTitle: String
        get() = getString(
            R.string.file_job_island_prepare_restore_selinux_context_format, getFileName(path)
        )

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.CHANGE)

    override val repeatKey: Any
        get() = listOf(path, recursive)

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive,
            R.plurals.file_job_restore_selinux_context_scan_notification_title_format
        )
        val transferInfo = TransferInfo(this, scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        postRestoreSeLinuxContextNotification(transferInfo, path)
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                restoreSeLinuxContext(file, !attributes.isSymbolicLink, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
        postFinalNotification(transferInfo, islandTitle) {
            postRestoreSeLinuxContextNotification(transferInfo, it)
        }
    }
}

@Throws(IOException::class)
private fun FileJob.restoreSeLinuxContext(
    path: Path,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.restoreSeLinuxContext(*options)
            transferInfo.incrementTransferredFileCount(path)
            postRestoreSeLinuxContextNotification(transferInfo, path)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Восстановление контекста SELinux ${path.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                transferInfo.skipFileIgnoringSize()
                postRestoreSeLinuxContextNotification(transferInfo, path)
                return
            }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_set_selinux_context),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkipAll = transferInfo.hasMoreFiles
                ), getString(R.string.file_job_failed_restore_selinux_context_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postRestoreSeLinuxContextNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
}

private fun FileJob.postRestoreSeLinuxContextNotification(
    transferInfo: TransferInfo,
    currentPath: Path
) {
    postTransferCountNotification(
        transferInfo, currentPath,
        R.string.file_job_restore_selinux_context_notification_title_one_format,
        R.plurals.file_job_restore_selinux_context_notification_title_multiple_format
    )
}

class SaveFileJob(private val source: Path, private val target: Path) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_save_format, getFileName(target))

    override val islandTitle: String
        get() = getString(R.string.file_job_island_prepare_copy_format, getFileName(target.parent))

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.COPY, getFileName(target.parent))

    override val repeatKey: Any
        get() = listOf(source, target)

    override fun run() {
        save(source, target)
    }
}

@Throws(IOException::class)
private fun FileJob.save(source: Path, target: Path) {
    val scanInfo = scan(source, R.plurals.file_job_copy_scan_notification_title_format)
    val targetParent = target.parent
    val transferInfo = TransferInfo(this, scanInfo, targetParent)
    val actionAllInfo = ActionAllInfo(replace = true)
    // The name may have changed in the conflict dialog.
    val savedFile = copy(source, target, false, transferInfo, actionAllInfo) ?: return
    showToast(
        getString(R.string.save_as_success_format, getFileName(savedFile), getFileName(targetParent))
    )
}

class SetFileGroupJob(
    private val path: Path,
    private val group: PosixGroup,
    private val recursive: Boolean
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_set_group_format, getFileName(path))

    override val islandTitle: String
        get() = getString(R.string.file_job_island_prepare_set_group_format, getFileName(path))

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.CHANGE)

    override val repeatKey: Any
        get() = listOf(path, group, recursive)

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_group_scan_notification_title_format
        )
        val transferInfo = TransferInfo(this, scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        postSetGroupNotification(transferInfo, path)
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                if (attributes.isSymbolicLink && file.isSftpPath) {
                    transferInfo.excludeFile() // SFTP меняет только цель ссылки
                    return FileVisitResult.CONTINUE
                }
                setGroup(file, group, !attributes.isSymbolicLink, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
        postFinalNotification(transferInfo, islandTitle) { postSetGroupNotification(transferInfo, it) }
    }
}

@Throws(IOException::class)
private fun FileJob.setGroup(
    path: Path,
    group: PosixGroup,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.setGroup(group, *options)
            transferInfo.incrementTransferredFileCount(path)
            postSetGroupNotification(transferInfo, path)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Смена группы ${path.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                transferInfo.skipFileIgnoringSize()
                postSetGroupNotification(transferInfo, path)
                return
            }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_set_group),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path),
                    detail = getErrorNewValue(getPrincipalName(group)),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkipAll = transferInfo.hasMoreFiles
                ), getString(R.string.file_job_failed_set_group_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetGroupNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
}

private fun FileJob.postSetGroupNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_set_group_notification_title_one_format,
        R.plurals.file_job_set_group_notification_title_multiple_format
    )
}

class SetFileModeJob(
    private val path: Path,
    private val mode: Set<PosixFileModeBit>,
    private val recursive: Boolean,
    private val uppercaseX: Boolean
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_set_mode_format, getFileName(path))

    override val islandTitle: String
        get() = getString(R.string.file_job_island_prepare_set_mode_format, getFileName(path))

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.CHANGE)

    override val repeatKey: Any
        get() = listOf(path, mode, recursive, uppercaseX)

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_mode_scan_notification_title_format
        )
        val transferInfo = TransferInfo(this, scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        postSetModeNotification(transferInfo, path)
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                if (attributes.isSymbolicLink) {
                    // We cannot set mode on symbolic links.
                    transferInfo.excludeFile()
                    return FileVisitResult.CONTINUE
                }
                // The file may actually be a directory if we are not entering it.
                val mode = if (!attributes.isDirectory) getFileMode(file) else mode
                setMode(file, mode, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
        postFinalNotification(transferInfo, islandTitle) { postSetModeNotification(transferInfo, it) }
    }

    @Throws(IOException::class)
    private fun getFileMode(file: Path): Set<PosixFileModeBit> {
        if (file == path || !uppercaseX) {
            return mode
        }
        val mode = mode.toEnumSet()
        val currentMode = file.getMode(LinkOption.NOFOLLOW_LINKS)!!
        if (PosixFileModeBit.OWNER_EXECUTE !in currentMode) {
            mode -= PosixFileModeBit.OWNER_EXECUTE
        }
        if (PosixFileModeBit.GROUP_EXECUTE !in currentMode) {
            mode -= PosixFileModeBit.GROUP_EXECUTE
        }
        if (PosixFileModeBit.OTHERS_EXECUTE !in currentMode) {
            mode -= PosixFileModeBit.OTHERS_EXECUTE
        }
        return mode
    }
}

@Throws(IOException::class)
private fun FileJob.setMode(
    path: Path,
    mode: Set<PosixFileModeBit>,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            // This will always follow symbolic links.
            path.setMode(mode)
            transferInfo.incrementTransferredFileCount(path)
            postSetModeNotification(transferInfo, path)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Смена прав ${path.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                transferInfo.skipFileIgnoringSize()
                postSetModeNotification(transferInfo, path)
                return
            }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_set_mode),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path),
                    detail = getErrorNewValue(mode.toModeString()),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkipAll = transferInfo.hasMoreFiles
                ), getString(R.string.file_job_failed_set_mode_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetModeNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
}

private fun FileJob.postSetModeNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_set_mode_notification_title_one_format,
        R.plurals.file_job_set_mode_notification_title_multiple_format
    )
}

class SetFileOwnerJob(
    private val path: Path,
    private val owner: PosixUser,
    private val recursive: Boolean
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_set_owner_format, getFileName(path))

    override val islandTitle: String
        get() = getString(R.string.file_job_island_prepare_set_owner_format, getFileName(path))

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.CHANGE)

    override val repeatKey: Any
        get() = listOf(path, owner, recursive)

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_owner_scan_notification_title_format
        )
        val transferInfo = TransferInfo(this, scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        postSetOwnerNotification(transferInfo, path)
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                if (attributes.isSymbolicLink && file.isSftpPath) {
                    transferInfo.excludeFile() // SFTP меняет только цель ссылки
                    return FileVisitResult.CONTINUE
                }
                setOwner(file, owner, !attributes.isSymbolicLink, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
        postFinalNotification(transferInfo, islandTitle) { postSetOwnerNotification(transferInfo, it) }
    }
}

@Throws(IOException::class)
private fun FileJob.setOwner(
    path: Path,
    owner: PosixUser,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.setOwner(owner, *options)
            transferInfo.incrementTransferredFileCount(path)
            postSetOwnerNotification(transferInfo, path)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Смена владельца ${path.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                transferInfo.skipFileIgnoringSize()
                postSetOwnerNotification(transferInfo, path)
                return
            }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_set_owner),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path),
                    detail = getErrorNewValue(getPrincipalName(owner)),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkipAll = transferInfo.hasMoreFiles
                ), getString(R.string.file_job_failed_set_owner_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetOwnerNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
}

private fun FileJob.postSetOwnerNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_set_owner_notification_title_one_format,
        R.plurals.file_job_set_owner_notification_title_multiple_format
    )
}

private fun FileJob.getPrincipalName(principal: PosixPrincipal): String =
    principal.name ?: principal.id.toString()

class SetFileSeLinuxContextJob(
    private val path: Path,
    private val seLinuxContext: String,
    private val recursive: Boolean
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_set_selinux_context_format, getFileName(path))

    override val islandTitle: String
        get() = getString(
            R.string.file_job_island_prepare_set_selinux_context_format, getFileName(path)
        )

    override val stopQuestion: FileJobStopQuestion
        get() = FileJobStopQuestion(FileJobStopKind.CHANGE)

    override val repeatKey: Any
        get() = listOf(path, seLinuxContext, recursive)

    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_selinux_context_scan_notification_title_format
        )
        val transferInfo = TransferInfo(this, scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        postSetSeLinuxContextNotification(transferInfo, path)
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(
                file: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                setSeLinuxContext(
                    file, seLinuxContext, !attributes.isSymbolicLink, transferInfo, actionAllInfo
                )
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
        postFinalNotification(transferInfo, islandTitle) {
            postSetSeLinuxContextNotification(transferInfo, it)
        }
    }
}

@Throws(IOException::class)
private fun FileJob.setSeLinuxContext(
    path: Path,
    seLinuxContext: String,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.setSeLinuxContext(seLinuxContext.toByteString(), *options)
            transferInfo.incrementTransferredFileCount(path)
            postSetSeLinuxContextNotification(transferInfo, path)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Смена контекста SELinux ${path.toLogString()}: ошибка" }
            if (actionAllInfo.skipErrors) {
                transferInfo.skipFileIgnoringSize()
                postSetSeLinuxContextNotification(transferInfo, path)
                return
            }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_set_selinux_context),
                    name = getFileName(path),
                    mimeType = getErrorMimeType(path),
                    detail = getErrorNewValue(seLinuxContext),
                    reason = getErrorReason(e, path),
                    readOnlyFileStore = getReadOnlyFileStore(path, e),
                    canSkipAll = transferInfo.hasMoreFiles
                ), getString(R.string.file_job_failed_set_selinux_context_format, getFileName(path))
            )
            when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.SKIP -> {
                    if (result.isAll) {
                        actionAllInfo.skipErrors = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetSeLinuxContextNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.STOP -> throw InterruptedIOException()
            }
        }
    } while (retry)
}

private fun FileJob.postSetSeLinuxContextNotification(
    transferInfo: TransferInfo,
    currentPath: Path
) {
    postTransferCountNotification(
        transferInfo, currentPath,
        R.string.file_job_set_selinux_context_notification_title_one_format,
        R.plurals.file_job_set_selinux_context_notification_title_multiple_format
    )
}

// A copy of the file that another app has written, see UploadCopies. However the job ends, a copy that hasn't been sent
// stays there.
class UploadFileJob(private val file: Path, private val onShown: () -> Unit) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_save_format, getFileName(file))

    override val islandTitle: String
        get() = getString(
            if (file.isRemotePath) {
                R.string.file_job_upload_title_format
            } else {
                R.string.file_job_write_notification_title_format // on this phone, but only Shizuku or root can write it
            }, getFileName(file)
        )

    @Throws(IOException::class)
    override fun run() {
        try {
            upload(file, islandTitle, onShown)
        } finally {
            onShown()
            UploadCopies.onSendingEnd(file)
        }
    }
}

// The app may have written the file again in the meantime, so the newest copy is taken each time, also for a retry.
@Throws(IOException::class)
private fun FileJob.upload(file: Path, title: String, onShown: () -> Unit) {
    while (true) {
        val copy = UploadCopies.nextToSend(file) ?: return
        val scanInfo = ScanInfo().apply {
            incrementFileCount()
            addToSize(copy.file.length())
        }
        val transferInfo = TransferInfo(this, scanInfo, file)
        try {
            transferInfo.onTransferStart()
            postUploadNotification(transferInfo, title)
            onShown()
            copy.file.inputStream().use { inputStream ->
                file.newOutputStream().use { outputStream ->
                    inputStream.copyTo(outputStream, PROGRESS_INTERVAL_MILLIS) {
                        transferInfo.addToTransferredSize(it)
                        postUploadNotification(transferInfo, title)
                    }
                }
            }
            transferInfo.onTransferEnd()
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            transferInfo.onTransferEnd()
            log.w(e) { "Отправка ${file.toLogString()}: ошибка" }
            val result = transferInfo.awaitingAnswer({ postUploadNotification(transferInfo, title) }) {
                showErrorDialog(
                    FileJobErrorQuestion(
                        title = getString(R.string.file_job_error_save),
                        name = getFileName(file),
                        mimeType = getErrorMimeType(file, false),
                        detail = file.parent?.let {
                            getString(R.string.file_job_error_target_format, it.toUserFriendlyString())
                        },
                        reason = getErrorReason(e, file),
                        readOnlyFileStore = null,
                        canSkip = false
                    ), getString(R.string.file_job_failed_save_format, getFileName(file))
                )
            }
            when (result.action) {
                FileJobErrorAction.RETRY -> continue
                FileJobErrorAction.STOP -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
        UploadCopies.onSent(copy)
    }
}

private fun FileJob.postUploadNotification(transferInfo: TransferInfo, title: String) {
    setProgressTick {
        if (transferInfo.speed.isTransferring) {
            postUploadNotification(transferInfo, title)
        }
    }
    if (transferInfo.shouldPostNotification()) {
        postTransferSizeNotification(transferInfo, title, null)
    }
}

/**
 * [getContent] is called on the thread of the job. [listener] is called on the main thread however the job ends, also if
 * it's canceled or fails: the editor is waiting for it.
 */
class WriteFileJob(
    private val file: Path,
    private val getContent: () -> ByteArray,
    private val listener: ((WriteFileResult) -> Unit)?
) : FileJob() {
    override val failureTitle: String
        get() = getString(R.string.file_job_failed_save_format, getFileName(file))

    @Throws(IOException::class)
    override fun run() {
        var result = WriteFileResult.UNCHANGED
        try {
            if (write(file, getContent()) { result = WriteFileResult.MAYBE_BROKEN }) {
                result = WriteFileResult.WRITTEN
            }
        } finally {
            listener?.let { mainExecutor.execute { it(result) } }
        }
    }
}

// Shared memory, SD cards and USB drives have no real owners or modes, and renaming over a file there is a single
// action, so the old file stays until the new one is complete. Elsewhere a new file could get another owner or mode, or
// the directory may not allow creating one, so the file is written over.
private val Path.isReplacedWhenWritten: Boolean
    get() = isInStorageVolume && !(this as RootablePath).isRootRequired(isAttributeAccess = false)

/** [onOverwrite] is called when the old content is gone, but the new one isn't there yet. */
@Throws(IOException::class)
private fun FileJob.write(file: Path, content: ByteArray, onOverwrite: () -> Unit): Boolean {
    val scanInfo = ScanInfo().apply {
        incrementFileCount()
        addToSize(content.size.toLong())
    }
    var retry: Boolean
    do {
        retry = false
        val transferInfo = TransferInfo(this, scanInfo, file)
        try {
            if (file.isReplacedWhenWritten) {
                writeReplacing(file) { temporary ->
                    temporary.newOutputStream(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
                        .use { writeContent(content, it, transferInfo) }
                }
            } else {
                file.newOutputStream().use {
                    onOverwrite()
                    writeContent(content, it, transferInfo)
                }
            }
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.w(e) { "Запись ${file.toLogString()}: ошибка" }
            val result = showErrorDialog(
                FileJobErrorQuestion(
                    title = getString(R.string.file_job_error_save),
                    name = getFileName(file),
                    mimeType = getErrorMimeType(file, false),
                    detail = file.parent?.let {
                        getString(R.string.file_job_error_target_format, it.toUserFriendlyString())
                    },
                    reason = getErrorReason(e, file),
                    readOnlyFileStore = getReadOnlyFileStore(file, e),
                    canSkip = false
                ), getString(R.string.file_job_failed_save_format, getFileName(file))
            )
            return when (result.action) {
                FileJobErrorAction.RETRY -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.STOP -> false
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
    return true
}

@Throws(IOException::class)
private fun FileJob.writeContent(
    content: ByteArray,
    outputStream: OutputStream,
    transferInfo: TransferInfo
) {
    ByteArrayInputStream(content).copyTo(outputStream, PROGRESS_INTERVAL_MILLIS) {
        transferInfo.addToTransferredSize(it)
        postWriteNotification(transferInfo)
    }
    postWriteNotification(transferInfo)
}

private fun FileJob.postWriteNotification(transferInfo: TransferInfo) {
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    val target = transferInfo.target!!
    val title = getString(R.string.file_job_write_notification_title_format, getFileName(target))
    val size = transferInfo.size
    val sizeString = size.asFileSize().formatHumanReadable(service)
    val transferredSize = transferInfo.transferredSize
    val transferredSizeString = transferredSize.asFileSize().formatHumanReadable(service)
    val text = getString(
        R.string.file_job_transfer_size_notification_text_one_format, transferredSizeString,
        sizeString
    )
    val max = size.toInt()
    val progress = transferredSize.toInt()
    postNotification(title, text, null, null, max, progress, false, true)
}
