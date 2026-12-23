package com.arflix.tv.ui.screens.player

import com.arflix.tv.data.model.StreamSource
import com.arflix.tv.data.repository.ProgressiveStreamResult
import com.arflix.tv.data.repository.TorrentIds
import com.arflix.tv.data.repository.toStreamSource
import com.arflix.tv.domain.model.LocalScraperResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerSourceDiscoveryTest {
    private fun stream(id: String, quality: String = "1080p") = StreamSource(
        source = id, addonName = id, addonId = id, quality = quality, size = "2 GB", url = "https://example.com/$id"
    )
    private fun result(streams: List<StreamSource> = emptyList(), final: Boolean = true) =
        ProgressiveStreamResult(streams, completedAddons = 1, totalAddons = 1, isFinal = final)

    @Test fun latePluginSourcesAreNotLostAfterAddonsFinish() = runTest {
        val plugin = stream("plugin")
        val emissions = mergePlayerSourceDiscovery(flowOf(result()), flow {
            delay(1_000)
            emit(listOf(plugin))
        }).toList()
        assertFalse(emissions.first().isFinal)
        assertEquals(listOf(plugin), emissions.last().streams)
        assertTrue(emissions.last().isFinal)
    }

    @Test fun pluginCanProduceBeforeTheFirstAddonResponse() = runTest {
        val plugin = stream("plugin")
        val addon = stream("addon")
        val emissions = mergePlayerSourceDiscovery(
            flow { delay(5_000); emit(result(listOf(addon))) },
            flow { delay(100); emit(listOf(plugin)) }
        ).toList()
        assertTrue(emissions.any { it.streams == listOf(plugin) && !it.isFinal })
        assertEquals(setOf(plugin, addon), emissions.last().streams.toSet())
    }

    @Test fun pluginFailurePreservesAlreadyDiscoveredSources() = runTest {
        val addon = stream("addon")
        val plugin = stream("plugin")
        var failure: Throwable? = null
        val emissions = mergePlayerSourceDiscovery(flowOf(result(listOf(addon))), flow {
            emit(listOf(plugin))
            delay(50)
            error("scraper failed")
        }, { failure = it }).toList()
        assertEquals("scraper failed", failure?.message)
        assertEquals(setOf(addon, plugin), emissions.last().streams.toSet())
        assertTrue(emissions.last().isFinal)
    }

    @Test fun stalledPluginHasABoundedLifetime() = runTest {
        val emissions = mergePlayerSourceDiscovery(flowOf(result()), flow { awaitCancellation() }).toList()
        assertEquals(30_000L, testScheduler.currentTime)
        assertTrue(emissions.last().isFinal)
    }

    @Test fun slowDownstreamDoesNotCauseFlowExceptionTransparencyViolation() = runTest {
        val plugin = stream("plugin")
        val job = launch {
            mergePlayerSourceDiscovery(
                flowOf(result(listOf(stream("addon")), final = true)),
                flow {
                    emit(listOf(plugin))
                    emit(listOf(plugin))
                    awaitCancellation()
                }
            ).collect {
                delay(35_000L)
            }
        }
        advanceTimeBy(35_000L)
        job.cancel()
    }

    @Test fun leavingPlayerCancelsDiscoveryWithoutReportingFailure() = runTest {
        var cancelled = false
        var failed = false
        val job = launch {
            mergePlayerSourceDiscovery(flowOf(result()), flow {
                try { awaitCancellation() } finally { cancelled = true }
            }, { failed = true }).collect {}
        }
        runCurrent()
        advanceTimeBy(100)
        job.cancel()
        job.join()
        assertTrue(cancelled)
        assertFalse(failed)
    }

    @Test fun minimumQualityExcludesLowerQualityButKeepsNativeMkvSources() {
        val low = stream("low", "720p")
        val high = stream("Movie 2160p REMUX", "Unknown").copy(
            behaviorHints = com.arflix.tv.data.model.StreamBehaviorHints(notWebReady = true)
        )
        assertEquals(listOf(high), eligiblePlayerAutoplayStreams(listOf(low, high), 3))
        assertTrue(eligiblePlayerAutoplayStreams(listOf(low), 4).isEmpty())
    }

    @Test fun pendingDebridAndMagnetSourcesAreNeverAutoplayed() {
        val ready = stream("ready")
        assertEquals(listOf(ready), eligiblePlayerAutoplayStreams(listOf(
            ready, stream("Torrent being downloaded"), stream("magnet").copy(url = "magnet:?xt=urn:btih:abc")
        ), 0))
    }

    @Test fun pluginHeadersAndIdentitySurviveConversion() {
        val headers = mapOf("Referer" to "https://example.com/player", "User-Agent" to "ExamplePlayer")
        val converted = LocalScraperResult(
            title = "Movie",
            url = "https://example.com/stream",
            language = "  it  ",
            provider = "My Plugin",
            headers = headers
        ).toStreamSource()
        assertEquals(headers, converted.behaviorHints?.proxyHeaders?.request)
        assertEquals("it", converted.behaviorHints?.language)
        assertEquals("plugin_my_plugin", converted.addonId)
    }

    @Test fun pluginLanguageSurvivesConversionWithoutHeadersAndIgnoresBlanks() {
        val withLanguageOnly = LocalScraperResult(
            title = "Movie",
            url = "https://example.com/stream",
            language = "Italian",
            provider = "Fprime"
        ).toStreamSource()
        assertEquals("Italian", withLanguageOnly.behaviorHints?.language)
        assertNull(withLanguageOnly.behaviorHints?.proxyHeaders)

        val withBlankLanguage = LocalScraperResult(
            title = "Movie",
            url = "https://example.com/stream",
            language = "   ",
            provider = "Fprime"
        ).toStreamSource()
        assertNull(withBlankLanguage.behaviorHints)
    }

    @Test fun pluginTorrentWithoutUrlPreservesMetadataAndTrackers() {
        val hash = "0123456789ABCDEF0123456789ABCDEF01234567"
        val converted = LocalScraperResult(
            title = "Movie 2160p",
            provider = "TorrentExt",
            quality = "4K",
            size = "12.4 GB",
            language = "it",
            seeders = 42,
            peers = 7,
            infoHash = "urn:btih:$hash",
            fileIdx = 2,
            sources = listOf(
                "tracker:udp://tracker.opentrackr.org:1337/announce",
                "udp://tracker.opentrackr.org:1337/announce",
                "invalid://ignored"
            ),
            filename = "Movie.2160p.mkv",
            description = "Remux"
        ).toStreamSource()

        assertNull(converted.url)
        assertEquals(hash.lowercase(), converted.infoHash)
        assertEquals(2, converted.fileIdx)
        assertEquals(listOf("udp://tracker.opentrackr.org:1337/announce"), converted.sources)
        assertEquals("Movie.2160p.mkv", converted.behaviorHints?.filename)
        assertEquals("it", converted.behaviorHints?.language)
        assertEquals("Remux\nSeeders: 42 · Leechers: 7", converted.description)
        assertTrue(TorrentIds.isTorrentStream(converted))
    }

    @Test fun torrentHelpersNormalizeHashesDetectStreamsAndMergeTrackers() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        assertEquals(hash, TorrentIds.normalizeBtihHash("urn:btih:${hash.uppercase()}"))
        assertNull(TorrentIds.normalizeBtihHash("not-a-hash"))

        assertTrue(TorrentIds.isTorrentStream(stream("torrent-file").copy(url = "https://example.com/a.torrent?token=1")))
        assertTrue(TorrentIds.isTorrentStream(stream("bare-hash").copy(url = hash)))
        assertTrue(TorrentIds.isTorrentStream(stream("hash-only").copy(url = null, infoHash = hash)))
        assertFalse(TorrentIds.isTorrentStream(stream("http").copy(url = "https://example.com/video.mp4")))

        val baseMagnet = "magnet:?xt=urn:btih:$hash&tr=udp%3A%2F%2Ftracker.one%3A80%2Fannounce"
        val merged = TorrentIds.appendTrackersToMagnet(
            baseMagnet,
            listOf(
                "tracker:udp://tracker.one:80/announce",
                "udp://tracker.two:1337/announce"
            )
        )
        assertEquals(1, merged.split("tracker.one").size - 1)
        assertEquals(1, merged.split("tracker.two").size - 1)
    }

    @Test fun completedEmptySearchCannotStayOnLoadingScreen() {
        assertEquals(PlayerAutoplayAvailability.SEARCHING, playerAutoplayAvailability(emptyList(), 0, true, false))
        assertEquals(PlayerAutoplayAvailability.NO_SOURCES, playerAutoplayAvailability(emptyList(), 0, false, false))
    }

    @Test fun belowMinimumSourcesWaitUntilSearchFinishesThenRequireManualChoice() {
        val sources = listOf(stream("low", "720p"))
        assertEquals(PlayerAutoplayAvailability.SEARCHING, playerAutoplayAvailability(sources, 4, true, false))
        assertEquals(PlayerAutoplayAvailability.NO_MATCH, playerAutoplayAvailability(sources, 4, false, false))
        assertEquals(PlayerAutoplayAvailability.READY, playerAutoplayAvailability(sources + stream("4K", "4K"), 4, true, false))
    }

    @Test fun lateSourcesCannotReplaceAnAlreadySelectedStream() {
        assertEquals(PlayerAutoplayAvailability.SELECTED, playerAutoplayAvailability(listOf(stream("new")), 0, false, true))
    }
}
