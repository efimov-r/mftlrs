/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.storage

import me.zhanghai.android.files.provider.ftp.client.Authenticator
import me.zhanghai.android.files.provider.ftp.client.Authority
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

object FtpServerAuthenticator : Authenticator {
    override fun getPassword(authority: Authority): String? {
        val server = Settings.STORAGES.valueCompat.find {
            it is FtpServer && it.authority == authority
        } as FtpServer?
        return server?.password
    }
}
