package com.arflix.tv.ui.screens.details

import com.arflix.tv.data.model.StreamBehaviorHints
import com.arflix.tv.data.model.StreamSource
import com.arflix.tv.ui.screens.player.eligiblePlayerAutoplayStreams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPlaySourcePlannerTest {
    @Test
    fun `best autoplay prefers 4k over small 720p even when sizeBytes hint is wrong`() {
        val small720 = stream(
            source = "Movie 720p WEB-DL",
            quality = "720p",
            size = "780 MB",
            sizeBytes = 100L * 1024L * 1024L * 1024L
        )
        val large4k = stream(
            source = "Movie 2160p 4K WEB-DL",
            quality = "Unknown",
            size = "18.4 GB",
            sizeBytes = 1L
        )

        val selected = bestAutoPlayStream(listOf(small720, large4k), minQualityScore = 0)

        assertEquals(large4k, selected)
    }

    @Test
    fun `best autoplay uses visible size string between same quality sources`() {
        val smaller4k = stream(source = "Movie 2160p", quality = "4K", size = "8 GB")
        val bigger4k = stream(source = "Movie 2160p REMUX", quality = "4K", size = "52 GB")

        val selected = bestAutoPlayStream(listOf(smaller4k, bigger4k), minQualityScore = 0)

        assertEquals(bigger4k, selected)
    }

    @Test
    fun `top-tier 4k source plays after a brief settle without waiting on slow addons`() {
        val top = stream(source = "Movie 2160p REMUX", quality = "4K", size = "52 GB")

        // Still settling: hold briefly so a bigger 4K can arrive, even while addons load.
        assertTrue(
            shouldWaitForAutoPlaySources(
                isLoadingStreams = true,
                selectedStream = top,
                elapsedMs = AUTOPLAY_TOP_TIER_SETTLE_MS - 1
            )
        )
        // Past the settle window: play the 4K now; do not wait on slow addons.
        assertFalse(
            shouldWaitForAutoPlaySources(
                isLoadingStreams = true,
                selectedStream = top,
                elapsedMs = AUTOPLAY_TOP_TIER_SETTLE_MS
            )
        )
    }

    @Test
    fun `sub-4k candidate waits for all addons then plays the best`() {
        val weak = stream(source = "Movie 720p WEB-DL", quality = "720p", size = "780 MB")

        // Addons still loading → keep collecting in case a better source arrives.
        assertTrue(
            shouldWaitForAutoPlaySources(
                isLoadingStreams = true,
                selectedStream = weak,
                elapsedMs = 100
            )
        )
        // All addons reported → play the best found now, don't dawdle.
        assertFalse(
            shouldWaitForAutoPlaySources(
                isLoadingStreams = false,
                selectedStream = weak,
                elapsedMs = 100
            )
        )
    }

    @Test
    fun `autoplay never waits past the 2s ceiling`() {
        val weak = stream(source = "Movie 720p WEB-DL", quality = "720p", size = "780 MB")

        assertFalse(
            shouldWaitForAutoPlaySources(
                isLoadingStreams = true,
                selectedStream = weak,
                elapsedMs = AUTOPLAY_MAX_WAIT_MS
            )
        )
    }

    @Test
    fun `autoplay waits for the first source while addons load, then gives up at ceiling`() {
        assertTrue(
            shouldWaitForAutoPlaySources(isLoadingStreams = true, selectedStream = null, elapsedMs = 100)
        )
        assertFalse(
            shouldWaitForAutoPlaySources(isLoadingStreams = false, selectedStream = null, elapsedMs = 100)
        )
    }

    @Test
    fun `best autoplay accepts a notWebReady 4k over a webReady 1080p`() {
        val webReady1080 = stream(
            source = "Movie 1080p WEB-DL",
            quality = "1080p",
            size = "4 GB",
            notWebReady = false
        )
        val notWebReady4k = stream(
            source = "Movie 2160p MKV",
            quality = "4K",
            size = "20 GB",
            notWebReady = true
        )

        val selected = bestAutoPlayStream(listOf(webReady1080, notWebReady4k), minQualityScore = 0)

        assertEquals(notWebReady4k, selected)
    }

    private fun stream(
        source: String,
        quality: String,
        size: String,
        sizeBytes: Long? = null,
        cached: Boolean = true,
        notWebReady: Boolean = false
    ) = StreamSource(
        source = source,
        addonName = "Torrentio",
        addonId = "torrentio",
        quality = quality,
        size = size,
        sizeBytes = sizeBytes,
        url = "https://example.com/${source.hashCode()}",
        behaviorHints = StreamBehaviorHints(cached = cached, notWebReady = notWebReady)
    )

    // ── Stalker VOD placeholder URLs ──────────────────────────────────────

    @Test
    fun `a stalker vod placeholder counts as an autoplayable source`() {
        // Reported on device: the source list showed the Stalker match and it
        // played when picked by hand, but pressing play reported "no source
        // matches this filter" - autoplay required an http url and the portal
        // only issues one once playback resolves the placeholder.
        val stalker = StreamSource(
            source = "LEGO Star Wars: The Mandalorian",
            addonName = "IPTV VOD",
            addonId = "iptv_stalker_vod",
            quality = "VOD",
            size = "",
            url = "stalker_vod://stalker1/%2Fmedia%2F1.mpg"
        )

        assertTrue(isAutoPlayableStream(stalker))
        assertEquals(listOf(stalker), eligiblePlayerAutoplayStreams(listOf(stalker), minimumQuality = 0))
    }

    @Test
    fun `unresolvable urls stay out of autoplay`() {
        val magnet = StreamSource(
            source = "Movie 1080p",
            addonName = "Torrentio",
            addonId = "torrentio",
            quality = "1080p",
            size = "2 GB",
            url = "magnet:?xt=urn:btih:abc"
        )

        assertFalse(isAutoPlayableStream(magnet))
    }

    @Test
    fun `sources a debrid service is still downloading are never picked automatically`() {
        val uncached = StreamSource(
            source = "Movie 2160p",
            addonName = "AIOStreams",
            addonId = "aiostreams",
            quality = "4K",
            size = "20 GB",
            url = "https://aiostreams.example/api/v1/debrid/playback/abc",
            rawLabel = "[RD⏳] AIOStreams 2160p"
        )
        val cached = uncached.copy(rawLabel = "[RD⚡] AIOStreams 1080p", quality = "1080p", size = "8 GB")

        assertTrue(isAwaitingDebridDownload(uncached))
        assertFalse(isAwaitingDebridDownload(cached))
        assertFalse(matchesAutoplayLimits(uncached, minimumQuality = 0, limits = com.arflix.tv.data.model.AutoplayLimits()))
        assertEquals(cached, bestAutoPlayStream(listOf(uncached, cached), minQualityScore = 0))
        assertEquals(listOf(cached), eligiblePlayerAutoplayStreams(listOf(uncached, cached), minimumQuality = 0))
    }

    @Test
    fun `quality rank orders plugin resolutions and reads rawLabel and underscore tokens`() {
        val auto = stream(source = "Auto stream", quality = "Auto", size = "")
        val s240 = stream(source = "Movie 240p", quality = "240p", size = "")
        val s360 = stream(source = "Movie 360p", quality = "360p", size = "")
        val s480 = stream(source = "Movie 480p", quality = "480p", size = "")
        val s720 = stream(source = "Movie 720p", quality = "720p", size = "")
        val s1080 = stream(source = "Movie_FHD_WEB", quality = "Auto", size = "")
        val s1440 = stream(source = "Movie_1440p_WEB", quality = "1440p", size = "")
        val s4kRaw = stream(source = "Generic provider", quality = "Auto", size = "").copy(
            rawLabel = "Plugin Movie_4K_HDR"
        )
        val s8k = stream(source = "Movie 4320p", quality = "8K", size = "")

        assertEquals(QUALITY_RANK_UNKNOWN, qualityRankForAutoPlay(auto))
        assertEquals(QUALITY_RANK_240P, qualityRankForAutoPlay(s240))
        assertEquals(QUALITY_RANK_360P, qualityRankForAutoPlay(s360))
        assertEquals(QUALITY_RANK_480P, qualityRankForAutoPlay(s480))
        assertEquals(QUALITY_RANK_720P, qualityRankForAutoPlay(s720))
        assertEquals(QUALITY_RANK_1080P, qualityRankForAutoPlay(s1080))
        assertEquals(QUALITY_RANK_1440P, qualityRankForAutoPlay(s1440))
        assertEquals(QUALITY_RANK_4K, qualityRankForAutoPlay(s4kRaw))
        assertEquals(QUALITY_RANK_8K, qualityRankForAutoPlay(s8k))

        assertEquals(s1440, bestAutoPlayStream(listOf(s1080, s1440, s720), minQualityScore = 0))
        assertEquals(s4kRaw, bestAutoPlayStream(listOf(s1080, s1440, s4kRaw), minQualityScore = 0))
        assertEquals(s8k, bestAutoPlayStream(listOf(s4kRaw, s8k), minQualityScore = 0))
        assertEquals(s360, bestAutoPlayStream(listOf(auto, s240, s360), minQualityScore = 0))
    }

    @Test
    fun `matchesAutoplayLimits enforces cap against 1440p streams`() {
        val s1440 = stream(source = "Movie QHD", quality = "1440p", size = "6 GB")
        val cap1080 = com.arflix.tv.data.model.AutoplayLimits(maximumQuality = "1080p")
        val cap4k = com.arflix.tv.data.model.AutoplayLimits(maximumQuality = "4K")

        assertFalse(matchesAutoplayLimits(s1440, minimumQuality = 0, limits = cap1080))
        assertTrue(matchesAutoplayLimits(s1440, minimumQuality = 3, limits = cap4k))
    }

    @Test
    fun `player autoplay waits for higher quality up to 8s and settles briefly after 4k`() {
        val s1080 = stream(source = "Movie 1080p", quality = "1080p", size = "4 GB")
        val s4k = stream(source = "Movie 2160p", quality = "4K", size = "20 GB")

        assertEquals(
            PLAYER_AUTOPLAY_MAX_WAIT_MS - 1_500L,
            remainingAutoplayWaitMs(searchActive = true, selectedStream = s1080, elapsedMs = 1_500L)
        )
        assertTrue(
            shouldWaitForHighestQualityAutoPlay(searchActive = true, selectedStream = s1080, elapsedMs = 7_999L)
        )
        assertFalse(
            shouldWaitForHighestQualityAutoPlay(searchActive = true, selectedStream = s1080, elapsedMs = PLAYER_AUTOPLAY_MAX_WAIT_MS)
        )
        assertEquals(
            PLAYER_AUTOPLAY_TOP_TIER_SETTLE_MS,
            remainingAutoplayWaitMs(
                searchActive = true,
                selectedStream = s4k,
                elapsedMs = 2_000L,
                topTierFirstSeenElapsedMs = 2_000L
            )
        )
        assertEquals(
            0L,
            remainingAutoplayWaitMs(
                searchActive = true,
                selectedStream = s4k,
                elapsedMs = 2_000L + PLAYER_AUTOPLAY_TOP_TIER_SETTLE_MS,
                topTierFirstSeenElapsedMs = 2_000L
            )
        )
        assertEquals(
            500L,
            remainingAutoplayWaitMs(
                searchActive = true,
                selectedStream = s4k,
                elapsedMs = PLAYER_AUTOPLAY_MAX_WAIT_MS - 500L,
                topTierFirstSeenElapsedMs = PLAYER_AUTOPLAY_MAX_WAIT_MS - 500L
            )
        )
        assertFalse(
            shouldWaitForHighestQualityAutoPlay(searchActive = false, selectedStream = s1080, elapsedMs = 100L)
        )
    }
}
