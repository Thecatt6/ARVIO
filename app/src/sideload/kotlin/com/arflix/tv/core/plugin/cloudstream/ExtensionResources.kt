package com.arflix.tv.core.plugin.cloudstream

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.annotation.RequiresApi
import java.io.File
import java.util.zip.ZipFile

/** Loads the resource table in a .cs3 archive without adding it to ARVIO's own resources. */
internal object ExtensionResources {
    fun hasResourceTable(archive: File): Boolean = ZipFile(archive).use {
        it.getEntry("resources.arsc") != null
    }

    /**
     * Read package names from the compiled resource table. CS3 archives do not
     * contain AndroidManifest.xml, so PackageManager cannot identify the package.
     */
    internal fun packageNames(table: ByteArray): List<String> {
        val buffer = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        if (table.size < 12 || buffer.getShort(0).toInt() != 0x0002) return emptyList()
        val end = buffer.getInt(4)
        var offset = buffer.getShort(2).toInt() and 0xffff
        if (end !in 12..table.size || offset !in 12..end) return emptyList()
        val names = mutableListOf<String>()
        while (offset <= end - 8) {
            val kind = buffer.getShort(offset).toInt() and 0xffff
            val headerSize = buffer.getShort(offset + 2).toInt() and 0xffff
            val size = buffer.getInt(offset + 4)
            if (headerSize < 8 || size < headerSize || size > end - offset) break
            if (kind == 0x0200 && headerSize >= 268) {
                val name = String(table, offset + 12, 256, Charsets.UTF_16LE).substringBefore('\u0000')
                if (name.isNotBlank()) names.add(name)
            }
            offset += size
        }
        return names.distinct()
    }

    private data class SettingsLayoutProbe(val packages: List<String>) {
        fun verify(resources: Resources) {
            check(packages.isNotEmpty()) { "CS3 resource package is missing" }
            for (resourcePackage in packages) {
                val id = resources.getIdentifier("settings", "layout", resourcePackage)
                if (id != 0) {
                    resources.getLayout(id).close()
                    Log.d("Cs3Settings", "Verified settings layout in $resourcePackage: 0x${id.toString(16)}")
                    return
                }
            }
            error("Compiled settings layout cannot be resolved in ${packages.joinToString()}")
        }
    }

    private fun settingsProbe(archive: File): SettingsLayoutProbe? = ZipFile(archive).use { zip ->
        // The conventional CS3 settings layout is named explicitly in the archive.
        // For resource tables without that layout, a programmatic settings UI may be valid.
        if (zip.getEntry("res/layout/settings.xml") == null) return@use null
        val table = zip.getEntry("resources.arsc") ?: error("Missing resources.arsc")
        require(table.size in 12..(10L * 1024 * 1024)) { "Invalid resource table size" }
        SettingsLayoutProbe(packageNames(zip.getInputStream(table).use { it.readBytes() }))
    }

    fun load(context: Context, archive: File): Resources {
        val probe = settingsProbe(archive)
        // CloudStream uses a standalone AssetManager for .cs3 archives. A loader
        // can accept the archive yet silently fail name resolution on Android.
        try {
            return loadLegacy(context, archive, probe)
        } catch (legacyError: Exception) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw legacyError
            Log.w("Cs3Settings", "Legacy resource loader failed; trying Android ResourcesLoader", legacyError)
            try {
                return loadModern(context, archive, probe)
            } catch (modernError: Exception) {
                modernError.addSuppressed(legacyError)
                throw modernError
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun loadModern(context: Context, archive: File, probe: SettingsLayoutProbe?): Resources {
        // Start from framework-only resources, not ARVIO's package: both the host and a
        // plugin may use the same 0x7f resource IDs. Each extension gets its own loader.
        val resources = context.createPackageContext("android", 0)
            .createConfigurationContext(Configuration(context.resources.configuration))
            .resources
        val provider = ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY).use {
            ResourcesProvider.loadFromApk(it)
        }
        val loader = ResourcesLoader()
        try {
            loader.addProvider(provider)
            resources.addLoaders(loader)
            probe?.verify(resources)
            return resources
        } catch (error: Exception) {
            resources.removeLoaders(loader)
            loader.removeProvider(provider)
            provider.close()
            throw error
        }
    }

    @Suppress("DEPRECATION")
    private fun loadLegacy(context: Context, archive: File, probe: SettingsLayoutProbe?): Resources {
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
        try {
            val cookie = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
                .invoke(assets, archive.absolutePath) as Int
            check(cookie != 0) { "Android rejected the extension resource archive" }
            return Resources(assets, context.resources.displayMetrics, context.resources.configuration).also {
                probe?.verify(it)
            }
        } catch (error: Exception) {
            assets.close()
            throw error
        }
    }
}
