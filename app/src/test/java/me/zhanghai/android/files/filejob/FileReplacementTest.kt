/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import me.zhanghai.android.files.provider.common.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException

private const val SOURCE = "source"
private const val TARGET = "target"
private const val TEMPORARY = "temporary"

class FileReplacementTest {
    private val storage = FakeStorage()
    private val replacement = FileReplacement(storage)

    @After
    fun clearInterrupted() {
        Thread.interrupted()
    }

    @Test
    fun copy_replaces() {
        replacement.copy(SOURCE, TARGET, TEMPORARY)

        storage.assertFiles(SOURCE to "new", TARGET to "new")
    }

    @Test
    fun copyFails_oldStays() {
        storage.fail("copy")

        assertThrows(IOException::class.java) { replacement.copy(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
    }

    // ✕, когда новый уже дописан, но ещё не на месте
    @Test
    fun copyCanceledBeforeReplacing_oldStays() {
        storage.afterCopy = { Thread.currentThread().interrupt() }

        assertThrows(InterruptedIOException::class.java) { replacement.copy(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
    }

    // На сервере прежний уже удалён, а новый ещё не переименован: сбой или ✕ в этот момент не должен оставить без обоих
    @Test
    fun copyBrokenOffWhileReplacing_finished() {
        storage.fail("rename over: target deleted")

        replacement.copy(SOURCE, TARGET, TEMPORARY)

        storage.assertFiles(SOURCE to "new", TARGET to "new")
    }

    @Test
    fun copyCannotReplace_oldStays() {
        storage.fail("rename over", times = 2)

        assertThrows(IOException::class.java) { replacement.copy(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
    }

    @Test
    fun write_replaces() {
        replacement.write(TARGET, TEMPORARY) { storage.write(it, "written") }

        storage.assertFiles(SOURCE to "new", TARGET to "written")
    }

    // Недописанный временный файл уже на диске
    @Test
    fun writeFails_oldStaysAndTemporaryDeleted() {
        assertThrows(IOException::class.java) {
            replacement.write(TARGET, TEMPORARY) {
                storage.write(it, "wri")
                throw IOException()
            }
        }

        storage.assertUntouched()
    }

    @Test
    fun writeCanceledBeforeReplacing_oldStays() {
        assertThrows(InterruptedIOException::class.java) {
            replacement.write(TARGET, TEMPORARY) {
                storage.write(it, "written")
                Thread.currentThread().interrupt()
            }
        }

        storage.assertUntouched()
    }

    @Test
    fun move_replaces() {
        replacement.move(SOURCE, TARGET, TEMPORARY)

        storage.assertFiles(TARGET to "new")
    }

    @Test
    fun moveFails_bothStay() {
        storage.fail("rename $SOURCE")

        assertThrows(IOException::class.java) { replacement.move(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
    }

    // Прежний не отошёл в сторону — исходный не трогается
    @Test
    fun moveCannotSetOldAside_bothStay() {
        storage.fail("rename $TARGET")

        assertThrows(IOException::class.java) { replacement.move(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
    }

    @Test
    fun moveCanceled_oldPutBackAndInterruptionKept() {
        storage.fail("rename $SOURCE") { Thread.currentThread().interrupt() }

        assertThrows(IOException::class.java) { replacement.move(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
        assertTrue(Thread.interrupted())
    }

    @Test
    fun moveByCopy_replacesAndDeletesSource() {
        replacement.moveByCopy(SOURCE, TARGET, TEMPORARY)

        storage.assertFiles(TARGET to "new")
    }

    @Test
    fun moveByCopyFails_bothStay() {
        storage.fail("copy")

        assertThrows(IOException::class.java) { replacement.moveByCopy(SOURCE, TARGET, TEMPORARY) }

        storage.assertUntouched()
    }

    @Test
    fun moveByCopyCannotDeleteSource_newInBothPlaces() {
        storage.fail("delete $SOURCE")

        assertThrows(IOException::class.java) { replacement.moveByCopy(SOURCE, TARGET, TEMPORARY) }

        storage.assertFiles(SOURCE to "new", TARGET to "new")
    }

    @Test
    fun temporaryName_hiddenAndKeepsExtension() {
        assertEquals(".mftlrs-tmp-0000002a.jpg", temporaryName("photo.jpg", 42))
        assertEquals(".mftlrs-tmp-ffffffff.gz", temporaryName("a.tar.gz", -1))
        assertEquals(".mftlrs-tmp-00000001", temporaryName("README", 1))
        assertEquals(".mftlrs-tmp-00000001", temporaryName("v1.${"x".repeat(200)}", 1)) // это не расширение
    }

    private fun temporaryName(name: String, code: Int): String =
        getTemporaryName(name.toByteString(), code).toString()
}

// Хранилище, где переименование поверх — как на сервере: удалить прежний, затем переименовать
private class FakeStorage : ReplacementOperations<String> {
    private class Failure(var times: Int, val onFail: () -> Unit)

    private val files = mutableMapOf(SOURCE to "new", TARGET to "old")
    private val failures = mutableMapOf<String, Failure>()

    var afterCopy: () -> Unit = {}

    fun fail(step: String, times: Int = 1, onFail: () -> Unit = {}) {
        failures[step] = Failure(times, onFail)
    }

    fun assertUntouched() = assertFiles(SOURCE to "new", TARGET to "old")

    fun assertFiles(vararg expected: Pair<String, String>) = assertEquals(mapOf(*expected), files)

    fun write(path: String, content: String) {
        files[path] = content
    }

    override fun copy(source: String, target: String) {
        step("copy")
        files[target] = files.getValue(source)
        afterCopy()
    }

    override fun rename(source: String, target: String, countsProgress: Boolean) {
        step("rename $source")
        if (target in files) throw IOException("$target exists")
        files[target] = files.remove(source) ?: throw IOException("$source not found")
    }

    override fun renameOver(source: String, target: String) {
        step("rename over")
        files.remove(target)
        step("rename over: target deleted")
        files[target] = files.remove(source) ?: throw IOException("$source not found")
    }

    override fun delete(path: String) {
        step("delete $path")
        files.remove(path)
    }

    private fun step(name: String) {
        val failure = failures[name] ?: return
        if (failure.times == 0) return
        --failure.times
        failure.onFail()
        throw IOException(name)
    }
}
