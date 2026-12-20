package com.arflix.tv.ui.screens.plugin

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arflix.tv.ui.theme.MotionDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import androidx.compose.material3.Icon
import com.arflix.tv.R
import com.arflix.tv.ui.components.MobileSettingsCategory
import com.arflix.tv.ui.components.MobileSettingsRow
import com.arflix.tv.ui.components.SettingsRow
import com.arflix.tv.ui.components.SettingsToggleRow
import com.arflix.tv.ui.skin.resolveAccentColor
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary
import com.arflix.tv.ui.theme.BackgroundElevated
import com.arflix.tv.ui.screens.settings.LocalSettingsFocusTracker
import com.arflix.tv.ui.screens.settings.settingsFocusSlot
import com.arflix.tv.util.LocalDeviceType

import com.arflix.tv.domain.model.PluginRepository
import com.arflix.tv.domain.model.RepositoryType

@Composable
private fun PluginMessage.localizedText(): String =
    stringResource(resourceId, *formatArgs.toTypedArray())

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PluginScreen(
    viewModel: PluginViewModel = hiltViewModel(),
    focusedIndex: Int = -1,
    onFocusedIndexChanged: (Int) -> Unit = {},
    onMaxIndexChanged: (Int) -> Unit = {},
    enterTrigger: Int = -1,
    onEnterTriggerHandled: () -> Unit = {},
    onModalStateChanged: (Boolean) -> Unit = {},
    onBackPressed: () -> Unit,
    onNavigateToSection: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var repoToDelete by remember { mutableStateOf<PluginRepository?>(null) }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val sectionNavKey = if (isRtl) Key.DirectionRight else Key.DirectionLeft
    val isMobile = LocalDeviceType.current.isTouchDevice()
    val pluginContext = LocalContext.current

    val repositories = uiState.repositories
    val scrapers = uiState.scrapers

    // External repositories also expose their installation picker.
    val repositoryActions = repositories.flatMap { repo ->
        listOf(repo to 0, repo to 1) + if (repo.type == RepositoryType.EXTERNAL_DEX) listOf(repo to 2) else emptyList()
    }
    val repositorySlots = repositoryActions.size
    val scraperStartIndex = 1 + repositorySlots
    val scraperSlots = scrapers.flatMap { scraper ->
        listOf(scraper to 0, scraper to 1) +
            if (scraper.type == RepositoryType.EXTERNAL_DEX) listOf(scraper to 2) else emptyList()
    }
    val scrapersCount = if (scrapers.isEmpty()) 1 else scraperSlots.size
    val totalItems = scraperStartIndex + scrapersCount + 1

    LaunchedEffect(totalItems) {
        onMaxIndexChanged((totalItems - 1).coerceAtLeast(0))
        if (focusedIndex >= totalItems) {
            onFocusedIndexChanged((totalItems - 1).coerceAtLeast(0))
        }
    }

    val modalOpen = showAddDialog || showResetDialog || (repoToDelete != null) || uiState.extensionPicker != null
    LaunchedEffect(modalOpen) {
        onModalStateChanged(modalOpen)
    }

    LaunchedEffect(enterTrigger, repositories, scrapersCount, totalItems) {
        if (enterTrigger >= 0) {
            when (enterTrigger) {
                0 -> { showAddDialog = true }
                in 1..repositorySlots -> {
                    val (repo, action) = repositoryActions[enterTrigger - 1]
                    if (!uiState.isLoading) when (action) {
                        0 -> viewModel.onEvent(PluginUiEvent.RefreshRepository(repo.id))
                        1 -> repoToDelete = repo
                        2 -> viewModel.onEvent(PluginUiEvent.OpenExtensionPicker(repo.id))
                    }
                }
                in scraperStartIndex until (scraperStartIndex + scrapersCount) -> {
                    if (scrapers.isNotEmpty()) {
                        val offset = enterTrigger - scraperStartIndex
                        val (scraper, action) = scraperSlots[offset]
                        if (action == 0) {
                            viewModel.onEvent(PluginUiEvent.ToggleScraper(scraper.id, !scraper.enabled))
                        } else if (action == 2 && scraper.enabled && scraper.manifestEnabled) {
                            viewModel.openExtensionSettings(pluginContext, scraper.id)
                        } else if (action == 1 && scraper.enabled && scraper.manifestEnabled && !uiState.isTesting) {
                            viewModel.onEvent(PluginUiEvent.TestScraper(scraper.id))
                        }
                    }
                }
                totalItems - 1 -> { showResetDialog = true }
            }
            onEnterTriggerHandled()
        }
    }

    BackHandler(enabled = modalOpen) {
        if (showAddDialog) showAddDialog = false
        else if (showResetDialog) showResetDialog = false
        else if (repoToDelete != null) repoToDelete = null
        else if (uiState.extensionPicker != null) viewModel.onEvent(PluginUiEvent.DismissExtensionPicker)
    }

    BackHandler(enabled = !isMobile && !modalOpen) {
        onBackPressed()
    }

    if (isMobile) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            uiState.errorMessage?.let { msg ->
                Text(msg.localizedText(), color = Color.Red, style = ArflixTypography.body)
            }

            uiState.successMessage?.let { msg ->
                Text(msg.localizedText(), color = TextPrimary, style = ArflixTypography.body)
            }
            if (uiState.isTesting) {
                Text(stringResource(R.string.cs3_testing), color = TextSecondary, style = ArflixTypography.body)
            }
            if (uiState.isAddingRepo || uiState.isLoading) {
                Text(stringResource(R.string.cs3_working), color = TextSecondary, style = ArflixTypography.body)
            }
            MobileSettingsCategory(title = stringResource(R.string.plugin_screen_add_repo)) {
                MobileSettingsRow(
                    icon = Icons.Default.Add,
                    title = stringResource(R.string.plugin_screen_add_repo),
                    subtitle = stringResource(R.string.plugin_screen_repo_url),
                    value = "",
                    isFocused = false,
                    showDivider = false,
                    onClick = { showAddDialog = true }
                )
            }

            if (repositories.isNotEmpty()) {
                MobileSettingsCategory(title = stringResource(R.string.plugin_screen_installed_repos)) {
                    repositories.forEachIndexed { idx, repo ->
                        MobileSettingsRow(
                            icon = Icons.Default.Extension,
                            title = repo.name,
                            subtitle = if (repo.type == RepositoryType.EXTERNAL_DEX) "CloudStream 3 · ${repo.scraperCount}" else repo.url,
                            value = stringResource(R.string.refresh),
                            isFocused = false,
                            showDivider = true,
                            onClick = { if (!uiState.isLoading) viewModel.onEvent(PluginUiEvent.RefreshRepository(repo.id)) }
                        )
                        MobileSettingsRow(
                            icon = Icons.Default.Delete,
                            title = repo.name,
                            value = stringResource(R.string.delete),
                            isFocused = false,
                            showDivider = idx < repositories.lastIndex || repo.type == RepositoryType.EXTERNAL_DEX,
                            onClick = { if (!uiState.isLoading) repoToDelete = repo }
                        )
                        if (repo.type == RepositoryType.EXTERNAL_DEX) {
                            MobileSettingsRow(
                                icon = Icons.Default.Extension,
                                title = repo.name,
                                value = stringResource(R.string.cs3_manage_extensions),
                                enabled = !uiState.isLoading,
                                isFocused = false,
                                showDivider = idx < repositories.lastIndex,
                                onClick = { viewModel.onEvent(PluginUiEvent.OpenExtensionPicker(repo.id)) }
                            )
                        }
                    }
                }
            }

            MobileSettingsCategory(title = stringResource(R.string.plugin_screen_installed_scrapers)) {
                if (scrapers.isEmpty()) {
                    MobileSettingsRow(
                        icon = Icons.Default.Extension,
                        title = stringResource(R.string.plugin_screen_no_scrapers),
                        value = "",
                        isFocused = false,
                        showDivider = false,
                        onClick = {}
                    )
                } else {
                    scrapers.forEachIndexed { idx, scraper ->
                        MobileSettingsRow(
                            icon = Icons.Default.Extension,
                            title = scraper.name,
                            subtitle = if (scraper.type == RepositoryType.EXTERNAL_DEX) "CloudStream 3 · v${scraper.version}" else scraper.id,
                            value = if (scraper.enabled) stringResource(R.string.on) else stringResource(R.string.off),
                            enabled = scraper.manifestEnabled,
                            isFocused = false,
                            toggleChecked = scraper.enabled,
                            showDivider = true,
                            onClick = { viewModel.onEvent(PluginUiEvent.ToggleScraper(scraper.id, !scraper.enabled)) }
                        )
                        MobileSettingsRow(
                            icon = Icons.Default.Extension,
                            title = scraper.name,
                            value = stringResource(R.string.cs3_test),
                            enabled = scraper.enabled && scraper.manifestEnabled && !uiState.isTesting,
                            isFocused = false,
                            showDivider = idx < scrapers.lastIndex || scraper.type == RepositoryType.EXTERNAL_DEX,
                            onClick = { viewModel.onEvent(PluginUiEvent.TestScraper(scraper.id)) }
                        )
                        if (scraper.type == RepositoryType.EXTERNAL_DEX) {
                            MobileSettingsRow(
                                icon = Icons.Default.Extension,
                                title = scraper.name,
                                value = stringResource(R.string.settings),
                                enabled = scraper.enabled && scraper.manifestEnabled,
                                isFocused = false,
                                showDivider = idx < scrapers.lastIndex,
                                onClick = { viewModel.openExtensionSettings(pluginContext, scraper.id) }
                            )
                        }
                    }
                }
            }

            MobileSettingsCategory(title = "") {
                MobileSettingsRow(
                    icon = Icons.Default.Delete,
                    title = stringResource(R.string.plugin_screen_reset_title),
                    subtitle = stringResource(R.string.plugin_screen_reset_desc),
                    value = "",
                    isFocused = false,
                    showDivider = false,
                    onClick = { showResetDialog = true }
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .padding(bottom = 80.dp)
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            sectionNavKey -> {
                                onNavigateToSection?.invoke()
                                return@onPreviewKeyEvent onNavigateToSection != null
                            }
                            Key.Back, Key.Escape -> {
                                onBackPressed()
                                return@onPreviewKeyEvent true
                            }
                            else -> {}
                        }
                    }
                    false
                }
        ) {
            uiState.errorMessage?.let { msg ->
                Text(msg.localizedText(), color = Color.Red, style = ArflixTypography.body)
                Spacer(modifier = Modifier.height(16.dp))
            }

            uiState.successMessage?.let { msg ->
                Text(msg.localizedText(), color = TextPrimary, style = ArflixTypography.body)
            }
            if (uiState.isTesting) {
                Text(stringResource(R.string.cs3_testing), color = TextSecondary, style = ArflixTypography.body)
            }
            if (uiState.isAddingRepo || uiState.isLoading) {
                Text(stringResource(R.string.cs3_working), color = TextSecondary, style = ArflixTypography.body)
            }
            val accentColor = resolveAccentColor(fallback = Pink)
            val isAddRowFocused = (focusedIndex == 0)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsFocusSlot(0)
                    .focusProperties { canFocus = false }
                    .clickable { showAddDialog = true }
                    .background(
                        if (isAddRowFocused) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f),
                        RoundedCornerShape(12.dp)
                    )
                    .border(
                        width = if (isAddRowFocused) 2.dp else 0.dp,
                        color = if (isAddRowFocused) accentColor else Color.Transparent,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.plugin_screen_add_repo),
                    style = ArflixTypography.button,
                    color = accentColor
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (repositories.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.plugin_screen_installed_repos),
                    style = ArflixTypography.caption.copy(fontSize = 12.sp, letterSpacing = 1.sp),
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                repositories.forEachIndexed { idx, repo ->
                    val slotIndex = 1 + repositoryActions.indexOf(repo to 0)
                    FocusableSettingsRow(
                        index = slotIndex,
                        focusedIndex = focusedIndex,
                        icon = Icons.Default.Extension,
                        title = repo.name,
                        subtitle = if (repo.type == RepositoryType.EXTERNAL_DEX) "CloudStream 3 · ${repo.scraperCount}" else repo.url,
                        value = stringResource(R.string.refresh),
                        onClick = { if (!uiState.isLoading) viewModel.onEvent(PluginUiEvent.RefreshRepository(repo.id)) }
                    )
                    FocusableSettingsRow(
                        index = slotIndex + 1,
                        focusedIndex = focusedIndex,
                        icon = Icons.Default.Delete,
                        title = repo.name,
                        value = stringResource(R.string.delete),
                        onClick = { if (!uiState.isLoading) repoToDelete = repo }
                    )
                    if (repo.type == RepositoryType.EXTERNAL_DEX) {
                        FocusableSettingsRow(
                            index = slotIndex + 2,
                            focusedIndex = focusedIndex,
                            icon = Icons.Default.Extension,
                            title = repo.name,
                            value = stringResource(R.string.cs3_manage_extensions),
                            onClick = { if (!uiState.isLoading) viewModel.onEvent(PluginUiEvent.OpenExtensionPicker(repo.id)) }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = stringResource(R.string.plugin_screen_installed_scrapers),
                style = ArflixTypography.caption.copy(fontSize = 12.sp, letterSpacing = 1.sp),
                color = TextSecondary,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            val scraperStartIdx = scraperStartIndex
            if (scrapers.isEmpty()) {
                val slotIndex = scraperStartIdx
                Text(
                    text = stringResource(R.string.plugin_screen_no_scrapers),
                    style = ArflixTypography.body,
                    color = TextSecondary,
                    modifier = Modifier.settingsFocusSlot(slotIndex)
                )
            } else {
                scrapers.forEachIndexed { idx, scraper ->
                    val slotIndex = scraperStartIdx + scraperSlots.indexOf(scraper to 0)
                    FocusableSettingsToggleRow(
                        index = slotIndex,
                        focusedIndex = focusedIndex,
                        title = scraper.name,
                        subtitle = if (scraper.type == RepositoryType.EXTERNAL_DEX) "CloudStream 3 · v${scraper.version}" else scraper.id,
                        isEnabled = scraper.enabled,
                        onToggle = { enabled -> viewModel.onEvent(PluginUiEvent.ToggleScraper(scraper.id, enabled)) }
                    )
                    FocusableSettingsRow(
                        index = slotIndex + 1,
                        focusedIndex = focusedIndex,
                        icon = Icons.Default.Extension,
                        title = scraper.name,
                        value = stringResource(R.string.cs3_test),
                        onClick = {
                            if (scraper.enabled && scraper.manifestEnabled && !uiState.isTesting) {
                                viewModel.onEvent(PluginUiEvent.TestScraper(scraper.id))
                            }
                        }
                    )
                    if (scraper.type == RepositoryType.EXTERNAL_DEX) {
                        FocusableSettingsRow(
                            index = slotIndex + 2,
                            focusedIndex = focusedIndex,
                            icon = Icons.Default.Extension,
                            title = scraper.name,
                            value = stringResource(R.string.settings),
                            onClick = {
                                if (scraper.enabled && scraper.manifestEnabled) {
                                    viewModel.openExtensionSettings(pluginContext, scraper.id)
                                }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            val resetIndex = totalItems - 1
            val isResetRowFocused = (focusedIndex == resetIndex)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsFocusSlot(resetIndex)
                    .focusProperties { canFocus = false }
                    .clickable { showResetDialog = true }
                    .background(
                        if (isResetRowFocused) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f),
                        RoundedCornerShape(12.dp)
                    )
                    .border(
                        width = if (isResetRowFocused) 2.dp else 0.dp,
                        color = if (isResetRowFocused) Color.Red else Color.Transparent,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = Color.Red,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.plugin_screen_reset_title),
                    style = ArflixTypography.button,
                    color = Color.Red
                )
            }
        }
    }

    uiState.extensionPicker?.let { picker ->
        ExtensionPickerDialog(
            picker = picker,
            onConfirm = { viewModel.onEvent(PluginUiEvent.ConfirmExtensionSelection(picker.repoId, it)) },
            onDismiss = { viewModel.onEvent(PluginUiEvent.DismissExtensionPicker) }
        )
    }

    if (showAddDialog) {
        AddRepoDialog(
            onSave = { url ->
                viewModel.onEvent(PluginUiEvent.AddRepository(url))
                showAddDialog = false
            },
            onDismiss = {
                showAddDialog = false
            }
        )
    }

    if (showResetDialog) {
        WarningDialog(
            title = stringResource(R.string.plugin_screen_reset_warning_title),
            message = stringResource(R.string.plugin_screen_reset_warning_message),
            cancelText = stringResource(R.string.cancel),
            confirmText = stringResource(R.string.delete),
            onConfirm = {
                viewModel.onEvent(PluginUiEvent.ResetAllPlugins)
                onFocusedIndexChanged(0)
                showResetDialog = false
            },
            onDismiss = { showResetDialog = false }
        )
    }

    repoToDelete?.let { repo ->
        WarningDialog(
            title = stringResource(R.string.delete),
            message = stringResource(R.string.plugin_screen_remove_repo_message, repo.name),
            cancelText = stringResource(R.string.cancel),
            confirmText = stringResource(R.string.delete),
            onConfirm = {
                viewModel.onEvent(PluginUiEvent.RemoveRepository(repo.id))
                repoToDelete = null
            },
            onDismiss = { repoToDelete = null }
        )
    }
}
@Composable
fun HideDialogSystemBars() {
    val view = LocalView.current
    val context = LocalContext.current
    val window = (view.parent as? DialogWindowProvider)?.window
    val isTv = remember {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        uiModeManager?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    }
    LaunchedEffect(window) {
        if (window != null && isTv) {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }
}

@Composable
fun FocusableSettingsRow(
    index: Int,
    focusedIndex: Int,
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    value: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        value = value,
        isFocused = (focusedIndex == index),
        onClick = onClick,
        modifier = modifier
            .settingsFocusSlot(index)
            .focusProperties { canFocus = false }
    )
}

@Composable
fun FocusableSettingsToggleRow(
    index: Int,
    focusedIndex: Int,
    title: String,
    subtitle: String = "",
    isEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsToggleRow(
        title = title,
        subtitle = subtitle,
        isEnabled = isEnabled,
        isFocused = (focusedIndex == index),
        onToggle = onToggle,
        modifier = modifier
            .settingsFocusSlot(index)
            .focusProperties { canFocus = false }
    )
}

@Composable
private fun ExtensionPickerDialog(
    picker: ExtensionPickerState,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember(picker) { mutableStateOf(picker.choices.filter { it.installed }.map { it.id }.toSet()) }
    val firstFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        HideDialogSystemBars()
        Column(
            modifier = Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(16.dp))
                .background(BackgroundElevated).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(picker.repoName, style = ArflixTypography.sectionTitle, color = TextPrimary)
            Text(stringResource(R.string.cs3_select_explanation), style = ArflixTypography.body, color = TextSecondary)
            Column(
                modifier = Modifier.weight(1f, fill = false).heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                picker.choices.forEachIndexed { index, choice ->
                    val checked = choice.id in selected
                    val canToggle = choice.available || choice.installed
                    var focused by remember(choice.id) { mutableStateOf(false) }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .background(if (focused) Color.White.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(8.dp))
                            .toggleable(value = checked, enabled = canToggle, role = Role.Checkbox,
                                onValueChange = { selected = if (it) selected + choice.id else selected - choice.id })
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = canToggle)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(choice.name, style = ArflixTypography.body, color = TextPrimary)
                            val status = when {
                                !choice.available -> stringResource(R.string.cs3_unavailable)
                                choice.installed -> stringResource(R.string.cs3_installed)
                                else -> stringResource(R.string.cs3_not_installed)
                            }
                            Text("v${choice.version} · $status", style = ArflixTypography.caption, color = TextSecondary)
                        }
                    }
                }
            }
            Text(stringResource(R.string.cs3_selected_count, selected.size), color = TextSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    androidx.compose.material3.Text(stringResource(R.string.cancel))
                }
                Button(onClick = { onConfirm(selected) }, modifier = Modifier.weight(1f)) {
                    androidx.compose.material3.Text(stringResource(R.string.cs3_apply_selection))
                }
            }
        }
    }
    LaunchedEffect(picker) {
        if (picker.choices.firstOrNull()?.let { it.available || it.installed } == true) {
            kotlinx.coroutines.delay(100)
            try { firstFocus.requestFocus() } catch (_: IllegalStateException) {}
        }
    }
}

@Composable
fun AddRepoDialog(
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    HideDialogSystemBars()
    var value by remember { mutableStateOf("") }
    val inputFocusRequester = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100)
        try { inputFocusRequester.requestFocus() } catch (_: Exception) {}
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Back || event.key == Key.Escape)) {
                        onDismiss()
                        return@onPreviewKeyEvent true
                    }
                    false
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(520.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(BackgroundElevated)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                    Text(
                        text = stringResource(R.string.plugin_screen_add_repo_dialog_title),
                        style = ArflixTypography.sectionTitle,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.cs3_repo_notice),
                        color = TextSecondary,
                        style = ArflixTypography.body
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    androidx.compose.material3.OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.plugin_screen_repo_url), color = TextSecondary.copy(alpha = 0.4f)) },
                        modifier = Modifier.fillMaxWidth().focusRequester(inputFocusRequester),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Pink,
                            unfocusedBorderColor = TextSecondary.copy(alpha = 0.3f),
                            focusedLabelColor = Pink,
                            unfocusedLabelColor = TextSecondary
                        )
                    )

                    // On a TV, on demand: or paste the repository link on the phone.
                    Spacer(modifier = Modifier.height(12.dp))
                    com.arflix.tv.ui.components.PhoneInputOnDemand(
                        title = stringResource(R.string.plugin_screen_add_repo_dialog_title),
                        fields = listOf(com.arflix.tv.server.PhoneInputServer.Field(stringResource(R.string.plugin_screen_repo_url), value)),
                        onValues = { values -> values.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { value = it } },
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        var isCancelFocused by remember { mutableStateOf(false) }
                        var isSaveFocused by remember { mutableStateOf(false) }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(cancelFocus)
                                .onFocusChanged { isCancelFocused = it.isFocused }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isCancelFocused) BackgroundElevated.copy(alpha = 0.8f) else BackgroundElevated)
                                .border(
                                    width = if (isCancelFocused) 2.dp else 1.dp,
                                    color = if (isCancelFocused) Color.White.copy(alpha = 0.8f) else TextSecondary.copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onDismiss() }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.cancel),
                                textAlign = TextAlign.Center,
                                color = TextSecondary,
                                style = ArflixTypography.button
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(saveFocus)
                                .onFocusChanged { isSaveFocused = it.isFocused }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSaveFocused) Pink.copy(alpha = 0.35f) else Pink.copy(alpha = 0.15f))
                                .border(
                                    width = if (isSaveFocused) 2.dp else 1.dp,
                                    color = if (isSaveFocused) Pink else Pink.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onSave(value) }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.add),
                                textAlign = TextAlign.Center,
                                color = Pink,
                                style = ArflixTypography.button
                            )
                        }
                    }
                }
            }
        }
    }
}
@Composable
fun WarningDialog(
    title: String,
    message: String,
    cancelText: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    HideDialogSystemBars()
    val cancelFocusRequester = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100)
        try { cancelFocusRequester.requestFocus() } catch (_: Exception) {}
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Back || event.key == Key.Escape)) {
                        onDismiss()
                        return@onPreviewKeyEvent true
                    }
                    false
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(420.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(BackgroundElevated)
                    .padding(24.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = title,
                        style = ArflixTypography.sectionTitle,
                        color = Color.Red,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = message,
                        style = ArflixTypography.body,
                        color = TextSecondary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        var isCancelFocused by remember { mutableStateOf(false) }
                        var isConfirmFocused by remember { mutableStateOf(false) }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(cancelFocusRequester)
                                .onFocusChanged { isCancelFocused = it.isFocused }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isCancelFocused) BackgroundElevated.copy(alpha = 0.8f) else BackgroundElevated)
                                .border(
                                    width = if (isCancelFocused) 2.dp else 1.dp,
                                    color = if (isCancelFocused) Color.White.copy(alpha = 0.8f) else TextSecondary.copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onDismiss() }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cancelText,
                                textAlign = TextAlign.Center,
                                color = TextSecondary,
                                style = ArflixTypography.button
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(confirmFocus)
                                .onFocusChanged { isConfirmFocused = it.isFocused }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isConfirmFocused) Pink.copy(alpha = 0.35f) else Pink.copy(alpha = 0.15f))
                                .border(
                                    width = if (isConfirmFocused) 2.dp else 1.dp,
                                    color = if (isConfirmFocused) Pink else Pink.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onConfirm() }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = confirmText,
                                textAlign = TextAlign.Center,
                                color = Pink,
                                style = ArflixTypography.button
                            )
                        }
                    }
                }
            }
        }
    }
}
