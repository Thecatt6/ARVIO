package com.arflix.tv.ui.screens.details

import com.arflix.tv.data.model.isDirectStreamUrl
import com.arflix.tv.data.model.StreamSource
import com.arflix.tv.data.model.AutoplayLimits
import java.util.Locale

// Autoplay starts the best quality/size source it can find within ~2s. It keeps
// collecting progressive addon results until every addon has reported OR this
// ceiling is reached, then plays the best candidate found so far.
internal const val AUTOPLAY_MAX_WAIT_MS = 2000L
// Once a top-tier (4K) source is found we only briefly settle to let a larger 4K
// rip arrive, instead of waiting on slow addons — 4K quality can't be beaten.
internal const val AUTOPLAY_TOP_TIER_SETTLE_MS = 450L
internal const val AUTOPLAY_SOURCE_RECHECK_MS = 120L

// Player autoplay waits longer while plugins/addons are still running so a slower
// provider offering 1080p/1440p/4K is not preempted by the first lower-quality stream.
internal const val PLAYER_AUTOPLAY_MAX_WAIT_MS = 8_000L
// Once a 4K/8K candidate arrives, wait briefly for a better 4K/8K option without
// stalling on slower providers that are unlikely to beat it.
internal const val PLAYER_AUTOPLAY_TOP_TIER_SETTLE_MS = 1_200L

private const val TOP_TIER_QUALITY_SCORE = 4

internal const val QUALITY_RANK_UNKNOWN = 0
internal const val QUALITY_RANK_240P = 1
internal const val QUALITY_RANK_360P = 2
internal const val QUALITY_RANK_480P = 3
internal const val QUALITY_RANK_720P = 4
internal const val QUALITY_RANK_1080P = 5
internal const val QUALITY_RANK_1440P = 6
internal const val QUALITY_RANK_4K = 7
internal const val QUALITY_RANK_8K = 8

private object AutoPlayRegexes {
    val twoKRegex = Regex("""(?<![A-Za-z0-9])2K(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    val qhdRegex = Regex("""(?<![A-Za-z0-9])QHD(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    val fhdRegex = Regex("""(?<![A-Za-z0-9])FHD(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    val fourKRegex = Regex("""(?<![A-Za-z0-9])4K(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    val uhdRegex = Regex("""(?<![A-Za-z0-9])UHD(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    val eightKRegex = Regex("""(?<![A-Za-z0-9])8K(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    val sizeRegex = Regex("""(?i)(\d+(?:[\.,]\d+)?)\s*(TB|GB|MB|KB|B|GiB|MiB|KiB)?""")
}

/**
 * Fine-grained resolution rank across all stream metadata because addons and JS
 * plugins do not fill the quality field consistently (and plugins also emit 1440p/360p/240p).
 */
internal fun qualityRankForAutoPlay(stream: StreamSource): Int {
    val combined = buildString {
        append(stream.quality)
        append(' ')
        append(stream.source)
        append(' ')
        append(stream.addonName)
        stream.rawLabel?.let {
            append(' ')
            append(it)
        }
        stream.behaviorHints?.filename?.let {
            append(' ')
            append(it)
        }
        stream.description?.let {
            append(' ')
            append(it)
        }
    }
    return when {
        combined.contains("4320p", ignoreCase = true) || AutoPlayRegexes.eightKRegex.containsMatchIn(combined) -> QUALITY_RANK_8K
        combined.contains("2160p", ignoreCase = true) || AutoPlayRegexes.fourKRegex.containsMatchIn(combined) || AutoPlayRegexes.uhdRegex.containsMatchIn(combined) -> QUALITY_RANK_4K
        combined.contains("1440p", ignoreCase = true) || AutoPlayRegexes.twoKRegex.containsMatchIn(combined) || AutoPlayRegexes.qhdRegex.containsMatchIn(combined) -> QUALITY_RANK_1440P
        combined.contains("1080p", ignoreCase = true) || combined.contains("1080i", ignoreCase = true) || AutoPlayRegexes.fhdRegex.containsMatchIn(combined) -> QUALITY_RANK_1080P
        combined.contains("720p", ignoreCase = true) || combined.contains("720i", ignoreCase = true) -> QUALITY_RANK_720P
        combined.contains("576p", ignoreCase = true) || combined.contains("480p", ignoreCase = true) -> QUALITY_RANK_480P
        combined.contains("360p", ignoreCase = true) -> QUALITY_RANK_360P
        combined.contains("240p", ignoreCase = true) -> QUALITY_RANK_240P
        else -> QUALITY_RANK_UNKNOWN
    }
}

private fun qualityTierToRank(tier: Int): Int = when {
    tier <= 0 -> QUALITY_RANK_UNKNOWN
    tier == 1 -> QUALITY_RANK_480P
    tier == 2 -> QUALITY_RANK_720P
    tier == 3 -> QUALITY_RANK_1080P
    tier == 4 -> QUALITY_RANK_4K
    tier == 5 -> QUALITY_RANK_8K
    else -> Int.MAX_VALUE
}

/** Score quality from all stream text because addons do not fill the quality field consistently. */
internal fun qualityScoreForAutoPlay(stream: StreamSource): Int {
    return when (qualityRankForAutoPlay(stream)) {
        QUALITY_RANK_8K -> 5
        QUALITY_RANK_4K -> 4
        QUALITY_RANK_1440P, QUALITY_RANK_1080P -> 3
        QUALITY_RANK_720P -> 2
        QUALITY_RANK_480P -> 1
        else -> 0
    }
}

internal fun matchesAutoplayLimits(stream: StreamSource, minimumQuality: Int, limits: AutoplayLimits): Boolean {
    // Never picked on its own: playing it only shows the addon's "downloading" video.
    if (isAwaitingDebridDownload(stream)) return false
    val rank = qualityRankForAutoPlay(stream)
    if (rank < qualityTierToRank(minimumQuality)) return false
    val maxRank = qualityTierToRank(limits.qualityScore)
    if (maxRank != Int.MAX_VALUE && (rank == QUALITY_RANK_UNKNOWN || rank > maxRank)) return false
    if (limits.sizeBytes > 0L) {
        // Use the larger known value so rounded display sizes cannot bypass a cap.
        val size = maxOf(autoPlaySizeBytes(stream), stream.behaviorHints?.videoSize ?: 0L)
        if (size <= 0L || size > limits.sizeBytes) return false
    }
    return true
}

internal fun bestAutoPlayStream(
    streams: List<StreamSource>,
    minQualityScore: Int,
    limits: AutoplayLimits = AutoplayLimits()
): StreamSource? {
    return streams
        .asSequence()
        .filter { stream -> matchesAutoplayLimits(stream, minQualityScore, limits) }
        .sortedWith(
            // Best quality, then biggest size — that is the user's "best" definition.
            // `notWebReady` HTTP sources (e.g. direct MKV rips) are fully playable on the
            // native ExoPlayer, so they are eligible; webReady only breaks ties at equal
            // quality+size so a known-simple URL wins a coin-flip.
            compareByDescending<StreamSource> { qualityRankForAutoPlay(it) }
                .thenByDescending { autoPlaySizeBytes(it) }
                .thenByDescending { if (it.behaviorHints?.notWebReady == true) 0 else 1 }
                .thenByDescending { if (it.behaviorHints?.cached == true) 1 else 0 }
                .thenBy { it.addonName.lowercase() }
                .thenBy { it.source.lowercase() }
        )
        .firstOrNull()
}

/**
 * The source sheet sorts from the visible size string because addon-provided
 * byte hints are inconsistent. Autoplay must do the same or it can choose a
 * tiny 720p source over a visibly larger 4K one.
 */
internal fun autoPlaySizeBytes(stream: StreamSource): Long {
    val raw = stream.size.trim()
    if (raw.isBlank()) return 0L
    val match = AutoPlayRegexes.sizeRegex.matchEntire(raw) ?: return 0L
    val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
    val unit = match.groupValues.getOrNull(2)?.uppercase(Locale.US).orEmpty()
    val multiplier = when (unit) {
        "TB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
        "GB", "GIB" -> 1024.0 * 1024.0 * 1024.0
        "MB", "MIB" -> 1024.0 * 1024.0
        "KB", "KIB" -> 1024.0
        else -> 1.0
    }
    return (value * multiplier).toLong()
}

internal fun minQualityThreshold(value: String): Int {
    return when (value.trim().lowercase()) {
        "720p", "hd" -> 2
        "1080p", "fullhd", "fhd" -> 3
        "4k", "2160p", "uhd" -> 4
        else -> 0
    }
}

internal fun isAutoPlayableStream(stream: StreamSource): Boolean {
    val url = stream.url?.trim().orEmpty()
    // A Stalker VOD source carries a placeholder that only turns into an http
    // URL when playback starts. It is autoplayable all the same - resolving it
    // any earlier would cost the portal a link per candidate.
    if (!isDirectStreamUrl(url)) return false
    return !isPendingDebridStream(stream)
}

/**
 * A debrid file the service has not downloaded yet. AIOStreams marks it with ⏳ in the source name
 * ("[RD⏳]", "TB ⏳"); playing it starts the download and shows a short "downloading" video
 * instead of the film. The user can still pick it by hand to start that download.
 */
internal fun isAwaitingDebridDownload(stream: StreamSource): Boolean =
    (stream.rawLabel ?: stream.source).contains("⏳")

internal fun isPendingDebridStream(stream: StreamSource): Boolean {
    val text = listOfNotNull(stream.source, stream.addonName, stream.quality, stream.url, stream.description)
        .joinToString(" ")
        .lowercase()
    return listOf(
        "torrent being downloaded",
        "being downloaded",
        "still downloading",
        "queued",
        "not cached",
        "uncached",
        "cache pending",
        "caching",
        "processing torrent",
        "download in progress"
    ).any { text.contains(it) }
}

/**
 * Decides whether autoplay should keep waiting for more/better sources, or start now.
 *
 * Goal: play the best quality/size found across all sources, within ~2 seconds.
 * - Hard ceiling at [AUTOPLAY_MAX_WAIT_MS]: whatever is best by then plays.
 * - No candidate yet → wait while addons are still loading (until the ceiling).
 * - Top-tier (4K) candidate → only a brief settle ([AUTOPLAY_TOP_TIER_SETTLE_MS]) to let a
 *   larger 4K rip arrive; don't stall on slow addons since 4K can't be out-qualitied.
 * - Sub-4K candidate → keep collecting until every addon has reported (so a better
 *   source isn't missed), capped by the ceiling.
 */
internal fun shouldWaitForAutoPlaySources(
    isLoadingStreams: Boolean,
    selectedStream: StreamSource?,
    elapsedMs: Long
): Boolean {
    if (elapsedMs >= AUTOPLAY_MAX_WAIT_MS) return false
    if (selectedStream == null) return isLoadingStreams
    if (qualityScoreForAutoPlay(selectedStream) >= TOP_TIER_QUALITY_SCORE) {
        return elapsedMs < AUTOPLAY_TOP_TIER_SETTLE_MS
    }
    return isLoadingStreams
}

/**
 * Computes how long player autoplay should keep waiting for higher-quality sources
 * from slower addons/plugins before starting [selectedStream].
 *
 * - Search finished (`!searchActive`) -> start now (`0L`).
 * - Ceiling reached (`elapsedMs >= maxWaitMs`) -> start now (`0L`).
 * - 4K/8K candidate found -> settle briefly from [topTierFirstSeenElapsedMs], capped at [maxWaitMs].
 * - Sub-4K candidate found -> wait for remaining providers up to [maxWaitMs].
 */
internal fun remainingAutoplayWaitMs(
    searchActive: Boolean,
    selectedStream: StreamSource?,
    elapsedMs: Long,
    topTierFirstSeenElapsedMs: Long? = null,
    maxWaitMs: Long = PLAYER_AUTOPLAY_MAX_WAIT_MS,
    topTierSettleMs: Long = PLAYER_AUTOPLAY_TOP_TIER_SETTLE_MS
): Long {
    if (!searchActive) return 0L
    val remainingToCeiling = (maxWaitMs - elapsedMs).coerceAtLeast(0L)
    if (remainingToCeiling == 0L) return 0L
    if (selectedStream == null) return remainingToCeiling
    if (qualityRankForAutoPlay(selectedStream) >= QUALITY_RANK_4K) {
        val seenAt = topTierFirstSeenElapsedMs ?: elapsedMs
        val remainingToSettle = (topTierSettleMs - (elapsedMs - seenAt).coerceAtLeast(0L)).coerceAtLeast(0L)
        return minOf(remainingToCeiling, remainingToSettle)
    }
    return remainingToCeiling
}

internal fun shouldWaitForHighestQualityAutoPlay(
    searchActive: Boolean,
    selectedStream: StreamSource?,
    elapsedMs: Long,
    topTierFirstSeenElapsedMs: Long? = null,
    maxWaitMs: Long = PLAYER_AUTOPLAY_MAX_WAIT_MS,
    topTierSettleMs: Long = PLAYER_AUTOPLAY_TOP_TIER_SETTLE_MS
): Boolean = remainingAutoplayWaitMs(
    searchActive = searchActive,
    selectedStream = selectedStream,
    elapsedMs = elapsedMs,
    topTierFirstSeenElapsedMs = topTierFirstSeenElapsedMs,
    maxWaitMs = maxWaitMs,
    topTierSettleMs = topTierSettleMs
) > 0L
