/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.webdav.client

import at.bitfire.dav4jvm.HttpUtils
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.property.webdav.CreationDate
import at.bitfire.dav4jvm.property.webdav.GetContentLength
import at.bitfire.dav4jvm.property.webdav.GetLastModified
import at.bitfire.dav4jvm.property.webdav.QuotaAvailableBytes
import at.bitfire.dav4jvm.property.webdav.QuotaUsedBytes
import at.bitfire.dav4jvm.property.webdav.ResourceType
import java.time.Instant
import me.zhanghai.android.files.provider.common.StorageSpace

val Response.creationTime: Instant?
    get() = this[CreationDate::class.java]?.creationDate?.let { HttpUtils.parseDate(it) }

val Response.isDirectory: Boolean
    get() = this[ResourceType::class.java]?.types?.contains(ResourceType.COLLECTION) == true

// A successful response with a resource type that isn't a collection; no resource type (a server that doesn't tell) —
// not a file.
val Response.isFile: Boolean
    get() = isSuccess() && this[ResourceType::class.java]?.let { ResourceType.COLLECTION !in it.types } == true

// Quota of RFC 4331 (mftlrs): free and used; unknown or negative (Nextcloud: -3 — unlimited) — null.
val Response.space: StorageSpace?
    get() {
        val available = this[QuotaAvailableBytes::class.java]?.quotaAvailableBytes?.takeIf { it >= 0 } ?: return null
        val used = this[QuotaUsedBytes::class.java]?.quotaUsedBytes?.takeIf { it >= 0 } ?: return null
        return StorageSpace(available + used, available)
    }

val Response.isSymbolicLink: Boolean
    get() = newLocation != null

val Response.lastModifiedTime: Instant?
    get() = this[GetLastModified::class.java]?.lastModified

val Response.size: Long
    get() = this[GetContentLength::class.java]?.contentLength ?: 0
