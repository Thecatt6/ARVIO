package com.arflix.tv.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginTorrentResultParserTest {

    @Test
    fun parsesInfoHashOnlyAndMagnetTorrentEntries() {
        val hash = "0123456789ABCDEF0123456789ABCDEF01234567"
        val json = """
            [
              {
                "title": "Pack Episode",
                "infoHash": "urn:btih:$hash",
                "fileIndex": "3",
                "sources": ["tracker:udp://tracker.opentrackr.org:1337/announce"],
                "trackers": ["https://tracker.example/announce"],
                "seeders": "42",
                "peers": 7,
                "behaviorHints": { "filename": "Show.S01E04.mkv" },
                "description": "ITA ENG"
              },
              {
                "name": "Magnet Copy",
                "url": "magnet:?xt=urn:btih:$hash&dn=Magnet",
                "fileIdx": 0
              },
              {
                "title": "Missing Both"
              },
              {
                "title": "Bad Hash Only",
                "infoHash": "[object Object]"
              }
            ]
        """.trimIndent()

        val parsed = parseLocalScraperResults(json)
        assertEquals(2, parsed.size)

        val hashOnly = parsed[0]
        assertEquals("", hashOnly.url)
        assertEquals(hash.lowercase(), hashOnly.infoHash)
        assertEquals(3, hashOnly.fileIdx)
        assertEquals(
            listOf(
                "udp://tracker.opentrackr.org:1337/announce",
                "https://tracker.example/announce"
            ),
            hashOnly.sources
        )
        assertEquals(42, hashOnly.seeders)
        assertEquals(7, hashOnly.peers)
        assertEquals("Show.S01E04.mkv", hashOnly.filename)
        assertEquals("ITA ENG", hashOnly.description)

        val magnet = parsed[1]
        assertTrue(magnet.url.startsWith("magnet:?xt=urn:btih:"))
        assertEquals(hash.lowercase(), magnet.infoHash)
        assertEquals(0, magnet.fileIdx)
        assertNull(magnet.description)
    }
}
