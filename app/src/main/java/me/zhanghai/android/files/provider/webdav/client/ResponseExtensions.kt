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
import at.bitfire.dav4jvm.property.webdav.ResourceType
import java.time.Instant

val Response.creationTime: Instant?
    get() = this[CreationDate::class.java]?.creationDate?.let { HttpUtils.parseDate(it) }

val Response.isDirectory: Boolean
    get() = this[ResourceType::class.java]?.types?.contains(ResourceType.COLLECTION) == true

// A successful response with a resource type that isn't a collection; no resource type (a server that doesn't tell) —
// not a file.
val Response.isFile: Boolean
    get() = isSuccess() && this[ResourceType::class.java]?.let { ResourceType.COLLECTION !in it.types } == true

val Response.isSymbolicLink: Boolean
    get() = newLocation != null

val Response.lastModifiedTime: Instant?
    get() = this[GetLastModified::class.java]?.lastModified

val Response.size: Long
    get() = this[GetContentLength::class.java]?.contentLength ?: 0
