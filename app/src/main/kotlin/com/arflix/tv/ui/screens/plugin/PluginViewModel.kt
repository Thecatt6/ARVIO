package com.arflix.tv.ui.screens.plugin

import com.arflix.tv.R

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.arflix.tv.core.plugin.LocalPluginPackage
import com.arflix.tv.core.plugin.GitHubExtensionRelease
import com.arflix.tv.core.plugin.ExtensionLibraryRepository
import com.arflix.tv.core.plugin.ExtensionLibrarySync
import com.arflix.tv.core.plugin.ExtensionSettingsBackup
import com.arflix.tv.core.plugin.LocalExtensionHealth
import com.arflix.tv.domain.model.canUseGitHubRelease
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.core.plugin.PluginSettingsSchema
import com.arflix.tv.core.plugin.PluginSettingField
import com.arflix.tv.data.local.PluginDataStore
import com.arflix.tv.domain.model.RepositoryType
import com.arflix.tv.domain.model.ScraperInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.arflix.tv.core.plugin.PluginManager



import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PluginViewModel @Inject constructor(
    private val pluginManager: PluginManager,
    private val pluginDataStore: PluginDataStore,
    private val authRepository: AuthRepository,
    private val extensionLibrary: ExtensionLibraryRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(PluginUiState())
    val uiState: StateFlow<PluginUiState> = _uiState.asStateFlow()

    val isReadOnly: Boolean
        get() {
            return false
        }

    private var repoServer: Any? = null
    private var logoBytes: ByteArray? = null

    init {
        loadLogoBytes()
        observePluginData()
    }

    private fun loadLogoBytes() {
        try {
            val inputStream = context.resources.openRawResource(0)
            logoBytes = inputStream.use { it.readBytes() }
        } catch (_: Exception) { }
    }

    private fun observePluginData() {
        viewModelScope.launch {
            combine(
                pluginManager.pluginsEnabled,
                pluginManager.groupStreamsByRepository,
                pluginManager.repositories,
                pluginManager.scrapers
            ) { enabled, groupStreamsByRepository, repos, scrapers ->
                PluginUiState(
                    pluginsEnabled = enabled,
                    groupStreamsByRepository = groupStreamsByRepository,
                    repositories = repos,
                    scrapers = scrapers
                )
            }.collect { nextState ->
                val visibleScrapers = if (isReadOnly) {
                    nextState.scrapers.filter { it.enabled }
                } else {
                    nextState.scrapers
                }
                _uiState.update {
                    it.copy(
                        pluginsEnabled = nextState.pluginsEnabled,
                        groupStreamsByRepository = nextState.groupStreamsByRepository,
                        repositories = nextState.repositories,
                        scrapers = visibleScrapers
                    )
                }
            }
        }
    }

    fun onEvent(event: PluginUiEvent) {
        when (event) {
            is PluginUiEvent.AddRepository -> addRepository(event.url)
            is PluginUiEvent.RemoveRepository -> removeRepository(event.repoId)
            is PluginUiEvent.RefreshRepository -> refreshRepository(event.repoId)
            is PluginUiEvent.ToggleScraper -> toggleScraper(event.scraperId, event.enabled)
            is PluginUiEvent.ToggleAllScrapersForRepo -> toggleAllScrapersForRepo(event.repoId, event.enabled)
            is PluginUiEvent.TestScraper -> testScraper(event.scraperId)
            is PluginUiEvent.SetPluginsEnabled -> setPluginsEnabled(event.enabled)
            is PluginUiEvent.SetGroupStreamsByRepository -> setGroupStreamsByRepository(event.enabled)
            PluginUiEvent.ClearTestResults -> _uiState.update { it.copy(testResults = null, testDiagnostics = null, testScraperId = null) }
            PluginUiEvent.ClearError -> _uiState.update { it.copy(errorMessage = null) }
            PluginUiEvent.ClearSuccess -> _uiState.update { it.copy(successMessage = null) }
            PluginUiEvent.StartQrMode -> startQrMode()
            PluginUiEvent.StopQrMode -> stopQrMode()
            PluginUiEvent.ConfirmPendingRepoChange -> confirmPendingRepoChange()
            PluginUiEvent.RejectPendingRepoChange -> rejectPendingRepoChange()
            PluginUiEvent.ConfirmPendingScraperEnable -> confirmPendingScraperEnable()
            PluginUiEvent.DismissPendingScraperEnable -> dismissPendingScraperEnable()
            PluginUiEvent.ResetAllPlugins -> resetAllPlugins()
        }
    }

    val supportsLocalImport: Boolean get() = pluginManager.supportsLocalImport

    private var catalogGeneration = 0
    private val _catalog = MutableStateFlow<ExtensionCatalogState?>(null)
    internal val catalog = _catalog.asStateFlow()

    private var libraryAutoOwner: String? = null
    private val _settings = MutableStateFlow<AddonSettingsEditor?>(null)
    internal val settings: StateFlow<AddonSettingsEditor?> = _settings.asStateFlow()
    private var settingsGeneration = 0


    private fun decorateLibrary(state: ExtensionCatalogState): ExtensionCatalogState {
        val owner = authRepository.getCurrentUserId()
        val snapshot = extensionLibrary.snapshot.value.takeIf { owner != null && it.owner == owner }
        return state.copy(
            cloudIds = snapshot?.ids,
            cloudBusy = snapshot?.syncing == true,
            cloudError = if (snapshot?.failed == true) R.string.plugin_library_sync_failed else null,
            cloudLastSuccess = snapshot?.lastSuccess,
            cloudAutoEnabled = owner != null && libraryAutoOwner == owner,
            cloudCanSync = owner != null && extensionLibrary.available
        )
    }

    init {
        viewModelScope.launch {
            var lastOwner = authRepository.getCurrentUserId()
            combine(authRepository.authState, pluginDataStore.extensionLibraryOwner, extensionLibrary.snapshot) {
                _, autoOwner, _ -> autoOwner
            }.collect { autoOwner ->
                val owner = authRepository.getCurrentUserId()
                if (owner != lastOwner) {
                    lastOwner = owner
                    settingsGeneration++
                    _settings.value = null
                }
                libraryAutoOwner = autoOwner
                _catalog.update { it?.let(::decorateLibrary) }
            }
        }
    }

    internal fun toggleAutomaticLibrary() {
        val state = _catalog.value ?: return
        val owner = authRepository.getCurrentUserId() ?: return
        if (!state.cloudCanSync) return
        viewModelScope.launch {
            try {
                extensionLibrary.setAutomatic(owner, !state.cloudAutoEnabled)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _catalog.update { it?.copy(cloudError = R.string.plugin_library_sync_failed) }
            }
        }
    }

    /** Explicit additive sync: never overwrite device-specific settings or remove installed code. */
    internal fun syncExtensionLibrary() {
        val state = _catalog.value ?: return
        if (state.loading || state.installing != null || state.cloudBusy || state.healthBusy || state.entries.isEmpty()) return
        val owner = authRepository.getCurrentUserId()
        if (owner == null || !extensionLibrary.available) {
            _catalog.value = state.copy(cloudError = R.string.plugin_library_sign_in)
            return
        }
        viewModelScope.launch { extensionLibrary.sync(owner, state.entries) }
    }

    internal fun checkCatalogFiles() {
        val state = _catalog.value ?: return
        if (state.loading || state.installing != null || state.cloudBusy || state.healthBusy || state.entries.isEmpty()) return
        val generation = catalogGeneration
        _catalog.value = state.copy(healthBusy = true, health = emptyMap())
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val repos = pluginDataStore.repositories.first()
                    val scrapers = pluginDataStore.scrapers.first()
                    state.entries.mapNotNull { entry ->
                        val repo = repos.singleOrNull { GitHubExtensionRelease.matchesInstalled(entry, it) }
                            ?: return@mapNotNull null
                        if (!repo.canUseGitHubRelease(scrapers) ||
                            !repo.id.matches(Regex("local-[a-f0-9]{64}"))) {
                            return@mapNotNull entry.id to LocalExtensionHealth.Status.UNKNOWN
                        }
                        val status = try {
                            val checked = LocalExtensionHealth.checkStandalone(
                                pluginDataStore.getScraperCode("${repo.id}:provider"),
                                repo.url.removePrefix("local-plugin:"))
                            // An automatic update may have replaced the generation during this check.
                            if (pluginDataStore.repositories.first().any { it.id == repo.id && it.url == repo.url }) checked
                            else LocalExtensionHealth.Status.UNKNOWN
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            LocalExtensionHealth.Status.UNKNOWN
                        }
                        entry.id to status
                    }.toMap()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (generation == catalogGeneration) _catalog.update {
                    it?.copy(healthBusy = false, error = R.string.plugin_health_error)
                }
                return@launch
            }
            if (generation == catalogGeneration) _catalog.update { it?.copy(healthBusy = false, health = result) }
        }
    }

    internal fun openCatalog() {
        if (!supportsLocalImport || _catalog.value?.installing != null || _catalog.value?.loading == true || _catalog.value?.healthBusy == true) return
        val generation = ++catalogGeneration
        _catalog.value = decorateLibrary(ExtensionCatalogState(loading = true))
        viewModelScope.launch {
            val result = pluginManager.listGitHubExtensions()
            if (generation != catalogGeneration || _catalog.value == null) return@launch
            _catalog.value = result.fold(
                onSuccess = { decorateLibrary(ExtensionCatalogState(entries = it)) },
                onFailure = { decorateLibrary(ExtensionCatalogState(error = R.string.plugin_catalog_load_failed)) }
            )
        }
    }

    internal fun dismissCatalog() {
        if (_catalog.value?.installing == null && _catalog.value?.healthBusy != true) {
            catalogGeneration++
            _catalog.value = null
        }
    }

    internal fun installCatalogEntry(entry: GitHubExtensionRelease.Entry) {
        val state = _catalog.value ?: return
        if (state.installing != null || state.loading || state.healthBusy || entry !in state.entries) return
        _catalog.value = state.copy(installing = entry.id, error = null, installed = null, health = state.health - entry.id)
        viewModelScope.launch {
            val result = pluginManager.installGitHubExtension(entry)
            _catalog.update { current ->
                current?.copy(installing = null,
                    error = if (result.isFailure) R.string.plugin_catalog_install_failed else null,
                    installed = if (result.isSuccess) entry.id else null)
            }
        }
    }

    private val _updatingLocal = MutableStateFlow<Set<String>>(emptySet())
    internal val updatingLocal = _updatingLocal.asStateFlow()

    internal fun checkLocalUpdate(repoId: String) {
        if (repoId in _updatingLocal.value) return
        _updatingLocal.update { it + repoId }
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null, successMessage = null) }
            try {
                pluginManager.updateLocalPlugin(repoId).fold(
                    onSuccess = { changed -> _uiState.update { it.copy(successMessage = PluginMessage(
                        if (changed) R.string.plugin_update_done else R.string.plugin_update_current)) } },
                    onFailure = { _uiState.update { it.copy(errorMessage = PluginMessage(R.string.plugin_update_failed)) } }
                )
            } finally {
                _updatingLocal.update { it - repoId }
            }
        }
    }

    internal fun setLocalAutoUpdate(repoId: String, enabled: Boolean) {
        if (repoId in _updatingLocal.value) return
        _updatingLocal.update { it + repoId }
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null, successMessage = null) }
            try { pluginManager.setLocalAutoUpdate(repoId, enabled) }
            catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { it.copy(errorMessage = PluginMessage(R.string.plugin_update_failed)) }
            } finally {
                _updatingLocal.update { it - repoId }
            }
        }
    }


    internal fun openSettings(scraper: ScraperInfo) {
        if (!supportsLocalImport || scraper.type != RepositoryType.JS_PLUGIN) return
        val generation = ++settingsGeneration
        _settings.value = AddonSettingsEditor(scraper.id, scraper.name, loading = true)
        viewModelScope.launch {
            try {
                val (fields, saved, releaseId) = withContext(Dispatchers.IO) {
                    val code = pluginDataStore.getScraperCode(scraper.id) ?: error("Missing plugin code")
                    val repo = pluginDataStore.repositories.first().singleOrNull { it.id == scraper.repositoryId }
                    val linkedId = repo?.takeIf { scraper.id == "${it.id}:provider" }?.let {
                        ExtensionLibrarySync.linkedIds(listOf(it)).singleOrNull()
                    }
                    Triple(PluginSettingsSchema.read(code), pluginDataStore.getScraperSettings(scraper.id), linkedId)
                }
                if (generation == settingsGeneration) {
                    _settings.value = AddonSettingsEditor(scraper.id, scraper.name, fields,
                        fields.associate { it.key to it.draft(saved[it.key]) }, cloudReleaseId = releaseId)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (generation == settingsGeneration) _settings.value = AddonSettingsEditor(
                    scraper.id, scraper.name, error = PluginMessage(R.string.plugin_settings_load_error))
            }
        }
    }

    internal fun dismissSettings() {
        if (_settings.value?.saving == true) return
        settingsGeneration++
        _settings.value = null
    }

    internal fun updateSetting(field: PluginSettingField, value: String) {
        _settings.update { editor ->
            if (editor == null || editor.saving || field !in editor.fields) editor
            else editor.copy(drafts = editor.drafts + (field.key to value), error = null, fieldError = null)
        }
    }

    internal fun resetSettingsDraft() {
        _settings.update { editor ->
            if (editor == null || editor.saving) editor
            else editor.copy(drafts = editor.fields.associate { it.key to it.defaultValue },
                error = null, fieldError = null)
        }
    }

    internal fun backupAddonSettings(restore: Boolean) {
        val editor = _settings.value ?: return
        val releaseId = editor.cloudReleaseId ?: return
        if (editor.loading || editor.saving || editor.fields.none { it.cloudBackup }) return
        val owner = authRepository.getCurrentUserId()
        if (owner == null || !extensionLibrary.available) {
            _settings.value = editor.copy(error = PluginMessage(R.string.plugin_library_sign_in))
            return
        }
        val generation = settingsGeneration
        _settings.value = editor.copy(saving = true, error = null, cloudNotice = null)
        viewModelScope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    val installed = pluginDataStore.scrapers.first().singleOrNull { it.id == editor.scraperId }
                        ?: error("Addon removed")
                    val repo = pluginDataStore.repositories.first().singleOrNull { it.id == installed.repositoryId }
                        ?: error("Repository removed")
                    require(ExtensionLibrarySync.linkedIds(listOf(repo)) == setOf(releaseId) &&
                        installed.id == "${repo.id}:provider")
                    val fields = PluginSettingsSchema.read(pluginDataStore.getScraperCode(installed.id) ?: error("Missing code"))
                    require(fields == editor.fields && authRepository.getCurrentUserId() == owner)
                    if (restore) {
                        val response = authRepository.pullAccountSyncItems(
                            scope = ExtensionSettingsBackup.SCOPE, profileId = ExtensionLibrarySync.PROFILE,
                            limit = 5000, expectedUserId = owner
                        ).getOrThrow()
                        ExtensionSettingsBackup.restore(releaseId, fields, response)
                    } else {
                        val response = authRepository.pushAccountSyncItems(
                            ExtensionSettingsBackup.backup(releaseId, fields, editor.drafts), expectedUserId = owner
                        ).getOrThrow()
                        require(org.json.JSONObject(response).optInt("updated_count", -1) == 1)
                        emptyMap()
                    }
                }
                require(authRepository.getCurrentUserId() == owner)
                if (generation == settingsGeneration) _settings.update { it?.copy(
                    saving = false, drafts = it.drafts + restored,
                    cloudNotice = when {
                        !restore -> R.string.plugin_settings_cloud_saved
                        restored.isEmpty() -> R.string.plugin_settings_cloud_empty
                        else -> R.string.plugin_settings_cloud_restored
                    }
                ) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (generation == settingsGeneration) _settings.update {
                    it?.copy(saving = false, error = PluginMessage(R.string.plugin_settings_cloud_error))
                }
            }
        }
    }

    internal fun saveAddonSettings() {
        val editor = _settings.value ?: return
        if (editor.loading || editor.saving || editor.fields.isEmpty()) return
        val invalid = editor.fields.firstOrNull {
            runCatching { it.value(editor.drafts[it.key] ?: it.defaultValue) }.isFailure
        }
        if (invalid != null) {
            _settings.value = editor.copy(fieldError = invalid.key,
                error = PluginMessage(R.string.plugin_settings_invalid, listOf(invalid.label)))
            return
        }
        val generation = settingsGeneration
        _settings.value = editor.copy(saving = true, error = null, fieldError = null)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val installed = pluginDataStore.scrapers.first().any {
                        it.id == editor.scraperId && it.type == RepositoryType.JS_PLUGIN
                    }
                    require(installed)
                    val current = PluginSettingsSchema.read(pluginDataStore.getScraperCode(editor.scraperId)
                        ?: error("Missing plugin code"))
                    require(current == editor.fields) { "Settings schema changed" }
                    pluginDataStore.setScraperSettings(editor.scraperId,
                        PluginSettingsSchema.validated(current, editor.drafts))
                }
                if (generation == settingsGeneration) {
                    _settings.value = null
                    _uiState.update { it.copy(successMessage = PluginMessage(R.string.plugin_settings_saved)) }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (generation == settingsGeneration) _settings.value =
                    editor.copy(saving = false, error = PluginMessage(R.string.plugin_settings_save_error))
            }
        }
    }

    fun localFilePickerUnavailable() {
        _uiState.update { it.copy(errorMessage = PluginMessage(R.string.plugin_local_picker_unavailable)) }
    }

    fun importLocalPlugin(uri: Uri) {
        if (_uiState.value.isAddingRepo || !supportsLocalImport) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingRepo = true, errorMessage = null, successMessage = null) }
            try {
                val (name, bytes) = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                        ?: error("Missing file name")
                    val data = resolver.openInputStream(uri)?.use { LocalPluginPackage.readBounded(it) }
                        ?: error("Cannot open file")
                    name to data
                }
                val repo = pluginManager.importLocalPlugin(name, bytes).getOrThrow()
                _uiState.update { it.copy(successMessage = PluginMessage(R.string.plugin_local_success, listOf(repo.scraperCount))) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { it.copy(errorMessage = PluginMessage(R.string.plugin_error_add_repo, listOf(e.message.orEmpty()))) }
            } finally {
                _uiState.update { it.copy(isAddingRepo = false) }
            }
        }
    }

    private fun addRepository(url: String) {
        if (url.isBlank()) {
            _uiState.update { it.copy(errorMessage = PluginMessage(R.string.plugin_error_invalid_url)) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isAddingRepo = true, errorMessage = null) }

            val result = pluginManager.addRepository(url)

            result.fold(
                onSuccess = { repo ->
                    _uiState.update {
                        it.copy(
                            isAddingRepo = false,
                            successMessage = PluginMessage(
                                R.string.plugin_repo_added_with_providers,
                                listOf(repo.scraperCount)
                            )
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isAddingRepo = false,
                            errorMessage = PluginMessage(
                                R.string.plugin_error_add_repo,
                                listOf(e.message ?: "")
                            )
                        )
                    }
                }
            )
        }
    }

    private fun removeRepository(repoId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            pluginManager.removeRepository(repoId)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    successMessage = PluginMessage(R.string.plugin_repo_removed)
                )
            }
        }
    }

    private fun refreshRepository(repoId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            val result = pluginManager.refreshRepository(repoId)

            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = PluginMessage(R.string.plugin_repo_refreshed)
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = PluginMessage(
                                R.string.plugin_error_refresh,
                                listOf(e.message ?: "")
                            )
                        )
                    }
                }
            )
        }
    }

    private fun toggleScraper(scraperId: String, enabled: Boolean) {
        viewModelScope.launch {
            pluginManager.toggleScraper(scraperId, enabled)
        }
    }

    private fun toggleAllScrapersForRepo(repoId: String, enabled: Boolean) {
        viewModelScope.launch {
            pluginManager.toggleAllScrapersForRepo(repoId, enabled)
        }
    }

    private fun confirmPendingScraperEnable() {
        val pending = _uiState.value.pendingScraperEnable ?: return
        _uiState.update { it.copy(pendingScraperEnable = null) }
        viewModelScope.launch {
            pluginManager.toggleScraper(pending.scraperId, true)
        }
    }

    private fun dismissPendingScraperEnable() {
        _uiState.update { it.copy(pendingScraperEnable = null) }
    }

    private fun setPluginsEnabled(enabled: Boolean) {
        if (isReadOnly) return
        viewModelScope.launch {
            pluginManager.setPluginsEnabled(enabled)
        }
    }

    private fun setGroupStreamsByRepository(enabled: Boolean) {
        if (isReadOnly) return
        viewModelScope.launch {
            pluginManager.setGroupStreamsByRepository(enabled)
        }
    }

    private fun testScraper(scraperId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTesting = true, testScraperId = scraperId, testResults = null, testDiagnostics = null) }

            val result = pluginManager.testScraper(scraperId)

            result.fold(
                onSuccess = { (results, diagnostics) ->
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            testResults = results,
                            testDiagnostics = diagnostics,
                            successMessage = if (results.isEmpty()) {
                                PluginMessage(R.string.plugin_test_no_results)
                            } else {
                                PluginMessage(
                                    R.string.plugin_test_found_streams,
                                    listOf(results.size)
                                )
                            }
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            testResults = emptyList(),
                            testDiagnostics = null,
                            errorMessage = PluginMessage(
                                R.string.plugin_error_test,
                                listOf(e.message ?: "Error")
                            )
                        )
                    }
                }
            )
        }
    }

    private fun resetAllPlugins() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            pluginManager.clearAllPlugins()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    successMessage = PluginMessage(R.string.plugin_all_cleared)
                )
            }
        }
    }


    private fun normalizeUrlForComparison(url: String): String {
        return url.trim().trimEnd('/').lowercase()
    }

    private fun startQrMode() {}
        fun stopQrMode() {}
    private fun confirmPendingRepoChange() {}
    private fun rejectPendingRepoChange() {}
    override fun onCleared() {
        super.onCleared()
    }
}
