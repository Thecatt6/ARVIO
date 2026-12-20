package com.arflix.tv.core.tmdb

import android.util.Log
import com.arflix.tv.BuildConfig
import com.arflix.tv.data.api.TmdbApi
import retrofit2.HttpException
import com.arflix.tv.util.Constants
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TmdbService @Inject constructor(private val api: TmdbApi) {
    suspend fun tmdbToImdb(tmdbId: Int, mediaType: String): String? {
        if (tmdbId <= 0 || (Constants.TMDB_API_KEY.isBlank() && !BuildConfig.ENABLE_TMDB_EDGE_PROXY)) return null
        return try {
            val ids = if (mediaType.equals("movie", ignoreCase = true)) {
                api.getMovieExternalIds(tmdbId, Constants.TMDB_API_KEY)
            } else {
                api.getTvExternalIds(tmdbId, Constants.TMDB_API_KEY)
            }
            ids.imdbId
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            Log.w("Cs3Metadata", "IMDb ID lookup failed: HTTP ${e.code()}")
            null
        } catch (_: Exception) {
            null
        }
    }
}
