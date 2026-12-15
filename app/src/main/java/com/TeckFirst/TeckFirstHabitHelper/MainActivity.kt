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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.time.Duration.Companion.milliseconds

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

@Composable
fun HabitTrackerRoute(
    habitViewModel: HabitViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by habitViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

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

    LaunchedEffect(habitViewModel) {
        while (true) {
            val now = LocalDateTime.now()
            val nextMidnight = LocalDate.now().plusDays(1).atStartOfDay()
            val millisUntilMidnight = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L)
            delay(millisUntilMidnight.milliseconds)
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
        onSaveDialog = habitViewModel::saveHabitFromDialog,
        onDismissDialog = habitViewModel::dismissHabitDialog,
        modifier = modifier,
    )
}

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
                        completedTodayCount = uiState.completedToday.size,
                        totalHabitsCount = uiState.habits.size,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (uiState.remainingToday.isNotEmpty()) {
                    item(key = "remaining_header") {
                        SectionHeader(
                            title = "Remaining Today (${uiState.remainingToday.size})",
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
                            title = "Completed Today (${uiState.completedToday.size})",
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
                onConfirm = onSaveDialog,
                onDismiss = onDismissDialog,
            )
        }
    }
}

@Composable
fun TotalCompletionsCard(
    totalCompletions: Int,
    completedTodayCount: Int,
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
                    text = "$completedTodayCount of $totalHabitsCount done today",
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
                        text = "Total completions: ${habit.completedCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (habit.isCompletedToday && habit.completionMessage.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 6.dp, end = 12.dp),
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
            text = "No daily habits yet",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Start small and build momentum. Tap + below to add your first daily habit.",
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

@Composable
fun HabitEditorDialog(
    dialogState: HabitEditorDialogState,
    onTitleChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (dialogState.isEditing) "Edit Habit" else "New Daily Habit")
        },
        text = {
            Column {
                OutlinedTextField(
                    value = dialogState.draftTitle,
                    onValueChange = onTitleChange,
                    label = { Text("Habit title") },
                    placeholder = { Text("e.g. Daily Walk") },
                    singleLine = true,
                    isError = dialogState.showValidationError,
                    supportingText = if (dialogState.showValidationError) {
                        { Text("Please enter a habit title") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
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

@Preview(showBackground = true, name = "Multi-Habit Tracker - Populated")
@Composable
private fun HabitTrackerScreenPopulatedPreview() {
    val remaining = listOf(
        HabitItemUiState(id = "1", title = "Daily Walk", isCompletedToday = false, completedCount = 12),
        HabitItemUiState(id = "2", title = "Read 20 Minutes", isCompletedToday = false, completedCount = 5),
    )
    val completed = listOf(
        HabitItemUiState(
            id = "3",
            title = "Drink Water",
            isCompletedToday = true,
            completedCount = 24,
            completionMessage = HabitViewModel.COMPLETION_MESSAGE,
        ),
    )
    MaterialTheme {
        HabitTrackerScreen(
            uiState = HabitUiState(
                habits = remaining + completed,
                remainingToday = remaining,
                completedToday = completed,
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onToggleCompleted = {},
            onOpenCreateDialog = {},
            onOpenEditDialog = {},
            onDeleteHabit = {},
            onDialogTitleChange = {},
            onSaveDialog = {},
            onDismissDialog = {},
        )
    }
}

@Preview(showBackground = true, name = "Multi-Habit Tracker - Empty State")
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
            onSaveDialog = {},
            onDismissDialog = {},
        )
    }
}

@Preview(showBackground = true, name = "Habit Editor Dialog")
@Composable
private fun HabitEditorDialogPreview() {
    MaterialTheme {
        HabitEditorDialog(
            dialogState = HabitEditorDialogState(draftTitle = "Evening Stretch"),
            onTitleChange = {},
            onConfirm = {},
            onDismiss = {},
        )
    }
}
