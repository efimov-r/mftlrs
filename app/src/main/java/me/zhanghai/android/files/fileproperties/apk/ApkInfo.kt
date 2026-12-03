/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.apk

import android.content.pm.PackageInfo

class ApkInfo(
    val packageInfo: PackageInfo,
    val label: String,
    val signingCertificateDigests: List<String>,
    val pastSigningCertificateDigests: List<String>,
    // Native code ABIs from lib/<abi>/ entries, empty if there's no native code
    val abis: List<String>,
    // The same package installed on this device, null if it isn't installed
    val installedPackage: InstalledPackage?
)

class InstalledPackage(
    val versionName: String?,
    val longVersionCode: Long,
    val signingCertificateDigests: List<String>
)
