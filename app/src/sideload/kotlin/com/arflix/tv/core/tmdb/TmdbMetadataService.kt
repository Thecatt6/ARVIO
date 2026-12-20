package com.arflix.tv.core.tmdb

import android.util.Log
import com.arflix.tv.BuildConfig
import retrofit2.HttpException
import com.arflix.tv.data.api.TmdbApi
import com.arflix.tv.domain.model.ContentType
import com.arflix.tv.util.Constants
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

data class TmdbEnrichment(
    val localizedTitle: String?,
    val releaseInfo: String?,
    val originalTitle: String?,
    val alternativeTitles: List<String>
)

@Singleton
class TmdbMetadataService @Inject constructor(
    private val api: TmdbApi
) {
    fun configurationProblem(): String? =
        if (Constants.TMDB_API_KEY.isBlank() && !BuildConfig.ENABLE_TMDB_EDGE_PROXY) {
            "TMDB API key is missing. Set TMDB_API_KEY in secrets.properties and rebuild."
        } else null

    suspend fun fetchEnrichment(tmdbId: String, contentType: ContentType): TmdbEnrichment? {
        val id = tmdbId.toIntOrNull()?.takeIf { it > 0 } ?: return null
        configurationProblem()?.let {
            Log.w("Cs3Metadata", it)
            return null
        }
        // The shared TmdbApi interceptor selects the app's configured language.
        return try {
            val result = if (contentType == ContentType.MOVIE) {
                val detail = api.getMovieDetails(id, Constants.TMDB_API_KEY)
                TmdbEnrichment(detail.title, detail.releaseDate, detail.originalTitle, emptyList())
            } else {
                val detail = api.getTvDetails(id, Constants.TMDB_API_KEY)
                TmdbEnrichment(detail.name, detail.firstAirDate, detail.originalName, emptyList())
            }
            result.copy(localizedTitle = result.localizedTitle?.takeIf { it.isNotBlank() }
                ?: result.originalTitle?.takeIf { it.isNotBlank() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            // HTTP status only: URLs and bodies can contain credentials.
            Log.w("Cs3Metadata", "TMDB lookup failed: HTTP ${e.code()}")
            null
        } catch (e: Exception) {
            Log.w("Cs3Metadata", "TMDB lookup failed: ${e.javaClass.simpleName}")
            null
        }
    }
}
