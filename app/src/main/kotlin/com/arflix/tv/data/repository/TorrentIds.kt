package com.arflix.tv.data.repository

import com.arflix.tv.data.model.StreamSource
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Catalog items whose id *is* a torrent: a magnet URI, a bare btih hash (40 hex or 32
 * base32), "urn:btih:<hash>", or an addon prefix followed by one ("xxx:<hash>",
 * "torrent:magnet:?xt=..."). Such ids never match TMDB, so they are shown natively and
 * played straight through TorrServer when no installed addon answers for them.
 */
internal object TorrentIds {
    private val HASH = Regex("^([0-9a-fA-F]{40}|[A-Za-z2-7]{32})$")
    private val BTIH_IN_MAGNET = Regex("(?i)xt=urn:btih:([0-9a-z]{32,40})")
    private val PREFIXED_HASH = Regex("^[A-Za-z0-9_.\\-]{1,32}[:|/]((?:urn:)?(?:btih:)?([0-9a-fA-F]{40}|[A-Za-z2-7]{32}))$")
    private val MAGNET_TRACKER = Regex("(?i)[?&]tr=([^&]+)")

    /** Lowercase btih hash (40 hex or 32 base32) from a raw hash or "urn:btih:/btih:" value. */
    fun normalizeBtihHash(raw: String?): String? {
        val candidate = raw?.trim().orEmpty()
            .removePrefix("urn:btih:")
            .removePrefix("URN:BTIH:")
            .removePrefix("btih:")
            .removePrefix("BTIH:")
            .trim()
        return candidate.takeIf { HASH.matches(it) }?.lowercase()
    }

    /** Extracts a validated lowercase btih hash from a magnet URI, or null. */
    fun btihFromMagnet(magnet: String?): String? {
        val value = magnet?.trim().orEmpty()
        if (!value.startsWith("magnet:", ignoreCase = true)) return null
        val raw = BTIH_IN_MAGNET.find(value)?.groupValues?.getOrNull(1)
        return normalizeBtihHash(raw)
    }

    /** Normalizes Stremio-style "tracker:..." or raw HTTP(S)/UDP tracker URLs. */
    fun extractTrackers(sources: List<String>): List<String> = sources
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { entry ->
            if (entry.startsWith("tracker:", ignoreCase = true)) {
                entry.substring("tracker:".length).trim()
            } else {
                entry
            }
        }
        .filter {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true) ||
                it.startsWith("udp://", ignoreCase = true)
        }
        .distinct()

    /** Appends any missing tracker URLs from [sources] onto a magnet URI. */
    fun appendTrackersToMagnet(magnet: String, sources: List<String>): String {
        val trackers = extractTrackers(sources)
        if (trackers.isEmpty()) return magnet
        val existing = MAGNET_TRACKER.findAll(magnet)
            .mapNotNull { match ->
                val raw = match.groupValues.getOrNull(1) ?: return@mapNotNull null
                runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).lowercase()
            }
            .toMutableSet()
        val sb = StringBuilder(magnet)
        trackers.forEach { tracker ->
            if (existing.add(tracker.lowercase())) {
                sb.append(if ('?' in sb) "&tr=" else "?tr=")
                sb.append(URLEncoder.encode(tracker, "UTF-8"))
            }
        }
        return sb.toString()
    }

    /** True when [stream] requires P2P/TorrServer resolution (magnet, infoHash, bare hash, or .torrent). */
    fun isTorrentStream(stream: StreamSource): Boolean {
        val url = stream.url?.trim().orEmpty()
        if (url.startsWith("magnet:", ignoreCase = true)) return true
        if (url.isBlank() && !stream.infoHash.isNullOrBlank()) return true
        if (normalizeBtihHash(url) != null) return true
        return (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) &&
            url.substringBefore('?').endsWith(".torrent", ignoreCase = true)
    }

    /** The magnet link this id stands for, or null when it isn't a torrent id. */
    fun magnetFor(rawId: String?): String? {
        val id = rawId?.trim().orEmpty()
        if (id.isEmpty()) return null
        val decoded = if (id.contains("%3A", true) || id.contains("%3F", true)) {
            runCatching { URLDecoder.decode(id, "UTF-8") }.getOrDefault(id)
        } else id
        val magnetStart = decoded.indexOf("magnet:?", ignoreCase = true)
        if (magnetStart >= 0) {
            val magnet = decoded.substring(magnetStart)
            return magnet.takeIf { BTIH_IN_MAGNET.containsMatchIn(it) }
        }
        val bare = decoded.removePrefix("urn:btih:").removePrefix("btih:")
        if (HASH.matches(bare)) return "magnet:?xt=urn:btih:${bare.lowercase()}"
        PREFIXED_HASH.matchEntire(decoded)?.let { m ->
            return "magnet:?xt=urn:btih:${m.groupValues[2].lowercase()}"
        }
        return null
    }

    fun isTorrentId(rawId: String?): Boolean = magnetFor(rawId) != null

    /** True when the id is nothing but the torrent itself (no addon prefix to route by). */
    fun isPureTorrentId(rawId: String?): Boolean {
        val id = rawId?.trim().orEmpty()
        if (id.startsWith("magnet:", true)) return magnetFor(id) != null
        return HASH.matches(id.removePrefix("urn:btih:").removePrefix("btih:"))
    }

    /** One playable source for a torrent id; playback hands the magnet to TorrServer. */
    fun stream(rawId: String?, title: String = ""): StreamSource? {
        // No torrent sources while "P2P torrents" is off.
        if (!com.arflix.tv.p2p.P2pSettings.isEnabled) return null
        val magnet = magnetFor(rawId) ?: return null
        val hash = BTIH_IN_MAGNET.find(magnet)?.groupValues?.get(1)?.lowercase()
        val label = title.trim().ifBlank { "Torrent" }
        return StreamSource(
            source = label,
            addonName = "Torrent",
            addonId = "torrent-id",
            quality = "P2P",
            size = "",
            url = magnet,
            infoHash = hash?.takeIf { it.length == 40 },
            rawLabel = "P2P",
            addonTitle = label
        )
    }
}
