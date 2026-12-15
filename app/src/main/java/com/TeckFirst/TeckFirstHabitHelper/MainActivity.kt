package com.TeckFirst.TeckFirstHabitHelper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontWeight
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

    HabitTrackerScreen(
        uiState = uiState,
        onToggleCompleted = habitViewModel::toggleCompletedToday,
        onStartEdit = habitViewModel::startEditingTitle,
        onDraftChange = habitViewModel::onDraftTitleChange,
        onSaveTitle = habitViewModel::saveHabitTitle,
        onCancelEdit = habitViewModel::cancelEditingTitle,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitTrackerScreen(
    uiState: HabitUiState,
    onToggleCompleted: () -> Unit,
    onStartEdit: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSaveTitle: () -> Unit,
    onCancelEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("TeckFirst Habit Helper") },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TotalCompletionsCard(
                completedCount = uiState.completedCount,
                modifier = Modifier.fillMaxWidth(),
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (uiState.isEditingTitle) {
                        OutlinedTextField(
                            value = uiState.draftTitle,
                            onValueChange = onDraftChange,
                            label = { Text("Daily Habit") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextButton(onClick = onCancelEdit) {
                                Text("Cancel")
                            }
                            Button(onClick = onSaveTitle) {
                                Text("Save")
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleCompleted),
                        ) {
                            Checkbox(
                                checked = uiState.isCompletedToday,
                                onCheckedChange = { onToggleCompleted() },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiState.habitTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = if (uiState.isCompletedToday) {
                                        "Completed today"
                                    } else {
                                        "Daily habit • Not done yet"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = onStartEdit) {
                                Text("Edit")
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onToggleCompleted,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (uiState.isCompletedToday) {
                        "Undo for Today"
                    } else {
                        "Mark Done for Today"
                    },
                )
            }

            if (uiState.isCompletedToday && uiState.completionMessage.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                    Text(
                        text = uiState.completionMessage,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun TotalCompletionsCard(
    completedCount: Int,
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
                    text = "Lifetime progress",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = completedCount.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Preview(showBackground = true, name = "Habit Tracker - Not Completed")
@Composable
private fun HabitTrackerScreenPreview() {
    MaterialTheme {
        HabitTrackerScreen(
            uiState = HabitUiState(
                habitTitle = "Daily Walk",
                isCompletedToday = false,
                completedCount = 12,
            ),
            onToggleCompleted = {},
            onStartEdit = {},
            onDraftChange = {},
            onSaveTitle = {},
            onCancelEdit = {},
        )
    }
}

@Preview(showBackground = true, name = "Habit Tracker - Completed")
@Composable
private fun HabitTrackerScreenCompletedPreview() {
    MaterialTheme {
        HabitTrackerScreen(
            uiState = HabitUiState(
                habitTitle = "Daily Walk",
                isCompletedToday = true,
                completedCount = 13,
                completionMessage = HabitViewModel.COMPLETION_MESSAGE,
            ),
            onToggleCompleted = {},
            onStartEdit = {},
            onDraftChange = {},
            onSaveTitle = {},
            onCancelEdit = {},
        )
    }
}
