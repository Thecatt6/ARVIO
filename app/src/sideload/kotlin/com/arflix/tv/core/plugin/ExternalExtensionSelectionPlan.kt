package com.arflix.tv.core.plugin

internal data class ExternalExtensionSelectionPlan(
    val targetIds: Set<String>,
    val removeIds: Set<String>
)

/** Refresh (null) preserves the installed set; selecting none explicitly uninstalls all. */
internal fun planExternalExtensionSelection(
    installedIds: Set<String>,
    selectedIds: Set<String>?
): ExternalExtensionSelectionPlan {
    val targets = selectedIds ?: installedIds
    return ExternalExtensionSelectionPlan(targets.toSet(), installedIds - targets)
}
