package com.arflix.tv.core.plugin.cloudstream

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import java.io.File
import java.util.zip.ZipFile

/** Loads the resource table in a .cs3 archive without adding it to ARVIO's own resources. */
internal object ExtensionResources {
    fun hasResourceTable(archive: File): Boolean = ZipFile(archive).use {
        it.getEntry("resources.arsc") != null
    }

    fun load(context: Context, archive: File): Resources {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return loadModern(context, archive)
            } catch (modernError: Exception) {
                // Older extension archives may need the legacy asset path mechanism.
                try {
                    return loadLegacy(context, archive)
                } catch (legacyError: Exception) {
                    legacyError.addSuppressed(modernError)
                    throw legacyError
                }
            }
        }
        return loadLegacy(context, archive)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun loadModern(context: Context, archive: File): Resources {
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
            return resources
        } catch (error: Exception) {
            loader.removeProvider(provider)
            provider.close()
            throw error
        }
    }

    @Suppress("DEPRECATION")
    private fun loadLegacy(context: Context, archive: File): Resources {
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
        try {
            val cookie = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
                .invoke(assets, archive.absolutePath) as Int
            check(cookie != 0) { "Android rejected the extension resource archive" }
            return Resources(assets, context.resources.displayMetrics, context.resources.configuration)
        } catch (error: Exception) {
            assets.close()
            throw error
        }
    }
}
