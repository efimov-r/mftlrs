/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import android.os.Parcelable
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath

// The path from the root to the current directory (breadcrumbs) with the scroll state of each
// directory, and the stack of jumps. A jump ("Go to", a symbolic link target, a directory from the
// search results) is remembered while the current directory is its target or inside it: "Back" in
// the target returns to where the jump was made, with its scroll position and search.
// The entry path is where the user came in (a place, "Go to", a path from another app): "Back"
// goes up to the storage root of the entry, not above (see canNavigateUp()). Came into Root and
// went down into the internal storage: "Back" leaves its root for Root again.
// exitsAtStart — окно открыто ради папки (ярлык, другое приложение, выбор файла): «Назад» поднимается только до места
// (entryPath), в начальной папке — выход. Уход из места крошкой выше или местом из панели — прыжок, «Назад» в новом
// месте вернёт в папку прежнего места: история мест (leaveTo())
class TrailData private constructor(
    val trail: List<Path>,
    private val states: MutableList<Parcelable?>,
    val currentIndex: Int,
    private val jump: Jump?,
    private val entryPath: Path,
    val exitsAtStart: Boolean,
) {
    // isEntry: a directory from the places (a standard directory, a bookmark) is an entry too.
    fun navigateTo(lastState: Parcelable, path: Path, isEntry: Boolean = false): TrailData {
        if (exitsAtStart && path != currentPath && (isEntry || entryPath !in createTrail(path))) {
            return leaveTo(lastState, path, isRoot = false)
        }
        return navigateToInPlace(lastState, path, isEntry)
    }

    private fun navigateToInPlace(lastState: Parcelable?, path: Path, isEntry: Boolean): TrailData {
        val newTrail = createTrail(path)
        val newStates = mutableListOf<Parcelable?>()
        val newIndex = newTrail.size - 1
        var isPrefix = true
        for (index in newTrail.indices) {
            if (isPrefix && index < trail.size) {
                if (newTrail[index] == trail[index]) {
                    newStates.add(if (index != currentIndex) states[index] else lastState)
                } else {
                    isPrefix = false
                    newStates.add(null)
                }
            } else {
                newStates.add(null)
            }
        }
        if (isPrefix) {
            for (index in newTrail.size..<trail.size) {
                newTrail.add(trail[index])
                newStates.add(if (index != currentIndex) states[index] else lastState)
            }
        }
        // The entry is kept while it is in the new trail: a directory of the same tree.
        val newEntryPath = if (!isEntry && entryPath in newTrail) entryPath else path
        return TrailData(
            newTrail, newStates, newIndex, rememberedJump(newTrail, newIndex, jump), newEntryPath, exitsAtStart
        )
    }

    // A jump to the same directory is a plain navigation. search: the search the jump is made
    // from, to return to.
    fun jumpTo(lastState: Parcelable, path: Path, search: JumpSearch? = null): TrailData {
        if (path == currentPath) {
            return navigateToInPlace(lastState, path, isEntry = false)
        }
        // A copy: the states of the returned trail are cleared when consumed.
        val fromStates = states.toMutableList().apply { set(currentIndex, lastState) }
        val from = TrailData(trail, fromStates, currentIndex, jump, entryPath, exitsAtStart)
        val to = navigateToInPlace(lastState, path, isEntry = true)
        return TrailData(to.trail, to.states, to.currentIndex, Jump(path, from, search), path, exitsAtStart)
    }

    // A storage root from the navigation: the trail starts anew, a jump is still remembered if the
    // root is inside its target. В окне ради папки — уход из места (leaveTo())
    fun navigateToRoot(path: Path, lastState: Parcelable? = null): TrailData {
        if (exitsAtStart && path != currentPath) {
            return leaveTo(lastState, path, isRoot = true)
        }
        return navigateToRootInPlace(path)
    }

    private fun navigateToRootInPlace(path: Path): TrailData {
        val newTrail = createTrail(path)
        val newIndex = newTrail.size - 1
        val newStates = MutableList<Parcelable?>(newTrail.size) { null }
        return TrailData(
            newTrail, newStates, newIndex, rememberedJump(newTrail, newIndex, jump), path, exitsAtStart
        )
    }

    // Уход из места в окне ради папки — прыжок: «Назад» в новом месте вернёт в папку прежнего места (а не туда, откуда
    // ушёл) с её прокруткой, оттуда — к месту ещё раньше, в начальной папке — выход
    private fun leaveTo(lastState: Parcelable?, path: Path, isRoot: Boolean): TrailData {
        val fromStates = states.toMutableList().apply { set(currentIndex, lastState) }
        val entryIndex = trail.indexOf(entryPath).takeIf { it in 0..currentIndex } ?: currentIndex
        val from = TrailData(
            trail, fromStates, entryIndex, rememberedJump(trail, entryIndex, jump), entryPath, exitsAtStart
        )
        val to = if (isRoot) navigateToRootInPlace(path) else navigateToInPlace(lastState, path, isEntry = true)
        return TrailData(to.trail, to.states, to.currentIndex, Jump(path, from, null), path, exitsAtStart)
    }

    // The current path turned out to be a file: its parent instead, in place of it. A jump to the
    // file becomes a jump to the parent, so "Back" still returns to where it was made. null — the
    // file has no parent.
    fun replaceFileWithParent(): TrailData? {
        if (currentIndex == 0) {
            return null
        }
        val newIndex = currentIndex - 1
        val newTrail = trail.subList(0, currentIndex).toList()
        val newStates = states.subList(0, currentIndex).toMutableList()
        val newJump = jump?.let {
            if (it.target == currentPath) Jump(newTrail[newIndex], it.from, it.search) else it
        }
        val newEntryPath = if (entryPath == currentPath) newTrail[newIndex] else entryPath
        return TrailData(
            newTrail, newStates, newIndex, rememberedJump(newTrail, newIndex, newJump),
            newEntryPath, exitsAtStart
        )
    }

    // Те же папки по новым путям: в архиве сменили кодировку имён. Прокрутка, прыжки и место входа остаются, найденное в
    // архиве — нет: там прежние имена, «Назад» поищет заново. lastState — прокрутка текущей папки
    fun replacePaths(lastState: Parcelable?, newPath: (Path) -> Path): TrailData {
        val newJump = jump?.let { jump ->
            val from = jump.from
            Jump(
                newPath(jump.target),
                from.replacePaths(from.states[from.currentIndex], newPath),
                if (from.currentPath.isArchivePath) jump.search?.let { JumpSearch(it.query, null) } else jump.search,
            )
        }
        val newStates = states.toMutableList().apply { set(currentIndex, lastState) }
        return TrailData(trail.map(newPath), newStates, currentIndex, newJump, newPath(entryPath), exitsAtStart)
    }

    // Все папки цепочки, и те, куда вернут прыжки. Не «trail + entryPath»: Path — Iterable, плюс берёт его части
    val allPaths: List<Path>
        get() = buildList {
            addAll(trail)
            add(entryPath)
            jump?.let {
                add(it.target)
                addAll(it.from.allPaths)
            }
        }

    fun navigateUp(): TrailData? {
        if (currentIndex == 0) {
            return null
        }
        val newIndex = currentIndex - 1
        return TrailData(trail, states, newIndex, rememberedJump(trail, newIndex, jump), entryPath, exitsAtStart)
    }

    // Whether "Back" may go up: above the current directory, but not above the storage root of the
    // entry (isRoot: the storage roots, as the breadcrumbs see them). В окне ради папки — не выше самого места
    fun canNavigateUp(isRoot: (Path) -> Boolean): Boolean {
        val entryIndex = trail.indexOf(entryPath)
        if (entryIndex == -1) {
            return false
        }
        if (exitsAtStart) {
            return currentIndex > entryIndex
        }
        val entryRootIndex = (entryIndex downTo 0).firstOrNull { isRoot(trail[it]) } ?: 0
        return currentIndex > entryRootIndex
    }

    // «Назад» ведёт внутри окна; нет — выход (в окне ради папки — сразу, иначе по настройке). selectedIndex — крошка
    // текущей папки (BreadcrumbData): в своём окне глубже корня хранилища крошек «Назад» поднимается
    fun canNavigateBack(isRoot: (Path) -> Boolean, selectedIndex: Int): Boolean =
        isBackToJump || canNavigateUp(isRoot) || (!exitsAtStart && selectedIndex > 0)

    // In the target of a jump, back to where it was made; otherwise up.
    fun navigateBack(): TrailData? {
        val jump = jump
        if (jump != null && jump.target == currentPath) {
            return jump.from
        }
        return navigateUp()
    }

    // "Back" goes to a jump, maybe above the root of the breadcrumbs (BreadcrumbData.selectedIndex).
    val hasJump: Boolean
        get() = jump != null

    // "Back" returns to where the jump was made: the current directory is its target. Deeper, "Back"
    // goes up (see canNavigateUp()).
    val isBackToJump: Boolean
        get() = jump?.target == currentPath

    // The search that navigateBack() returns to.
    val backSearch: JumpSearch?
        get() = jump?.takeIf { it.target == currentPath }?.search

    val pendingState: Parcelable?
        get() = states.set(currentIndex, null)

    // Прокрутка другой папки ряда, не забирая её (pendingState забирает): соседняя папка при свайпе по крошкам
    fun stateOf(path: Path): Parcelable? =
        trail.indexOf(path).takeIf { it != -1 && it != currentIndex }?.let { states[it] }

    val currentPath: Path
        get() = trail[currentIndex]

    private class Jump(val target: Path, val from: TrailData, val search: JumpSearch?)

    companion object {
        fun of(path: Path, exitsAtStart: Boolean = false): TrailData {
            val trail: List<Path> = createTrail(path)
            val states = MutableList<Parcelable?>(trail.size) { null }
            val index = trail.size - 1
            return TrailData(trail, states, index, null, path, exitsAtStart)
        }

        // The jump stays while its target is in the trail up to the current directory; otherwise
        // the earlier one is checked.
        private fun rememberedJump(trail: List<Path>, currentIndex: Int, jump: Jump?): Jump? {
            var remembered = jump
            while (remembered != null) {
                val target = remembered.target
                if ((0..currentIndex).any { trail[it] == target }) {
                    return remembered
                }
                remembered = remembered.from.jump
            }
            return null
        }

        private fun createTrail(path: Path): MutableList<Path> {
            var path = path
            val trail = mutableListOf<Path>()
            val archiveFile = if (path.isArchivePath) path.archiveFile else null
            while (true) {
                trail.add(path)
                path = path.parent ?: break
            }
            trail.reverse()
            if (archiveFile != null) {
                val archiveFileParent = archiveFile.parent
                if (archiveFileParent != null) {
                    trail.addAll(0, createTrail(archiveFileParent))
                }
            }
            return trail
        }
    }
}

// The search a jump was made from: the query and the results, if the search had finished (null —
// search again).
class JumpSearch(val query: String, val results: SearchRead<FileItem>?)
