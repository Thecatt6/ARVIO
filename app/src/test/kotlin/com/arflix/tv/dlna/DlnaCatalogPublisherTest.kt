package com.arflix.tv.dlna

import com.arflix.tv.data.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaCatalogPublisherTest {

    private fun stream(source: String, url: String) = StreamSource(
        source = source,
        addonName = "Fprime",
        quality = "1080p",
        size = "2.1 GB",
        url = url,
    )

    @Test
    fun publishesTitleContainerWithStreamsAndNowPlaying() {
        DlnaCatalog.clear()
        val stream = stream("Fprime", "https://example.com/movie.mp4")
        DlnaCatalogPublisher.publishTitle("Film", listOf(stream), stream)

        val root = DlnaCatalog.childrenOf(DlnaCatalog.ROOT_ID)
        assertEquals(2, root.size)
        val library = root.first { it.id == DlnaCatalogPublisher.LIBRARY_ID }
        assertEquals("Film", library.title)
        assertEquals(1, library.childCount)
        val item = DlnaCatalog.childrenOf(library.id).single()
        assertEquals(stream, item.stream)
        assertEquals("video/mp4", item.mimeType)
        val now = root.first { it.id == DlnaCatalogPublisher.NOW_ID }
        assertEquals("In riproduzione", now.title)
    }

    @Test
    fun emptyInputClearsTheCatalog() {
        DlnaCatalog.addItem(DlnaCatalogItem(id = "a", parentId = DlnaCatalog.ROOT_ID, title = "A"))
        DlnaCatalogPublisher.publishTitle("", emptyList(), null)
        assertTrue(DlnaCatalog.snapshot().isEmpty())
    }

    @Test
    fun labelJoinsSourceQualityAndSize() {
        val label = DlnaCatalogPublisher.streamLabel(
            stream("Fprime", "https://example.com/movie.mp4").copy(size = "")
        )
        assertEquals("Fprime · 1080p", label)
    }

    @Test
    fun mimeTypeFollowsTheExtension() {
        assertEquals("application/vnd.apple.mpegurl", DlnaCatalogPublisher.streamMimeType("https://e/live.m3u8?x=1"))
        assertEquals("application/dash+xml", DlnaCatalogPublisher.streamMimeType("https://e/manifest.mpd"))
        assertEquals("video/x-matroska", DlnaCatalogPublisher.streamMimeType("https://e/film.mkv"))
        assertEquals("video/mp4", DlnaCatalogPublisher.streamMimeType(null))
    }

    @Test
    fun nullStreamStaysResolvableAsNull() {
        val item = DlnaCatalogItem(id = "x", parentId = DlnaCatalog.ROOT_ID, title = "X")
        assertNull(item.stream)
        assertNotNull(item)
    }
}
