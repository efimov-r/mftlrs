/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.document

import android.net.Uri
import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import java.io.IOException

val Path.documentUri: Uri
    @Throws(IOException::class)
    get() = resolveDocument { DocumentResolver.getDocumentUri(it) }

/** @see DocumentResolver.getDocumentUri */
@Throws(IOException::class)
fun Path.getDocumentUri(rememberedDocumentId: String?): Uri =
    resolveDocument { DocumentResolver.getDocumentUri(it, rememberedDocumentId) }

val Path.documentId: String
    @Throws(IOException::class)
    get() = resolveDocument { DocumentResolver.getDocumentId(it) }

@Throws(IOException::class)
private inline fun <T> Path.resolveDocument(block: (DocumentPath) -> T): T {
    this as? DocumentPath ?: throw ProviderMismatchException(toString())
    return try {
        block(this)
    } catch (e: ResolverException) {
        throw e.toFileSystemException(toString())
    }
}

val Path.documentTreeUri: Uri
    get() {
        this as? DocumentPath ?: throw ProviderMismatchException(toString())
        return treeUri
    }

fun Uri.createDocumentTreeRootPath(): Path =
    DocumentFileSystemProvider.getOrNewFileSystem(this).rootDirectory
