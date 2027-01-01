/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.os.storage.StorageVolume
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.isMounted
import me.zhanghai.android.files.util.valueCompat

// SD-карты и флешки — одна постоянная запись «Внешнее хранилище»: какие тома подключены, сообщает система
// (StorageVolumeListLiveData), в панели мест — каждый отдельно, с системным названием. Своего имени нет, удалить нельзя —
// только скрыть. Отличить SD от USB публичным API нельзя, а по отдельности их настраивать не нужно
@Parcelize
data class ExternalStorageVolumes(
    override val isVisible: Boolean,
    override val isInSystemPicker: Boolean,
) : Storage() {
    override val id: Long
        get() = "ExternalStorageVolumes".hashCode().toLong()

    override val iconRes: Int
        @DrawableRes
        get() = R.drawable.sd_card_icon_white_24dp

    override val customName: String?
        get() = null

    override fun getDefaultName(context: Context): String =
        context.getString(R.string.storage_external_volumes_title)

    override val description: String
        get() = ""

    override val path: Path?
        get() = null

    override val isRemovable: Boolean
        get() = false

    override fun withSettings(
        customName: String?,
        isVisible: Boolean,
        isInSystemPicker: Boolean,
    ): ExternalStorageVolumes = copy(isVisible = isVisible, isInSystemPicker = isInSystemPicker)
}

// Подключённые сейчас тома, кроме внутренней памяти: с «Доступом ко всем файлам» — чтение и запись напрямую
val mountedExternalStorageVolumes: List<StorageVolume>
    get() = StorageVolumeListLiveData.valueCompat.filter { !it.isPrimary && it.isMounted }
