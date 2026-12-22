package com.arflix.tv.core.plugin

import com.arflix.tv.data.local.PluginDataStore
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.util.Constants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** The cloud contains bookmarks only. Background sync never installs, enables or executes code. */
@Singleton
class ExtensionLibraryRepository @Inject constructor(
    private val auth: AuthRepository,
    private val store: PluginDataStore,
    private val manager: PluginManager
) {
    internal data class Snapshot(
        val owner: String? = null,
        val ids: Set<String>? = null,
        val syncing: Boolean = false,
        val failed: Boolean = false,
        val lastSuccess: Long? = null
    )

    private val mutex = Mutex()
    private val mutableSnapshot = MutableStateFlow(Snapshot())
    internal val snapshot = mutableSnapshot.asStateFlow()
    internal val available: Boolean get() = manager.supportsLocalImport && !Constants.USE_NETLIFY_CLOUD_SYNC

    /** Run once in the application scope. Debounce repository changes, poll only while opted in. */
    suspend fun observeAutomaticSync() {
        if (!available) return
        val owner = auth.authState.map { (it as? AuthState.Authenticated)?.userId }.distinctUntilChanged()
        val installed = store.repositories.map { repos ->
            // Ignore lastUpdated, enable flags and unrelated network repositories.
            repos.filter { it.localUpdate == null && it.url.startsWith("local-plugin:") }
                .map { Triple(it.id, it.githubReleaseId, it.url) }.toSet()
        }.distinctUntilChanged()
        combine(owner, store.extensionLibraryOwner, installed) { account, optIn, repos ->
            if (account != null && account == optIn) account to repos else null
        }.distinctUntilChanged().collectLatest { target ->
            if (target == null) {
                if (mutableSnapshot.value.owner != auth.getCurrentUserId()) mutableSnapshot.value = Snapshot()
                return@collectLatest
            }
            delay(3_000) // Give sign-in/restore and multiple consecutive installs time to settle.
            while (true) {
                sync(target.first, automatic = true)
                delay(30 * 60 * 1000L)
            }
        }
    }

    internal suspend fun setAutomatic(owner: String, enabled: Boolean) {
        require(available && auth.getCurrentUserId() == owner)
        store.setExtensionLibraryOwner(if (enabled) owner else null)
        // If sign-out raced the edit, do not allow consent to survive under the old identity.
        if (auth.getCurrentUserId() != owner && store.extensionLibraryOwner.first() == owner) {
            store.setExtensionLibraryOwner(null)
        }
    }

    internal suspend fun sync(
        owner: String,
        entries: List<GitHubExtensionRelease.Entry>? = null,
        automatic: Boolean = false
    ) = mutex.withLock {
        suspend fun checkConsent() {
            currentCoroutineContext().ensureActive()
            require(available && auth.getCurrentUserId() == owner)
            require(!automatic || store.extensionLibraryOwner.first() == owner)
        }

        val previous = mutableSnapshot.value.takeIf { it.owner == owner } ?: Snapshot(owner)
        try {
            checkConsent()
            mutableSnapshot.value = previous.copy(syncing = true, failed = false)
            val repos = store.repositories.first()
            val local = ExtensionLibrarySync.linkedIds(repos).toMutableSet()
            // Catalog fetch is needed only for unlinked manual .js imports. A failed GitHub
            // lookup must not prevent linked IDs from being backed up.
            val catalog = entries ?: if (repos.any {
                it.localUpdate == null && it.githubReleaseId == null && it.url.startsWith("local-plugin:") &&
                    (it.localSourceFilename == null || it.localSourceFilename.endsWith(".js", true))
            }) manager.listGitHubExtensions().getOrNull().orEmpty() else emptyList()
            local += ExtensionLibrarySync.installedIds(catalog, repos)
            checkConsent()
            val cloud = ExtensionLibrarySync.readCloudIds(auth.pullAccountSyncItems(
                scope = ExtensionLibrarySync.SCOPE, profileId = ExtensionLibrarySync.PROFILE,
                limit = 5000, expectedUserId = owner
            ).getOrThrow())
            checkConsent()
            val missing = local - cloud
            if (missing.isNotEmpty()) {
                val response = auth.pushAccountSyncItems(
                    ExtensionLibrarySync.newBookmarks(local, cloud), expectedUserId = owner
                ).getOrThrow()
                require(JSONObject(response).optInt("updated_count", -1) == missing.size)
            }
            checkConsent()
            mutableSnapshot.value = Snapshot(owner, local + cloud, lastSuccess = System.currentTimeMillis())
        } catch (e: CancellationException) {
            mutableSnapshot.value = if (auth.getCurrentUserId() == owner) previous else Snapshot()
            throw e
        } catch (_: Exception) {
            mutableSnapshot.value = if (auth.getCurrentUserId() == owner) previous.copy(syncing = false, failed = true)
                else Snapshot()
        }
    }
}
