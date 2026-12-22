package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.PluginRepository
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import okhttp3.HttpUrl

/** Separate, explicitly trusted GitHub release channel; not an ECDSA publisher feed. */
internal object GitHubExtensionRelease {
    const val REPOSITORY = "Thecatt6/ARVIO-Local-Extensions"
    const val TAG = "extensions-latest"
    const val BASE = "https://github.com/" + REPOSITORY + "/releases/download/" + TAG + "/"
    const val MAX_MANIFEST_BYTES = 128 * 1024
    private val filename = Regex("[A-Za-z0-9_-]{1,100}\\.js")
    private val digest = Regex("[a-f0-9]{64}")
    private val identifier = Regex("[a-zA-Z0-9_-]{1,100}")

    data class Manifest(
        @SerializedName("schemaVersion") val schemaVersion: Int,
        @SerializedName("repository") val repository: String,
        @SerializedName("tag") val tag: String,
        @SerializedName("version") val version: Int,
        @SerializedName("commit") val commit: String,
        @SerializedName("contentHash") val contentHash: String,
        @SerializedName("files") val files: List<Entry>
    )
    data class Entry(
        @SerializedName("id") val id: String,
        @SerializedName("fileName") val fileName: String,
        @SerializedName("group") val group: String,
        @SerializedName("contract") val contract: String,
        @SerializedName("addonId") val addonId: String?,
        @SerializedName("version") val version: Int,
        @SerializedName("size") val size: Int,
        @SerializedName("sha256") val sha256: String,
        @SerializedName("url") val url: String
    )

    fun parse(json: String): Manifest {
        val m = Gson().fromJson(json, Manifest::class.java) ?: error("Missing release manifest")
        require(m.schemaVersion == 1 && m.repository == REPOSITORY && m.tag == TAG && m.version > 0)
        require(m.commit.matches(Regex("[a-f0-9]{40}")) && m.contentHash.matches(digest))
        require(m.files.size in 1..64 && m.files.map { it.id }.distinct().size == m.files.size &&
            m.files.map { it.fileName.lowercase(java.util.Locale.ROOT) }.distinct().size == m.files.size)
        m.files.forEach { f ->
            require(f.id.matches(identifier) && f.fileName.matches(filename) && f.url == BASE + f.fileName)
            require(f.group in setOf("extensions", "local-provider") && f.version == m.version)
            require(f.contract in setOf("getStreams", "handleResource") &&
                ((f.contract == "handleResource") == !f.addonId.isNullOrBlank()))
            require(f.size in 1..LocalPluginPackage.MAX_BYTES && f.sha256.matches(digest))
        }
        val checksums = m.files.sortedBy { it.fileName }.joinToString("") { "${it.sha256}  ${it.fileName}\n" }
        require(LocalPluginUpdateProtocol.sha256(checksums.toByteArray(Charsets.UTF_8)) == m.contentHash) {
            "Release manifest checksum mismatch"
        }
        return m
    }

    /** Legacy imports stored the filename stem only; explicit user opt-in is required. */
    fun entryFor(repo: PluginRepository, m: Manifest): Entry {
        val name = repo.localSourceFilename ?: (repo.name + ".js")
        val item = m.files.singleOrNull { it.fileName == name &&
            (repo.githubReleaseId == null || it.id == repo.githubReleaseId) }
            ?: error("No matching GitHub release asset")
        val previous = repo.githubReleaseVersion
        require(previous == null || item.version >= previous) { "Release rollback rejected" }
        require(previous != item.version || repo.url.substringAfter("local-plugin:") == item.sha256) {
            "Release content changed without increasing version"
        }
        return item
    }

    /** Identify installed packages without ever treating an unrelated signed publisher as ours. */
    fun matchesInstalled(entry: Entry, repo: PluginRepository): Boolean =
        repo.url.startsWith(com.arflix.tv.domain.model.LOCAL_PLUGIN_PREFIX) &&
            (repo.githubReleaseId == entry.id || repo.url == com.arflix.tv.domain.model.LOCAL_PLUGIN_PREFIX + entry.sha256 ||
                (repo.localUpdate == null && (repo.localSourceFilename ?: repo.name + ".js") == entry.fileName))

    fun allowedRedirect(url: HttpUrl): Boolean =
        url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
            url.fragment == null && url.host in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

    fun verifyPackage(entry: Entry, bytes: ByteArray) {
        if (bytes.size != entry.size || LocalPluginUpdateProtocol.sha256(bytes) != entry.sha256)
            throw PackageMismatch()
    }
    class PackageMismatch : IllegalArgumentException("Release size/hash mismatch")
}
