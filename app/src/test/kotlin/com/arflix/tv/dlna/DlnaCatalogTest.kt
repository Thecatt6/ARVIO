package com.arflix.tv.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaCatalogTest {

    @Test
    fun publishReplacesEverythingAndChildrenAreScoped() {
        val folder = DlnaCatalogItem(id = "c", parentId = DlnaCatalog.ROOT_ID, title = "Film", isContainer = true, childCount = 1)
        val child = DlnaCatalogItem(id = "c:0", parentId = "c", title = "EP1")
        DlnaCatalog.publish(listOf(folder, child))

        assertEquals(listOf(folder), DlnaCatalog.childrenOf(DlnaCatalog.ROOT_ID))
        assertEquals(listOf(child), DlnaCatalog.childrenOf("c"))
        assertEquals(child, DlnaCatalog.item("c:0"))
        assertNull(DlnaCatalog.item("missing"))
    }

    @Test
    fun mutationsBumpVersionSoRenderersRefresh() {
        DlnaCatalog.clear()
        val base = DlnaCatalog.version()
        val item = DlnaCatalogItem(id = "a", parentId = DlnaCatalog.ROOT_ID, title = "A")
        DlnaCatalog.addItem(item)
        assertTrue(DlnaCatalog.version() > base)
        val afterAdd = DlnaCatalog.version()
        DlnaCatalog.removeItem("a")
        assertTrue(DlnaCatalog.version() > afterAdd)
        assertNull(DlnaCatalog.item("a"))
    }

    @Test
    fun addItemKeepsExistingSiblings() {
        DlnaCatalog.clear()
        DlnaCatalog.addItem(DlnaCatalogItem(id = "a", parentId = DlnaCatalog.ROOT_ID, title = "A"))
        DlnaCatalog.addItem(DlnaCatalogItem(id = "b", parentId = DlnaCatalog.ROOT_ID, title = "B"))
        assertEquals(2, DlnaCatalog.childrenOf(DlnaCatalog.ROOT_ID).size)
    }
}
