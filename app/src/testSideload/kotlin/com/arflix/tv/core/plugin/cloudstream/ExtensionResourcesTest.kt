package com.arflix.tv.core.plugin.cloudstream

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExtensionResourcesTest {
    @Test fun packageNameComesFromCompiledTableNotHostApplication() {
        val table = ByteBuffer.allocate(300).order(ByteOrder.LITTLE_ENDIAN)
        table.putShort(2).putShort(12).putInt(300).putInt(1)
        table.putShort(0x0200).putShort(288).putInt(288).putInt(0x7f)
        table.put("fixture.cs3.settings".toByteArray(Charsets.UTF_16LE))
        assertEquals(listOf("fixture.cs3.settings"), ExtensionResources.packageNames(table.array()))
        assertTrue(ExtensionResources.packageNames(byteArrayOf(1, 2)).isEmpty())
    }

    @Test fun malformedPackageChunkIsRejectedWithoutReadingBeyondTable() {
        val table = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        table.putShort(2).putShort(12).putInt(24).putInt(1)
        table.putShort(0x0200).putShort(288).putInt(288)
        assertTrue(ExtensionResources.packageNames(table.array()).isEmpty())
    }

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
