package com.arflix.tv.dlna

import com.arflix.tv.data.model.StreamSource

/**
 * One browsable entry of the phone's DLNA catalog. A container is a folder; a non-container
 * is a playable item. [stream] is the ARVIO source the server resolves on demand, while
 * [streamUrl]/[headers] describe an already-resolved resource (used by the cast proxy).
 */
data class DlnaCatalogItem(
    val id: String,
    val parentId: String,
    val title: String,
    val isContainer: Boolean = false,
    val childCount: Int = 0,
    val creator: String? = null,
    val posterUrl: String? = null,
    val mimeType: String? = null,
    val durationMs: Long? = null,
    val streamUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val stream: StreamSource? = null,
    val date: String? = null,
)

/**
 * In-memory, copy-on-write catalog. The HTTP server reads it on every request, so publishing
 * a new list is a single atomic swap and a TV never sees a half-built tree.
 */
object DlnaCatalog {
    const val ROOT_ID = "0"

    private val lock = Any()
    private var items: List<DlnaCatalogItem> = emptyList()
    private var version = 0

    fun publish(list: List<DlnaCatalogItem>) = synchronized(lock) {
        items = list
        version++
    }

    fun replaceChildren(parentId: String, children: List<DlnaCatalogItem>) = synchronized(lock) {
        items = items.filterNot { it.parentId == parentId } + children
        version++
    }

    fun addItem(item: DlnaCatalogItem) = synchronized(lock) {
        items = items + item
        version++
    }

    fun removeItem(id: String) = synchronized(lock) {
        items = items.filterNot { it.id == id }
        version++
    }

    fun clear() = synchronized(lock) {
        items = emptyList()
        version++
    }

    fun childrenOf(parentId: String): List<DlnaCatalogItem> = synchronized(lock) {
        items.filter { it.parentId == parentId }
    }

    fun item(id: String): DlnaCatalogItem? = synchronized(lock) {
        items.firstOrNull { it.id == id }
    }

    fun snapshot(): List<DlnaCatalogItem> = synchronized(lock) { items }

    /** ContentDirectory UpdateID: changes on every publish so renderers refresh. */
    fun version(): Int = synchronized(lock) { version }
}
