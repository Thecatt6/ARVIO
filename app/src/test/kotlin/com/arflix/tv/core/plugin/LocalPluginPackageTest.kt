package com.arflix.tv.core.plugin

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalPluginPackageTest {
    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { archive ->
            files.forEach { (path, content) ->
                archive.putNextEntry(ZipEntry(path))
                archive.write(content.toByteArray())
                archive.closeEntry()
            }
        }
        return output.toByteArray()
    }

    @Test fun readsManifestAndNestedScript() {
        val files = LocalPluginPackage.readZip(zip("manifest.json" to "{}", "src/provider.js" to "function test() {}"))
        assertEquals("{}", files["manifest.json"])
        assertEquals("function test() {}", files["src/provider.js"])
    }

    @Test fun rejectsTraversal() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalPluginPackage.readZip(zip("manifest.json" to "{}", "../provider.js" to ""))
        }
        assertFalse(LocalPluginPackage.isSafePath("/provider.js"))
        assertFalse(LocalPluginPackage.isSafePath("a\\provider.js"))
    }

    @Test fun rejectsMissingManifest() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalPluginPackage.readZip(zip("provider.js" to ""))
        }
    }

    @Test fun rejectsUnexpectedFiles() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalPluginPackage.readZip(zip("manifest.json" to "{}", "bin.dex" to ""))
        }
    }

    @Test fun rejectsOversizedInputAndExpandedArchive() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalPluginPackage.readBounded(ByteArray(9).inputStream(), 8)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LocalPluginPackage.readZip(zip("manifest.json" to "{}", "provider.js" to "x".repeat(LocalPluginPackage.MAX_BYTES)))
        }
    }

    @Test fun rejectsInvalidUtf8() {
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            LocalPluginPackage.decode(byteArrayOf(0xc3.toByte(), 0x28))
        }
    }

    @Test fun removesUtf8Bom() {
        assertEquals("test", LocalPluginPackage.decode("\uFEFFtest".toByteArray()))
    }
}
