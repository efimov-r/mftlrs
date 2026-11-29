/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application

var ClipboardManager.primaryText: CharSequence
    get() = primaryClip?.firstOrNull()?.coerceToText(application)!!
    set(value) {
        setPrimaryClip(ClipData.newPlainText(null, value))
    }

private const val TOAST_COPIED_TEXT_MAX_LENGTH = 40

// ClipDescription.EXTRA_IS_SENSITIVE, API 33; on older versions the extra is ignored.
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
private const val TOAST_SENSITIVE_TEXT = "••••••"

// Android 13+ shows its own clipboard confirmation, so the toast is only for older versions.
// Sensitive text (passwords) is hidden both in the system preview and in the toast.
fun ClipboardManager.copyText(text: CharSequence, context: Context, isSensitive: Boolean = false) {
    val clipData = ClipData.newPlainText(null, text)
    if (isSensitive) {
        clipData.description.extras = PersistableBundle().apply {
            putBoolean(EXTRA_IS_SENSITIVE, true)
        }
    }
    setPrimaryClip(clipData)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        return
    }
    var copiedText = if (isSensitive) TOAST_SENSITIVE_TEXT else text
    var ellipsized = false
    if (copiedText.length > TOAST_COPIED_TEXT_MAX_LENGTH) {
        copiedText = copiedText.subSequence(0, TOAST_COPIED_TEXT_MAX_LENGTH)
        ellipsized = true
    }
    val indexOfFirstNewline = copiedText.indexOf('\n')
    if (indexOfFirstNewline != -1) {
        val indexOfSecondNewline = copiedText.indexOf('\n', indexOfFirstNewline + 1)
        if (indexOfSecondNewline != -1) {
            copiedText = copiedText.subSequence(0, indexOfSecondNewline)
            ellipsized = true
        }
    }
    if (ellipsized) {
        copiedText = "$copiedText…"
    }
    context.showToast(context.getString(R.string.copied_to_clipboard_format, copiedText))
}
