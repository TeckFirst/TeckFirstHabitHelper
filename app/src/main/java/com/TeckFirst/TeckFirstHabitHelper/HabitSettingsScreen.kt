package com.TeckFirst.TeckFirstHabitHelper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode
import com.TeckFirst.TeckFirstHabitHelper.ui.theme.TeckFirstHebitHelperTheme

/**
 * Stateless Material 3 Settings screen offering Appearance theme selection (System Default, Light,
 * Dark), local-first JSON Backup & Restore via Android's Storage Access Framework (SAF),
 * an offline privacy summary, and app version metadata.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitSettingsScreen(
    themeMode: ThemeMode,
    activeHabitCount: Int,
    totalCompletions: Int,
    isBackupInProgress: Boolean,
    backupStatusNotice: BackupStatusNotice?,
    onNavigateBack: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit,
    onDismissBackupNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.semantics { contentDescription = "Back to habits" },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to habits",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "appearance_card") {
                AppearanceThemeCard(
                    selectedMode = themeMode,
                    onSelectMode = onSelectThemeMode,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item(key = "local_backup_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Local Backup & Restore",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Save a complete JSON copy of your habits, schedules, reminder settings, " +
                                "theme preference, and completion history directly to your device storage — no cloud account needed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        AnimatedVisibility(
                            visible = isBackupInProgress,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = "Backup operation in progress"
                                    },
                            )
                        }

                        AnimatedVisibility(
                            visible = backupStatusNotice != null,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            backupStatusNotice?.let { notice ->
                                Surface(
                                    color = if (notice.isError) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = notice.message,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (notice.isError) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                        ) {
                                            TextButton(
                                                onClick = onDismissBackupNotice,
                                                modifier = Modifier.semantics {
                                                    contentDescription = "Dismiss backup status message"
                                                },
                                            ) {
                                                Text("Dismiss")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = onExportBackupClick,
                            enabled = !isBackupInProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = "Export backup as JSON file"
                                },
                        ) {
                            Text("Export Backup (JSON)")
                        }

                        OutlinedButton(
                            onClick = onImportBackupClick,
                            enabled = !isBackupInProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = "Import backup from JSON file"
                                },
                        ) {
                            Text("Import Backup (JSON)")
                        }
                    }
                }
            }

            item(key = "storage_overview_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Offline Data Summary",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "$activeHabitCount active habits • $totalCompletions lifetime completions",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "All records remain strictly on this device. Importing a malformed " +
                                "or incompatible JSON file will never modify or erase your existing data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            item(key = "about_and_privacy_card") {
                AboutAndPrivacyCard(
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Settings card allowing the user to switch between [ThemeMode.SYSTEM], [ThemeMode.LIGHT],
 * and [ThemeMode.DARK] with clear tonal highlighting and radio accessibility semantics.
 */
@Composable
fun AppearanceThemeCard(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Choose how TeckFirst Habit Helper adapts to light and dark mode.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    val containerColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        label = "themeOptionContainerColor",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        label = "themeOptionBorderColor",
                    )
                    val titleColor = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val subtitleColor = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Surface(
                        color = containerColor,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = borderColor,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(
                                selected = isSelected,
                                onClick = { onSelectMode(mode) },
                                role = Role.RadioButton,
                            )
                            .semantics {
                                contentDescription = "${mode.displayLabel} theme. ${mode.description}"
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = mode.displayLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = titleColor,
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = subtitleColor,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Confirmation dialog shown after the user picks a JSON backup file via SAF, before replacing
 * local habits and completion history.
 */
@Composable
fun ConfirmBackupImportDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore Backup?") },
        text = {
            Text(
                text = "Restoring this JSON backup will replace your current habits and completion logs " +
                    "with the contents of the file. If the file is invalid, your current data stays untouched.",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.semantics {
                    contentDescription = "Confirm restoring backup"
                },
            ) {
                Text("Restore")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Preview(showBackground = true, name = "Settings Screen (Light)")
@Composable
private fun HabitSettingsScreenLightPreview() {
    TeckFirstHebitHelperTheme(darkTheme = false) {
        HabitSettingsScreen(
            themeMode = ThemeMode.SYSTEM,
            activeHabitCount = 4,
            totalCompletions = 63,
            isBackupInProgress = false,
            backupStatusNotice = BackupStatusNotice(
                message = "Backup exported successfully. Keep this JSON file anywhere safe.",
                isError = false,
            ),
            onNavigateBack = {},
            onSelectThemeMode = {},
            onExportBackupClick = {},
            onImportBackupClick = {},
            onDismissBackupNotice = {},
        )
    }
}

@Preview(showBackground = true, name = "Settings Screen (Dark)")
@Composable
private fun HabitSettingsScreenDarkPreview() {
    TeckFirstHebitHelperTheme(darkTheme = true) {
        HabitSettingsScreen(
            themeMode = ThemeMode.DARK,
            activeHabitCount = 4,
            totalCompletions = 63,
            isBackupInProgress = false,
            backupStatusNotice = null,
            onNavigateBack = {},
            onSelectThemeMode = {},
            onExportBackupClick = {},
            onImportBackupClick = {},
            onDismissBackupNotice = {},
        )
    }
}

/**
 * Settings card presenting app metadata (Version 105, publisher TeckFirst) and an explicit
 * offline-first privacy guarantee confirming local-only storage and zero personal data collection.
 */
@Composable
fun AboutAndPrivacyCard(
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "About & Privacy",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "TeckFirst Habit Helper",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Version 105 • Published by TeckFirst",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Flexible intervals, temporary habits, completion logs, and zero-guilt bounce-back recovery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "100% Offline-First • Zero Data Collection",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "TeckFirst Habit Helper is 100% offline-first. All habits, schedules, " +
                            "completion logs, and preferences are stored locally on your device, and " +
                            "the app collects zero personal data.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "• Local-only storage: Your data stays strictly on this device unless you explicitly export a JSON backup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "• No tracking or accounts: Zero analytics, zero ads, zero third-party sharing, and no internet permission.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "• On-device reminders: Notifications are scheduled locally on Android without any external servers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "About & Privacy Card (Light)")
@Composable
private fun AboutAndPrivacyCardLightPreview() {
    TeckFirstHebitHelperTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AboutAndPrivacyCard(modifier = Modifier.padding(16.dp))
        }
    }
}

@Preview(showBackground = true, name = "About & Privacy Card (Dark)")
@Composable
private fun AboutAndPrivacyCardDarkPreview() {
    TeckFirstHebitHelperTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AboutAndPrivacyCard(modifier = Modifier.padding(16.dp))
        }
    }
}

@Preview(showBackground = true, name = "Appearance Card (Dark)")
@Composable
private fun AppearanceThemeCardDarkPreview() {
    TeckFirstHebitHelperTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AppearanceThemeCard(
                selectedMode = ThemeMode.DARK,
                onSelectMode = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
