package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.PluginRepository
import com.arflix.tv.domain.model.LocalPluginUpdateInfo
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class ExtensionLibrarySyncTest {
    private val hash = "a".repeat(64)
    private val entry = GitHubExtensionRelease.Entry("example", "Example.js", "extensions",
        "getStreams", null, 2, 10, hash, GitHubExtensionRelease.BASE + "Example.js")
    private val repo = PluginRepository("local-id", "Example", "local-plugin:$hash",
        localSourceFilename = "Example.js")

    @Test fun onlyVerifiedOrLinkedLocalEntriesAreSaved() {
        assertEquals(setOf("example"), ExtensionLibrarySync.installedIds(listOf(entry), listOf(repo)))
        assertEquals(setOf("example"), ExtensionLibrarySync.installedIds(listOf(entry),
            listOf(repo.copy(url = "local-plugin:" + "b".repeat(64), githubReleaseId = entry.id))))
        val unrelated = listOf(
            repo.copy(url = "local-plugin:" + "b".repeat(64)),
            repo.copy(url = "https://example.org/repository", githubReleaseId = entry.id),
            repo.copy(localUpdate = LocalPluginUpdateInfo("publisher", 1, "https://example.org", "key"))
        )
        assertTrue(ExtensionLibrarySync.installedIds(listOf(entry), unrelated).isEmpty())
    }

    @Test fun automaticBookmarkBackupRecognizesOnlyPreviouslyLinkedPackages() {
        val linked = repo.copy(githubReleaseId = entry.id, githubReleaseVersion = 2)
        assertEquals(setOf(entry.id), ExtensionLibrarySync.linkedIds(listOf(linked)))
        assertTrue(ExtensionLibrarySync.linkedIds(listOf(repo, linked.copy(githubReleaseVersion = null),
            linked.copy(githubReleaseId = "../bad"), linked.copy(url = "https://example.org/repo"))).isEmpty())
    }

    @Test fun uploadsOnlyMissingIdsAndNoSecrets() {
        val json = ExtensionLibrarySync.newBookmarks(setOf("example", "other"), setOf("other", "remote"))
        val item = JsonParser.parseString(json).asJsonArray.single().asJsonObject
        assertEquals("example", item["entity_key"].asString)
        assertEquals(ExtensionLibrarySync.SCOPE, item["scope"].asString)
        assertEquals(ExtensionLibrarySync.PROFILE, item["profile_id"].asString)
        assertEquals(setOf("schema"), item["payload"].asJsonObject.keySet())
        assertFalse(item["deleted"].asBoolean)
        assertEquals("[]", ExtensionLibrarySync.newBookmarks(setOf("example"), setOf("example")))
        assertTrue(runCatching { ExtensionLibrarySync.newBookmarks(setOf("../bad"), emptySet()) }.isFailure)
    }

    @Test fun rejectsDeletedInvalidAndForeignScopeRows() {
        val row = """{"scope":"${ExtensionLibrarySync.SCOPE}","profile_id":"${ExtensionLibrarySync.PROFILE}","entity_key":"example","payload":{"schema":1},"deleted_at":null}"""
        val variants = listOf(row, row, row.replace("example", "../bad"),
            row.replace("null", "\"2026-12-22\""),
            row.replace(ExtensionLibrarySync.SCOPE, "watchlist"),
            row.replace(ExtensionLibrarySync.PROFILE, "other"),
            row.replace("{\"schema\":1}", "[]"),
            row.replace("{\"schema\":1}", "{\"schema\":2}"),
            row.replace("{\"schema\":1}", "{\"schema\":\"1\"}"))
        assertEquals(setOf("example"), ExtensionLibrarySync.readCloudIds(variants.joinToString(",", "[", "]")))
        assertTrue(ExtensionLibrarySync.readCloudIds("[]").isEmpty())
        assertTrue(runCatching { ExtensionLibrarySync.readCloudIds("{}") }.isFailure)
    }
}
