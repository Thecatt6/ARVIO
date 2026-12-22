package com.arflix.tv.core.plugin

import com.arflix.tv.data.api.LocalResourceStreamApi
import com.arflix.tv.data.api.StreamApi
import com.arflix.tv.data.api.StremioCatalogResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class LocalResourceStreamApiTest {
    @Test fun `local resources never reach remote transport`() = runBlocking {
        val remote = Proxy.newProxyInstance(StreamApi::class.java.classLoader, arrayOf(StreamApi::class.java)) { _, _, _ ->
            error("Remote transport must not be used")
        } as StreamApi
        val calls = mutableListOf<String>()
        val api = LocalResourceStreamApi(remote) { _, resource ->
            calls.add(resource)
            when (resource) {
                "catalog" -> """{"metas":[{"id":"demo:1","name":"Demo"}]}"""
                "meta" -> """{"meta":{"id":"demo:1","name":"Demo"}}"""
                else -> """{"streams":[{"url":"https://example.org/demo.mp4"}]}"""
            }
        }
        val base = "https://${LocalAddonProtocol.HOST}/${LocalAddonProtocol.instanceId("test")}"
        assertEquals("demo:1", api.getAddonCatalog("$base/catalog/movie/test.json").metas!!.single().id)
        assertEquals("Demo", api.getAddonMeta("$base/meta/movie/demo:1.json").meta!!.name)
        assertEquals("https://example.org/demo.mp4", api.getAddonStreams("$base/stream/movie/demo:1.json").streams!!.single().url)
        assertEquals(listOf("catalog", "meta", "stream"), calls)
    }
    @Test fun `ordinary remote requests still delegate`() = runBlocking {
        val remote = Proxy.newProxyInstance(StreamApi::class.java.classLoader, arrayOf(StreamApi::class.java)) { _, method, args ->
            assertEquals("getAddonCatalog", method.name)
            assertEquals("https://example.org/catalog/movie/test.json", args[0])
            StremioCatalogResponse(emptyList())
        } as StreamApi
        val api = LocalResourceStreamApi(remote) { _, _ -> error("Local transport must not be used") }
        assertEquals(emptyList<Any>(), api.getAddonCatalog("https://example.org/catalog/movie/test.json").metas)
    }
}
