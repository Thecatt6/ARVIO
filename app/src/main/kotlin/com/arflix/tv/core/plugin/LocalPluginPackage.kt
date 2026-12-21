package com.arflix.tv.core.plugin

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/** Reads local plugin packages without extracting paths to the filesystem. */
internal object LocalPluginPackage {
    const val MAX_BYTES = 5 * 1024 * 1024
    private const val MAX_ENTRIES = 64

    fun readBounded(input: InputStream, limit: Int = MAX_BYTES): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count <= limit - output.size()) { "Plugin package exceeds size limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    fun decode(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")

    fun isSafePath(path: String): Boolean =
        path.isNotBlank() && path.length <= 240 &&
            path.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
            path.none { it == '\\' || it == ':' || it.isISOControl() }

    fun readZip(bytes: ByteArray): Map<String, String> {
        require(bytes.size <= MAX_BYTES) { "Plugin package exceeds size limit" }
        val files = linkedMapOf<String, String>()
        var count = 0
        var remaining = MAX_BYTES
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= MAX_ENTRIES) { "Too many package entries" }
                val path = entry.name.trimEnd('/')
                require(isSafePath(path)) { "Invalid package path" }
                val content = readBounded(zip, remaining)
                remaining -= content.size
                if (!entry.isDirectory) {
                    require(!files.containsKey(path)) { "Duplicate package file" }
                    require(path == "manifest.json" || path.endsWith(".js", ignoreCase = true)) {
                        "Only manifest.json and JavaScript files are supported"
                    }
                    files[path] = decode(content)
                }
                zip.closeEntry()
            }
        }
        require(files.containsKey("manifest.json")) { "Package manifest.json missing" }
        return files
    }
}
