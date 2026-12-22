package com.arflix.tv.ui.components

import com.arflix.tv.data.model.StreamSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StreamSelectorIdentityTest {

    @Test
    fun duplicateVisibleAddonLabelsKeepUniqueComposeKeys() {
        val tabs = buildSourceAddonTabs(
            streams = listOf(
                stream(addonId = "stravo-instance-one-ac49"),
                stream(addonId = "stravo-instance-two-ac49"),
            ),
            addonOrderedIds = emptyList(),
        )

        assertThat(tabs.map { it.label })
            .containsExactly("Stravo #AC49", "Stravo #AC49 (2)")
            .inOrder()
        assertThat(sourceAddonTabKeys(tabs)).containsNoDuplicates()
    }

    @Test
    fun addonRailKeysUseFullAddonIdentityInsteadOfDisplayText() {
        val tabs = listOf(
            SourceAddonTab(id = "instance-one", label = "Duplicate"),
            SourceAddonTab(id = "instance-two", label = "Duplicate"),
        )

        assertThat(sourceAddonTabKeys(tabs))
            .containsExactly(
                "source_addon:all",
                "source_addon:id:instance-one",
                "source_addon:id:instance-two",
            )
            .inOrder()
    }

    @Test
    fun identicalStreamRowsStillReceiveUniqueKeys() {
        val stream = stream(addonId = "stravo")

        assertThat(sourceStreamRowKey(stream, 0))
            .isNotEqualTo(sourceStreamRowKey(stream, 1))
    }

    @Test
    fun rowKeysSurviveInsertionFilteringAndMetadataUpdates() {
        val one = stream("one").copy(url = "https://example.invalid/one")
        val two = stream("two").copy(url = "https://example.invalid/two")
        val original = sourceStreamRowKeys(listOf(one, two))
        assertThat(sourceStreamRowKeys(listOf(two, one))).containsExactly(original[1], original[0]).inOrder()
        assertThat(sourceStreamRowKeys(listOf(two))).containsExactly(original[1])
        assertThat(sourceStreamRowKeys(listOf(one.copy(size = "24 GB", quality = "2160p"), two)))
            .containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun duplicateSourcesDoNotGiveUnrelatedRowsNewKeys() {
        val one = stream("one")
        val two = stream("two")
        val original = sourceStreamRowKeys(listOf(one, one, two))
        assertThat(original).containsNoDuplicates()
        val inserted = sourceStreamRowKeys(listOf(stream("new"), one, one, two))
        assertThat(inserted.drop(1)).containsExactlyElementsIn(original).inOrder()
    }

    @Test
    fun playbackIdentityDistinguishesTorrentFilesAndDoesNotExposeCredentials() {
        val one = stream("one").copy(url = "https://example.invalid/?password=secret", infoHash = "hash", fileIdx = 0)
        assertThat(sourceStreamRowKey(one, 0)).doesNotContain("secret")
        assertThat(sourceStreamRowKey(one.copy(fileIdx = 1), 0)).isNotEqualTo(sourceStreamRowKey(one, 0))
    }

    @Test
    fun installedPluginsAppearAsTabsWithoutDuplicatingReturnedSources() {
        val fprimeStream = StreamSource(
            source = "Movie 2160p",
            addonName = "Fprime",
            addonId = "plugin_fprime",
            quality = "4K",
            size = "",
        )
        val tabs = buildSourceAddonTabs(
            streams = listOf(fprimeStream),
            addonOrderedIds = emptyList(),
            installedPlugins = listOf(
                SourceAddonTab(id = pluginSourceTabId("Fprime"), label = "Fprime"),
                SourceAddonTab(id = pluginSourceTabId("Streaming Community"), label = "Streaming Community"),
            ),
        )

        assertThat(tabs.map { it.id })
            .containsExactly("plugin_fprime", "plugin_streaming_community")
            .inOrder()
        assertThat(tabs.map { it.label })
            .containsExactly("Fprime", "Streaming Community")
            .inOrder()
    }

    @Test
    fun sourceSearchAndExtensionFilterMatchMultiTokenMetadata() {
        val fprime4k = StreamSource(
            source = "Anime S01E02 Aurora",
            addonName = "Fprime",
            addonId = "plugin_fprime",
            quality = "2160p",
            size = "",
            rawLabel = "Fprime 4K ITA"
        )
        val sc1080 = StreamSource(
            source = "Anime S01E02 VixSrc",
            addonName = "StreamingCommunity",
            addonId = "plugin_streamingcommunity",
            quality = "1080p",
            size = ""
        )

        assertThat(streamMatchesSourceSearch(fprime4k, "")).isTrue()
        assertThat(streamMatchesSourceSearch(fprime4k, "fprime 4k ita")).isTrue()
        assertThat(streamMatchesSourceSearch(fprime4k, "vixsrc")).isFalse()
        assertThat(filterSourceStreams(listOf(fprime4k, sc1080), "plugin_streamingcommunity", "s01e02"))
            .containsExactly(sc1080)
        assertThat(filterSourceStreams(listOf(fprime4k, sc1080), null, "anime 2160p"))
            .containsExactly(fprime4k)
    }

    private fun stream(addonId: String) = StreamSource(
        source = "source",
        addonName = "Stravo - TorBox",
        addonId = addonId,
        quality = "4K",
        size = "12 GB",
    )
}
