package com.arflix.tv.core.plugin.cloudstream

import android.app.Activity
import android.content.res.Resources
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.plugins.Plugin
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudstreamCompatibilityTest {
    @Test
    fun cloudstreamActivityJvmSignaturesAreAvailable() {
        val type = CommonActivity::class.java
        assertEquals(type, type.getField("INSTANCE").type)
        assertEquals(Activity::class.java, type.getMethod("getActivity").returnType)
        type.getMethod("setActivityInstance", Activity::class.java)
        type.getMethod("showToast", String::class.java, Int::class.javaObjectType)
        type.getMethod("showToast", Int::class.javaPrimitiveType, Int::class.javaObjectType)
        type.getMethod("showToast", Activity::class.java, String::class.java, Int::class.javaObjectType)
        type.getMethod("showToast", Activity::class.java, Int::class.javaPrimitiveType, Int::class.javaObjectType)
    }

    @Test
    fun optionalResourcesPropertyHasExpectedJvmType() {
        val type = Plugin::class.java
        assertEquals(Resources::class.java, type.getMethod("getResources").returnType)
        type.getMethod("setResources", Resources::class.java)
    }
}
