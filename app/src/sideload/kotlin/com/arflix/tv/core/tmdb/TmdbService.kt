package com.arflix.tv.core.tmdb

import com.arflix.tv.data.api.TmdbApi
import com.arflix.tv.util.Constants
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TmdbService @Inject constructor(private val api: TmdbApi) {
    suspend fun tmdbToImdb(tmdbId: Int, mediaType: String): String? {
        if (tmdbId <= 0) return null
        return try {
            val ids = if (mediaType.equals("movie", ignoreCase = true)) {
                api.getMovieExternalIds(tmdbId, Constants.TMDB_API_KEY)
            } else {
                api.getTvExternalIds(tmdbId, Constants.TMDB_API_KEY)
            }
            ids.imdbId
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
