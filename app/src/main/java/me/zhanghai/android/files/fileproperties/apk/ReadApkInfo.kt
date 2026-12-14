/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.apk

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import java8.nio.file.Path
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.util.getPackageArchiveInfoCompat
import me.zhanghai.android.files.util.getPermissionInfoOrNull
import me.zhanghai.android.files.util.sha1Digest
import me.zhanghai.android.files.util.toHexString
import java.io.IOException
import java.util.zip.ZipFile

private val log = Logger("Properties")

// Blocking, call on a background thread.
@Throws(Exception::class)
fun readApkInfo(path: Path): ApkInfo {
    // We must always pass in PackageManager.GET_SIGNATURES for
    // PackageManager.getPackageArchiveInfo() to call
    // PackageParser.collectCertificates().
    @Suppress("DEPRECATION")
    val packageInfoFlags = (PackageManager.GET_PERMISSIONS
        or PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES)
    val (packageInfo, closeable) = packageManager.getPackageArchiveInfoCompat(path, packageInfoFlags)
    return closeable.use {
        val applicationInfo = packageInfo?.applicationInfo
            ?: throw IOException("ApplicationInfo is null")
        val label = applicationInfo.loadLabel(packageManager).toString()
        val (signingCertificateDigests, pastSigningCertificateDigests) =
            packageInfo.signingCertificateDigests
        // sourceDir is the archive file, or /proc/self/fd/N while the closeable is open.
        val abis = try {
            ZipFile(applicationInfo.sourceDir).use { zipFile ->
                apkAbis(zipFile.entries().asSequence().map { it.name })
            }
        } catch (e: IOException) {
            log.d(e) { "Не прочитаны ABI ${path.toLogString()}" }
            emptyList()
        }
        ApkInfo(
            packageInfo, label, signingCertificateDigests, pastSigningCertificateDigests, abis,
            getInstalledPackage(packageInfo.packageName)
        )
    }
}

// Requested permissions only: unlike readApkInfo(), doesn't collect the certificates, which reads
// the whole file. Blocking, call on a background thread.
@Throws(Exception::class)
fun readRequestedPermissions(path: Path): List<PermissionItem> {
    val (packageInfo, closeable) =
        packageManager.getPackageArchiveInfoCompat(path, PackageManager.GET_PERMISSIONS)
    val permissionNames = closeable.use {
        packageInfo ?: throw IOException("PackageInfo is null")
        packageInfo.requestedPermissions.orEmpty()
    }
    return permissionNames.map { name ->
        val permissionInfo = packageManager.getPermissionInfoOrNull(name, 0)
        val label = permissionInfo?.loadLabel(packageManager)?.toString()
            .takeIf { it != name }
        val description = permissionInfo?.loadDescription(packageManager)?.toString()
        PermissionItem(name, label, description)
    }
}

private fun getInstalledPackage(packageName: String): InstalledPackage? {
    val packageInfo = try {
        packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (e: PackageManager.NameNotFoundException) {
        return null
    }
    return InstalledPackage(
        packageInfo.versionName, packageInfo.longVersionCode,
        packageInfo.signingCertificateDigests.first
    )
}

// Current and past signing certificate SHA-1 digests.
private val PackageInfo.signingCertificateDigests: Pair<List<String>, List<String>>
    get() {
        // PackageInfo.signatures returns only the oldest certificate if there are past
        // certificates on P and above for compatibility.
        val signingInfo = signingInfo
        val signingCertificates = signingInfo?.apkContentsSigners ?: emptyArray()
        // SigningInfo.getSigningCertificateHistory() may return the current certificate if there
        // are no past certificates, and it also returns the current certificate.
        val pastSigningCertificates = if (signingInfo?.hasPastSigningCertificates() == true) {
            signingInfo.signingCertificateHistory?.toMutableList()
                ?.apply { removeAll(signingCertificates) }
        } else {
            null
        } ?: emptyList()
        return signingCertificates.toList().toDigests() to pastSigningCertificates.toDigests()
    }

private fun List<Signature>.toDigests(): List<String> =
    map { it.toByteArray().sha1Digest().toHexString() }
