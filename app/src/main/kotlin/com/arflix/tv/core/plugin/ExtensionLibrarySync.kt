package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.PluginRepository
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Account-wide bookmark library. Only identifiers are saved, never executable code or settings. */
internal object ExtensionLibrarySync {
    const val SCOPE = "arvio_local_extension_library_v1"
    const val PROFILE = "account"
    private val validId = Regex("[A-Za-z0-9_-]{1,100}")

    /** Only installations previously linked to this release channel by a verified install/update. */
    fun linkedIds(repos: List<PluginRepository>): Set<String> = repos.mapNotNullTo(linkedSetOf()) { repo ->
        repo.githubReleaseId?.takeIf { id ->
            id.matches(validId) && repo.localUpdate == null && repo.url.startsWith("local-plugin:") &&
                (repo.githubReleaseVersion ?: 0) > 0
        }
    }

    /** Unlinked legacy files must match the verified release digest, not merely its filename. */
    fun installedIds(entries: List<GitHubExtensionRelease.Entry>, repos: List<PluginRepository>): Set<String> =
        entries.filter { entry -> repos.any { repo ->
            repo.localUpdate == null && repo.url.startsWith("local-plugin:") &&
                (repo.githubReleaseId == entry.id || repo.url == "local-plugin:${entry.sha256}")
        } }.mapTo(linkedSetOf()) { it.id }

    fun readCloudIds(json: String): Set<String> {
        val rows = JsonParser.parseString(json).asJsonArray
        require(rows.size() <= 5000) { "Too many cloud rows" }
        return rows.mapNotNullTo(linkedSetOf()) { row ->
            if (!row.isJsonObject) return@mapNotNullTo null
            val obj = row.asJsonObject
            fun string(key: String) = obj.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            val id = string("entity_key") ?: return@mapNotNullTo null
            if (string("scope") != SCOPE || string("profile_id") != PROFILE ||
                !obj.has("deleted_at") || !obj.get("deleted_at").isJsonNull || !id.matches(validId)) return@mapNotNullTo null
            val payload = obj.get("payload")?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNullTo null
            if (payload.get("schema")?.toString() != "1") return@mapNotNullTo null
            id
        }
    }

    /** Only new entries are uploaded, avoiding overwrites and unnecessary delta events. */
    fun newBookmarks(local: Set<String>, cloud: Set<String>): String = JsonArray().apply {
        (local - cloud).sorted().forEach { id ->
            require(id.matches(validId))
            add(JsonObject().apply {
                addProperty("scope", SCOPE)
                addProperty("profile_id", PROFILE)
                addProperty("entity_key", id)
                add("payload", JsonObject().apply { addProperty("schema", 1) })
                addProperty("deleted", false)
            })
        }
    }.toString()
}
