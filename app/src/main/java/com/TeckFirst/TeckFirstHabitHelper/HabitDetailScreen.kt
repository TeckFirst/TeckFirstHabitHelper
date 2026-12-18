package com.TeckFirst.TeckFirstHabitHelper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import com.TeckFirst.TeckFirstHabitHelper.ui.theme.TeckFirstHebitHelperTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Stateless Material 3 Habit Detail screen displaying a habit's lifetime completions,
 * cadence summary, rolling 7-day completion calendar, recent completion history logs,
 * undo-last-check-off control, and retroactive completion logging dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitDetailScreen(
    detailState: HabitDetailUiState,
    onNavigateBack: () -> Unit,
    onEditHabit: () -> Unit,
    onOpenBounceBack: () -> Unit,
    onChooseMakeUp: () -> Unit,
    onExtendDeadline: () -> Unit,
    onLogMakeUpSession: () -> Unit,
    onUndoLatestCompletion: () -> Unit,
    onOpenRetroactiveLogDialog: () -> Unit,
    onRetroactiveDateChange: (LocalDate) -> Unit,
    onRetroactiveTimeChange: (LocalTime) -> Unit,
    onRetroactiveStatusChange: (CompletionStatus) -> Unit,
    onSaveRetroactiveLog: () -> Unit,
    onDismissRetroactiveLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = detailState.habit.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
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
                actions = {
                    TextButton(
                        onClick = onEditHabit,
                        modifier = Modifier.semantics {
                            contentDescription = "Edit ${detailState.habit.title}"
                        },
                    ) {
                        Text("Edit")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 12.dp,
                end = 16.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "habit_overview") {
                HabitDetailOverviewCard(
                    habit = detailState.habit,
                    canUndoLatestCompletion = detailState.canUndoLatestCompletion,
                    onOpenBounceBack = onOpenBounceBack,
                    onChooseMakeUp = onChooseMakeUp,
                    onExtendDeadline = onExtendDeadline,
                    onLogMakeUpSession = onLogMakeUpSession,
                    onOpenRetroactiveLogDialog = onOpenRetroactiveLogDialog,
                    onUndoLatestCompletion = onUndoLatestCompletion,
                )
            }

            item(key = "weekly_calendar") {
                WeeklyCompletionCalendarCard(
                    weeklyDays = detailState.weeklyDays,
                )
            }

            item(key = "history_header") {
                SectionHeader(
                    title = "Completion History (${detailState.recentLogs.size})",
                )
            }

            if (detailState.recentLogs.isEmpty()) {
                item(key = "history_empty") {
                    EmptyCompletionHistoryCard()
                }
            } else {
                items(
                    items = detailState.recentLogs,
                    key = { it.id },
                ) { log ->
                    CompletionLogRowCard(log = log)
                }
            }
        }

        detailState.retroactiveLogDialog?.let { dialogState ->
            val todayDate = detailState.weeklyDays.lastOrNull { it.isToday }?.date
                ?: dialogState.selectedDate
            RetroactiveLogDialog(
                dialogState = dialogState,
                todayDate = todayDate,
                onDateChange = onRetroactiveDateChange,
                onTimeChange = onRetroactiveTimeChange,
                onStatusChange = onRetroactiveStatusChange,
                onConfirm = onSaveRetroactiveLog,
                onDismiss = onDismissRetroactiveLog,
            )
        }
    }
}

/**
 * Top summary card on [HabitDetailScreen] showing lifetime completions, schedule cadence,
 * due-status badge, and quick actions to log a past completion or undo the latest check-off.
 */
@Composable
fun HabitDetailOverviewCard(
    habit: HabitItemUiState,
    canUndoLatestCompletion: Boolean,
    onOpenBounceBack: () -> Unit,
    onChooseMakeUp: () -> Unit,
    onExtendDeadline: () -> Unit,
    onLogMakeUpSession: () -> Unit,
    onOpenRetroactiveLogDialog: () -> Unit,
    onUndoLatestCompletion: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (habit.isTemporary) "Temporary Habit Progress" else "Lifetime Completions",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = habit.intervalLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    if (!habit.temporaryProgressLabel.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = habit.temporaryProgressLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusBadge(
                            text = if (habit.isOverdue && habit.overdueSummary.isNotBlank()) {
                                habit.overdueSummary
                            } else {
                                habit.dueStatusBadge
                            },
                            isDueNow = habit.isOverdue || habit.dueStatusBadge == "Due now",
                        )
                        if (habit.canLogMakeUp) {
                            StatusBadge(
                                text = if (habit.makeUpPendingCount == 1) {
                                    "Make-up ready"
                                } else {
                                    "${habit.makeUpPendingCount} make-ups ready"
                                },
                                isDueNow = true,
                            )
                        }
                        if (habit.isReminderEnabled && !habit.isTemporaryFinished) {
                            StatusBadge(
                                text = "Reminder on",
                                isDueNow = false,
                            )
                        }
                    }
                }
                Text(
                    text = habit.completedCount.toString(),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            habit.sessionProgressFraction?.let { fraction ->
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            AnimatedVisibility(
                visible = habit.isOverdue && habit.recoveryMessage.isNotBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .padding(12.dp)
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (habit.isTemporary) {
                                "Missed a session? No guilt — make it up on another day or push your deadline out by 1 interval."
                            } else {
                                habit.recoveryMessage
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        if (habit.isTemporary) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onChooseMakeUp,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Make It Up")
                                }
                                OutlinedButton(
                                    onClick = onExtendDeadline,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Extend Deadline")
                                }
                            }
                        } else {
                            Button(
                                onClick = onOpenBounceBack,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = "Get back on track for ${habit.title}"
                                    },
                            ) {
                                Text("Get Back on Track")
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = habit.canLogMakeUp,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "You have a make-up session ready — log it anytime before this habit ends.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Button(
                            onClick = onLogMakeUpSession,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Log Make-Up Session")
                        }
                    }
                }
            }

            if (habit.isTemporaryFinished && habit.endType == HabitEndType.DATE) {
                OutlinedButton(
                    onClick = onExtendDeadline,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Extend Deadline (+1 Interval)")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenRetroactiveLogDialog,
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = "Log past completion for ${habit.title}"
                        },
                ) {
                    Text("Log Past")
                }
                OutlinedButton(
                    onClick = onUndoLatestCompletion,
                    enabled = canUndoLatestCompletion,
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = "Undo latest completion for ${habit.title}"
                        },
                ) {
                    Text("Undo Last")
                }
            }
        }
    }
}

/**
 * Rolling 7-day completion calendar card showing each day's weekday label, day of month,
 * status color indicator (on-time, late, missed, or none), and compact legend.
 */
@Composable
fun WeeklyCompletionCalendarCard(
    weeklyDays: List<WeeklyCalendarDayUiState>,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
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
                text = "Last 7 Days",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                weeklyDays.forEach { day ->
                    WeeklyCalendarDayCell(
                        day = day,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CalendarLegendItem(
                    label = "On time",
                    status = CompletionStatus.COMPLETED_ON_TIME,
                )
                CalendarLegendItem(
                    label = "Late",
                    status = CompletionStatus.COMPLETED_LATE,
                )
                CalendarLegendItem(
                    label = "Missed",
                    status = CompletionStatus.MISSED,
                )
            }
        }
    }
}

/** Individual day column inside [WeeklyCompletionCalendarCard]. */
@Composable
private fun WeeklyCalendarDayCell(
    day: WeeklyCalendarDayUiState,
    modifier: Modifier = Modifier,
) {
    val (containerColor, contentColor) = when (day.status) {
        CompletionStatus.COMPLETED_ON_TIME ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer

        CompletionStatus.COMPLETED_LATE ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer

        CompletionStatus.MISSED ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer

        null ->
            MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val border = if (day.isToday) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = day.dayOfWeekShort,
            style = MaterialTheme.typography.labelSmall,
            color = if (day.isToday) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (day.isToday) FontWeight.Bold else FontWeight.Normal,
        )
        Surface(
            color = containerColor,
            shape = CircleShape,
            border = border,
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = day.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (day.status != null || day.isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = contentColor,
                )
            }
        }
        Text(
            text = if (day.completionsOnDay > 1) "×${day.completionsOnDay}" else " ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CalendarLegendItem(
    label: String,
    status: CompletionStatus,
) {
    val dotColor = when (status) {
        CompletionStatus.COMPLETED_ON_TIME -> MaterialTheme.colorScheme.primaryContainer
        CompletionStatus.COMPLETED_LATE -> MaterialTheme.colorScheme.tertiaryContainer
        CompletionStatus.MISSED -> MaterialTheme.colorScheme.errorContainer
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            color = dotColor,
            shape = CircleShape,
            modifier = Modifier.size(10.dp),
        ) {}
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Single completion event card rendered in the Habit Detail history list. */
@Composable
fun CompletionLogRowCard(
    log: HabitCompletionLogUiState,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = log.formattedTimestamp,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                if (!log.scheduledDueLabel.isNullOrBlank()) {
                    Text(
                        text = "Scheduled: ${log.scheduledDueLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            CompletionStatusBadge(
                status = log.status,
                label = log.statusLabel,
            )
        }
    }
}

/** Color-coded pill badge indicating whether a historical event was On time, Late, or Missed. */
@Composable
fun CompletionStatusBadge(
    status: CompletionStatus,
    label: String,
    modifier: Modifier = Modifier,
) {
    val (containerColor, contentColor) = when (status) {
        CompletionStatus.COMPLETED_ON_TIME ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer

        CompletionStatus.COMPLETED_LATE ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer

        CompletionStatus.MISSED ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = containerColor,
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Placeholder card shown when a habit does not yet have any recorded completion logs. */
@Composable
fun EmptyCompletionHistoryCard(
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Text(
            text = "No completions logged yet. Check off this habit or tap \"Log Past\" to record a previous completion.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
        )
    }
}

/**
 * Modal dialog allowing the user to log a past/missed completion retroactively with a
 * chosen date, time, and status tag, while preventing future timestamps.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalTime::class)
@Composable
fun RetroactiveLogDialog(
    dialogState: RetroactiveLogDialogState,
    todayDate: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    onTimeChange: (LocalTime) -> Unit,
    onStatusChange: (CompletionStatus) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val yesterdayDate = todayDate.minus(1, DateTimeUnit.DAY)
    val twoDaysAgoDate = todayDate.minus(2, DateTimeUnit.DAY)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Past Completion") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Quick date",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = dialogState.selectedDate == todayDate,
                        onClick = { onDateChange(todayDate) },
                        label = { Text("Today") },
                    )
                    FilterChip(
                        selected = dialogState.selectedDate == yesterdayDate,
                        onClick = { onDateChange(yesterdayDate) },
                        label = { Text("Yesterday") },
                    )
                    FilterChip(
                        selected = dialogState.selectedDate == twoDaysAgoDate,
                        onClick = { onDateChange(twoDaysAgoDate) },
                        label = { Text("2 days ago") },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(HabitScheduler.formatLocalDate(dialogState.selectedDate))
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(HabitScheduler.formatLocalTime(dialogState.selectedTime))
                    }
                }

                Text(
                    text = "Completion status",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = dialogState.selectedStatus == CompletionStatus.COMPLETED_ON_TIME,
                        onClick = { onStatusChange(CompletionStatus.COMPLETED_ON_TIME) },
                        label = { Text("On time") },
                    )
                    FilterChip(
                        selected = dialogState.selectedStatus == CompletionStatus.COMPLETED_LATE,
                        onClick = { onStatusChange(CompletionStatus.COMPLETED_LATE) },
                        label = { Text("Late") },
                    )
                }

                if (dialogState.showFutureError) {
                    Text(
                        text = "Please choose a date and time in the past.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Log Completion")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )

    if (showDatePicker) {
        // Material 3 DatePicker interprets timestamps at UTC midnight for the calendar date.
        val initialUtcMillis = LocalDateTime(dialogState.selectedDate, LocalTime(0, 0))
            .toInstant(TimeZone.UTC)
            .toEpochMilliseconds()
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcMillis ->
                            val pickedDate = Instant.fromEpochMilliseconds(utcMillis)
                                .toLocalDateTime(TimeZone.UTC)
                                .date
                            onDateChange(pickedDate)
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = dialogState.selectedTime.hour,
            initialMinute = dialogState.selectedTime.minute,
            is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Pick completion time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                Button(
                    onClick = {
                        onTimeChange(LocalTime(timePickerState.hour, timePickerState.minute))
                        showTimePicker = false
                    },
                ) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Preview(showBackground = true, name = "Habit Detail Screen - Populated")
@Composable
private fun HabitDetailScreenPopulatedPreview() {
    val sampleDays = listOf(
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 9), "Tue", 9, false, CompletionStatus.COMPLETED_ON_TIME, 1),
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 10), "Wed", 10, false, CompletionStatus.COMPLETED_LATE, 1),
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 11), "Thu", 11, false, null, 0),
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 12), "Fri", 12, false, CompletionStatus.COMPLETED_ON_TIME, 2),
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 13), "Sat", 13, false, CompletionStatus.MISSED, 0),
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 14), "Sun", 14, false, CompletionStatus.COMPLETED_ON_TIME, 1),
        WeeklyCalendarDayUiState(LocalDate(2026, 6, 15), "Mon", 15, true, CompletionStatus.COMPLETED_ON_TIME, 1),
    )
    val sampleLogs = listOf(
        HabitCompletionLogUiState(
            id = "log-1",
            formattedTimestamp = "Jun 15, 2026 • 8:05 AM",
            status = CompletionStatus.COMPLETED_ON_TIME,
            statusLabel = "On time",
            scheduledDueLabel = "Jun 15, 2026 • 8:00 AM",
        ),
        HabitCompletionLogUiState(
            id = "log-2",
            formattedTimestamp = "Jun 14, 2026 • 9:20 PM",
            status = CompletionStatus.COMPLETED_LATE,
            statusLabel = "Late",
            scheduledDueLabel = "Jun 14, 2026 • 8:00 AM",
        ),
    )
    TeckFirstHebitHelperTheme(darkTheme = false) {
        HabitDetailScreen(
            detailState = HabitDetailUiState(
                habit = HabitItemUiState(
                    id = "1",
                    title = "Daily Walk",
                    isCompletedToday = true,
                    completedCount = 18,
                    intervalUnit = IntervalUnit.DAYS,
                    intervalLabel = "Daily",
                    dueStatusBadge = "Due tomorrow",
                ),
                weeklyDays = sampleDays,
                recentLogs = sampleLogs,
                canUndoLatestCompletion = true,
            ),
            onNavigateBack = {},
            onEditHabit = {},
            onOpenBounceBack = {},
            onChooseMakeUp = {},
            onExtendDeadline = {},
            onLogMakeUpSession = {},
            onUndoLatestCompletion = {},
            onOpenRetroactiveLogDialog = {},
            onRetroactiveDateChange = {},
            onRetroactiveTimeChange = {},
            onRetroactiveStatusChange = {},
            onSaveRetroactiveLog = {},
            onDismissRetroactiveLog = {},
        )
    }
}

@Preview(showBackground = true, name = "Retroactive Log Dialog")
@Composable
private fun RetroactiveLogDialogPreview() {
    TeckFirstHebitHelperTheme(darkTheme = true) {
        RetroactiveLogDialog(
            dialogState = RetroactiveLogDialogState(
                selectedDate = LocalDate(2026, 6, 14),
                selectedTime = LocalTime(18, 30),
                selectedStatus = CompletionStatus.COMPLETED_LATE,
                showFutureError = false,
            ),
            todayDate = LocalDate(2026, 6, 15),
            onDateChange = {},
            onTimeChange = {},
            onStatusChange = {},
            onConfirm = {},
            onDismiss = {},
        )
    }
}
