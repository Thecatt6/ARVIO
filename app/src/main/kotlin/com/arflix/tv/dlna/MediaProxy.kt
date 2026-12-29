package com.arflix.tv.dlna

import fi.iki.elonen.NanoHTTPD
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Streams an upstream media URL to a TV. Used both by the DLNA media resources and by the
 * cast proxy, so a source that needs request headers (Authorization, Referer, …) or a
 * loopback TorrServer URL can still play on the TV.
 */
internal object MediaProxy {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // Live streams never end: no read or call timeout.
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    fun response(
        url: String,
        headers: Map<String, String>,
        rangeHeader: String?,
        mimeType: String,
        headOnly: Boolean,
    ): NanoHTTPD.Response {
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) ->
            if (name.isNotBlank()) builder.addHeader(name, value)
        }
        if (headOnly) {
            builder.head()
        } else if (!rangeHeader.isNullOrBlank()) {
            builder.addHeader("Range", rangeHeader)
        }
        val response = client.newCall(builder.build()).execute()
        val body = response.body
        if (body == null) {
            response.close()
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.INTERNAL_ERROR, "text/plain", ""
            )
        }
        val length = body.contentLength()
        val status = when (response.code) {
            206 -> NanoHTTPD.Response.Status.PARTIAL_CONTENT
            200 -> NanoHTTPD.Response.Status.OK
            404 -> NanoHTTPD.Response.Status.NOT_FOUND
            in 400..599 -> NanoHTTPD.Response.Status.INTERNAL_ERROR
            else -> NanoHTTPD.Response.Status.OK
        }
        val stream = object : InputStream() {
            private val delegate = body.byteStream()
            override fun read(): Int = delegate.read()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                delegate.read(buffer, offset, length)
            override fun close() {
                delegate.close()
                response.close()
            }
        }
        val result = if (length >= 0) {
            NanoHTTPD.newFixedLengthResponse(status, mimeType, stream, length)
        } else {
            NanoHTTPD.newChunkedResponse(status, mimeType, stream)
        }
        result.addHeader("Accept-Ranges", "bytes")
        response.header("Content-Range")?.let { result.addHeader("Content-Range", it) }
        response.header("Content-Disposition")?.let { result.addHeader("Content-Disposition", it) }
        return result
    }
}
