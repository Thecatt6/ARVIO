package com.arflix.tv.core.plugin

import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory, bounded diagnostics: no video IDs, response content, URLs or account data are retained. */
internal object ExtensionRuntimeStats {
    enum class Outcome { DATA, EMPTY_OR_ERROR, UNKNOWN }
    data class Summary(val requests: Long = 0, val withData: Long = 0, val emptyOrError: Long = 0, val totalMs: Long = 0) {
        val averageMs: Long get() = if (requests == 0L) 0 else totalMs / requests
        fun add(outcome: Outcome, elapsedMs: Long) = copy(
            requests = requests + 1,
            withData = withData + if (outcome == Outcome.DATA) 1 else 0,
            emptyOrError = emptyOrError + if (outcome == Outcome.EMPTY_OR_ERROR) 1 else 0,
            totalMs = totalMs + elapsedMs.coerceIn(0, 600_000)
        )
    }

    private const val MAX_ENTRIES = 128
    private val lock = Any()
    private var epoch = 0L
    private val mutableStats = MutableStateFlow<Map<String, Summary>>(emptyMap())
    val stats = mutableStats.asStateFlow()
    fun generation(): Long = synchronized(lock) { epoch }

    fun record(key: String, generation: Long, outcome: Outcome, elapsedMs: Long) = synchronized(lock) {
        if (generation != epoch) return@synchronized
        val next = LinkedHashMap(mutableStats.value)
        val old = next.remove(key) ?: Summary()
        next[key] = old.add(outcome, elapsedMs)
        while (next.size > MAX_ENTRIES) next.remove(next.keys.first())
        mutableStats.value = next
    }

    fun clear() = synchronized(lock) {
        epoch++
        mutableStats.value = emptyMap()
    }

    fun key(repoId: String, digest: String?): String? =
        if (repoId.matches(Regex("local-[a-f0-9]{64}")) && digest?.matches(Regex("[a-f0-9]{64}")) == true)
            "$repoId:$digest" else null

    /** Do not duplicate parsing of large responses; count those as unknown rather than successful. */
    fun resourceOutcome(resource: String, response: String): Outcome {
        if (response.length > 256_000) return Outcome.UNKNOWN
        return try {
            val obj = JsonParser.parseString(response).takeIf { it.isJsonObject }?.asJsonObject
                ?: return Outcome.EMPTY_OR_ERROR
            val field = when (resource) {
                "stream" -> "streams"
                "catalog" -> "metas"
                "subtitles" -> "subtitles"
                "meta" -> "meta"
                else -> return Outcome.UNKNOWN
            }
            val value = obj.get(field) ?: return Outcome.EMPTY_OR_ERROR
            if ((field == "meta" && value.isJsonObject && value.asJsonObject.size() > 0) ||
                (field != "meta" && value.isJsonArray && value.asJsonArray.size() > 0)) Outcome.DATA
            else Outcome.EMPTY_OR_ERROR
        } catch (_: Exception) {
            Outcome.EMPTY_OR_ERROR
        }
    }
}
