package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.LocalPluginUpdateInfo
import com.arflix.tv.domain.model.ScraperInfo
import com.google.gson.Gson
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.KeyFactory
import java.security.AlgorithmParameters
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec

internal data class LocalPluginRelease(
    val id: String,
    val version: Int,
    val format: String,
    val packageUrl: String,
    val sha256: String,
    val signature: String
)

internal object LocalPluginUpdateProtocol {
    private const val PREFIX = "// @arvio-update "
    const val MAX_FEED_BYTES = 16 * 1024
    private val idPattern = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}")
    private val digestPattern = Regex("[0-9a-f]{64}")
    private val gson = Gson()

    fun readScript(code: String): LocalPluginUpdateInfo? {
        val declarations = code.take(65_536).lineSequence().take(24)
            .filter { it.startsWith(PREFIX) }.toList()
        if (declarations.isEmpty()) return null
        require(declarations.size == 1) { "Duplicate update declaration" }
        return gson.fromJson(declarations.single().removePrefix(PREFIX), LocalPluginUpdateInfo::class.java)
            .also { validate(it) }
    }

    fun url(raw: String): HttpUrl {
        require(raw.length <= 2048 && raw.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) { "Invalid URL" }
        val url = raw.toHttpUrlOrNull() ?: error("Invalid URL")
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
            url.encodedQuery == null && url.fragment == null && url.host.contains('.') &&
            url.host.any { it in 'a'..'z' } && !url.host.contains(':') && !url.host.endsWith(".local")) {
            "Public HTTPS URL required"
        }
        require(raw == url.toString()) { "Use canonical HTTPS URL" }
        return url
    }

    fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    fun validate(info: LocalPluginUpdateInfo) {
        require(info.id.matches(idPattern) && info.version >= 1) { "Invalid publisher identity/version" }
        url(info.feedUrl)
        publicKey(info.publicKey)
    }

    private fun publicKey(hex: String): ECPublicKey {
        require(hex.length in 140..300 && hex.matches(Regex("[0-9a-f]+"))) { "Invalid update key" }
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unhex(hex))) as? ECPublicKey
            ?: error("Invalid EC update key")
        val params = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
        require(key.params.curve == params.curve && key.params.generator == params.generator &&
            key.params.order == params.order && key.params.cofactor == params.cofactor) { "Expected P-256 key" }
        return key
    }

    fun parseRelease(json: String): LocalPluginRelease = gson.fromJson(json, LocalPluginRelease::class.java)
        ?: error("Invalid update manifest")

    fun verifyRelease(installed: LocalPluginUpdateInfo, format: String, release: LocalPluginRelease) {
        validate(installed)
        require(release.id == installed.id && release.version >= installed.version && release.format == format &&
            format in listOf("js", "zip") && release.sha256.matches(digestPattern)) { "Invalid release identity, version or hash" }
        require(sameOrigin(url(installed.feedUrl), url(release.packageUrl))) { "Update origin changed" }
        require(release.signature.length in 100..180 && release.signature.matches(Regex("[0-9a-f]+"))) { "Invalid signature" }
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey(installed.publicKey))
        verifier.update(signingBytes(release))
        require(verifier.verify(unhex(release.signature))) { "Update signature rejected" }
    }

    fun signingBytes(release: LocalPluginRelease): ByteArray =
        listOf("ARVIO-LOCAL-UPDATE-V1", release.id, release.version.toString(), release.format,
            release.packageUrl, release.sha256).joinToString("\n").toByteArray(Charsets.UTF_8)

    fun verifyPackage(release: LocalPluginRelease, bytes: ByteArray) {
        require(bytes.isNotEmpty() && bytes.size <= LocalPluginPackage.MAX_BYTES)
        require(sha256(bytes) == release.sha256) { "Update package hash mismatch" }
    }

    fun verifyIdentity(old: LocalPluginUpdateInfo, replacement: LocalPluginUpdateInfo?, version: Int) {
        require(replacement == old.copy(version = version) && version > old.version) { "Update identity changed" }
    }

    /** Replace only the repository's existing provider identities; preserve user toggles. */
    fun mergeUpdatedScrapers(all: List<ScraperInfo>, repoId: String, replacements: List<ScraperInfo>): List<ScraperInfo> {
        val oldIds = all.filter { it.repositoryId == repoId }.map { it.id }.toSet()
        require(replacements.all { it.repositoryId == repoId } && replacements.map { it.id }.distinct().size == replacements.size &&
            oldIds == replacements.map { it.id }.toSet()) { "Provider identities changed" }
        val byId = replacements.associateBy { it.id }
        return all.map { old -> byId[old.id]?.let { it.copy(enabled = old.enabled && it.manifestEnabled) } ?: old }
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun unhex(value: String): ByteArray {
        require(value.length % 2 == 0)
        return ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
