package com.arflix.tv.core.plugin.cloudstream

import com.arflix.tv.domain.model.ExternalPluginEntry
import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalRepoParserTest {
    private val parser = ExternalRepoParser(Moshi.Builder().build())

    @Test
    fun resolvesRelativePluginAndIconUrlsAndRejectsUnsafeEntries() {
        val entries = listOf(
            ExternalPluginEntry(name = "Demo", internalName = "Demo", url = "../build/demo.cs3", iconUrl = "/icon.png"),
            ExternalPluginEntry(name = "Duplicate", internalName = "Demo", url = "duplicate.cs3"),
            ExternalPluginEntry(name = "Unsafe scheme", internalName = "Unsafe", url = "file:///data/local/tmp/test.cs3"),
            ExternalPluginEntry(name = "Unsafe name", internalName = "../outside", url = "ok.cs3")
        )
        val result = parser.normalizeEntries("https://example.test/repos/plugins.json", entries)
        assertEquals(1, result.size)
        assertEquals("https://example.test/build/demo.cs3", result.single().url)
        assertEquals("https://example.test/icon.png", result.single().iconUrl)
    }
}
