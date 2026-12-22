package com.arflix.tv.updater

import android.os.Build
import com.google.gson.annotations.SerializedName

data class GitHubAssetDto(
    @SerializedName("name") val name: String,
    @SerializedName("browser_download_url") val browserDownloadUrl: String,
    @SerializedName("size") val size: Long?
)

object AbiSelector {
    private val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    private val abiPattern = Regex("(?<![A-Za-z0-9])(?:arm64-v8a|armeabi-v7a|x86_64|x86)(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
    private val excludedFlavor = Regex("(?<![A-Za-z0-9])(?:debug|diagnostics|beta|play|unsigned)(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
    private val universalPattern = Regex("(?<![A-Za-z0-9])(?:universal|all)(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)

    fun chooseBestApkAsset(assets: List<GitHubAssetDto>): GitHubAssetDto? =
        chooseBestApkAsset(assets, Build.SUPPORTED_ABIS?.toList().orEmpty())

    /** Never offer a known incompatible or non-release build, even if it is the only asset. */
    internal fun chooseBestApkAsset(assets: List<GitHubAssetDto>, supportedAbis: List<String>): GitHubAssetDto? {
        val candidates = assets.filter { it.name.endsWith(".apk", ignoreCase = true) && !excludedFlavor.containsMatchIn(it.name) }
            .sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
        fun abis(asset: GitHubAssetDto) = abiPattern.findAll(asset.name)
            .map { it.value.lowercase(java.util.Locale.ROOT) }.toSet()
        for (abi in supportedAbis.filter { it in knownAbis }) {
            candidates.firstOrNull { abi in abis(it) }?.let { return it }
        }
        // "release" is not synonymous with universal: only an ABI-free filename can fall back.
        val abiFree = candidates.filter { abis(it).isEmpty() }
        return abiFree.firstOrNull { universalPattern.containsMatchIn(it.name) } ?: abiFree.firstOrNull()
    }
}
