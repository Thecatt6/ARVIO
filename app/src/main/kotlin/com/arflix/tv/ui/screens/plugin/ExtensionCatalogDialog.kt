package com.arflix.tv.ui.screens.plugin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.core.plugin.GitHubExtensionRelease
import com.arflix.tv.core.plugin.LocalExtensionHealth
import com.arflix.tv.core.plugin.ExtensionRuntimeStats
import com.arflix.tv.domain.model.PluginRepository
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.BackgroundElevated
import com.arflix.tv.ui.theme.MotionDialog
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary

internal data class ExtensionCatalogState(
    val loading: Boolean = false,
    val entries: List<GitHubExtensionRelease.Entry> = emptyList(),
    val installing: String? = null,
    val installed: String? = null,
    val error: Int? = null,
    val cloudBusy: Boolean = false,
    val cloudIds: Set<String>? = null,
    val cloudError: Int? = null,
    val cloudLastSuccess: Long? = null,
    val cloudAutoEnabled: Boolean = false,
    val cloudCanSync: Boolean = false,
    val healthBusy: Boolean = false,
    val health: Map<String, LocalExtensionHealth.Status> = emptyMap()
)

@Composable
internal fun ExtensionCatalogDialog(
    state: ExtensionCatalogState,
    repositories: List<PluginRepository>,
    onRefresh: () -> Unit,
    onSyncLibrary: () -> Unit,
    onToggleAutomatic: () -> Unit,
    onCheckFiles: () -> Unit,
    onInstall: (GitHubExtensionRelease.Entry) -> Unit,
    onDismiss: () -> Unit
) {
    HideDialogSystemBars()
    val closeFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(16.dp)
    val busy = state.installing != null || state.healthBusy
    val runtimeStats by ExtensionRuntimeStats.stats.collectAsState()
    MotionDialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = !busy, dismissOnBackPress = !busy
    )) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = 560.dp)
                    .background(BackgroundElevated, shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.plugin_catalog_title), style = ArflixTypography.sectionTitle, color = TextPrimary)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.plugin_catalog_trust), style = ArflixTypography.caption, color = TextSecondary)
                    if (state.loading) Text(stringResource(R.string.plugin_catalog_loading), color = TextSecondary)
                    state.error?.let { Text(stringResource(it), color = Color.Red) }
                    state.cloudError?.let { Text(stringResource(it), color = Color.Red) }
                    state.cloudIds?.let { ids ->
                        Text(stringResource(R.string.plugin_library_sync_summary, ids.size,
                            ids.count { id -> state.entries.none { it.id == id } }), color = TextSecondary, style = ArflixTypography.caption)
                    }
                    if (state.installed != null) Text(stringResource(R.string.plugin_catalog_installed_note), color = TextPrimary)
                    CatalogAction(
                        stringResource(if (state.cloudBusy) R.string.plugin_library_syncing else R.string.plugin_library_sync),
                        stringResource(R.string.plugin_library_sync_hint), "", !busy && !state.cloudBusy && !state.loading && state.entries.isNotEmpty(),
                        onSyncLibrary
                    )
                    CatalogAction(
                        stringResource(R.string.plugin_library_auto_title),
                        stringResource(R.string.plugin_library_auto_hint),
                        stringResource(if (state.cloudAutoEnabled) R.string.on else R.string.off),
                        state.cloudCanSync && !busy, onToggleAutomatic
                    )
                    state.cloudLastSuccess?.let { time ->
                        Text(stringResource(R.string.plugin_library_last_sync,
                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time))),
                            color = TextSecondary, style = ArflixTypography.caption)
                    }
                    CatalogAction(
                        stringResource(if (state.healthBusy) R.string.plugin_health_checking else R.string.plugin_health_check),
                        "", "", !busy && !state.cloudBusy && !state.loading && state.entries.isNotEmpty(),
                        onCheckFiles
                    )
                    if (runtimeStats.isNotEmpty()) {
                        CatalogAction(stringResource(R.string.plugin_stats_reset),
                            stringResource(R.string.plugin_stats_hint), "", !busy,
                            ExtensionRuntimeStats::clear)
                    }
                    if (state.entries.isNotEmpty()) {
                        val entries = state.entries.sortedWith(compareBy<GitHubExtensionRelease.Entry> {
                            it.group != "extensions"
                        }.thenBy { it.id !in state.cloudIds.orEmpty() }.thenBy { it.fileName.lowercase(java.util.Locale.ROOT) })
                        for ((index, entry) in entries.withIndex()) {
                            if (index == 0 || entry.group != entries[index - 1].group) {
                                Text(stringResource(if (entry.group == "extensions") R.string.plugin_catalog_extensions
                                    else R.string.plugin_catalog_examples), color = TextSecondary, style = ArflixTypography.caption)
                            }
                            val matchingRepo = repositories.firstOrNull { GitHubExtensionRelease.matchesInstalled(entry, it) }
                            val installed = state.installed == entry.id || matchingRepo != null
                            val metrics = matchingRepo?.let {
                                ExtensionRuntimeStats.key(it.id, it.url.removePrefix("local-plugin:"))?.let(runtimeStats::get)
                            }
                            val status = when {
                                state.installing == entry.id -> R.string.plugin_catalog_installing
                                installed -> R.string.plugin_catalog_installed
                                entry.id in state.cloudIds.orEmpty() -> R.string.plugin_library_restore
                                else -> R.string.plugin_catalog_install
                            }
                            key(entry.id) {
                                CatalogAction(
                                    title = entry.fileName.removeSuffix(".js"),
                                    subtitle = stringResource(R.string.plugin_catalog_file_info, entry.version, (entry.size + 1023) / 1024) +
                                        (state.health[entry.id]?.takeIf { installed }?.let {
                                            " · " + stringResource(when (it) {
                                                LocalExtensionHealth.Status.OK -> R.string.plugin_health_ok
                                                LocalExtensionHealth.Status.MISSING -> R.string.plugin_health_missing
                                                LocalExtensionHealth.Status.DAMAGED -> R.string.plugin_health_damaged
                                                LocalExtensionHealth.Status.UNKNOWN -> R.string.plugin_health_unknown
                                            })
                                        } ?: "") + (metrics?.let {
                                            "\n" + stringResource(R.string.plugin_stats_summary,
                                                it.requests, it.withData, it.emptyOrError, it.averageMs)
                                        } ?: ""),
                                    action = stringResource(status),
                                    enabled = !busy && !installed,
                                    onClick = { onInstall(entry) }
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CatalogAction(stringResource(R.string.plugin_catalog_refresh), "", "", !busy && !state.loading,
                        onRefresh, Modifier.weight(1f))
                    CatalogAction(stringResource(R.string.cancel), "", "", !busy, onDismiss,
                        Modifier.weight(1f).focusRequester(closeFocus))
                }
            }
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { closeFocus.requestFocus() } }
    }
}

@Composable
private fun CatalogAction(title: String, subtitle: String, action: String, enabled: Boolean,
                          onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .background(if (focused) Color.White.copy(alpha = 0.1f) else Color.Transparent, shape)
        .border(if (focused) 2.dp else 1.dp, if (focused) Pink else TextSecondary.copy(alpha = 0.25f), shape)
        .clickable(enabled = enabled, onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, style = ArflixTypography.body)
            if (subtitle.isNotBlank()) Text(subtitle, color = TextSecondary, style = ArflixTypography.caption)
        }
        if (action.isNotBlank()) Text(action, color = if (enabled) Pink else TextSecondary, style = ArflixTypography.caption)
    }
}
