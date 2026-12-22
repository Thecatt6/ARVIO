package com.arflix.tv.core.plugin

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

internal enum class PluginSettingType { TEXT, PASSWORD, BOOLEAN, INTEGER, CHOICE, JSON }

internal data class PluginSettingField(
    val key: String,
    val label: String,
    val type: PluginSettingType,
    val defaultValue: String,
    val required: Boolean,
    val options: List<String>,
    val description: String?,
    val cloudBackup: Boolean = false
) {
    fun value(raw: String, enforceRequired: Boolean = true): Any {
        require(raw.length <= if (type == PluginSettingType.JSON) 24_000 else 2_000) { "Value too long" }
        if (enforceRequired && required) require(raw.isNotBlank()) { "Required value" }
        return when (type) {
            PluginSettingType.TEXT, PluginSettingType.PASSWORD -> raw
            PluginSettingType.BOOLEAN -> raw.toBooleanStrict()
            PluginSettingType.INTEGER -> raw.toIntOrNull() ?: error("Invalid integer")
            PluginSettingType.CHOICE -> raw.also { require(it in options) { "Invalid choice" } }
            PluginSettingType.JSON -> raw.also {
                validateJsonDocument(it)
            }
        }
    }

    fun draft(stored: Any?): String {
        val raw = when (stored) {
            is String -> stored
            is Boolean -> if (type == PluginSettingType.BOOLEAN) stored.toString() else defaultValue
            is Number -> if (type == PluginSettingType.INTEGER && stored.toDouble() == stored.toInt().toDouble())
                stored.toInt().toString() else defaultValue
            else -> defaultValue
        }
        return if (runCatching { value(raw, false) }.isSuccess) raw else defaultValue
    }
}

/** Declarative metadata only: reading settings never starts or evaluates a plugin. */
internal object PluginSettingsSchema {
    private const val PREFIX = "// @arvio-settings "
    fun read(code: String): List<PluginSettingField> {
        val declarations = code.take(65_536).removePrefix("\uFEFF").lineSequence().take(20)
            .filter { it.startsWith(PREFIX) }.toList()
        if (declarations.isEmpty()) return emptyList()
        require(declarations.size == 1) { "Duplicate settings declaration" }
        val root = JsonParser.parseString(declarations.single().removePrefix(PREFIX))
        require(root.isJsonArray && root.asJsonArray.size() in 1..24) { "Invalid settings declaration" }
        val result = root.asJsonArray.map { element ->
            require(element.isJsonObject) { "Invalid settings field" }
            val obj = element.asJsonObject
            val key = obj.string("key") ?: error("Missing settings key")
            require(key.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,63}"))) { "Invalid settings key" }
            val label = obj.string("label") ?: error("Missing settings label")
            require(label.isNotBlank() && label.length <= 100) { "Invalid settings label" }
            val type = PluginSettingType.valueOf((obj.string("type") ?: "text").uppercase(java.util.Locale.ROOT))
            val options = obj.get("options")?.let { arr ->
                require(arr.isJsonArray && arr.asJsonArray.size() in 1..12) { "Invalid choices" }
                arr.asJsonArray.map {
                    require(it.isJsonPrimitive && it.asJsonPrimitive.isString) { "Invalid choice" }
                    it.asString.also { value -> require(value.length in 1..120) }
                }.also { require(it.distinct().size == it.size) }
            } ?: emptyList()
            require((type == PluginSettingType.CHOICE) == options.isNotEmpty()) { "Choice options required" }
            val default = obj.get("default")?.let {
                require(it.isJsonPrimitive) { "Invalid default value" }
                it.asString
            } ?: when (type) {
                PluginSettingType.BOOLEAN -> "false"
                PluginSettingType.INTEGER -> "0"
                PluginSettingType.CHOICE -> options.first()
                PluginSettingType.JSON -> "{}"
                else -> ""
            }
            val required = obj.get("required")?.let {
                require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean)
                it.asBoolean
            } ?: false
            val description = obj.string("description")?.also { require(it.length <= 500) }
            require(type != PluginSettingType.PASSWORD || default.isEmpty()) { "Password defaults are not allowed" }
            val cloudBackup = obj.get("cloudBackup")?.let {
                require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean) { "Invalid cloud backup flag" }
                it.asBoolean
            } ?: false
            // Only explicit boolean/enumerated choices are portable. Never arbitrary strings,
            // passwords, JSON or numeric values (which may be PINs).
            PluginSettingField(key, label, type, default, required, options, description,
                cloudBackup && type in setOf(PluginSettingType.BOOLEAN, PluginSettingType.CHOICE)).also {
                it.value(default, false)
            }
        }
        require(result.map { it.key }.distinct().size == result.size) { "Duplicate settings key" }
        return result
    }

    fun effective(fields: List<PluginSettingField>, saved: Map<String, Any>): Map<String, Any> =
        saved + fields.associate { it.key to it.value(it.draft(saved[it.key]), false) }

    fun validated(fields: List<PluginSettingField>, drafts: Map<String, String>): Map<String, Any> =
        fields.associate { it.key to it.value(drafts[it.key] ?: it.defaultValue) }

    private fun JsonObject.string(key: String): String? = get(key)?.let {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isString) { "Invalid string field" }
        it.asString
    }
}

/** Match the JavaScript JSON.parse contract rather than Gson's lenient tree parser. */
private fun validateJsonDocument(raw: String) {
    JsonReader(StringReader(raw)).use { reader ->
        require(reader.peek() in listOf(JsonToken.BEGIN_OBJECT, JsonToken.BEGIN_ARRAY))
        fun read(depth: Int) {
            require(depth <= 32) { "JSON nesting too deep" }
            when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    reader.beginObject()
                    val keys = mutableSetOf<String>()
                    while (reader.hasNext()) {
                        require(keys.add(reader.nextName())) { "Duplicate JSON key" }
                        read(depth + 1)
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> {
                    reader.beginArray()
                    while (reader.hasNext()) read(depth + 1)
                    reader.endArray()
                }
                JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
                JsonToken.BOOLEAN -> reader.nextBoolean()
                JsonToken.NULL -> reader.nextNull()
                else -> error("Invalid JSON")
            }
        }
        read(0)
        require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing JSON content" }
    }
}
