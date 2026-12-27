/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileaction

import android.net.Uri
import android.os.Bundle
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.createEditIntent
import me.zhanghai.android.files.util.startActivitySafe

// Use a trampoline activity so that we can have a proper icon and title.
class EditFileActivity : AppActivity() {
    private val args by args<Args>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        startActivitySafe(args.uri.createEditIntent(args.mimeType))
        finish()
    }

    /**
     * @param uri The [me.zhanghai.android.files.file.fileProviderUri] already known to the caller:
     * finding it out again might take listing a whole directory of another app.
     */
    @Parcelize
    class Args(
        val uri: Uri,
        val mimeType: MimeType
    ) : ParcelableArgs
}
