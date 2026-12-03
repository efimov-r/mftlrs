/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.permission

import android.content.pm.ApplicationInfo
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.provider.linux.syscall.Syscall.endgrent
import me.zhanghai.android.files.provider.linux.syscall.Syscall.endpwent
import me.zhanghai.android.files.provider.linux.syscall.Syscall.getgrent
import me.zhanghai.android.files.provider.linux.syscall.Syscall.getpwent
import me.zhanghai.android.files.provider.linux.syscall.Syscall.setgrent
import me.zhanghai.android.files.provider.linux.syscall.Syscall.setpwent

/**
 * The Android users or groups, and the apps that run as them, sorted by ID. Was
 * PrincipalListLiveData, UserListLiveData and GroupListLiveData. Blocking, call on a background
 * thread; stops on interrupt, as loading app labels takes long.
 */
@Throws(Exception::class)
internal fun readPrincipals(type: PrincipalType): List<PrincipalItem> {
    val principals = when (type) {
        PrincipalType.OWNER -> readAndroidUsers()
        PrincipalType.GROUP -> readAndroidGroups()
    }
    val androidIds = principals.mapTo(mutableSetOf()) { it.id }
    val installedApplicationInfos = packageManager.getInstalledApplications(0)
    val uidApplicationInfoMap = mutableMapOf<Int, MutableList<ApplicationInfo>>()
    for (applicationInfo in installedApplicationInfos) {
        val uid = applicationInfo.uid
        if (uid in androidIds) {
            continue
        }
        uidApplicationInfoMap.getOrPut(uid) { mutableListOf() }.add(applicationInfo)
    }
    for ((uid, applicationInfos) in uidApplicationInfoMap) {
        if (Thread.interrupted()) {
            throw InterruptedException()
        }
        val name = when (type) {
            PrincipalType.OWNER -> getAppUserName(uid)
            PrincipalType.GROUP -> getAppGroupName(uid)
        }
        val principal = PrincipalItem(
            uid, name, applicationInfos,
            applicationInfos.map { it.loadLabel(packageManager).toString() }
        )
        principals.add(principal)
    }
    principals.sortBy { it.id }
    return principals
}

private fun readAndroidUsers(): MutableList<PrincipalItem> {
    val users = mutableListOf<PrincipalItem>()
    setpwent()
    try {
        while (true) {
            val passwd = getpwent() ?: break
            val user = PrincipalItem(
                passwd.pw_uid, passwd.pw_name?.toString(), emptyList(), emptyList()
            )
            users.add(user)
        }
    } finally {
        endpwent()
    }
    return users
}

private fun readAndroidGroups(): MutableList<PrincipalItem> {
    val groups = mutableListOf<PrincipalItem>()
    setgrent()
    try {
        while (true) {
            val structGroup = getgrent() ?: break
            val group = PrincipalItem(
                structGroup.gr_gid, structGroup.gr_name?.toString(), emptyList(), emptyList()
            )
            groups.add(group)
        }
    } finally {
        endgrent()
    }
    return groups
}

/*
 * @see https://android.googlesource.com/platform/bionic/+/android10-release/libc/bionic/grp_pwd.cpp
 *      print_app_name_from_uid()
 */
private fun getAppUserName(uid: Int): String {
    val userId = uid / AID_USER_OFFSET
    val appId = uid % AID_USER_OFFSET
    return when {
        appId > AID_ISOLATED_START -> "u${userId}_i${appId - AID_ISOLATED_START}"
        else -> "u${userId}_a${appId - AID_APP_START}"
    }
}

/*
 * @see https://android.googlesource.com/platform/bionic/+/android10-release/libc/bionic/grp_grd.cpp
 *      print_app_name_from_gid()
 */
private fun getAppGroupName(gid: Int): String {
    val userId = gid / AID_USER_OFFSET
    val appId = gid % AID_USER_OFFSET
    return when {
        appId > AID_ISOLATED_START -> "u${userId}_i${appId - AID_ISOLATED_START}"
        userId == 0 && appId in AID_SHARED_GID_START..AID_SHARED_GID_END ->
            "all_a${appId - AID_SHARED_GID_START}"
        appId in AID_CACHE_GID_START..AID_CACHE_GID_END ->
            "u${userId}_a${appId - AID_CACHE_GID_START}_cache"
        else -> "u${userId}_a${appId - AID_APP_START}"
    }
}

private const val AID_USER_OFFSET = 100000
private const val AID_APP_START = 10000
private const val AID_CACHE_GID_START = 20000
private const val AID_CACHE_GID_END = 29999
private const val AID_SHARED_GID_START = 50000
private const val AID_SHARED_GID_END = 59999
private const val AID_ISOLATED_START = 99000
