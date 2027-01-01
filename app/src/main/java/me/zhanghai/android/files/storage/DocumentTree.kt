/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.storage

import android.content.Context
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.file.DocumentTreeUri
import me.zhanghai.android.files.file.storageVolume
import me.zhanghai.android.files.provider.document.createDocumentTreeRootPath
import kotlin.random.Random

@Parcelize
data class DocumentTree(
    override val id: Long,
    override val customName: String?,
    val uri: DocumentTreeUri,
    override val isVisible: Boolean,
    override val isInSystemPicker: Boolean
) : Storage() {
    // Not in the system picker by default: the folder came from there.
    constructor(
        id: Long?,
        customName: String?,
        uri: DocumentTreeUri
    ) : this(id ?: Random.nextLong(), customName, uri, true, false)

    // The name comes from another app, in background: until it's known - the end of the address.
    override fun getDefaultName(context: Context): String =
        uri.storageVolume?.getDescription(context) ?: DocumentTreeNames.get(uri)
            ?: uri.value.lastPathSegment?.let { documentIdToName(it) } ?: uri.value.toString()

    override val description: String
        get() = uri.value.toString()

    override val path: Path
        get() = uri.value.createDocumentTreeRootPath()

    override val linuxPath: String?
        get() = uri.storageVolume?.pathCompat

    override fun withSettings(
        customName: String?,
        isVisible: Boolean,
        isInSystemPicker: Boolean
    ): DocumentTree =
        copy(customName = customName, isVisible = isVisible, isInSystemPicker = isInSystemPicker)
}

// "primary:DCIM/Camera" - "Camera": the same as the real name if the id is a path, as in the system
// provider. Other apps may have any id.
internal fun documentIdToName(documentId: String): String =
    documentId.substringAfterLast('/').substringAfterLast(':').ifEmpty { documentId }
