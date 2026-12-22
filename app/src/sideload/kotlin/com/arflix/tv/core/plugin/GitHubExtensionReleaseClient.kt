package com.arflix.tv.core.plugin

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Native HTTPS fetch with explicit GitHub CDN redirect allowlist and bounded responses. */
internal class GitHubExtensionReleaseClient {
    private val http = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .proxy(java.net.Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> =
                Dns.SYSTEM.lookup(hostname).also { addresses ->
                    if (addresses.isEmpty() || addresses.any { !isPublicProviderAddress(it) })
                        throw UnknownHostException("Non-public release address")
                }
        }).callTimeout(25, TimeUnit.SECONDS).build()

    fun manifest(): GitHubExtensionRelease.Manifest = GitHubExtensionRelease.parse(
        LocalPluginPackage.decode(fetch("manifest.json", GitHubExtensionRelease.MAX_MANIFEST_BYTES))
    )

    fun download(entry: GitHubExtensionRelease.Entry): ByteArray =
        fetch(entry.fileName, LocalPluginPackage.MAX_BYTES).also {
            GitHubExtensionRelease.verifyPackage(entry, it)
        }

    private fun fetch(file: String, limit: Int): ByteArray {
        var url = (GitHubExtensionRelease.BASE + file).toHttpUrl()
        repeat(5) {
            val request = Request.Builder().url(url).header("Cache-Control", "no-cache")
                .header("User-Agent", "ARVIO-Local").build()
            http.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    val next = response.header("Location")?.let(url::resolve) ?: error("Missing release redirect")
                    require(GitHubExtensionRelease.allowedRedirect(next)) { "Untrusted release redirect" }
                    url = next
                } else {
                    require(response.isSuccessful) { "GitHub release unavailable (HTTP ${response.code})" }
                    val body = response.body ?: error("Empty release response")
                    require(body.contentLength() <= limit) { "Release asset too large" }
                    return body.byteStream().use { LocalPluginPackage.readBounded(it, limit) }
                }
            }
        }
        error("Too many release redirects")
    }
}
