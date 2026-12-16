package com.TeckFirst.TeckFirstHabitHelper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/**
 * Single-activity entry point for TeckFirst Habit Helper.
 *
 * Performs manual dependency wiring for the offline [HabitDatabase] singleton,
 * [RoomHabitRepository], and [HabitViewModel] before hosting the Compose UI tree.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val database = HabitDatabase.getInstance(applicationContext)
        val repository = RoomHabitRepository(database.habitDao())

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val factory = remember(repository) {
                        HabitViewModel.factory(repository = repository)
                    }
                    val habitViewModel: HabitViewModel = viewModel(factory = factory)
                    HabitTrackerRoute(habitViewModel = habitViewModel)
                }
            }
        }
    }
}

/**
 * Stateful screen route that binds [HabitViewModel] to the stateless [HabitTrackerScreen].
 *
 * Bridges Android lifecycle and side-effect concerns:
 * - Refreshes due statuses on `ON_RESUME` (e.g., returning to the app after midnight).
 * - Polls every 60 seconds while composed so hourly countdown badges stay current.
 * - Coordinates the Undo snackbar with [HabitUiState.pendingUndoDelete].
 */
@Composable
fun HabitTrackerRoute(
    habitViewModel: HabitViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by habitViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Recompute cycle rollovers whenever the user returns to the foreground.
    DisposableEffect(lifecycleOwner, habitViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                habitViewModel.refreshForCurrentDate()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Periodic 60-second tick keeps minute/hour countdown badges and due rollovers live while the screen stays open.
    LaunchedEffect(habitViewModel) {
        while (true) {
            delay(60.seconds)
            habitViewModel.refreshForCurrentDate()
        }
    }

    LaunchedEffect(uiState.pendingUndoDelete) {
        val deletedNotice = uiState.pendingUndoDelete ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = "Deleted \"${deletedNotice.title}\"",
            actionLabel = "Undo",
            duration = SnackbarDuration.Short,
        )
        when (result) {
            SnackbarResult.ActionPerformed -> habitViewModel.undoDeleteHabit()
            SnackbarResult.Dismissed -> habitViewModel.dismissUndoDelete()
        }
    }

    HabitTrackerScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onToggleCompleted = habitViewModel::toggleHabitCompleted,
        onOpenCreateDialog = habitViewModel::openCreateHabitDialog,
        onOpenEditDialog = habitViewModel::openEditHabitDialog,
        onDeleteHabit = habitViewModel::deleteHabit,
        onDialogTitleChange = habitViewModel::onDialogTitleChange,
        onDialogIntervalValueChange = habitViewModel::onDialogIntervalValueChange,
        onDialogIntervalUnitChange = habitViewModel::onDialogIntervalUnitChange,
        onSaveDialog = habitViewModel::saveHabitFromDialog,
        onDismissDialog = habitViewModel::dismissHabitDialog,
        modifier = modifier,
    )
}

/**
 * Stateless Material 3 Habit Tracker screen rendered from [uiState].
 *
 * Displays either [EmptyHabitsState] or a scrollable `LazyColumn` containing the
 * [TotalCompletionsCard], a "Due Now" section, a "Completed" section, and the
 * optional [HabitEditorDialog].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitTrackerScreen(
    uiState: HabitUiState,
    snackbarHostState: SnackbarHostState,
    onToggleCompleted: (String) -> Unit,
    onOpenCreateDialog: () -> Unit,
    onOpenEditDialog: (String) -> Unit,
    onDeleteHabit: (String) -> Unit,
    onDialogTitleChange: (String) -> Unit,
    onDialogIntervalValueChange: (String) -> Unit,
    onDialogIntervalUnitChange: (IntervalUnit) -> Unit,
    onSaveDialog: () -> Unit,
    onDismissDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("TeckFirst Habit Helper") },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onOpenCreateDialog,
                modifier = Modifier.semantics { contentDescription = "Add habit" },
            ) {
                Text(
                    text = "+",
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
        },
    ) { innerPadding ->
        if (uiState.isEmpty) {
            EmptyHabitsState(
                onCreateHabitClick = onOpenCreateDialog,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 12.dp,
                    end = 16.dp,
                    bottom = 88.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "summary_card") {
                    TotalCompletionsCard(
                        totalCompletions = uiState.totalCompletions,
                        completedCount = uiState.completedToday.size,
                        totalHabitsCount = uiState.habits.size,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (uiState.remainingToday.isNotEmpty()) {
                    item(key = "remaining_header") {
                        SectionHeader(
                            title = "Due Now (${uiState.remainingToday.size})",
                        )
                    }
                    items(
                        items = uiState.remainingToday,
                        key = { it.id },
                    ) { habit ->
                        HabitRowCard(
                            habit = habit,
                            onToggleCompleted = { onToggleCompleted(habit.id) },
                            onEditClick = { onOpenEditDialog(habit.id) },
                            onDeleteClick = { onDeleteHabit(habit.id) },
                        )
                    }
                }

                if (uiState.completedToday.isNotEmpty()) {
                    item(key = "completed_header") {
                        SectionHeader(
                            title = "Completed (${uiState.completedToday.size})",
                        )
                    }
                    items(
                        items = uiState.completedToday,
                        key = { it.id },
                    ) { habit ->
                        HabitRowCard(
                            habit = habit,
                            onToggleCompleted = { onToggleCompleted(habit.id) },
                            onEditClick = { onOpenEditDialog(habit.id) },
                            onDeleteClick = { onDeleteHabit(habit.id) },
                        )
                    }
                }
            }
        }

        uiState.editorDialog?.let { dialogState ->
            HabitEditorDialog(
                dialogState = dialogState,
                onTitleChange = onDialogTitleChange,
                onIntervalValueChange = onDialogIntervalValueChange,
                onIntervalUnitChange = onDialogIntervalUnitChange,
                onConfirm = onSaveDialog,
                onDismiss = onDismissDialog,
            )
        }
    }
}

/**
 * Summary banner card highlighting cumulative lifetime completions and how many active habits
 * are currently completed for their active cycle.
 */
@Composable
fun TotalCompletionsCard(
    totalCompletions: Int,
    completedCount: Int,
    totalHabitsCount: Int,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Total Completions",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "$completedCount of $totalHabitsCount on track",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = totalCompletions.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** Section title separating "Due Now" and "Completed" habit groups in the list. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 4.dp, bottom = 2.dp),
    )
}

/** Pill badge showing a habit's due status (highlighted in tertiary colors when [isDueNow]). */
@Composable
fun StatusBadge(
    text: String,
    isDueNow: Boolean,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (isDueNow) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isDueNow) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        color = containerColor,
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * Interactive card for a single habit displaying its completion checkbox, interval cadence,
 * lifetime completion count, due-status badge, supportive completion banner, and Edit/Delete actions.
 */
@Composable
fun HabitRowCard(
    habit: HabitItemUiState,
    onToggleCompleted: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (habit.isCompletedToday) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleCompleted),
            ) {
                Checkbox(
                    checked = habit.isCompletedToday,
                    onCheckedChange = { onToggleCompleted() },
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                ) {
                    Text(
                        text = habit.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (habit.isCompletedToday) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Text(
                        text = "${habit.intervalLabel} • Total completions: ${habit.completedCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    StatusBadge(
                        text = habit.dueStatusBadge,
                        isDueNow = !habit.isCompletedToday,
                    )
                }
            }
            if (habit.isCompletedToday && habit.completionMessage.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, end = 12.dp),
                ) {
                    Text(
                        text = habit.completionMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onEditClick) {
                    Text("Edit")
                }
                TextButton(
                    onClick = onDeleteClick,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Delete")
                }
            }
        }
    }
}

/** Onboarding placeholder shown when the user has no active habits. */
@Composable
fun EmptyHabitsState(
    onCreateHabitClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "No habits yet",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Start small and build momentum. Tap + below to create a daily, hourly, or multi-day habit.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(onClick = onCreateHabitClick) {
            Text("Create First Habit")
        }
    }
}

/**
 * Modal dialog for creating a new habit or editing an existing habit's title and repeating interval
 * (`Hours` or `Days`), with live schedule preview and inline validation feedback.
 */
@Composable
fun HabitEditorDialog(
    dialogState: HabitEditorDialogState,
    onTitleChange: (String) -> Unit,
    onIntervalValueChange: (String) -> Unit,
    onIntervalUnitChange: (IntervalUnit) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val parsedValue = dialogState.intervalValueInput.toIntOrNull()
    val schedulePreview = if (parsedValue != null && parsedValue >= 1) {
        HabitScheduler.formatIntervalLabel(parsedValue, dialogState.intervalUnit)
    } else {
        "Enter a positive number"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (dialogState.isEditing) "Edit Habit" else "New Habit")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = dialogState.draftTitle,
                    onValueChange = onTitleChange,
                    label = { Text("Habit title") },
                    placeholder = { Text("e.g. Daily Walk") },
                    singleLine = true,
                    isError = dialogState.showTitleError,
                    supportingText = if (dialogState.showTitleError) {
                        { Text("Please enter a habit title") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Repeat every",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = dialogState.intervalValueInput,
                        onValueChange = onIntervalValueChange,
                        singleLine = true,
                        isError = dialogState.showIntervalError,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(88.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    FilterChip(
                        selected = dialogState.intervalUnit == IntervalUnit.HOURS,
                        onClick = { onIntervalUnitChange(IntervalUnit.HOURS) },
                        label = { Text("Hours") },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    FilterChip(
                        selected = dialogState.intervalUnit == IntervalUnit.DAYS,
                        onClick = { onIntervalUnitChange(IntervalUnit.DAYS) },
                        label = { Text("Days") },
                    )
                }

                Text(
                    text = if (dialogState.showIntervalError) {
                        "Interval must be at least 1"
                    } else {
                        "Schedule: $schedulePreview"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dialogState.showIntervalError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(if (dialogState.isEditing) "Save" else "Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Preview(showBackground = true, name = "Flexible Intervals Tracker - Populated")
@Composable
private fun HabitTrackerScreenPopulatedPreview() {
    val dueNow = listOf(
        HabitItemUiState(
            id = "1",
            title = "Daily Walk",
            isCompletedToday = false,
            completedCount = 12,
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            intervalLabel = "Daily",
            dueStatusBadge = "Due now",
        ),
    )
    val completed = listOf(
        HabitItemUiState(
            id = "2",
            title = "Hydrate",
            isCompletedToday = true,
            completedCount = 24,
            intervalValue = 7,
            intervalUnit = IntervalUnit.HOURS,
            intervalLabel = "Every 7 hours",
            dueStatusBadge = "Due in 4 hours",
            completionMessage = HabitViewModel.COMPLETION_MESSAGE,
        ),
        HabitItemUiState(
            id = "3",
            title = "Strength Training",
            isCompletedToday = true,
            completedCount = 6,
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            intervalLabel = "Every 3 days",
            dueStatusBadge = "Next due Thursday",
            completionMessage = HabitViewModel.COMPLETION_MESSAGE,
        ),
    )
    MaterialTheme {
        HabitTrackerScreen(
            uiState = HabitUiState(
                habits = dueNow + completed,
                remainingToday = dueNow,
                completedToday = completed,
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onToggleCompleted = {},
            onOpenCreateDialog = {},
            onOpenEditDialog = {},
            onDeleteHabit = {},
            onDialogTitleChange = {},
            onDialogIntervalValueChange = {},
            onDialogIntervalUnitChange = {},
            onSaveDialog = {},
            onDismissDialog = {},
        )
    }
}

@Preview(showBackground = true, name = "Flexible Intervals - Empty State")
@Composable
private fun HabitTrackerScreenEmptyPreview() {
    MaterialTheme {
        HabitTrackerScreen(
            uiState = HabitUiState(),
            snackbarHostState = remember { SnackbarHostState() },
            onToggleCompleted = {},
            onOpenCreateDialog = {},
            onOpenEditDialog = {},
            onDeleteHabit = {},
            onDialogTitleChange = {},
            onDialogIntervalValueChange = {},
            onDialogIntervalUnitChange = {},
            onSaveDialog = {},
            onDismissDialog = {},
        )
    }
}

@Preview(showBackground = true, name = "Habit Editor Dialog - Intervals")
@Composable
private fun HabitEditorDialogPreview() {
    MaterialTheme {
        HabitEditorDialog(
            dialogState = HabitEditorDialogState(
                draftTitle = "Strength Training",
                intervalValueInput = "3",
                intervalUnit = IntervalUnit.DAYS,
            ),
            onTitleChange = {},
            onIntervalValueChange = {},
            onIntervalUnitChange = {},
            onConfirm = {},
            onDismiss = {},
        )
    }
}
