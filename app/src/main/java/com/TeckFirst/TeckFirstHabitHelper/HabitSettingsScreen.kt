package com.TeckFirst.TeckFirstHabitHelper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.TeckFirst.TeckFirstHabitHelper.ui.theme.TeckFirstHebitHelperTheme

/**
 * Stateless Material 3 Settings screen offering local-first JSON Backup & Restore via Android's
 * Storage Access Framework (SAF), an offline privacy summary, and app metadata.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitSettingsScreen(
    activeHabitCount: Int,
    totalCompletions: Int,
    isBackupInProgress: Boolean,
    backupStatusNotice: BackupStatusNotice?,
    onNavigateBack: () -> Unit,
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
                                "and completion history directly to your device storage — no cloud account needed.",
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

            item(key = "about_card") {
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
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "TeckFirst Habit Helper",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Version 0.9 • Flexible intervals, completion logs, and zero-guilt bounce-back recovery.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
            activeHabitCount = 4,
            totalCompletions = 63,
            isBackupInProgress = false,
            backupStatusNotice = BackupStatusNotice(
                message = "Backup exported successfully. Keep this JSON file anywhere safe.",
                isError = false,
            ),
            onNavigateBack = {},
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
            activeHabitCount = 4,
            totalCompletions = 63,
            isBackupInProgress = false,
            backupStatusNotice = null,
            onNavigateBack = {},
            onExportBackupClick = {},
            onImportBackupClick = {},
            onDismissBackupNotice = {},
        )
    }
}
