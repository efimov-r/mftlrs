/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.storage

import android.content.Context
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.ftp.client.Authority
import me.zhanghai.android.files.provider.ftp.createFtpRootPath
import kotlin.random.Random

@Parcelize
class FtpServer(
    override val id: Long,
    override val customName: String?,
    val authority: Authority,
    val password: String,
    val relativePath: String,
    override val isVisible: Boolean,
    override val isInSystemPicker: Boolean
) : Storage() {
    constructor(
        id: Long?,
        customName: String?,
        authority: Authority,
        password: String,
        relativePath: String,
        isVisible: Boolean = true,
        isInSystemPicker: Boolean = true
    ) : this(
        id ?: Random.nextLong(), customName, authority, password, relativePath, isVisible,
        isInSystemPicker
    )

    override val iconRes: Int
        @DrawableRes
        get() = R.drawable.computer_icon_white_24dp

    override fun getDefaultName(context: Context): String = serverDefaultName(authority.host, relativePath)

    override val description: String
        get() = authority.toString()

    override val path: Path
        get() = authority.createFtpRootPath().resolve(relativePath)

    override fun withSettings(
        customName: String?,
        isVisible: Boolean,
        isInSystemPicker: Boolean
    ): FtpServer =
        FtpServer(
            id, customName, authority, password, relativePath, isVisible, isInSystemPicker
        )
}
