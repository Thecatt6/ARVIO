package com.arflix.tv.core.plugin

/** Integrity check for standalone JS installs. ZIP digests cover the archive, not individual scripts. */
internal object LocalExtensionHealth {
    enum class Status { OK, MISSING, DAMAGED, UNKNOWN }

    fun checkStandalone(code: String?, packageDigest: String?): Status {
        if (code == null) return Status.MISSING
        if (code.isBlank()) return Status.DAMAGED
        if (packageDigest == null || !packageDigest.matches(Regex("[a-f0-9]{64}"))) return Status.UNKNOWN
        val bytes = code.toByteArray(Charsets.UTF_8)
        if (bytes.size > LocalPluginPackage.MAX_BYTES) return Status.DAMAGED
        if (LocalPluginUpdateProtocol.sha256(bytes) == packageDigest) return Status.OK
        // The importer strips a UTF-8 BOM; the original package digest may include it.
        val bom = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
        return if (LocalPluginUpdateProtocol.sha256(bom + bytes) == packageDigest) Status.OK else Status.DAMAGED
    }
}
