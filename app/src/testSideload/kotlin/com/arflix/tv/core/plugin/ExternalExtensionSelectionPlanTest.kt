package com.arflix.tv.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalExtensionSelectionPlanTest {
    @Test fun refreshNeverAddsNewExtensions() {
        val plan = planExternalExtensionSelection(setOf("old"), null)
        assertEquals(setOf("old"), plan.targetIds)
        assertEquals(emptySet<String>(), plan.removeIds)
    }

    @Test fun emptyRepositoryRefreshDoesNotDownloadAnything() {
        val plan = planExternalExtensionSelection(emptySet(), null)
        assertEquals(emptySet<String>(), plan.targetIds)
        assertEquals(emptySet<String>(), plan.removeIds)
    }

    @Test fun explicitChoiceInstallsSelectedAndRemovesUnchecked() {
        val plan = planExternalExtensionSelection(setOf("keep", "remove"), setOf("keep", "new"))
        assertEquals(setOf("keep", "new"), plan.targetIds)
        assertEquals(setOf("remove"), plan.removeIds)
    }

    @Test fun explicitEmptyChoiceRemovesAll() {
        val plan = planExternalExtensionSelection(setOf("old"), emptySet())
        assertEquals(emptySet<String>(), plan.targetIds)
        assertEquals(setOf("old"), plan.removeIds)
    }
}
