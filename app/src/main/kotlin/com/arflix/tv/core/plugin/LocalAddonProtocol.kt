package com.arflix.tv.core.plugin

import com.arflix.tv.data.model.*
import com.arflix.tv.domain.model.ScraperInfo
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.security.MessageDigest

/** Declarative, device-local Stremio-compatible resources. No HTTP listener or remote code loading. */
internal object LocalAddonProtocol {
    const val HOST = "arvio-local.invalid"
    private const val PREFIX = "local-js-"
    private val types = setOf("movie", "series")
    private val resources = setOf("catalog", "meta", "stream")
    private val safeName = Regex("[A-Za-z0-9._:-]{1,100}")

    fun read(code: String): AddonManifest? {
        val declarations = code.lineSequence().take(24).map(String::trim)
            .filter { it.startsWith("// @arvio-addon ") }.toList()
        if (declarations.isEmpty()) return null
        require(declarations.size == 1) { "Duplicate addon declaration" }
        val json = declarations.single().removePrefix("// @arvio-addon ")
        require(json.length <= 16_384)
        val obj = JsonParser.parseString(json).asJsonObject
        fun strings(key: String) = obj.getAsJsonArray(key).map { it.asString }.distinct()
        val id = obj.get("id").asString
        require(safeName.matches(id))
        val name = obj.get("name").asString
        require(name.isNotBlank() && name.length <= 100)
        val declaredTypes = strings("types")
        val declaredResources = strings("resources")
        require(declaredTypes.isNotEmpty() && declaredTypes.all { it in types })
        require(declaredResources.isNotEmpty() && declaredResources.all { it in resources })
        val prefixes = obj.getAsJsonArray("idPrefixes")?.map { it.asString }?.distinct().orEmpty()
        require(prefixes.size <= 16 && prefixes.all { safeName.matches(it) })
        val catalogs = obj.getAsJsonArray("catalogs")?.map { item ->
            val row = item.asJsonObject
            val rowId = row.get("id").asString
            val type = row.get("type").asString
            val title = row.get("name").asString
            require(safeName.matches(rowId) && type in declaredTypes && title.isNotBlank() && title.length <= 100)
            val extra = row.getAsJsonArray("extra")?.map { e ->
                val nameOfExtra = e.asString
                require(nameOfExtra in setOf("search", "skip"))
                AddonCatalogExtra(nameOfExtra)
            }.orEmpty().distinctBy { it.name }
            AddonCatalog(type, rowId, title, extra = extra)
        }.orEmpty()
        require(catalogs.size <= 32 && catalogs.distinctBy { it.type to it.id }.size == catalogs.size)
        require(catalogs.isEmpty() || "catalog" in declaredResources)
        require("meta" !in declaredResources || prefixes.isNotEmpty()) { "Metadata resource requires explicit ID prefixes" }
        return AddonManifest(id, name, "1.0.0", types = declaredTypes,
            resources = declaredResources.map { AddonResource(it, declaredTypes, if (it == "catalog") null else prefixes.takeIf { p -> p.isNotEmpty() }) },
            catalogs = catalogs, idPrefixes = prefixes.takeIf { it.isNotEmpty() })
    }

    fun instanceId(scraperId: String): String = PREFIX + MessageDigest.getInstance("SHA-256")
        .digest(scraperId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    fun isLocalId(id: String): Boolean = id.startsWith(PREFIX) && id.removePrefix(PREFIX).matches(Regex("[0-9a-f]{64}"))
    fun isLocalUrl(url: String?): Boolean = url?.toHttpUrlOrNull()?.host == HOST
    fun addon(scraper: ScraperInfo, enabled: Boolean): Addon? {
        val manifest = scraper.localAddonManifest ?: return null
        val id = instanceId(scraper.id)
        val base = "https://$HOST/$id"
        return Addon(id, manifest.name, scraper.version, scraper.description, true,
            isEnabled = enabled && scraper.enabled && scraper.manifestEnabled, type = AddonType.CUSTOM,
            url = "$base/manifest.json", transportUrl = base, manifest = manifest.copy(id = id, version = scraper.version),
            metadataUpdatedAt = 1L)
    }

    data class Request(val addonId: String, val resource: String, val type: String, val id: String, val extra: Map<String, String>)
    fun route(raw: String, resource: String): Request {
        val url = requireNotNull(raw.toHttpUrlOrNull())
        require(url.isHttps && url.host == HOST && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())
        val segments = url.pathSegments
        require(segments.size in 4..5 && isLocalId(segments[0]) && segments[1] == resource && resource in resources)
        val type = segments[2]
        require(type in types && segments.last().endsWith(".json"))
        val id = if (segments.size == 4) segments[3].removeSuffix(".json") else segments[3]
        require(id.isNotBlank() && id.length <= 512)
        val extra = linkedMapOf<String, String>()
        if (segments.size == 5) {
            require(resource == "catalog")
            // Split encoded extras before decoding, so a search containing & or = stays one value.
            url.encodedPathSegments.last().removeSuffix(".json").split('&').forEach { pair ->
                val parts = pair.split('=', limit = 2)
                require(parts.size == 2)
                extra[URLDecoder.decode(parts[0], "UTF-8")] = URLDecoder.decode(parts[1].replace("+", "%2B"), "UTF-8")
            }
        }
        if (resource == "catalog") url.queryParameterNames.forEach { key ->
            if (key in setOf("skip", "search")) url.queryParameter(key)?.let { extra.putIfAbsent(key, it) }
        }
        require(extra.keys.all { it in setOf("search", "skip") } && extra.values.all { it.length <= 512 })
        require(extra["skip"]?.toIntOrNull()?.let { it in 0..100_000 } ?: !extra.containsKey("skip"))
        return Request(segments[0], resource, type, id, extra)
    }
}
