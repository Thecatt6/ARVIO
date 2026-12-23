package com.arflix.tv.data.repository

import com.arflix.tv.data.model.ProxyHeaders
import com.arflix.tv.data.model.StreamBehaviorHints
import com.arflix.tv.data.model.StreamSource
import com.arflix.tv.domain.model.LocalScraperResult

internal fun LocalScraperResult.toStreamSource(): StreamSource {
    val requestHeaders = headers?.takeIf { it.isNotEmpty() }
    val normalizedLanguage = language?.trim()?.takeIf { it.isNotEmpty() }
    val behaviorHints = if (requestHeaders != null || normalizedLanguage != null) {
        StreamBehaviorHints(
            notWebReady = false,
            proxyHeaders = requestHeaders?.let { ProxyHeaders(request = it) },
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
        url = url,
        infoHash = infoHash,
        behaviorHints = behaviorHints
    )
}
