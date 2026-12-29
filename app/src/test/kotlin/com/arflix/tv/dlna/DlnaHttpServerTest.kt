package com.arflix.tv.dlna

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class DlnaHttpServerTest {

    private lateinit var server: DlnaHttpServer
    private var upstream: NanoHTTPD? = null

    @Before
    fun setUp() {
        DlnaCatalog.clear()
        server = DlnaHttpServer(
            port = 0,
            catalog = DlnaCatalog,
            resolver = { null },
            lanIp = { "127.0.0.1" },
            uuid = "uuid-test",
            friendlyName = "ARVIO Test",
        )
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
    }

    @After
    fun tearDown() {
        server.stop()
        upstream?.stop()
        upstream = null
        DlnaCatalog.clear()
    }

    private fun get(path: String): Pair<Int, String> {
        val conn = URL("http://127.0.0.1:${server.listeningPort}$path").openConnection() as HttpURLConnection
        conn.connectTimeout = 3_000
        conn.readTimeout = 3_000
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to body
    }

    private fun post(path: String, body: String, soapAction: String): Pair<Int, String> {
        val conn = URL("http://127.0.0.1:${server.listeningPort}$path").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 3_000
        conn.readTimeout = 3_000
        conn.setRequestProperty("Content-Type", "text/xml; charset=utf-8")
        conn.setRequestProperty("SOAPAction", soapAction)
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to text
    }

    private fun browse(objectId: String): Pair<Int, String> {
        val soap = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:Browse xmlns:u=\"urn:schemas-upnp-org:service:ContentDirectory:1\">" +
            "<ObjectID>$objectId</ObjectID>" +
            "<BrowseFlag>BrowseDirectChildren</BrowseFlag>" +
            "<Filter>*</Filter><StartingIndex>0</StartingIndex>" +
            "<RequestedCount>0</RequestedCount><SortCriteria></SortCriteria>" +
            "</u:Browse></s:Body></s:Envelope>"
        return post("/ContentDirectory/control", soap, "urn:schemas-upnp-org:service:ContentDirectory:1#Browse")
    }

    @Test
    fun servesDeviceDescription() {
        val (code, body) = get("/description.xml")
        assertEquals(200, code)
        assertTrue(body.contains("urn:schemas-upnp-org:device:MediaServer:1"))
        assertTrue(body.contains("ARVIO Test"))
        assertTrue(body.contains("uuid:uuid-test"))
        assertTrue(body.contains("/ContentDirectory/control"))
    }

    @Test
    fun browseReturnsChildrenAsDidl() {
        DlnaCatalog.publish(
            listOf(
                DlnaCatalogItem(id = "c", parentId = DlnaCatalog.ROOT_ID, title = "Film", isContainer = true, childCount = 1),
                DlnaCatalogItem(id = "c:0", parentId = "c", title = "EP1", mimeType = "video/mp4", streamUrl = "http://example.com/v.mp4"),
            )
        )
        val (code, body) = browse(DlnaCatalog.ROOT_ID)
        assertEquals(200, code)
        assertTrue(body.contains("BrowseResponse"))
        assertTrue(body.contains("Film"))
        assertTrue(body.contains("object.container"))

        val (childCode, childBody) = browse("c")
        assertEquals(200, childCode)
        assertTrue(childBody.contains("EP1"))
        assertTrue(childBody.contains("/media/"))
        assertTrue(childBody.contains("http-get:*:video/mp4:*"))
    }

    @Test
    fun browseMetadataReturnsTheItemItself() {
        DlnaCatalog.publish(
            listOf(DlnaCatalogItem(id = "c", parentId = DlnaCatalog.ROOT_ID, title = "Film", isContainer = true, childCount = 0))
        )
        val soap = "<?xml version=\"1.0\"?>" +
            "<u:Browse xmlns:u=\"urn:schemas-upnp-org:service:ContentDirectory:1\">" +
            "<ObjectID>c</ObjectID><BrowseFlag>BrowseMetadata</BrowseFlag>" +
            "<Filter>*</Filter><StartingIndex>0</StartingIndex><RequestedCount>0</RequestedCount>" +
            "</u:Browse>"
        val (code, body) = post("/ContentDirectory/control", soap, "urn:schemas-upnp-org:service:ContentDirectory:1#Browse")
        assertEquals(200, code)
        assertTrue(body.contains("<NumberReturned>1</NumberReturned>"))
        assertTrue(body.contains("Film"))
    }

    @Test
    fun mediaResourceProxiesAnAlreadyResolvedItem() {
        val up = object : NanoHTTPD(0) {
            override fun serve(session: IHTTPSession): Response =
                newFixedLengthResponse(Response.Status.OK, "video/mp4", "hello")
        }
        up.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        upstream = up
        DlnaCatalog.publish(
            listOf(
                DlnaCatalogItem(
                    id = "v",
                    parentId = DlnaCatalog.ROOT_ID,
                    title = "Video",
                    mimeType = "video/mp4",
                    streamUrl = "http://127.0.0.1:${up.listeningPort}/v.mp4",
                )
            )
        )
        val (code, body) = get("/media/v/Video")
        assertEquals(200, code)
        assertEquals("hello", body)
    }

    @Test
    fun mediaResourceUsesResolverWhenItemHasNoDirectUrl() {
        val up = object : NanoHTTPD(0) {
            override fun serve(session: IHTTPSession): Response =
                newFixedLengthResponse(Response.Status.OK, "video/mp4", "resolved")
        }
        up.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        upstream = up
        val resolving = DlnaHttpServer(
            port = 0,
            catalog = DlnaCatalog,
            resolver = { ResolvedDlnaMedia("http://127.0.0.1:${up.listeningPort}/v.mp4", emptyMap(), "video/mp4") },
            lanIp = { "127.0.0.1" },
            uuid = "uuid-test",
            friendlyName = "ARVIO Test",
        )
        resolving.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        try {
            DlnaCatalog.publish(
                listOf(DlnaCatalogItem(id = "v", parentId = DlnaCatalog.ROOT_ID, title = "Video"))
            )
            val conn = URL("http://127.0.0.1:${resolving.listeningPort}/media/v/Video")
                .openConnection() as HttpURLConnection
            assertEquals(200, conn.responseCode)
            assertEquals("resolved", conn.inputStream.bufferedReader().use { it.readText() })
            conn.disconnect()
        } finally {
            resolving.stop()
        }
    }

    @Test
    fun unknownPathIsNotFound() {
        val (code, _) = get("/nope")
        assertEquals(404, code)
    }
}
