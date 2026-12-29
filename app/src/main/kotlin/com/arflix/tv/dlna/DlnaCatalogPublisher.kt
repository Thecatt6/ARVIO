package com.arflix.tv.dlna

import com.arflix.tv.data.model.StreamSource

/**
 * Feeds the DLNA catalog from the player: the current title becomes a container of its
 * resolved streams, and the stream actually playing becomes an "In riproduzione" entry.
 * The server resolves each entry on demand through [DlnaServerManager.resolver].
 */
object DlnaCatalogPublisher {
    const val LIBRARY_ID = "arvio-library"
    const val NOW_ID = "arvio-now"

    fun publishTitle(title: String, streams: List<StreamSource>, nowPlaying: StreamSource?) {
        if (streams.isEmpty() && nowPlaying == null) {
            DlnaCatalog.clear()
            return
        }
        val safeTitle = title.trim().takeUnless { it.isEmpty() } ?: "ARVIO"
        val libraryChildren = streams.mapIndexed { index, stream ->
            DlnaCatalogItem(
                id = "$LIBRARY_ID:$index",
                parentId = LIBRARY_ID,
                title = streamLabel(stream),
                mimeType = streamMimeType(stream.url),
                stream = stream,
            )
        }
        val nowChildren = listOfNotNull(
            nowPlaying?.let { playing ->
                DlnaCatalogItem(
                    id = "$NOW_ID:0",
                    parentId = NOW_ID,
                    title = streamLabel(playing),
                    mimeType = streamMimeType(playing.url),
                    stream = playing,
                )
            }
        )
        val root = buildList {
            if (libraryChildren.isNotEmpty()) {
                add(
                    DlnaCatalogItem(
                        id = LIBRARY_ID,
                        parentId = DlnaCatalog.ROOT_ID,
                        title = safeTitle,
                        isContainer = true,
                        childCount = libraryChildren.size,
                    )
                )
            }
            if (nowChildren.isNotEmpty()) {
                add(
                    DlnaCatalogItem(
                        id = NOW_ID,
                        parentId = DlnaCatalog.ROOT_ID,
                        title = "In riproduzione",
                        isContainer = true,
                        childCount = nowChildren.size,
                    )
                )
            }
        }
        DlnaCatalog.publish(root + libraryChildren + nowChildren)
    }

    fun streamLabel(stream: StreamSource): String {
        val parts = listOf(stream.source, stream.quality, stream.size)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return parts.joinToString(" · ").ifBlank { "Stream" }
    }

    fun streamMimeType(url: String?): String {
        val path = url?.substringBefore('?')?.lowercase() ?: return "video/mp4"
        return when {
            path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".avi") -> "video/x-msvideo"
            path.endsWith(".ts") || path.endsWith(".m2ts") -> "video/mp2t"
            path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
            path.endsWith(".mov") -> "video/quicktime"
            else -> "video/mp4"
        }
    }
}
