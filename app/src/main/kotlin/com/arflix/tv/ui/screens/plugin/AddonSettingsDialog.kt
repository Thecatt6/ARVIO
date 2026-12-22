package com.arflix.tv.ui.screens.plugin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.core.plugin.PluginSettingField
import com.arflix.tv.core.plugin.PluginSettingType
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.BackgroundElevated
import com.arflix.tv.ui.theme.MotionDialog
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary

internal data class AddonSettingsEditor(
    val scraperId: String,
    val name: String,
    val fields: List<PluginSettingField> = emptyList(),
    val drafts: Map<String, String> = emptyMap(),
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: PluginMessage? = null,
    val fieldError: String? = null,
    val cloudReleaseId: String? = null,
    val cloudNotice: Int? = null
)

@Composable
internal fun AddonSettingsDialog(
    editor: AddonSettingsEditor,
    onChange: (PluginSettingField, String) -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    HideDialogSystemBars()
    val first = remember(editor.scraperId) { FocusRequester() }
    val cancel = remember(editor.scraperId) { FocusRequester() }
    val shape = RoundedCornerShape(16.dp)
    MotionDialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = !editor.saving
    )) {
        Box(Modifier.fillMaxSize().imePadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().heightIn(max = 560.dp)
                    .background(BackgroundElevated, shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(editor.name, style = ArflixTypography.sectionTitle, color = TextPrimary)
                Text(stringResource(R.string.plugin_settings_local_note), style = ArflixTypography.caption, color = TextSecondary)
                editor.error?.let {
                    Text(stringResource(it.resourceId, *it.formatArgs.toTypedArray()), color = Color.Red)
                }
                editor.cloudNotice?.let { Text(stringResource(it), color = TextPrimary, style = ArflixTypography.caption) }
                if (editor.loading) {
                    Text(stringResource(R.string.plugin_settings_loading), color = TextSecondary)
                } else if (editor.fields.isEmpty() && editor.error == null) {
                    Text(stringResource(R.string.plugin_settings_not_declared), color = TextSecondary)
                }
                if (editor.fields.isNotEmpty()) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        editor.fields.forEachIndexed { index, field ->
                            key(field.key) {
                                val value = editor.drafts[field.key] ?: field.defaultValue
                                val modifier = Modifier.fillMaxWidth().then(
                                    if (index == 0) Modifier.focusRequester(first) else Modifier)
                                when (field.type) {
                                    PluginSettingType.BOOLEAN -> SettingAction(
                                        text = field.label + ": " + stringResource(if (value == "true") R.string.on else R.string.off),
                                        modifier = modifier, enabled = !editor.saving,
                                        onClick = { onChange(field, (value != "true").toString()) })
                                    PluginSettingType.CHOICE -> SettingAction(
                                        text = field.label + ": " + value + "  ›",
                                        modifier = modifier, enabled = !editor.saving,
                                        onClick = {
                                            onChange(field, field.options[(field.options.indexOf(value) + 1) % field.options.size])
                                        })
                                    else -> {
                                        val json = field.type == PluginSettingType.JSON
                                        val password = field.type == PluginSettingType.PASSWORD
                                        OutlinedTextField(
                                            value = value,
                                            onValueChange = { onChange(field, it) },
                                            label = { androidx.compose.material3.Text(field.label) },
                                            modifier = modifier,
                                            enabled = !editor.saving,
                                            isError = editor.fieldError == field.key,
                                            singleLine = !json,
                                            minLines = if (json) 4 else 1,
                                            maxLines = if (json) 8 else 1,
                                            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                                            keyboardOptions = KeyboardOptions(keyboardType = when (field.type) {
                                                PluginSettingType.PASSWORD -> KeyboardType.Password
                                                PluginSettingType.INTEGER -> KeyboardType.Number
                                                else -> KeyboardType.Text
                                            }, autoCorrectEnabled = false),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                                                focusedLabelColor = Pink, unfocusedLabelColor = TextSecondary,
                                                focusedBorderColor = Pink, unfocusedBorderColor = TextSecondary
                                            )
                                        )
                                    }
                                }
                                field.description?.let { Text(it, color = TextSecondary, style = ArflixTypography.caption) }
                            }
                        }
                        if (editor.cloudReleaseId != null && editor.fields.any { it.cloudBackup }) {
                            Text(stringResource(R.string.plugin_settings_cloud_hint), color = TextSecondary, style = ArflixTypography.caption)
                            SettingAction(stringResource(R.string.plugin_settings_cloud_backup), enabled = !editor.saving, onClick = onBackup)
                            SettingAction(stringResource(R.string.plugin_settings_cloud_restore), enabled = !editor.saving, onClick = onRestore)
                        }
                    }
                }
                if (editor.fields.isNotEmpty()) {
                    SettingAction(stringResource(R.string.plugin_settings_reset), enabled = !editor.saving, onClick = onReset)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingAction(stringResource(R.string.cancel), modifier = Modifier.weight(1f).focusRequester(cancel),
                        enabled = !editor.saving, onClick = onDismiss)
                    if (editor.fields.isNotEmpty()) {
                        SettingAction(stringResource(if (editor.saving) R.string.plugin_settings_saving else R.string.plugin_settings_save),
                            modifier = Modifier.weight(1f), enabled = !editor.saving && !editor.loading, onClick = onSave)
                    }
                }
            }
        }
    }
    LaunchedEffect(editor.scraperId, editor.loading, editor.fields.isNotEmpty()) {
        if (!editor.loading) runCatching {
            if (editor.fields.isNotEmpty()) first.requestFocus() else cancel.requestFocus()
        }
    }
}

@Composable
private fun SettingAction(text: String, modifier: Modifier = Modifier, enabled: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.onFocusChanged { focused = it.isFocused }
        .background(if (focused) Pink.copy(alpha = 0.18f) else Color.Transparent, shape)
        .border(if (focused) 2.dp else 1.dp, if (focused) Pink else TextSecondary.copy(alpha = 0.4f), shape)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) TextPrimary else TextSecondary, style = ArflixTypography.button)
    }
}
