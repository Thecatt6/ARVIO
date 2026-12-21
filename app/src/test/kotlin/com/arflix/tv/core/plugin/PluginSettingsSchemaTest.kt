package com.arflix.tv.core.plugin

import org.junit.Assert.*
import org.junit.Test

class PluginSettingsSchemaTest {
    private val source = """// @arvio-settings [{"key":"name","label":"Name","default":"Demo"},{"key":"enabled","label":"Enabled","type":"boolean","default":true},{"key":"number","label":"Number","type":"integer","default":3},{"key":"mode","label":"Mode","type":"choice","options":["a","b"]},{"key":"json","label":"JSON","type":"json","default":"{}"},{"key":"secret","label":"Secret","type":"password","required":true}]
        |throw Error("must not execute");
    """.trimMargin()

    @Test fun schemaReadDoesNotExecuteSourceAndAppliesTypedDefaults() {
        val fields = PluginSettingsSchema.read(source)
        val effective = PluginSettingsSchema.effective(fields, mapOf("number" to 7.0, "legacy" to "preserved"))
        assertEquals(6, fields.size)
        assertEquals("Demo", effective["name"])
        assertEquals(true, effective["enabled"])
        assertEquals(7, effective["number"])
        assertEquals("a", effective["mode"])
        assertEquals("{}", effective["json"])
        assertEquals("preserved", effective["legacy"])
    }

    @Test fun validDraftsAreTyped() {
        val fields = PluginSettingsSchema.read(source)
        val values = PluginSettingsSchema.validated(fields, mapOf("enabled" to "false", "number" to "-4",
            "mode" to "b", "json" to """{"ok":true}""", "secret" to "token"))
        assertEquals(false, values["enabled"])
        assertEquals(-4, values["number"])
        assertEquals("token", values["secret"])
    }

    @Test fun invalidFieldsRejected() {
        val fields = PluginSettingsSchema.read(source)
        for ((key, value) in listOf("number" to "0.5", "mode" to "c", "enabled" to "yes",
            "json" to "{invalid: true}", "json" to "{\"x\":1,\"x\":2}", "json" to "[] {}",
            "json" to "x", "secret" to "")) {
            assertTrue(runCatching {
                PluginSettingsSchema.validated(fields, mapOf("secret" to "token", key to value))
            }.isFailure)
        }
    }

    @Test fun legacyAndMalformedSchemasHandled() {
        assertTrue(PluginSettingsSchema.read("module.exports.getStreams = () => [];").isEmpty())
        assertTrue(runCatching { PluginSettingsSchema.read(source + "\n" + source) }.isFailure)
        assertTrue(runCatching { PluginSettingsSchema.read("""// @arvio-settings [{"key":"x","label":"X","type":"password","default":"embedded token"}]""") }.isFailure)
        assertTrue(runCatching { PluginSettingsSchema.read("""// @arvio-settings [{"key":"x","label":"X"},{"key":"x","label":"Y"}]""") }.isFailure)
    }

    @Test fun invalidStoredValuesFallBackToDefaults() {
        val fields = PluginSettingsSchema.read(source)
        val effective = PluginSettingsSchema.effective(fields, mapOf("number" to "wrong", "mode" to "unknown"))
        assertEquals(3, effective["number"])
        assertEquals("a", effective["mode"])
    }
}
