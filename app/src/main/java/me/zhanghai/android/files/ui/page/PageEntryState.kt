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
// снятая страница сначала доигрывает уход
@Stable
internal class PageEntryState(
    private val stackId: String,
    private val holder: SaveableStateHolder,
    private val stores: PageEntryStores,
) {
    private val composedKeys = mutableSetOf<String>()
    private var stackKeys = emptySet<String>()

    @Composable
    fun Provide(entry: MftlrsPageEntry, content: @Composable () -> Unit) {
        val key = key(entry)

        holder.SaveableStateProvider(key) {
            CompositionLocalProvider(LocalViewModelStoreOwner provides stores.owner(key), content = content)
        }
        DisposableEffect(key) {
            composedKeys += key
            onDispose {
                composedKeys -= key
                removeUnused()
            }
        }
    }

    fun onStackChanged(entries: List<MftlrsPageEntry>) {
        stackKeys = entries.mapTo(mutableSetOf()) { key(it) }
        removeUnused()
    }

    private fun removeUnused() {
        stores.keys
            .filter { it !in stackKeys && it !in composedKeys }
            .forEach {
                stores.clear(it)
                holder.removeState(it)
            }
    }

    private fun key(entry: MftlrsPageEntry) = "$stackId:${entry.id}"
}

@Composable
internal fun rememberPageEntryState(stackId: String): PageEntryState {
    val holder = rememberSaveableStateHolder()
    // Во ViewModel экрана: хранилища записей переживают поворот
    val stores = viewModel(key = "MftlrsPageEntryStores:$stackId") { PageEntryStores() }
    return remember(holder, stores) { PageEntryState(stackId, holder, stores) }
}

internal class PageEntryStores : ViewModel() {
    private val owners = mutableMapOf<String, EntryOwner>()

    val keys: Set<String>
        get() = owners.keys.toSet()

    fun owner(key: String): ViewModelStoreOwner = owners.getOrPut(key) { EntryOwner() }

    fun clear(key: String) {
        owners.remove(key)?.viewModelStore?.clear()
    }

    override fun onCleared() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }

    private class EntryOwner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
}
