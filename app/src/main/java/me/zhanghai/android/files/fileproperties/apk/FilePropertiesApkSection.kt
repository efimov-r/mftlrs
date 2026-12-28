/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.apk

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.readFileContent
import me.zhanghai.android.files.fileproperties.FilePropertiesStatefulItems
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.contentVersion
import me.zhanghai.android.files.fileproperties.filePropertyParts
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.util.isGetPackageArchiveInfoCompatible

fun isApkSectionAvailable(file: FileItem): Boolean = file.mimeType.isApk && file.path.isGetPackageArchiveInfoCompatible

// Раздел «APK» (была вкладка, FilePropertiesApkTabFragment); нажатие на «Разрешения» — их список страницей сбоку.
// «Установлено» — версия этого пакета на телефоне и встанет ли файл поверх; «Архитектуры» — подходит ли телефону;
// «Сборка» — только у отладочной или тестовой
@Composable
internal fun FilePropertiesApkSection(file: FileItem, openPage: (MftlrsPage) -> Unit) {
    val stateful = rememberMftlrsLoad("apk", file.contentVersion) {
        readFileContent(file.path, isOpenedBySystem = true) { runInterruptible { readApkInfo(file.path) } }
    }

    FilePropertiesStatefulItems(stateful) { apkInfo ->
        val packageInfo = apkInfo.packageInfo
        FilePropertyItem(stringResource(R.string.file_properties_apk_label), apkInfo.label, copyText = apkInfo.label)
        FilePropertyItem(
            stringResource(R.string.file_properties_apk_package_name),
            packageInfo.packageName,
            copyText = packageInfo.packageName,
        )
        FilePropertyItem(
            stringResource(R.string.file_properties_apk_version),
            versionText(packageInfo.versionName, packageInfo.longVersionCode),
            copyText = packageInfo.versionName, // без кода версии: его ищут редко
        )
        InstalledItem(apkInfo)
        val applicationInfo = packageInfo.applicationInfo!!
        FilePropertyItem( // «от 11 (API 30), целевая 15 (API 35)»
            stringResource(R.string.file_properties_apk_android),
            stringResource(
                R.string.file_properties_apk_android_format,
                sdkVersionName(applicationInfo.minSdkVersion),
                applicationInfo.minSdkVersion,
                sdkVersionName(applicationInfo.targetSdkVersion),
                applicationInfo.targetSdkVersion,
            ),
        )
        AbisItem(apkInfo.abis)
        filePropertyParts(
            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                stringResource(R.string.file_properties_apk_build_debuggable)
            } else {
                null
            },
            if (applicationInfo.flags and ApplicationInfo.FLAG_TEST_ONLY != 0) {
                stringResource(R.string.file_properties_apk_build_test_only)
            } else {
                null
            },
        )?.let { FilePropertyItem(stringResource(R.string.file_properties_apk_build), it) }
        val permissionNames = packageInfo.requestedPermissions.orEmpty().toList()
        FilePropertyItem(
            stringResource(R.string.file_properties_apk_requested_permissions),
            if (permissionNames.isEmpty()) {
                stringResource(R.string.file_properties_apk_requested_permissions_zero)
            } else {
                pluralStringResource(
                    R.plurals.file_properties_apk_requested_permissions_positive_format,
                    permissionNames.size,
                    permissionNames.size,
                )
            },
            onClick = if (permissionNames.isEmpty()) {
                null
            } else {
                { openPage(PermissionListPage(file.path, permissionNames.size)) }
            },
        )
        if (apkInfo.signingCertificateDigests.isNotEmpty()) {
            val digests = apkInfo.signingCertificateDigests.joinToString("\n")
            FilePropertyItem(
                stringResource(R.string.file_properties_apk_signature_digests),
                digests,
                copyText = digests,
                isMonospace = true,
            )
        } else {
            FilePropertyItem(
                stringResource(R.string.file_properties_apk_signature_digests),
                stringResource(R.string.file_properties_apk_signature_digests_empty),
            )
        }
        if (apkInfo.pastSigningCertificateDigests.isNotEmpty()) {
            val digests = apkInfo.pastSigningCertificateDigests.joinToString("\n")
            FilePropertyItem(
                stringResource(R.string.file_properties_apk_past_signature_digests),
                digests,
                copyText = digests,
                isMonospace = true,
            )
        }
    }
}

// «Установлено: 3.11.3 (125)», под ней — новее ли файл; встать поверх не может (старее или другая подпись) — цветом
// ошибки
@Composable
private fun InstalledItem(apkInfo: ApkInfo) {
    val installed = apkInfo.installedPackage
    if (installed == null) {
        FilePropertyItem(
            stringResource(R.string.file_properties_apk_installed),
            stringResource(R.string.file_properties_apk_installed_none),
        )
        return
    }

    val comparison = compareApkVersion(apkInfo.packageInfo.longVersionCode, installed.longVersionCode)
    val isSignatureCompatible = isApkSignatureCompatible(
        apkInfo.signingCertificateDigests,
        apkInfo.pastSigningCertificateDigests,
        installed.signingCertificateDigests,
    )
    FilePropertyItem(
        label = stringResource(R.string.file_properties_apk_installed),
        text = versionText(installed.versionName, installed.longVersionCode),
        supportingText = when (comparison) {
            ApkVersionComparison.NEWER -> stringResource(R.string.file_properties_apk_installed_newer)
            ApkVersionComparison.SAME -> stringResource(R.string.file_properties_apk_installed_same)
            ApkVersionComparison.OLDER -> null
        },
        errorText = when {
            !isSignatureCompatible -> stringResource(R.string.file_properties_apk_installed_signature_mismatch)
            comparison == ApkVersionComparison.OLDER -> stringResource(R.string.file_properties_apk_installed_older)
            else -> null
        },
    )
}

// «arm64-v8a, armeabi-v7a», под ней — подходит ли телефону; без нативного кода — «Любая»
@Composable
private fun AbisItem(abis: List<String>) {
    if (abis.isEmpty()) {
        FilePropertyItem(
            stringResource(R.string.file_properties_apk_abis),
            stringResource(R.string.file_properties_apk_abis_any),
        )
        return
    }

    val isSupported = isAbiSupported(abis, Build.SUPPORTED_ABIS.toList())
    FilePropertyItem(
        label = stringResource(R.string.file_properties_apk_abis),
        text = abis.joinToString(stringResource(R.string.file_list_subtitle_separator)),
        supportingText = if (isSupported) stringResource(R.string.file_properties_apk_abis_supported) else null,
        errorText = if (isSupported) null else stringResource(R.string.file_properties_apk_abis_unsupported),
    )
}

@Composable
private fun versionText(versionName: String?, versionCode: Long): String =
    stringResource(R.string.file_properties_apk_version_format, versionName.toString(), versionCode)

// Номер версии Android по уровню API: «11», «12L»; неизвестный — «?»
@Composable
private fun sdkVersionName(sdkVersion: Int): String {
    val names = stringArrayResource(R.array.file_properites_apk_sdk_version_names)
    return names[sdkVersion.coerceIn(names.indices)]
}
