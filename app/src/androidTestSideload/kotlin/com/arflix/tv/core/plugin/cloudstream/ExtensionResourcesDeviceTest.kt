package com.arflix.tv.core.plugin.cloudstream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arflix.tv.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ExtensionResourcesDeviceTest {
    @Test fun compiledResourcesAreLoadedInSeparateResourcesInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val archive = File(context.applicationInfo.sourceDir)
        assertTrue(ExtensionResources.hasResourceTable(archive))
        val hostResources = context.resources
        val resourceName = hostResources.getResourceEntryName(R.string.cs3_settings_loading)
        val packageName = hostResources.getResourcePackageName(R.string.cs3_settings_loading)

        // The APK provides a real compiled resource table, unlike the JVM zip fixture.
        val first = ExtensionResources.load(context, archive)
        val second = ExtensionResources.load(context, archive)
        assertNotSame(hostResources, first)
        assertNotSame(first, second)
        val firstId = first.getIdentifier(resourceName, "string", packageName)
        val secondId = second.getIdentifier(resourceName, "string", packageName)
        assertNotEquals(0, firstId)
        assertNotEquals(0, secondId)
        assertEquals(hostResources.getString(R.string.cs3_settings_loading), first.getString(firstId))
        assertEquals(first.getString(firstId), second.getString(secondId))
    }
}
