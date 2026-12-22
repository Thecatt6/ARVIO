package com.arflix.tv.core.plugin

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class ExtensionSettingsBackupTest {
    private val fields = PluginSettingsSchema.read("""// @arvio-settings [{"key":"language","label":"Language","type":"choice","options":["it","en"],"cloudBackup":true},{"key":"enabled","label":"Enabled","type":"boolean","cloudBackup":true},{"key":"secret","label":"API key","type":"password","cloudBackup":true},{"key":"url","label":"URL","cloudBackup":true},{"key":"pin","label":"PIN","type":"integer","cloudBackup":true},{"key":"json","label":"JSON","type":"json","cloudBackup":true},{"key":"private","label":"Private","type":"boolean"}]""")
    @Test fun onlyExplicitSafeOptionsIncluded() {
        val raw = ExtensionSettingsBackup.backup("example", fields,
            mapOf("language" to "en", "enabled" to "true", "secret" to "token", "url" to "https://example.org", "pin" to "1234", "json" to "{}", "private" to "true"))
        val row = JsonParser.parseString(raw).asJsonArray.single().asJsonObject
        val values = row["payload"].asJsonObject["values"].asJsonObject
        assertEquals(setOf("language", "enabled"), values.keySet())
        assertEquals("en", values["language"].asString)
        assertTrue(values["enabled"].asBoolean)
        assertFalse(raw.contains("token"))
        assertTrue(runCatching { ExtensionSettingsBackup.backup("example", fields, mapOf("enabled" to "wrong")) }.isFailure)
    }

    @Test fun restoreRejectsSecretsAndInvalidOrForeignValues() {
        val valid = JsonParser.parseString(ExtensionSettingsBackup.backup("example", fields,
            mapOf("language" to "en", "enabled" to "true"))).asJsonArray
        val row = valid.single().asJsonObject
        row.add("deleted_at", com.google.gson.JsonNull.INSTANCE)
        val values = row["payload"].asJsonObject["values"].asJsonObject
        values.addProperty("secret", "bad")
        values.addProperty("private", true)
        assertEquals(mapOf("language" to "en", "enabled" to "true"),
            ExtensionSettingsBackup.restore("example", fields, valid.toString()))
        assertTrue(ExtensionSettingsBackup.restore("different", fields, valid.toString()).isEmpty())
        values.addProperty("language", "invalid")
        values.addProperty("enabled", "true")
        assertTrue(ExtensionSettingsBackup.restore("example", fields, valid.toString()).isEmpty())
        row.addProperty("deleted_at", "2026-12-22")
        assertTrue(ExtensionSettingsBackup.restore("example", fields, valid.toString()).isEmpty())
    }
}
