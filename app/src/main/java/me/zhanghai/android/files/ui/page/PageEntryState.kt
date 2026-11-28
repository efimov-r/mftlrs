/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

// Состояние записей стека: поля и прокрутка — SaveableStateHolder (вернулся назад — всё на месте), ViewModel — своё
// хранилище на запись (viewModel() внутри страницы кладёт их туда). Живёт выше контейнера: при смене панели на диалог
// запись та же. Ключи — «id стека:id записи». Состояние записи снимается, когда её нет ни в стеке, ни на экране:
// снятая страница сначала доигрывает уход. У стека может быть два места показа — окно и постоянная панель
// (MftlrsPageRoot): хранилища и учёт записей на экране у них общие (PageEntryStores), SaveableStateHolder — свой
@Stable
internal class PageEntryState(
    private val stackId: String,
    private val holder: SaveableStateHolder,
    private val stores: PageEntryStores,
) {
    private val providedKeys = mutableSetOf<String>()

    @Composable
    fun Provide(entry: MftlrsPageEntry, content: @Composable () -> Unit) {
        val key = key(entry)

        holder.SaveableStateProvider(key) {
            CompositionLocalProvider(LocalViewModelStoreOwner provides stores.owner(key), content = content)
        }
        DisposableEffect(key) {
            providedKeys += key
            stores.onComposed(key)
            onDispose {
                stores.onDisposed(key)
                removeUnused()
            }
        }
    }

    fun onStackChanged(entries: List<MftlrsPageEntry>) {
        stores.setStackKeys(entries.mapTo(mutableSetOf()) { key(it) })
        removeUnused()
    }

    // Хранилище снято (здесь или из другого места показа) — снять и поля
    private fun removeUnused() {
        stores.removeUnused()
        val removed = providedKeys.filter { it !in stores.keys }
        removed.forEach { holder.removeState(it) }
        providedKeys -= removed.toSet()
    }

    private fun key(entry: MftlrsPageEntry) = "$stackId:${entry.id}"
}

@Composable
internal fun rememberPageEntryState(stackId: String): PageEntryState {
    val holder = rememberSaveableStateHolder()
    // Во ViewModel экрана: хранилища записей переживают поворот; у одного стека — одни
    val stores = viewModel(key = "MftlrsPageEntryStores:$stackId") { PageEntryStores() }
    return remember(holder, stores) { PageEntryState(stackId, holder, stores) }
}

internal class PageEntryStores : ViewModel() {
    private val owners = mutableMapOf<String, EntryOwner>()
    private val composedCounts = mutableMapOf<String, Int>() // запись может быть на экране в двух местах один кадр
    private var stackKeys = emptySet<String>()

    val keys: Set<String>
        get() = owners.keys.toSet()

    fun owner(key: String): ViewModelStoreOwner = owners.getOrPut(key) { EntryOwner() }

    fun onComposed(key: String) {
        composedCounts[key] = (composedCounts[key] ?: 0) + 1
    }

    fun onDisposed(key: String) {
        val count = (composedCounts[key] ?: 0) - 1
        if (count > 0) composedCounts[key] = count else composedCounts -= key
    }

    fun setStackKeys(keys: Set<String>) {
        stackKeys = keys
    }

    fun removeUnused() {
        owners.keys
            .filter { it !in stackKeys && it !in composedCounts }
            .forEach { owners.remove(it)?.viewModelStore?.clear() }
    }

    override fun onCleared() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }

    private class EntryOwner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
}
