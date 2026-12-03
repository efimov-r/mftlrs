/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.apk

// Можно ли поставить APK на этот телефон: сравнение с установленным приложением и архитектуры нативного кода. Без
// Android — проверяется unit-тестами

// Версия в файле относительно установленной
internal enum class ApkVersionComparison { NEWER, SAME, OLDER }

internal fun compareApkVersion(fileVersionCode: Long, installedVersionCode: Long): ApkVersionComparison =
    when {
        fileVersionCode > installedVersionCode -> ApkVersionComparison.NEWER
        fileVersionCode == installedVersionCode -> ApkVersionComparison.SAME
        else -> ApkVersionComparison.OLDER
    }

// Поверх установленного ставится, если ключ тот же или ключ установленного есть среди прошлых ключей файла (ключ
// сменили, APK Signature Scheme v3). Отпечатки — как у строки «Подписи». Файл без подписи не ставится вовсе; у
// установленного подпись не прочиталась — не судим
internal fun isApkSignatureCompatible(
    fileDigests: List<String>,
    filePastDigests: List<String>,
    installedDigests: List<String>,
): Boolean {
    if (fileDigests.isEmpty()) return false
    if (installedDigests.isEmpty()) return true
    return fileDigests.toSet() == installedDigests.toSet() || filePastDigests.containsAll(installedDigests)
}

// Архитектуры по записям «lib/<abi>/<файл>»: от частых к редким, неизвестные — в конце по имени
internal fun apkAbis(entryNames: Sequence<String>): List<String> =
    entryNames
        .mapNotNull { name ->
            val parts = name.split('/')
            if (parts.size >= 3 && parts[0] == "lib" && parts[1].isNotEmpty() && parts.last().isNotEmpty()) {
                parts[1]
            } else {
                null
            }
        }
        .distinct()
        .sortedWith(compareBy({ ABI_ORDER.indexOf(it).let { index -> if (index == -1) Int.MAX_VALUE else index } }, { it }))
        .toList()

// Без нативного кода ставится на любую архитектуру
internal fun isAbiSupported(apkAbis: List<String>, deviceAbis: List<String>): Boolean =
    apkAbis.isEmpty() || apkAbis.any { it in deviceAbis }

private val ABI_ORDER = listOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86", "riscv64", "mips64", "mips")
