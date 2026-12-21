package com.arflix.tv.core.plugin

import com.arflix.tv.domain.model.LocalPluginUpdateInfo
import com.arflix.tv.domain.model.ScraperInfo
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class LocalPluginUpdateProtocolTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    private val info = LocalPluginUpdateInfo("dev.example.test", 1, "https://updates.example/feed.json", hex(pair.public.encoded))
    private val bytes = "new script".toByteArray()
    private fun release(version: Int = 2, url: String = "https://updates.example/provider.js"): LocalPluginRelease {
        val unsigned = LocalPluginRelease(info.id, version, "js", url, LocalPluginUpdateProtocol.sha256(bytes), "")
        val signature = Signature.getInstance("SHA256withECDSA").apply {
            initSign(pair.private)
            update(LocalPluginUpdateProtocol.signingBytes(unsigned))
        }.sign()
        return unsigned.copy(signature = hex(signature))
    }

    @Test fun signedReleaseAndPackageAccepted() {
        val release = release()
        LocalPluginUpdateProtocol.verifyRelease(info, "js", release)
        LocalPluginUpdateProtocol.verifyPackage(release, bytes)
        LocalPluginUpdateProtocol.verifyIdentity(info, info.copy(version = 2), 2)
    }
    @Test fun tamperedSignatureHashVersionIdFormatAndPayloadRejected() {
        val r = release()
        val invalid = listOf(r.copy(signature = "00".repeat(70)), r.copy(sha256 = "0".repeat(64)),
            r.copy(version = 3), r.copy(id = "different"), r.copy(format = "zip"))
        for (candidate in invalid) assertTrue(runCatching {
            LocalPluginUpdateProtocol.verifyRelease(info, "js", candidate)
        }.isFailure)
        assertTrue(runCatching { LocalPluginUpdateProtocol.verifyPackage(r, "changed".toByteArray()) }.isFailure)
    }
    @Test fun signedDowngradeAndForeignOriginRejected() {
        assertTrue(runCatching { LocalPluginUpdateProtocol.verifyRelease(info.copy(version = 3), "js", release()) }.isFailure)
        assertTrue(runCatching { LocalPluginUpdateProtocol.verifyRelease(info, "js", release(url = "https://evil.example/provider.js")) }.isFailure)
    }
    @Test fun URLPolicyRejectsCredentialsAndUnapprovedForms() {
        for (raw in listOf("http://updates.example/feed.json", "https://user@updates.example/feed.json",
            "https://updates.example/feed.json?secret=1", "https://updates.example/feed.json#fragment",
            "https://127.0.0.1/feed.json", "https://updates.local/feed.json")) {
            assertTrue(raw, runCatching { LocalPluginUpdateProtocol.url(raw) }.isFailure)
        }
    }
    @Test fun updateCannotChangePublisherKeyOrFeed() {
        assertTrue(runCatching { LocalPluginUpdateProtocol.verifyIdentity(info, info.copy(version = 2, feedUrl = "https://other.example/feed"), 2) }.isFailure)
        assertTrue(runCatching { LocalPluginUpdateProtocol.verifyIdentity(info, info.copy(version = 2, publicKey = "00"), 2) }.isFailure)
    }
    @Test fun preserveProviderIdsAndEnableState() {
        fun scraper(id: String, repo: String, enabled: Boolean, version: String = "1") =
            ScraperInfo(id, id, "", version, "p.js", listOf("movie"), enabled, true, null, emptyList(), repo, null)
        val a = scraper("a", "repo", true)
        val b = scraper("b", "repo", false)
        val other = scraper("c", "other", true)
        val next = LocalPluginUpdateProtocol.mergeUpdatedScrapers(listOf(a, other, b), "repo",
            listOf(a.copy(version = "2", enabled = false), b.copy(version = "2", enabled = true)))
        assertEquals(listOf("a", "c", "b"), next.map { it.id })
        assertEquals(listOf(true, true, false), next.map { it.enabled })
        assertEquals(listOf("2", "1", "2"), next.map { it.version })
        assertTrue(runCatching { LocalPluginUpdateProtocol.mergeUpdatedScrapers(listOf(a,b), "repo", listOf(a)) }.isFailure)
    }
}
