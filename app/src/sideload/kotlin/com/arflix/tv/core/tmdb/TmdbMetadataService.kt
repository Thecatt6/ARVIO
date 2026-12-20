package com.arflix.tv.core.tmdb

import android.content.Context
import android.util.Log
import com.arflix.tv.data.api.TmdbApi
import com.arflix.tv.domain.model.ContentType
import com.arflix.tv.util.Constants
import dagger.hilt.android.qualifiers.ApplicationContext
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
    private val api: TmdbApi,
    @ApplicationContext private val context: Context
) {
    suspend fun fetchEnrichment(tmdbId: String, contentType: ContentType): TmdbEnrichment? {
        val id = tmdbId.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val language = context.resources.configuration.locales[0].toLanguageTag()
        return try {
            val result = if (contentType == ContentType.MOVIE) {
                val detail = api.getMovieDetails(id, Constants.TMDB_API_KEY, language = language)
                TmdbEnrichment(detail.title, detail.releaseDate, detail.originalTitle, emptyList())
            } else {
                val detail = api.getTvDetails(id, Constants.TMDB_API_KEY, language = language)
                TmdbEnrichment(detail.name, detail.firstAirDate, detail.originalName, emptyList())
            }
            result.copy(localizedTitle = result.localizedTitle?.takeIf { it.isNotBlank() }
                ?: result.originalTitle?.takeIf { it.isNotBlank() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Cs3Metadata", "TMDB lookup failed: ${e.javaClass.simpleName}")
            null
        }
    }
}
