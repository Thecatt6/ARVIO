package com.arflix.tv.core.plugin

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Separate explicit backup; never used by library background sync. */
internal object ExtensionSettingsBackup {
    const val SCOPE = "arvio_local_extension_settings_v1"
    private val idPattern = Regex("[A-Za-z0-9_-]{1,100}")
    private fun allowed(field: PluginSettingField): Boolean =
        field.cloudBackup && field.type in setOf(PluginSettingType.BOOLEAN, PluginSettingType.CHOICE)

    fun backup(id: String, fields: List<PluginSettingField>, drafts: Map<String, String>): String {
        require(id.matches(idPattern))
        val values = JsonObject()
        fields.filter(::allowed).forEach { field ->
            val raw = drafts[field.key] ?: field.defaultValue
            when (val value = field.value(raw)) {
                is Boolean -> values.addProperty(field.key, value)
                is String -> values.addProperty(field.key, value)
                else -> error("Unsupported portable setting")
            }
        }
        require(values.size() > 0) { "No portable settings" }
        return JsonArray().apply {
            add(JsonObject().apply {
                addProperty("scope", SCOPE)
                addProperty("profile_id", ExtensionLibrarySync.PROFILE)
                addProperty("entity_key", id)
                addProperty("deleted", false)
                add("payload", JsonObject().apply {
                    addProperty("schema", 1)
                    add("values", values)
                })
            })
        }.toString()
    }

    /** Restore to a draft only; unknown fields, changed enum options and secrets stay untouched. */
    fun restore(id: String, fields: List<PluginSettingField>, json: String): Map<String, String> {
        require(id.matches(idPattern))
        val rows = JsonParser.parseString(json).asJsonArray
        require(rows.size() <= 5000)
        val match = rows.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject }
            .singleOrNull { row ->
                row.get("scope")?.toString() == "\"$SCOPE\"" &&
                    row.get("profile_id")?.toString() == "\"${ExtensionLibrarySync.PROFILE}\"" &&
                    row.get("entity_key")?.toString() == "\"$id\"" &&
                    row.get("deleted_at")?.isJsonNull == true
            } ?: return emptyMap()
        val payload = match.get("payload")?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyMap()
        if (payload.get("schema")?.toString() != "1") return emptyMap()
        val values = payload.get("values")?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyMap()
        return fields.filter(::allowed).mapNotNull { field ->
            val primitive = values.get(field.key)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
                ?: return@mapNotNull null
            if ((field.type == PluginSettingType.BOOLEAN && !primitive.isBoolean) ||
                (field.type == PluginSettingType.CHOICE && !primitive.isString)) return@mapNotNull null
            val raw = primitive.asString
            if (runCatching { field.value(raw) }.isSuccess) field.key to raw else null
        }.toMap()
    }
}
