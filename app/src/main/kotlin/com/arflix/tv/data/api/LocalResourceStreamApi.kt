package com.arflix.tv.data.api

import com.arflix.tv.core.plugin.LocalAddonProtocol
import com.google.gson.Gson
import java.io.IOException

/** A reserved virtual origin routes requests in-process, never through an HTTP server. */
internal class LocalResourceStreamApi(
    private val remote: StreamApi,
    private val execute: suspend (String, String) -> String
) : StreamApi by remote {
    private val gson = Gson()
    private suspend fun <T> read(url: String, resource: String, type: Class<T>, fallback: suspend () -> T): T {
        if (!LocalAddonProtocol.isLocalUrl(url)) return fallback()
        val json = execute(url, resource)
        return gson.fromJson(json, type) ?: throw IOException("Invalid local addon response")
    }
    override suspend fun getAddonCatalog(url: String): StremioCatalogResponse =
        read(url, "catalog", StremioCatalogResponse::class.java) { remote.getAddonCatalog(url) }
    override suspend fun getAddonMeta(url: String): StremioMetaResponse =
        read(url, "meta", StremioMetaResponse::class.java) { remote.getAddonMeta(url) }
    override suspend fun getAddonStreams(url: String): StremioStreamResponse =
        read(url, "stream", StremioStreamResponse::class.java) { remote.getAddonStreams(url) }
    override suspend fun getAddonManifest(url: String): StremioManifestResponse {
        if (LocalAddonProtocol.isLocalUrl(url)) throw IOException("Local manifests are imported from files")
        return remote.getAddonManifest(url)
    }
}
