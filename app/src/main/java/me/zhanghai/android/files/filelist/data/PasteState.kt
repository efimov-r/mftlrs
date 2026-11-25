/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

// TODO: Make immutable?
class PasteState(
    var mode: PasteMode = PasteMode.MOVE,
    val files: FileItemSet = fileItemSetOf()
)

// What the bottom bar does with the files: move, copy or create links to them here.
enum class PasteMode {
    MOVE,
    COPY,
    LINK,
}
