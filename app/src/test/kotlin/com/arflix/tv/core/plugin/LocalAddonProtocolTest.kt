package com.arflix.tv.core.plugin

import org.junit.Assert.*
import org.junit.Test

class LocalAddonProtocolTest {
    private val id = LocalAddonProtocol.instanceId("local-test:provider")
    private val base = "https://${LocalAddonProtocol.HOST}/$id"

    @Test fun `declaration is static and opt in`() {
        assertNull(LocalAddonProtocol.read("module.exports.getStreams = () => []"))
        val manifest = LocalAddonProtocol.read("""// @arvio-addon {"id":"dev.example","name":"Example","types":["movie"],"resources":["catalog","meta","stream"],"idPrefixes":["example:"],"catalogs":[{"id":"test","type":"movie","name":"Test","extra":["search","skip"]}]}""")!!
        assertEquals("example:", manifest.idPrefixes!!.single())
        assertEquals("test", manifest.catalogs.single().id)
        assertEquals(3, manifest.resources.size)
    }
    @Test fun `catalog route decodes values without splitting encoded separators`() {
        val request = LocalAddonProtocol.route("$base/catalog/movie/test/search=a%26b%3Dc&skip=20.json", "catalog")
        assertEquals(id, request.addonId)
        assertEquals(mapOf("search" to "a&b=c", "skip" to "20"), request.extra)
        assertEquals("25", LocalAddonProtocol.route("$base/catalog/movie/test.json?skip=25", "catalog").extra["skip"])
    }
    @Test fun `meta and stream native ids are decoded`() {
        assertEquals("example:42", LocalAddonProtocol.route("$base/meta/movie/example%3A42.json", "meta").id)
        assertEquals("example:42:1:2", LocalAddonProtocol.route("$base/stream/series/example%3A42%3A1%3A2.json", "stream").id)
    }
    @Test fun `reject different origins and unsupported routes`() {
        for (url in listOf("https://example.org/$id/catalog/movie/test.json", "$base/catalog/movie/test/skip=-1.json", "$base/stream/movie/test.json")) {
            assertTrue(runCatching { LocalAddonProtocol.route(url, "catalog") }.isFailure)
        }
        assertTrue(runCatching { LocalAddonProtocol.read("""// @arvio-addon {"id":"dev.example","name":"Example","types":["movie"],"resources":["meta"]}""") }.isFailure)
    }
}
