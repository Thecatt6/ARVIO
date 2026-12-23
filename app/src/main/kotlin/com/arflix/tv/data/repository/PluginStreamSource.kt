package com.arflix.tv.data.repository

import com.arflix.tv.data.model.ProxyHeaders
import com.arflix.tv.data.model.StreamBehaviorHints
import com.arflix.tv.data.model.StreamSource
import com.arflix.tv.domain.model.LocalScraperResult

private val PLUGIN_SEEDERS_PATTERN = Regex("""(?i)(?:👤|🌱|⬆\uFE0F?|\bseed(?:er)?s?\s*[:=]?\s*\d|(?<![A-Za-z])S\s*[:=]\s*\d)""")
private val PLUGIN_LEECHERS_PATTERN = Regex("""(?i)(?:⬇\uFE0F?|\bleech(?:er)?s?\s*[:=]?\s*\d|(?<![A-Za-z])L\s*[:=]\s*\d)""")

private fun buildPluginStreamDescription(
    rawDescription: String?,
    title: String,
    name: String?,
    seeders: Int?,
    peers: Int?
): String? {
    val cleanDescription = rawDescription?.trim()?.takeIf { it.isNotEmpty() }
    val existingText = listOfNotNull(cleanDescription, title, name).joinToString(" ")
    val swarmParts = buildList {
        seeders?.takeIf { it >= 0 && !PLUGIN_SEEDERS_PATTERN.containsMatchIn(existingText) }?.let {
            add("Seeders: $it")
        }
        peers?.takeIf { it >= 0 && !PLUGIN_LEECHERS_PATTERN.containsMatchIn(existingText) }?.let {
            add("Leechers: $it")
        }
    }
    if (swarmParts.isEmpty()) return cleanDescription
    val swarmText = swarmParts.joinToString(" · ")
    return if (cleanDescription != null) "$cleanDescription\n$swarmText" else swarmText
}

internal fun LocalScraperResult.toStreamSource(): StreamSource {
    val cleanUrl = url.trim().takeIf { it.isNotEmpty() }
    val cleanInfoHash = TorrentIds.normalizeBtihHash(infoHash) ?: TorrentIds.btihFromMagnet(cleanUrl)
    val cleanSources = TorrentIds.extractTrackers(sources)
    val cleanFilename = filename?.trim()?.takeIf { it.isNotEmpty() }
    val requestHeaders = headers?.takeIf { it.isNotEmpty() }
    val normalizedLanguage = language?.trim()?.takeIf { it.isNotEmpty() }
    val behaviorHints = if (requestHeaders != null || normalizedLanguage != null || cleanFilename != null) {
        StreamBehaviorHints(
            notWebReady = false,
            proxyHeaders = requestHeaders?.let { ProxyHeaders(request = it) },
            filename = cleanFilename,
            language = normalizedLanguage
        )
    } else {
        null
    }
    return StreamSource(
        source = title,
        addonName = provider ?: name ?: "Plugin",
        addonId = "plugin_${provider?.lowercase()?.replace(" ", "_") ?: "unknown"}",
        quality = quality ?: "Unknown",
        size = size ?: "",
        url = cleanUrl,
        infoHash = cleanInfoHash,
        fileIdx = fileIdx?.takeIf { it >= 0 },
        behaviorHints = behaviorHints,
        sources = cleanSources,
        description = buildPluginStreamDescription(description, title, name, seeders, peers)
    )
}
