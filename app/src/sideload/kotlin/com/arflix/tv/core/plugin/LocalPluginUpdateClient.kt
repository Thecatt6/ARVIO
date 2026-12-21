package com.arflix.tv.core.plugin

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** No redirect, proxy, cookies, or private-network access for signed update downloads. */
internal class LocalPluginUpdateClient {
    private val http = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .proxy(java.net.Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty() || addresses.any { !isPublicProviderAddress(it) })
                    throw UnknownHostException("Non-public update address")
                return addresses
            }
        }).callTimeout(20, TimeUnit.SECONDS).build()

    fun fetch(raw: String, limit: Int): ByteArray {
        val url = LocalPluginUpdateProtocol.url(raw)
        http.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            require(response.isSuccessful) { "Update download failed" }
            val body = response.body ?: error("Missing update response")
            require(body.contentLength() <= limit) { "Update too large" }
            return body.byteStream().use { LocalPluginPackage.readBounded(it, limit) }
        }
    }
}
