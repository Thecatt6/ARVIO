package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.PluginRepository
import com.arflix.tv.domain.model.ScraperInfo
import com.arflix.tv.domain.model.canUseGitHubRelease
import com.google.gson.Gson
import org.junit.Assert.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class GitHubExtensionReleaseTest {
    private val payload = "module.exports.getStreams = async () => [];".toByteArray()
    private val hash = LocalPluginUpdateProtocol.sha256(payload)
    private val entry = GitHubExtensionRelease.Entry("example", "Example.js", "extensions",
        "getStreams", null, 6, payload.size, hash, GitHubExtensionRelease.BASE + "Example.js")
    private fun manifest(files: List<GitHubExtensionRelease.Entry> = listOf(entry)) =
        GitHubExtensionRelease.Manifest(1, GitHubExtensionRelease.REPOSITORY, GitHubExtensionRelease.TAG,
            6, "a".repeat(40), LocalPluginUpdateProtocol.sha256(files.sortedBy { it.fileName }
                .joinToString("") { "${it.sha256}  ${it.fileName}\n" }.toByteArray()), files)
    private val repo = PluginRepository("local-id", "Example", "local-plugin:$hash",
        localSourceFilename = "Example.js")
    private val scraper = ScraperInfo("local-id:provider", "Example", "", "1", "provider.js",
        listOf("movie"), true, true, null, emptyList(), repo.id, null, localCodeGeneration = hash)

    @Test fun validatesManifestAndPackage() {
        val parsed = GitHubExtensionRelease.parse(Gson().toJson(manifest()))
        assertEquals(entry, GitHubExtensionRelease.entryFor(repo, parsed))
        GitHubExtensionRelease.verifyPackage(entry, payload)
        assertTrue(runCatching { GitHubExtensionRelease.verifyPackage(entry, payload + 0.toByte()) }.isFailure)
        assertTrue(runCatching { GitHubExtensionRelease.verifyPackage(entry, payload.map { 0.toByte() }.toByteArray()) }.isFailure)
    }

    @Test fun rejectsWrongRepositoryDuplicateUnsafeNameUrlHashSizeAndContract() {
        val cases = listOf(
            manifest().copy(repository = "other/repo"),
            manifest().copy(schemaVersion = 2),
            manifest().copy(contentHash = "0".repeat(64)),
            manifest(listOf(entry, entry)),
            manifest(listOf(entry.copy(fileName = "../Example.js"))),
            manifest(listOf(entry.copy(url = "https://example.org/Example.js"))),
            manifest(listOf(entry.copy(size = LocalPluginPackage.MAX_BYTES + 1))),
            manifest(listOf(entry.copy(version = 7))),
            manifest(listOf(entry.copy(contract = "handleResource")))
        )
        cases.forEach { assertTrue(runCatching { GitHubExtensionRelease.parse(Gson().toJson(it)) }.isFailure) }
    }

    @Test fun rejectsRollbackAndSameVersionMutationAndChangedIdentity() {
        assertTrue(runCatching { GitHubExtensionRelease.entryFor(repo.copy(githubReleaseVersion = 7), manifest()) }.isFailure)
        assertTrue(runCatching { GitHubExtensionRelease.entryFor(repo.copy(githubReleaseVersion = 6,
            url = "local-plugin:" + "0".repeat(64)), manifest()) }.isFailure)
        assertTrue(runCatching { GitHubExtensionRelease.entryFor(repo.copy(githubReleaseId = "other"), manifest()) }.isFailure)
        assertEquals(entry, GitHubExtensionRelease.entryFor(repo.copy(githubReleaseVersion = 6), manifest()))
    }

    @Test fun catalogRecognizesManualAndReleaseInstallsWithoutMatchingArbitraryPackages() {
        assertTrue(GitHubExtensionRelease.matchesInstalled(entry, repo))
        assertTrue(GitHubExtensionRelease.matchesInstalled(entry, repo.copy(url = "local-plugin:" + "0".repeat(64))))
        assertTrue(GitHubExtensionRelease.matchesInstalled(entry, repo.copy(githubReleaseId = entry.id, name = "Renamed", localSourceFilename = null)))
        assertFalse(GitHubExtensionRelease.matchesInstalled(entry, repo.copy(url = "https://example.org/repo", githubReleaseId = entry.id)))
        assertFalse(GitHubExtensionRelease.matchesInstalled(entry, repo.copy(url = "local-plugin:" + "0".repeat(64), localSourceFilename = "Other.js")))
    }
    @Test fun onlyHttpsGitHubCdnRedirectsAccepted() {
        assertTrue(GitHubExtensionRelease.allowedRedirect("https://release-assets.githubusercontent.com/file?signature=example".toHttpUrl()))
        for (url in listOf("http://release-assets.githubusercontent.com/file",
            "https://release-assets.githubusercontent.com.evil.example/file",
            "https://user@release-assets.githubusercontent.com/file",
            "https://objects.githubusercontent.com:8443/file", "https://example.org/file")) {
            assertFalse(GitHubExtensionRelease.allowedRedirect(url.toHttpUrl()))
        }
    }

    @Test fun standaloneOnlyAndProviderIdentityAndEnabledPreserved() {
        assertTrue(repo.canUseGitHubRelease(listOf(scraper)))
        assertTrue(repo.copy(localSourceFilename = null).canUseGitHubRelease(listOf(scraper)))
        assertFalse(repo.copy(localSourceFilename = "Example.zip").canUseGitHubRelease(listOf(scraper)))
        assertFalse(repo.canUseGitHubRelease(listOf(scraper, scraper.copy(id = "different"))))
        assertFalse(repo.canUseGitHubRelease(listOf(scraper.copy(filename = "other.js"))))
        val next = LocalPluginUpdateProtocol.mergeUpdatedScrapers(listOf(scraper), repo.id,
            listOf(scraper.copy(version = "6", enabled = false)))
        assertEquals(scraper.id, next.single().id)
        assertTrue(next.single().enabled)
        val disabled = LocalPluginUpdateProtocol.mergeUpdatedScrapers(listOf(scraper.copy(enabled = false)),
            repo.id, listOf(scraper.copy(version = "6", enabled = true)))
        assertFalse(disabled.single().enabled)
    }
}
