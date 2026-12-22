package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.LocalScraperResult
import com.arflix.tv.domain.model.PluginRepository
import com.arflix.tv.domain.model.RemotePluginInfo
import com.arflix.tv.domain.model.ScraperInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PluginManager @Inject constructor() {

    val repositories: Flow<List<PluginRepository>> = flowOf(emptyList())
    val scrapers: Flow<List<ScraperInfo>> = flowOf(emptyList())
    val pluginsEnabled: Flow<Boolean> = flowOf(false)
    val groupStreamsByRepository: Flow<Boolean> = flowOf(false)
    var isSyncingFromRemote = false

    fun flushPendingSync() {}

    val enabledScrapers: Flow<List<ScraperInfo>> = flowOf(emptyList())

    val localAddons: Flow<List<com.arflix.tv.data.model.Addon>> = flowOf(emptyList())
    suspend fun toggleLocalAddon(id: String): Boolean = false
    suspend fun removeLocalAddon(id: String): Boolean = false
    internal suspend fun localAddonResource(rawUrl: String, resource: String): String = throw java.io.IOException("Local addons unavailable")

    val supportsLocalImport: Boolean = false

    suspend fun setLocalAutoUpdate(repoId: String, enabled: Boolean) {}
    suspend fun updateLocalPlugin(repoId: String, automatic: Boolean = false): Result<Boolean> =
        Result.failure(Exception("Plugins are not supported in this version"))
    suspend fun checkAutomaticLocalUpdates() {}

    internal suspend fun listGitHubExtensions(): Result<List<GitHubExtensionRelease.Entry>> =
        Result.failure(Exception("Plugins are not supported in this version"))
    internal suspend fun installGitHubExtension(selected: GitHubExtensionRelease.Entry): Result<PluginRepository> =
        Result.failure(Exception("Plugins are not supported in this version"))

    suspend fun importLocalPlugin(filename: String, bytes: ByteArray): Result<PluginRepository> =
        Result.failure(Exception("Plugins are not supported in this version"))

    suspend fun addRepository(manifestUrl: String): Result<PluginRepository> {
        return Result.failure(Exception("Plugins are not supported in this version"))
    }

    suspend fun removeRepository(repoId: String) {}

    suspend fun clearAllPlugins() {}

    suspend fun reconcileWithRemoteRepoUrls(
        remotePlugins: List<RemotePluginInfo>,
        removeMissingLocal: Boolean = true
    ) {}

    @JvmName("reconcileWithRemoteRepoUrlStrings")
    suspend fun reconcileWithRemoteRepoUrls(
        remoteUrls: List<String>,
        removeMissingLocal: Boolean = true
    ) {}

    suspend fun refreshRepository(repoId: String): Result<Unit> {
        return Result.failure(Exception("Plugins are not supported in this version"))
    }

    suspend fun toggleScraper(scraperId: String, enabled: Boolean) {}

    suspend fun toggleAllScrapersForRepo(repoId: String, enabled: Boolean) {}

    suspend fun setPluginsEnabled(enabled: Boolean) {}

    suspend fun setGroupStreamsByRepository(enabled: Boolean) {}

    suspend fun executeScrapers(
        tmdbId: String,
        mediaType: String,
        season: Int? = null,
        episode: Int? = null
    ): List<LocalScraperResult> = emptyList()

    fun executeScrapersStreaming(
        tmdbId: String,
        mediaType: String,
        season: Int? = null,
        episode: Int? = null,
        allowedProviderIds: Set<String>? = null
    ): Flow<Pair<ScraperInfo, List<LocalScraperResult>?>> = emptyFlow()

    suspend fun executeScraper(
        scraper: ScraperInfo,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?
    ): List<LocalScraperResult> = emptyList()

    suspend fun testScraper(scraperId: String): Result<Pair<List<LocalScraperResult>, TestDiagnostics>> {
        return Result.failure(Exception("Plugins are not supported in this version"))
    }
}
