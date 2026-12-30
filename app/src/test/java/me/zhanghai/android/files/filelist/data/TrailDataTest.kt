/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.filelist.ui.ScrollPosition
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.util.Success
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailDataTest {
    private val scrolled = ScrollPosition(5, 10)
    private val other = ScrollPosition(1, 0)

    private fun TrailData.paths(): List<String> = trail.map { it.toString() }

    @Test
    fun of_buildsTrailFromRoot() {
        val trail = TrailData.of(linuxPath("/a/b"))

        assertEquals(listOf("/", "/a", "/a/b"), trail.paths())
        assertEquals(linuxPath("/a/b"), trail.currentPath)
    }

    @Test
    fun navigateUp_restoresScrollPositionOnce() {
        val trail = TrailData.of(linuxPath("/a"))
            .navigateTo(scrolled, linuxPath("/a/b"))
            .navigateUp()!!

        assertEquals(linuxPath("/a"), trail.currentPath)
        assertEquals(scrolled, trail.pendingState)
        assertNull(trail.pendingState)
    }

    @Test
    fun navigateToAncestor_keepsForwardTrail() {
        val trail = TrailData.of(linuxPath("/a/b/c")).navigateTo(scrolled, linuxPath("/a"))

        assertEquals(listOf("/", "/a", "/a/b", "/a/b/c"), trail.paths())
        assertEquals(linuxPath("/a"), trail.currentPath)

        val back = trail.navigateTo(other, linuxPath("/a/b/c"))

        assertEquals(scrolled, back.pendingState)
    }

    @Test
    fun navigateToSibling_dropsForwardTrail() {
        val trail = TrailData.of(linuxPath("/a/b/c"))
            .navigateTo(scrolled, linuxPath("/a"))
            .navigateTo(other, linuxPath("/a/x"))

        assertEquals(listOf("/", "/a", "/a/x"), trail.paths())
        assertNull(trail.pendingState)
    }

    @Test
    fun navigateUp_atRoot_returnsNull() {
        assertNull(TrailData.of(linuxPath("/")).navigateUp())
    }

    @Test
    fun archivePath_trailGoesThroughArchiveParent() {
        val path = archivePath("/a/b.zip", "dir")

        val trail = TrailData.of(path)

        assertEquals(listOf("/", "/a"), trail.trail.take(2).map { it.toString() })
        assertTrue(trail.trail.drop(2).all { it.isArchivePath })
        assertEquals(4, trail.trail.size)
        assertEquals(path, trail.currentPath)
    }

    // Другая кодировка имён в архиве

    @Test
    fun replacePaths_keepsPositionScrollAndEntry() {
        val old = archivePath("/a/b.zip", "old")
        val new = archivePath("/a/b.zip", "new")
        val trail = TrailData.of(old.parent).navigateTo(scrolled, old)

        val replaced = trail.replacePaths(other) { if (it == old) new else it }

        assertEquals(new, replaced.currentPath)
        assertEquals(other, replaced.pendingState)
        val up = replaced.navigateUp()!!
        assertEquals(old.parent, up.currentPath)
        assertEquals(scrolled, up.pendingState)
        assertFalse(up.canNavigateUp { it == old.parent })
    }

    @Test
    fun replacePaths_jumpReturnsToNewPathAndSearchesAgain() {
        val old = archivePath("/a/b.zip", "old")
        val new = archivePath("/a/b.zip", "new")
        val search = JumpSearch("q", SearchRead(Success(emptyList())))
        val trail = TrailData.of(old).jumpTo(scrolled, linuxPath("/x"), search)

        val replaced = trail.replacePaths(other) { if (it == old) new else it }

        val outsidePaths = listOf(linuxPath("/"), linuxPath("/x"))
        assertEquals((TrailData.of(old).trail + outsidePaths).toSet(), trail.allPaths.toSet())
        assertEquals("q", replaced.backSearch!!.query)
        assertNull(replaced.backSearch!!.results)
        val back = replaced.navigateBack()!!
        assertEquals(new, back.currentPath)
        assertEquals(scrolled, back.pendingState)
        // Искали не в архиве — найденное прежнее
        val outside = TrailData.of(linuxPath("/a")).jumpTo(scrolled, old, search).replacePaths(other) { it }
        assertSame(search, outside.backSearch)
    }

    // Прыжки: «Перейти к…», цель ссылки, папка из поиска

    @Test
    fun jump_backReturnsWithScroll() {
        val trail = TrailData.of(linuxPath("/a/b")).jumpTo(scrolled, linuxPath("/x/y"))

        assertTrue(trail.hasJump)
        val back = trail.navigateBack()!!

        assertEquals(linuxPath("/a/b"), back.currentPath)
        assertEquals(listOf("/", "/a", "/a/b"), back.paths())
        assertEquals(scrolled, back.pendingState)
        assertFalse(back.hasJump)
    }

    @Test
    fun jump_deeperGoesUpToTargetThenBack() {
        val trail = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/x"))
            .navigateTo(other, linuxPath("/x/y"))

        val up = trail.navigateBack()!!
        assertEquals(linuxPath("/x"), up.currentPath)
        assertEquals(other, up.pendingState)

        val back = up.navigateBack()!!
        assertEquals(linuxPath("/a"), back.currentPath)
        assertEquals(scrolled, back.pendingState)
    }

    @Test
    fun jump_chainReturnsInOrder() {
        val trail = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/b"))
            .jumpTo(other, linuxPath("/c"))

        val toB = trail.navigateBack()!!
        assertEquals(linuxPath("/b"), toB.currentPath)
        assertEquals(other, toB.pendingState)

        val toA = toB.navigateBack()!!
        assertEquals(linuxPath("/a"), toA.currentPath)
        assertEquals(scrolled, toA.pendingState)
    }

    @Test
    fun jump_forgottenAboveTarget() {
        val trail = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/x/y"))
            .navigateTo(other, linuxPath("/x")) // крошка выше цели

        assertFalse(trail.hasJump)
        assertEquals(linuxPath("/"), trail.navigateBack()!!.currentPath)

        // Вернулся в цель по крошке — прыжок уже забыт
        val again = trail.navigateTo(other, linuxPath("/x/y"))
        assertFalse(again.hasJump)
        assertEquals(linuxPath("/x"), again.navigateBack()!!.currentPath)
    }

    @Test
    fun jump_forgottenFallsBackToEarlier() {
        // /a → прыжок в /b → прыжок в /b/c/d → крошка /b/c: второй забыт, первый помнится
        val trail = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/b"))
            .jumpTo(other, linuxPath("/b/c/d"))
            .navigateTo(other, linuxPath("/b/c"))

        assertTrue(trail.hasJump)
        val up = trail.navigateBack()!!
        assertEquals(linuxPath("/b"), up.currentPath)
        assertEquals(linuxPath("/a"), up.navigateBack()!!.currentPath)
    }

    @Test
    fun jump_intoSubdirectoryReturnsDirectly() {
        val back = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/a/x/y"))
            .navigateBack()!!

        assertEquals(linuxPath("/a"), back.currentPath)
        assertEquals(scrolled, back.pendingState)
    }

    @Test
    fun jump_toRootDirectoryCanGoBack() {
        val trail = TrailData.of(linuxPath("/a")).jumpTo(scrolled, linuxPath("/"))

        assertEquals(0, trail.currentIndex)
        assertTrue(trail.hasJump)
        assertEquals(linuxPath("/a"), trail.navigateBack()!!.currentPath)
    }

    @Test
    fun jump_toSameDirectoryIsNotJump() {
        assertFalse(TrailData.of(linuxPath("/a")).jumpTo(scrolled, linuxPath("/a")).hasJump)
    }

    @Test
    fun jump_scrollOfTrailWithSharedStates() {
        // navigateUp делит список состояний с прежней цепочкой; снимок прыжка — своя копия
        val trail = TrailData.of(linuxPath("/a"))
            .navigateTo(scrolled, linuxPath("/a/b"))
            .navigateUp()!!
        trail.pendingState // прокрутка /a применена

        val back = trail.jumpTo(other, linuxPath("/x")).navigateBack()!!

        assertEquals(linuxPath("/a"), back.currentPath)
        assertEquals(listOf("/", "/a", "/a/b"), back.paths())
        assertEquals(other, back.pendingState)
    }

    @Test
    fun jump_fromSearchReturnsItsSearchOnlyInTarget() {
        val search = JumpSearch("q", null)
        val trail = TrailData.of(linuxPath("/a")).jumpTo(scrolled, linuxPath("/a/x/y"), search)

        assertSame(search, trail.backSearch)
        assertNull(trail.navigateTo(other, linuxPath("/a/x/y/z")).backSearch) // здесь «Назад» — вверх
        assertNull(trail.navigateBack()!!.backSearch)
        assertNull(TrailData.of(linuxPath("/a")).jumpTo(scrolled, linuxPath("/x")).backSearch)
    }

    @Test
    fun jump_chainKeepsSearchOfEarlierJump() {
        val search = JumpSearch("q", SearchRead(Success(emptyList())))
        val trail = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/b"), search)
            .jumpTo(other, linuxPath("/c"))

        assertNull(trail.backSearch)
        val atB = trail.navigateBack()!!
        assertSame(search, atB.backSearch)
        assertEquals(linuxPath("/a"), atB.navigateBack()!!.currentPath)
    }

    @Test
    fun navigateToRoot_keepsJumpOnlyInsideTarget() {
        val jumped = TrailData.of(linuxPath("/a")).jumpTo(scrolled, linuxPath("/"))

        val inside = jumped.navigateToRoot(linuxPath("/storage/x"))
        assertTrue(inside.hasJump)
        val atRoot = inside.navigateBack()!!.navigateBack()!!
        assertEquals(linuxPath("/"), atRoot.currentPath)
        assertEquals(linuxPath("/a"), atRoot.navigateBack()!!.currentPath)

        val outside = TrailData.of(linuxPath("/a"))
            .jumpTo(scrolled, linuxPath("/x"))
            .navigateToRoot(linuxPath("/y"))
        assertFalse(outside.hasJump)
    }

    @Test
    fun replaceFileWithParent_parentInPlaceOfFile() {
        val trail = TrailData.of(linuxPath("/a/b.txt")).replaceFileWithParent()!!

        assertEquals(listOf("/", "/a"), trail.paths())
        assertEquals(linuxPath("/a"), trail.currentPath)
        assertNull(trail.navigateBack()!!.navigateBack()) // «Назад» к файлу не возвращает
    }

    @Test
    fun replaceFileWithParent_jumpToFileBecomesJumpToParent() {
        val trail = TrailData.of(linuxPath("/x"))
            .jumpTo(scrolled, linuxPath("/a/b.txt"))
            .replaceFileWithParent()!!

        assertEquals(linuxPath("/a"), trail.currentPath)
        assertTrue(trail.hasJump)
        val back = trail.navigateBack()!!
        assertEquals(linuxPath("/x"), back.currentPath)
        assertEquals(scrolled, back.pendingState)
    }

    @Test
    fun replaceFileWithParent_atRoot_returnsNull() {
        assertNull(TrailData.of(linuxPath("/")).replaceFileWithParent())
    }

    // «Назад» выше корня хранилища: «/» — Root, «/s/0» — память

    private val roots = setOf(linuxPath("/"), linuxPath("/s/0"))
    private val isRoot: (java8.nio.file.Path) -> Boolean = { it in roots }

    @Test
    fun canNavigateUp_enteredStorage_notAboveItsRoot() {
        val inStorage = TrailData.of(linuxPath("/")).navigateToRoot(linuxPath("/s/0"))

        assertFalse(inStorage.canNavigateUp(isRoot))
        assertTrue(inStorage.navigateTo(scrolled, linuxPath("/s/0/d")).canNavigateUp(isRoot))
    }

    @Test
    fun canNavigateUp_cameFromRootByFolders_goesAboveStorageRoot() {
        val trail = TrailData.of(linuxPath("/"))
            .navigateTo(scrolled, linuxPath("/s"))
            .navigateTo(scrolled, linuxPath("/s/0"))

        assertTrue(trail.canNavigateUp(isRoot))
        val up = trail.navigateBack()!!
        assertEquals(linuxPath("/s"), up.currentPath)
        assertTrue(up.canNavigateUp(isRoot))
        assertFalse(up.navigateBack()!!.canNavigateUp(isRoot))
    }

    @Test
    fun canNavigateUp_placeFromPlaces_isEntry() {
        val trail = TrailData.of(linuxPath("/"))
            .navigateTo(scrolled, linuxPath("/x"))
            .navigateTo(scrolled, linuxPath("/s/0/d"), isEntry = true)
            .navigateBack()!!

        assertEquals(linuxPath("/s/0"), trail.currentPath)
        assertFalse(trail.canNavigateUp(isRoot))
    }

    @Test
    fun canNavigateUp_storageFromPlacesAfterJumpToRoot_notAboveIt() {
        val trail = TrailData.of(linuxPath("/s/0/d"))
            .jumpTo(scrolled, linuxPath("/"))
            .navigateToRoot(linuxPath("/s/0"))

        assertTrue(trail.hasJump) // прыжок в «/» помнится: всё внутри него
        assertFalse(trail.isBackToJump)
        assertFalse(trail.canNavigateUp(isRoot))
    }

    @Test
    fun canNavigateUp_jumpTarget_isEntry() {
        val trail = TrailData.of(linuxPath("/"))
            .jumpTo(scrolled, linuxPath("/s/0/d"))
            .navigateTo(other, linuxPath("/s/0"))

        assertFalse(trail.canNavigateUp(isRoot))
    }

    @Test
    fun canNavigateBack_appWindow_upToStorageRoot() {
        val trail = TrailData.of(linuxPath("/s/0/d"))

        assertTrue(trail.canNavigateBack(isRoot, selectedIndex = 1))
        assertFalse(trail.navigateBack()!!.canNavigateBack(isRoot, selectedIndex = 0))
    }

    // Окно ради папки (ярлык, другое приложение, выбор): в начальной папке «Назад» — выход, уход — история мест

    @Test
    fun exitsAtStart_noBackAtStart() {
        val trail = TrailData.of(linuxPath("/s/0/d"), exitsAtStart = true)

        assertFalse(trail.canNavigateBack(isRoot, selectedIndex = 1))
    }

    @Test
    fun exitsAtStart_deeperGoesUpToStart() {
        val trail = TrailData.of(linuxPath("/s/0/d"), exitsAtStart = true)
            .navigateTo(scrolled, linuxPath("/s/0/d/e"))

        assertTrue(trail.canNavigateBack(isRoot, selectedIndex = 2))
        val up = trail.navigateBack()!!
        assertEquals(linuxPath("/s/0/d"), up.currentPath)
        assertEquals(scrolled, up.pendingState)
        assertFalse(up.canNavigateBack(isRoot, selectedIndex = 1))
    }

    @Test
    fun exitsAtStart_breadcrumbAboveIsLeave() {
        val trail = TrailData.of(linuxPath("/s/0/d"), exitsAtStart = true)
            .navigateTo(scrolled, linuxPath("/s/0")) // крошка выше начальной папки
            .navigateTo(other, linuxPath("/s/0/x"))

        val atPlace = trail.navigateBack()!!
        assertEquals(linuxPath("/s/0"), atPlace.currentPath)
        assertTrue(atPlace.canNavigateBack(isRoot, selectedIndex = 0))

        val atStart = atPlace.navigateBack()!!
        assertEquals(linuxPath("/s/0/d"), atStart.currentPath)
        assertEquals(scrolled, atStart.pendingState)
        assertFalse(atStart.canNavigateBack(isRoot, selectedIndex = 1))
    }

    @Test
    fun exitsAtStart_breadcrumbBelowIsNotLeave() {
        val trail = TrailData.of(linuxPath("/s/0/d/e"), exitsAtStart = true)
            .navigateTo(scrolled, linuxPath("/s/0/d/e/f"))
            .navigateUp()!!
            .navigateTo(other, linuxPath("/s/0/d/e/f")) // крошка справа — глубже, внутри места

        assertFalse(trail.hasJump)
        assertEquals(linuxPath("/s/0/d/e"), trail.navigateBack()!!.currentPath)
    }

    @Test
    fun exitsAtStart_placesHistory() {
        // Выбор в /s/0/t/docs → крошкой в корень памяти → dcim/cam → местом в /s/0/dl → docs
        val trail = TrailData.of(linuxPath("/s/0/t/docs"), exitsAtStart = true)
            .navigateTo(scrolled, linuxPath("/s/0"))
            .navigateTo(other, linuxPath("/s/0/dcim"))
            .navigateTo(other, linuxPath("/s/0/dcim/cam"))
            .navigateTo(other, linuxPath("/s/0/dl"), isEntry = true)
            .navigateTo(other, linuxPath("/s/0/dl/docs"))

        val toDownload = trail.navigateBack()!!
        assertEquals(linuxPath("/s/0/dl"), toDownload.currentPath)
        val toStorageRoot = toDownload.navigateBack()!!
        assertEquals(linuxPath("/s/0"), toStorageRoot.currentPath) // папка прежнего места, а не cam
        val toStart = toStorageRoot.navigateBack()!!
        assertEquals(linuxPath("/s/0/t/docs"), toStart.currentPath)
        assertEquals(scrolled, toStart.pendingState)
        assertFalse(toStart.canNavigateBack(isRoot, selectedIndex = 2))
    }

    @Test
    fun exitsAtStart_storageFromPlacesIsLeave() {
        val trail = TrailData.of(linuxPath("/s/0/d"), exitsAtStart = true)
            .navigateToRoot(linuxPath("/s/1"), scrolled)

        assertTrue(trail.canNavigateBack(isRoot, selectedIndex = 0))
        val back = trail.navigateBack()!!
        assertEquals(linuxPath("/s/0/d"), back.currentPath)
        assertEquals(scrolled, back.pendingState)
    }

    @Test
    fun exitsAtStart_jumpReturnsToWhereMade() {
        val trail = TrailData.of(linuxPath("/s/0/d"), exitsAtStart = true)
            .navigateTo(scrolled, linuxPath("/s/0/d/e"))
            .jumpTo(other, linuxPath("/x"))

        val back = trail.navigateBack()!!
        assertEquals(linuxPath("/s/0/d/e"), back.currentPath)
        assertEquals(linuxPath("/s/0/d"), back.navigateBack()!!.currentPath)
    }
}
