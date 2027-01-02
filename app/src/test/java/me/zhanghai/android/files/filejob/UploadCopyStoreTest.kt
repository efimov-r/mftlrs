/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val TARGET = "smb://user@server/share/a%20b.txt"
private const val OTHER_TARGET = "ftp://user@server/c.txt"

class UploadCopyStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val directory: File
        get() = File(folder.root, "uploads")

    private val store by lazy { UploadCopyStore(directory) }

    private fun UploadCopyStore.write(text: String, target: String = TARGET, isIncomplete: Boolean = false): UploadCopy =
        add(create(target).apply { file.writeText(text) }, isIncomplete)

    // Тот же порядок, что у настоящих записей: время файлов на диске — с шагом
    private fun UploadCopy.markWrittenAt(millis: Long) = File(directory, "target").setLastModified(millis)

    private fun directoryNames(): Set<String> = directory.list().orEmpty().toSet()

    @Test
    fun unfinishedCopy_isNotVisible() {
        store.create(TARGET)

        assertNull(store.find(TARGET))
        assertFalse(store.startSending(TARGET))
        assertEquals(emptyList<UploadCopy>(), store.getWaiting())
    }

    @Test
    fun sentCopy_isRemoved() {
        assertTrue(store.isEmpty)
        val copy = store.write("text")
        assertFalse(store.isEmpty)

        assertTrue(store.startSending(TARGET))
        assertEquals(copy.id, store.nextToSend(TARGET)?.id)
        store.remove(copy)
        assertTrue(store.isEmpty)

        assertNull(store.nextToSend(TARGET))
        assertNull(store.find(TARGET))
        assertEquals(emptySet<String>(), directoryNames())
    }

    @Test
    fun newCopy_replacesWaiting() {
        val old = store.write("old")
        val new = store.write("new")

        assertEquals(listOf(new.id), store.getWaiting().map { it.id })
        assertFalse(old.directory.exists())
        assertEquals("new", store.find(TARGET)?.file?.readText())
    }

    @Test
    fun copyBeingSent_staysUntilSent_thenNewerGoes() {
        val first = store.write("first")
        store.startSending(TARGET)
        store.nextToSend(TARGET)

        val second = store.write("second")
        assertFalse(store.startSending(TARGET)) // операция уже идёт и возьмёт её сама
        assertTrue(first.file.exists())
        assertEquals(second.id, store.find(TARGET)?.id)

        store.remove(first)
        assertEquals(second.id, store.nextToSend(TARGET)?.id)
    }

    @Test
    fun retry_takesNewest() {
        val first = store.write("first")
        store.startSending(TARGET)
        store.nextToSend(TARGET)
        val second = store.write("second")

        assertEquals(second.id, store.nextToSend(TARGET)?.id) // «Повторить» в окне ошибки
        assertFalse(first.directory.exists())
    }

    @Test
    fun copyWrittenWhenNothingIsLeft_startsNewJob() {
        store.startSending(TARGET)
        store.write("first").let {
            store.startSending(TARGET)
            store.nextToSend(TARGET)
            store.remove(it)
        }
        assertNull(store.nextToSend(TARGET))

        store.write("second")
        assertTrue(store.startSending(TARGET))
    }

    @Test
    fun stopped_waitsAndCanBeSentAgain() {
        val copy = store.write("text")
        store.startSending(TARGET)
        store.nextToSend(TARGET)
        assertEquals(emptyList<UploadCopy>(), store.getWaiting())

        store.stopSending(TARGET)
        assertEquals(listOf(copy.id), store.getWaiting().map { it.id })
        assertTrue(store.startSending(TARGET))
    }

    @Test
    fun stoppedWithTwoCopies_keepsNewest() {
        store.write("first")
        store.startSending(TARGET)
        store.nextToSend(TARGET)
        val second = store.write("second")

        store.stopSending(TARGET)
        assertEquals(listOf(second.id), store.getWaiting().map { it.id })
        assertEquals(setOf("${second.id}"), directoryNames())
    }

    @Test
    fun filesDontAffectEachOther() {
        val copy = store.write("text")
        val otherCopy = store.write("other", OTHER_TARGET)

        store.startSending(TARGET)
        assertEquals(listOf(otherCopy.id), store.getWaiting().map { it.id })
        assertEquals(copy.id, store.nextToSend(TARGET)?.id)
        assertEquals(otherCopy.id, store.find(OTHER_TARGET)?.id)
    }

    @Test
    fun restarted_writtenWait_unfinishedRemoved() {
        val copy = store.write("text")
        val incomplete = store.write("half", OTHER_TARGET, isIncomplete = true)
        store.create(TARGET).file.writeText("unfinished")
        store.startSending(TARGET)
        store.nextToSend(TARGET)

        val restarted = UploadCopyStore(directory)
        assertEquals(setOf(copy.id, incomplete.id), restarted.getWaiting().map { it.id }.toSet())
        assertEquals("text", restarted.find(TARGET)?.file?.readText())
        assertEquals(false, restarted.find(TARGET)?.isIncomplete)
        assertEquals(true, restarted.find(OTHER_TARGET)?.isIncomplete)
        assertEquals(setOf("${copy.id}", "${incomplete.id}"), directoryNames())
    }

    @Test
    fun restartedWithTwoCopiesOfFile_keepsNewest() {
        store.write("first").markWrittenAt(1_000_000)
        store.startSending(TARGET)
        store.nextToSend(TARGET)
        val second = store.write("second").apply { markWrittenAt(2_000_000) }

        val restarted = UploadCopyStore(directory)
        assertEquals(listOf(second.id), restarted.getWaiting().map { it.id })
        assertEquals(setOf("${second.id}"), directoryNames())
    }

    @Test
    fun restarted_newIdIsNotTaken() {
        val copy = store.write("text")

        val newCopy = UploadCopyStore(directory).create(OTHER_TARGET)
        assertTrue(newCopy.id != copy.id)
        assertTrue(copy.file.exists())
    }
}
