/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.webdav.client

import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.DavResourceAccessor
import at.bitfire.dav4jvm.QuotedStringUtils
import at.bitfire.dav4jvm.ResponseCallback
import at.bitfire.dav4jvm.exception.DavException
import at.bitfire.dav4jvm.exception.HttpException
import me.zhanghai.android.files.provider.common.DelegateOutputStream
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.Pipe
import okio.buffer
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

@Throws(DavException::class, IOException::class)
fun DavResource.getCompat(accept: String, headers: Headers?): InputStream =
    get(accept, headers).also { checkStatus(it) }.body!!.byteStream()

@Throws(DavException::class, IOException::class)
fun DavResource.getRangeCompat(
    accept: String,
    offset: Long,
    size: Int,
    headers: Headers?
): InputStream =
    followRedirects {
        val request = Request.Builder().get().url(location)
        if (headers != null) {
            request.headers(headers)
        }
        request.header("Accept", accept)
        val lastIndex = offset + size - 1
        request.header("Range", "bytes=$offset-$lastIndex")
        httpClient.newCall(request.build()).execute()
    }
        .also {
            checkStatus(it)
            if (it.code != HttpURLConnection.HTTP_PARTIAL) {
                throw HttpException(it)
            }
        }
        .body!!.byteStream()

// This doesn't follow redirects since the request body is one-shot anyway.
@Throws(DavException::class, IOException::class)
fun DavResource.putCompat(
    ifETag: String? = null,
    ifScheduleTag: String? = null,
    ifNoneMatch: Boolean = false,
    headers: Map<String, String> = emptyMap(),
): OutputStream {
    val pipe = Pipe(DEFAULT_BUFFER_SIZE.toLong())
    val body = object : RequestBody() {
        override fun contentType(): MediaType? = null
        override fun isOneShot() = true
        override fun writeTo(sink: BufferedSink) {
            sink.writeAll(pipe.source)
        }
    }
    val builder = Request.Builder().put(body).url(location)
    if (ifETag != null) {
        // only overwrite specific version
        builder.header("If-Match", QuotedStringUtils.asQuotedString(ifETag))
    }
    if (ifScheduleTag != null) {
        // only overwrite specific version
        builder.header("If-Schedule-Tag-Match", QuotedStringUtils.asQuotedString(ifScheduleTag))
    }
    if (ifNoneMatch) {
        // don't overwrite anything existing
        builder.header("If-None-Match", "*")
    }
    // Add custom headers
    for ((key, value) in headers) {
        builder.header(key, value)
    }
    val exceptionRef = AtomicReference<IOException>()
    var responseRef: Response? = null
    val callbackLatch = CountDownLatch(1)
    val call = httpClient.newCall(builder.build())
    call.enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                exceptionRef.set(e)
                // Wakes up a write waiting for the request to read the pipe, which nobody would do anymore.
                pipe.cancel()
                callbackLatch.countDown()
            }

            override fun onResponse(call: Call, response: Response) {
                responseRef = response
                callbackLatch.countDown()
            }
        }
    )
    return object : DelegateOutputStream(pipe.sink.buffer().outputStream()) {
        private var isFailed = false
        private var isClosed = false

        override fun write(b: Int) {
            failOnRequestError { super.write(b) }
        }

        override fun write(b: ByteArray) {
            failOnRequestError { super.write(b) }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            failOnRequestError { super.write(b, off, len) }
        }

        override fun flush() {
            failOnRequestError { super.flush() }
        }

        override fun close() {
            // The response can be checked only once, its body is closed then. A copy that failed on close closes the
            // stream again, and that must not replace the error with another one.
            if (isClosed) {
                return
            }
            isClosed = true
            if (isFailed || Thread.currentThread().isInterrupted) {
                // Before the abort, which fails the request too.
                val exception = exceptionRef.get()
                abort()
                exception?.let { throw it.toWriteException() }
                if (isFailed) {
                    throw IOException("Upload failed")
                }
                throw InterruptedIOException()
            }
            try {
                failOnRequestError { super.close() }
            } catch (e: IOException) {
                abort()
                throw e
            }
            try {
                callbackLatch.await()
            } catch (e: InterruptedException) {
                abort()
                Thread.currentThread().interrupt()
                throw InterruptedIOException().apply { initCause(e) }
            }
            exceptionRef.get()?.let { throw it.toWriteException() }
            responseRef!!.use { checkStatus(it) }
        }

        // A failed or cancelled copy: an incomplete body must not end like a complete one, or the server keeps the
        // truncated file.
        private fun abort() {
            call.cancel()
            pipe.cancel()
            Client.onUploadAborted(location)
        }

        private inline fun failOnRequestError(block: () -> Unit) {
            try {
                block()
            } catch (e: IOException) {
                isFailed = true
                // The pipe was cancelled because the request failed: its error tells why.
                exceptionRef.get()?.let { throw it.toWriteException() }
                throw e
            }
        }
    }
}

// Thrown on the copying thread, so with a stack trace of its own; the cause from the request thread tells why.
private fun IOException.toWriteException(): IOException = IOException(message, this)

enum class PatchSupport {
    NONE,
    APACHE,
    SABRE
}

@Throws(DavException::class, IOException::class)
fun DavResource.getPatchSupport(): PatchSupport {
    lateinit var patchSupport: PatchSupport
    options { davCapabilities, response ->
        patchSupport = when {
            response.headers["Server"]?.contains("Apache") == true &&
                "<http://apache.org/dav/propset/fs/1>" in davCapabilities ->
                PatchSupport.APACHE

            "sabredav-partialupdate" in davCapabilities -> PatchSupport.SABRE
            else -> PatchSupport.NONE
        }
    }
    return patchSupport
}

// https://sabre.io/dav/http-patch/
@Throws(DavException::class, IOException::class)
fun DavResource.patchCompat(
    buffer: ByteBuffer,
    offset: Long,
    ifETag: String? = null,
    ifScheduleTag: String? = null,
    ifNoneMatch: Boolean = false,
    callback: ResponseCallback
) {
    followRedirects {
        val builder = Request.Builder()
            .patch(buffer.toRequestBody("application/x-sabredav-partialupdate".toMediaType()))
            .url(location)
        val lastIndex = offset + buffer.remaining() - 1
        builder.header("X-Update-Range", "bytes=$offset-$lastIndex")
        if (ifETag != null) {
            // only overwrite specific version
            builder.header("If-Match", QuotedStringUtils.asQuotedString(ifETag))
        }
        if (ifScheduleTag != null) {
            // only overwrite specific version
            builder.header("If-Schedule-Tag-Match", QuotedStringUtils.asQuotedString(ifScheduleTag))
        }
        if (ifNoneMatch) {
            // don't overwrite anything existing
            builder.header("If-None-Match", "*")
        }
        httpClient.newCall(builder.build()).execute()
    }.use { response ->
        checkStatus(response)
        callback.onResponse(response)
    }
}

@Throws(DavException::class, IOException::class)
fun DavResource.putRangeCompat(
    buffer: ByteBuffer,
    offset: Long,
    ifETag: String? = null,
    ifScheduleTag: String? = null,
    ifNoneMatch: Boolean = false,
    callback: ResponseCallback
) {
    followRedirects {
        val builder = Request.Builder()
            .put(buffer.toRequestBody())
            .url(location)
        val lastIndex = offset + buffer.remaining() - 1
        builder.header("Range", "bytes=$offset-$lastIndex/*")
        if (ifETag != null) {
            // only overwrite specific version
            builder.header("If-Match", QuotedStringUtils.asQuotedString(ifETag))
        }
        if (ifScheduleTag != null) {
            // only overwrite specific version
            builder.header("If-Schedule-Tag-Match", QuotedStringUtils.asQuotedString(ifScheduleTag))
        }
        if (ifNoneMatch) {
            // don't overwrite anything existing
            builder.header("If-None-Match", "*")
        }
        httpClient.newCall(builder.build()).execute()
    }.use { response ->
        checkStatus(response)
        callback.onResponse(response)
    }
}

@Throws(HttpException::class)
private fun DavResource.checkStatus(response: Response) {
    DavResourceAccessor.checkStatus(this, response)
}

private fun DavResource.followRedirects(sendRequest: () -> Response): Response =
    DavResourceAccessor.followRedirects(this, sendRequest)

private fun ByteBuffer.toRequestBody(contentType: MediaType? = null): RequestBody {
    val contentLength = remaining().toLong()
    mark()
    return object : RequestBody() {
        override fun contentType() = contentType

        override fun contentLength(): Long = contentLength

        override fun writeTo(sink: BufferedSink) {
            reset()
            sink.write(this@toRequestBody)
        }
    }
}
