package com.arflix.tv.core.plugin

import org.junit.Assert.*
import org.junit.Test

class ExtensionRuntimeStatsTest {
    @Test fun countsResultsAndResetInvalidatesInflightRecords() {
        ExtensionRuntimeStats.clear()
        val key = ExtensionRuntimeStats.key("local-" + "a".repeat(64), "b".repeat(64))!!
        val generation = ExtensionRuntimeStats.generation()
        ExtensionRuntimeStats.record(key, generation, ExtensionRuntimeStats.Outcome.DATA, 100)
        ExtensionRuntimeStats.record(key, generation, ExtensionRuntimeStats.Outcome.EMPTY_OR_ERROR, 300)
        ExtensionRuntimeStats.record(key, generation, ExtensionRuntimeStats.Outcome.UNKNOWN, 200)
        val stats = ExtensionRuntimeStats.stats.value.getValue(key)
        assertEquals(3L, stats.requests)
        assertEquals(1L, stats.withData)
        assertEquals(1L, stats.emptyOrError)
        assertEquals(200L, stats.averageMs)
        ExtensionRuntimeStats.clear()
        ExtensionRuntimeStats.record(key, generation, ExtensionRuntimeStats.Outcome.DATA, 100)
        assertTrue(ExtensionRuntimeStats.stats.value.isEmpty())
        assertNull(ExtensionRuntimeStats.key("bad-id", "b".repeat(64)))
    }

    @Test fun checksResourceShapeWithoutRetainingPayload() {
        assertEquals(ExtensionRuntimeStats.Outcome.DATA, ExtensionRuntimeStats.resourceOutcome("stream", """{"streams":[{}]}"""))
        assertEquals(ExtensionRuntimeStats.Outcome.EMPTY_OR_ERROR, ExtensionRuntimeStats.resourceOutcome("stream", """{"streams":[]}"""))
        assertEquals(ExtensionRuntimeStats.Outcome.DATA, ExtensionRuntimeStats.resourceOutcome("meta", """{"meta":{"id":"example"}}"""))
        assertEquals(ExtensionRuntimeStats.Outcome.EMPTY_OR_ERROR, ExtensionRuntimeStats.resourceOutcome("meta", """{"meta":null}"""))
        assertEquals(ExtensionRuntimeStats.Outcome.EMPTY_OR_ERROR, ExtensionRuntimeStats.resourceOutcome("catalog", "not-json"))
        assertEquals(ExtensionRuntimeStats.Outcome.UNKNOWN, ExtensionRuntimeStats.resourceOutcome("catalog", "x".repeat(256001)))
    }

    @Test fun limitsMemory() {
        ExtensionRuntimeStats.clear()
        val generation = ExtensionRuntimeStats.generation()
        repeat(140) { ExtensionRuntimeStats.record("local-test-$it", generation, ExtensionRuntimeStats.Outcome.DATA, 20) }
        assertEquals(128, ExtensionRuntimeStats.stats.value.size)
        assertFalse("local-test-0" in ExtensionRuntimeStats.stats.value)
        ExtensionRuntimeStats.clear()
    }
}
