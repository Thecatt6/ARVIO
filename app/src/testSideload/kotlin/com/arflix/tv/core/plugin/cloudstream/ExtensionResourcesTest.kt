package com.arflix.tv.core.plugin.cloudstream

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExtensionResourcesTest {
    @Test fun onlyArchivesWithCompiledResourceTableNeedResources() {
        val archive = File.createTempFile("cs3-test-", ".cs3")
        try {
            for (hasResources in listOf(false, true)) {
                ZipOutputStream(archive.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("manifest.json"))
                    zip.write("{}".toByteArray())
                    zip.closeEntry()
                    if (hasResources) {
                        zip.putNextEntry(ZipEntry("resources.arsc"))
                        zip.write(byteArrayOf(0))
                        zip.closeEntry()
                    }
                }
                assertEquals(hasResources, ExtensionResources.hasResourceTable(archive))
            }
        } finally {
            archive.delete()
        }
    }
}
