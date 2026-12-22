package com.arflix.tv.updater

import org.junit.Assert.*
import org.junit.Test

class ReleaseSelectionTest {
    private fun apk(name: String) = GitHubAssetDto(name, "https://example.org/$name", 100)
    @Test fun compatibleAbiBeforeUniversalWithoutWrongArchitectureFallback() {
        val arm = apk("ARVIO-arm64-v8a-release.apk")
        val x64 = apk("ARVIO-x86_64-release.apk")
        val x86 = apk("ARVIO-x86-release.apk")
        val universal = apk("ARVIO-universal.apk")
        assertEquals(arm, AbiSelector.chooseBestApkAsset(listOf(x64, universal, arm), listOf("arm64-v8a")))
        assertEquals(x86, AbiSelector.chooseBestApkAsset(listOf(x64, x86), listOf("x86")))
        assertNull(AbiSelector.chooseBestApkAsset(listOf(x64), listOf("x86")))
        assertEquals(universal, AbiSelector.chooseBestApkAsset(listOf(x64, universal), listOf("arm64-v8a")))
    }
    @Test fun rejectsDebugPlayUnsignedAndNonApk() {
        val assets = listOf(apk("ARVIO-debug.apk"), apk("ARVIO-play.apk"), apk("ARVIO-unsigned.apk"),
            apk("ARVIO-beta.apk"), apk("ARVIO-diagnostics.apk"), apk("notes.txt"))
        assertNull(AbiSelector.chooseBestApkAsset(assets, listOf("arm64-v8a")))
        val release = apk("ARVIO-sideload-release.apk")
        assertEquals(release, AbiSelector.chooseBestApkAsset(assets + release, listOf("arm64-v8a")))
    }
    @Test fun stableTagsAndNoArbitraryFallback() {
        assertTrue(VersionUtils.isRemoteNewer("v2.6.2", "2.6.1-debug"))
        assertTrue(VersionUtils.isRemoteNewer("2.10.0", "2.9.9"))
        assertFalse(VersionUtils.isRemoteNewer("v2.6.1", "2.6.1-debug"))
        assertFalse(VersionUtils.isRemoteNewer("2.5.0", "2.6.1"))
        assertFalse(VersionUtils.isRemoteNewer("latest", "2.6.1"))
        assertFalse(VersionUtils.isRemoteNewer("v3.0.0-beta", "2.6.1"))
        assertFalse(VersionUtils.isRemoteNewer("v3.0.0", "unknown"))
        assertFalse(VersionUtils.isStableTag("v99999999999999999999"))
    }
}
