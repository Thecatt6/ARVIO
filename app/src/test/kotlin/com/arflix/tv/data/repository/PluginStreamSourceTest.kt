package com.arflix.tv.data.repository

import com.arflix.tv.domain.model.LocalScraperResult
import com.arflix.tv.domain.model.LocalScraperSubtitle
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginStreamSourceTest {
    @Test
    fun preservesHeadersAndSubtitlesFromNativeExtension() {
        val stream = LocalScraperResult(
            title = "Sample 1080p",
            url = "https://example.test/video.m3u8",
            provider = "Test Provider",
            quality = "1080p",
            headers = mapOf("Referer" to "https://example.test/"),
            subtitles = listOf(LocalScraperSubtitle("https://example.test/sub.vtt", "it"))
        ).toStreamSource()
        assertEquals("plugin_test_provider", stream.addonId)
        assertEquals("1080p", stream.quality)
        assertEquals("https://example.test/", stream.behaviorHints?.proxyHeaders?.request?.get("Referer"))
        assertEquals("it", stream.subtitles.single().lang)
        assertEquals("https://example.test/sub.vtt", stream.subtitles.single().url)
    }
}
