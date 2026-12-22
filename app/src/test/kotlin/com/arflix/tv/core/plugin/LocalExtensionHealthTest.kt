package com.arflix.tv.core.plugin

import org.junit.Assert.*
import org.junit.Test

class LocalExtensionHealthTest {
    @Test fun recognizesOriginalAndBomNormalizedFile() {
        val code = "module.exports = {};"
        val digest = LocalPluginUpdateProtocol.sha256(code.toByteArray())
        val bomDigest = LocalPluginUpdateProtocol.sha256(("\uFEFF" + code).toByteArray())
        assertEquals(LocalExtensionHealth.Status.OK, LocalExtensionHealth.checkStandalone(code, digest))
        assertEquals(LocalExtensionHealth.Status.OK, LocalExtensionHealth.checkStandalone(code, bomDigest))
        assertEquals(LocalExtensionHealth.Status.DAMAGED, LocalExtensionHealth.checkStandalone(code + " ", digest))
        assertEquals(LocalExtensionHealth.Status.MISSING, LocalExtensionHealth.checkStandalone(null, digest))
        assertEquals(LocalExtensionHealth.Status.DAMAGED, LocalExtensionHealth.checkStandalone("", digest))
        assertEquals(LocalExtensionHealth.Status.UNKNOWN, LocalExtensionHealth.checkStandalone(code, "bad"))
    }
}
