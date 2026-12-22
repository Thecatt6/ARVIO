package com.arflix.tv.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.arflix.tv.domain.model.PluginRepository
import com.arflix.tv.domain.model.ScraperInfo
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.arflix.tv.domain.model.isLocalImport
import com.arflix.tv.domain.model.canUseGitHubRelease
import com.arflix.tv.core.plugin.LocalPluginUpdateProtocol
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class PluginDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val moshi: Moshi,
    private val factory: ProfileDataStoreFactory
) {
    companion object {
        private const val FEATURE = "plugin_settings"
    }

    private fun effectiveProfileId(): Int {
        return 1
    }

    private fun store(profileId: Int = effectiveProfileId()) =
        factory.get(profileId, FEATURE)

    private val effectiveProfileIdFlow: Flow<Int> = kotlinx.coroutines.flow.flowOf(1)

    private val repositoriesKey = stringPreferencesKey("repositories")
    private val scrapersKey = stringPreferencesKey("scrapers")
    private val pluginsEnabledKey = booleanPreferencesKey("plugins_enabled")
    private val groupStreamsByRepositoryKey = booleanPreferencesKey("group_streams_by_repository")
    private val scraperSettingsKey = stringPreferencesKey("scraper_settings")
    private val extensionLibraryOwnerKey = stringPreferencesKey("extension_library_auto_owner")
    private val localCodeMutex = Mutex()

    private val repoListType = Types.newParameterizedType(List::class.java, PluginRepository::class.java)
    private val scraperListType = Types.newParameterizedType(List::class.java, ScraperInfo::class.java)
    private val settingsMapType = Types.newParameterizedType(
        Map::class.java,
        String::class.java,
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    // Plugin code directory - per-profile
    val codeDir: File
        get() {
            val pid = effectiveProfileId()
            val dirName = if (pid == 1) "plugin_code" else "plugin_code_p${pid}"
            return File(context.filesDir, dirName)
        }

    /** Removes the installed repositories, scrapers, their settings and downloaded code (sign-out). */
    suspend fun clearAll() {
        store().edit { it.clear() }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            context.filesDir.listFiles { file -> file.name.startsWith("plugin_code") }
                ?.forEach { it.deleteRecursively() }
        }
    }

    private suspend fun ensureCodeDir(): File = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        codeDir.also { it.mkdirs() }
    }

    /** Local consent is tied to the signed-in account; never synced or shared with other accounts. */
    val extensionLibraryOwner: Flow<String?> = effectiveProfileIdFlow.flatMapLatest { pid ->
        store(pid).data.map { it[extensionLibraryOwnerKey] }
    }.distinctUntilChanged()

    suspend fun setExtensionLibraryOwner(owner: String?) {
        store().edit { prefs ->
            if (owner == null) prefs.remove(extensionLibraryOwnerKey)
            else prefs[extensionLibraryOwnerKey] = owner
        }
    }

    // Repositories
    val repositories: Flow<List<PluginRepository>> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            prefs[repositoriesKey]?.let { json ->
                try {
                    moshi.adapter<List<PluginRepository>>(repoListType).fromJson(json) ?: emptyList()
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e

                    emptyList()
                }
            } ?: emptyList()
        }
    }

    suspend fun saveRepositories(repos: List<PluginRepository>, preserveLocal: Boolean = false) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val actual = prefs[repositoriesKey]?.let { adapter.fromJson(it) }.orEmpty()
            val next = if (preserveLocal) repos.filterNot { it.isLocalImport() || it.id.startsWith("local-") } +
                actual.filter { it.isLocalImport() } else repos
            prefs[repositoriesKey] = adapter.toJson(next)
        }
    }

    /** Publish a complete local installation in one preferences transaction. */
    suspend fun installLocalRepository(repo: PluginRepository, scrapers: List<ScraperInfo>) {
        store().edit { prefs ->
            val repoAdapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val scraperAdapter = moshi.adapter<List<ScraperInfo>>(scraperListType)
            val repos = prefs[repositoriesKey]?.let { repoAdapter.fromJson(it) } ?: emptyList()
            val current = prefs[scrapersKey]?.let { scraperAdapter.fromJson(it) } ?: emptyList()
            require(repos.none { it.id == repo.id || it.url == repo.url }) { "Plugin already imported" }
            prefs[repositoriesKey] = repoAdapter.toJson(repos + repo)
            prefs[scrapersKey] = scraperAdapter.toJson(current + scrapers)
        }
    }

    /** Commit metadata for an entire verified package, preserving current enable flags and settings. */
    suspend fun commitLocalUpdate(expected: PluginRepository, replacement: PluginRepository,
                                  newScrapers: List<ScraperInfo>, requireAuto: Boolean) {
        store().edit { prefs ->
            val repoAdapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val scraperAdapter = moshi.adapter<List<ScraperInfo>>(scraperListType)
            val repos = prefs[repositoriesKey]?.let { repoAdapter.fromJson(it) }.orEmpty()
            val old = repos.singleOrNull { it.id == expected.id } ?: error("Plugin removed")
            require(old.isLocalImport() && old.url == expected.url && old.localUpdate == expected.localUpdate &&
                old.githubReleaseId == expected.githubReleaseId && old.githubReleaseVersion == expected.githubReleaseVersion)
            require(!requireAuto || old.autoUpdateLocal) { "Automatic updates disabled" }
            val all = prefs[scrapersKey]?.let { scraperAdapter.fromJson(it) }.orEmpty()
            val merged = LocalPluginUpdateProtocol.mergeUpdatedScrapers(all, old.id, newScrapers)
            prefs[repositoriesKey] = repoAdapter.toJson(repos.map {
                if (it.id == old.id) replacement.copy(autoUpdateLocal = old.autoUpdateLocal, enabled = old.enabled) else it
            })
            prefs[scrapersKey] = scraperAdapter.toJson(merged)
        }
    }

    suspend fun setLocalAutoUpdate(repoId: String, enabled: Boolean) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val repos = prefs[repositoriesKey]?.let { adapter.fromJson(it) }.orEmpty()
            val scraperAdapter = moshi.adapter<List<ScraperInfo>>(scraperListType)
            val scrapers = prefs[scrapersKey]?.let { scraperAdapter.fromJson(it) }.orEmpty()
            require(repos.any { it.id == repoId && it.isLocalImport() &&
                (it.localUpdate != null || it.canUseGitHubRelease(scrapers)) })
            prefs[repositoriesKey] = adapter.toJson(repos.map {
                if (it.id == repoId) it.copy(autoUpdateLocal = enabled) else it
            })
        }
    }

    suspend fun addRepository(repo: PluginRepository) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val current = prefs[repositoriesKey]?.let { adapter.fromJson(it) }.orEmpty()
            prefs[repositoriesKey] = adapter.toJson(current.filterNot { it.id == repo.id } + repo)
        }
    }

    suspend fun removeRepository(repoId: String) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val current = prefs[repositoriesKey]?.let { adapter.fromJson(it) }.orEmpty()
            prefs[repositoriesKey] = adapter.toJson(current.filterNot { it.id == repoId })
        }
    }

    suspend fun updateRepository(repo: PluginRepository) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<PluginRepository>>(repoListType)
            val current = prefs[repositoriesKey]?.let { adapter.fromJson(it) }.orEmpty()
            prefs[repositoriesKey] = adapter.toJson(current.map { if (it.id == repo.id) repo else it })
        }
    }

    // Scrapers
    val scrapers: Flow<List<ScraperInfo>> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            prefs[scrapersKey]?.let { json ->
                try {
                    moshi.adapter<List<ScraperInfo>>(scraperListType).fromJson(json) ?: emptyList()
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e

                    emptyList()
                }
            } ?: emptyList()
        }
    }

    suspend fun saveScrapers(scrapers: List<ScraperInfo>, preserveLocal: Boolean = false) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<ScraperInfo>>(scraperListType)
            val actual = prefs[scrapersKey]?.let { adapter.fromJson(it) }.orEmpty()
            val next = if (preserveLocal) scrapers.filterNot { it.repositoryId.startsWith("local-") } +
                actual.filter { it.repositoryId.startsWith("local-") } else scrapers
            prefs[scrapersKey] = adapter.toJson(next)
        }
    }

    suspend fun setScraperEnabled(scraperId: String, enabled: Boolean) =
        changeEnabled(enabled) { it.id == scraperId }

    suspend fun setRepoScrapersEnabled(repoId: String, enabled: Boolean) =
        changeEnabled(enabled) { it.repositoryId == repoId }

    private suspend fun changeEnabled(enabled: Boolean, matches: (ScraperInfo) -> Boolean) {
        store().edit { prefs ->
            val adapter = moshi.adapter<List<ScraperInfo>>(scraperListType)
            val actual = prefs[scrapersKey]?.let { adapter.fromJson(it) }.orEmpty()
            prefs[scrapersKey] = adapter.toJson(actual.map {
                if (matches(it)) it.copy(enabled = enabled && it.manifestEnabled) else it
            })
        }
    }

    // Plugins enabled global toggle
    val pluginsEnabled: Flow<Boolean> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            prefs[pluginsEnabledKey] ?: true
        }
    }

    suspend fun setPluginsEnabled(enabled: Boolean) {


        store().edit { prefs ->
            prefs[pluginsEnabledKey] = enabled
        }
    }

    val groupStreamsByRepository: Flow<Boolean> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            prefs[groupStreamsByRepositoryKey] ?: false
        }
    }

    suspend fun setGroupStreamsByRepository(enabled: Boolean) {


        store().edit { prefs ->
            prefs[groupStreamsByRepositoryKey] = enabled
        }
    }

    // Scraper code storage
    fun getScraperCodeFile(scraperId: String): File {
        return File(codeDir, "$scraperId.js")
    }

    suspend fun saveScraperCode(scraperId: String, code: String) {
        val dir = ensureCodeDir()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            File(dir, "$scraperId.js").writeText(code)
        }
    }

    private fun generatedCodeFile(scraperId: String, generation: String): File {
        require(generation.matches(Regex("[0-9a-f]{64}")) && scraperId.matches(Regex("local-[0-9a-f]{64}:[A-Za-z0-9_-]{1,80}")))
        return File(codeDir, "$scraperId.$generation.js")
    }

    suspend fun stageLocalCode(scraperId: String, generation: String, code: String) {
        ensureCodeDir()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            java.io.FileOutputStream(generatedCodeFile(scraperId, generation)).use {
                it.write(code.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
        }
    }

    /** Delete only inactive generations after readers have finished opening their current code. */
    suspend fun pruneLocalCode(scraperIds: Set<String>) = localCodeMutex.withLock {
        val installed = scrapers.first().associateBy { it.id }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            for (id in scraperIds) {
                val generation = installed[id]?.localCodeGeneration
                val keep = if (generation == null) "$id.js" else "$id.$generation.js"
                codeDir.listFiles()?.filter { it.name != keep &&
                    (it.name == "$id.js" || (it.name.startsWith("$id.") && it.name.endsWith(".js"))) }
                    ?.forEach { it.delete() }
            }
        }
        Unit
    }

    suspend fun getScraperCode(scraperId: String): String? = localCodeMutex.withLock {
        val generation = scrapers.first().firstOrNull { it.id == scraperId }?.localCodeGeneration
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val file = if (generation == null) File(codeDir, "$scraperId.js") else generatedCodeFile(scraperId, generation)
            if (file.exists()) file.readText() else null
        }
    }

    suspend fun deleteScraperCode(scraperId: String) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            File(codeDir, "$scraperId.js").delete()
            if (scraperId.startsWith("local-")) {
                codeDir.listFiles()?.filter { it.name.startsWith("$scraperId.") && it.name.endsWith(".js") }
                    ?.forEach { it.delete() }
            }
        }
    }

    suspend fun clearAllScraperCode() {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            codeDir.listFiles()?.forEach { it.delete() }
        }
    }

    // Per-scraper settings
    suspend fun getScraperSettings(scraperId: String): Map<String, Any> {
        val prefs = store().data.first()
        val allSettings = prefs[scraperSettingsKey]?.let { json ->
            try {
                @Suppress("UNCHECKED_CAST")
                moshi.adapter<Map<String, Map<String, Any>>>(settingsMapType).fromJson(json) ?: emptyMap()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e

                emptyMap()
            }
        } ?: emptyMap()

        @Suppress("UNCHECKED_CAST")
        return allSettings[scraperId] as? Map<String, Any> ?: emptyMap()
    }

    /** Atomic merge prevents settings for another addon from being lost during concurrent edits. */
    suspend fun setScraperSettings(scraperId: String, settings: Map<String, Any>) {
        store().edit { prefs ->
            val installed = prefs[scrapersKey]?.let {
                moshi.adapter<List<ScraperInfo>>(scraperListType).fromJson(it)
            }.orEmpty()
            require(installed.any { it.id == scraperId }) { "Plugin no longer installed" }
            val adapter = moshi.adapter<Map<String, Map<String, Any>>>(settingsMapType)
            val all = prefs[scraperSettingsKey]?.let { adapter.fromJson(it) }?.toMutableMap() ?: mutableMapOf()
            all[scraperId] = all[scraperId].orEmpty() + settings
            prefs[scraperSettingsKey] = adapter.toJson(all)
        }
    }

    suspend fun removeScraperSettings(ids: Set<String>) {
        store().edit { prefs ->
            val adapter = moshi.adapter<Map<String, Map<String, Any>>>(settingsMapType)
            val all = try {
                prefs[scraperSettingsKey]?.let { adapter.fromJson(it) }.orEmpty()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                return@edit // Do not block repository removal or overwrite unreadable settings.
            }
            prefs[scraperSettingsKey] = adapter.toJson(all.filterKeys { it !in ids })
        }
    }

    suspend fun clearScraperSettings() {
        store().edit { it.remove(scraperSettingsKey) }
    }
}
