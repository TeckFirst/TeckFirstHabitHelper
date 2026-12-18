package com.TeckFirst.TeckFirstHabitHelper

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabaseProvider
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.data.SharedPreferencesThemePreferenceRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.BounceBackMode
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRecoveryEngine
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import com.TeckFirst.TeckFirstHabitHelper.notifications.AndroidHabitReminderScheduler
import com.TeckFirst.TeckFirstHabitHelper.notifications.HabitNotificationPublisher
import com.TeckFirst.TeckFirstHabitHelper.ui.theme.TeckFirstHebitHelperTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Single-activity entry point for TeckFirst Habit Helper.
 *
 * Performs manual dependency wiring for the offline [HabitDatabaseProvider] singleton,
 * [RoomHabitRepository], [SharedPreferencesThemePreferenceRepository],
 * [AndroidHabitReminderScheduler], and [HabitViewModel] before hosting the Compose UI tree
 * inside [TeckFirstHebitHelperTheme].
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        HabitNotificationPublisher.ensureChannel(applicationContext)
        val database = HabitDatabaseProvider.getInstance(applicationContext)
        val repository = RoomHabitRepository(database)
        val themePreferenceRepository = SharedPreferencesThemePreferenceRepository(applicationContext)
        val reminderScheduler = AndroidHabitReminderScheduler(applicationContext)

        setContent {
            val factory = remember(repository, reminderScheduler, themePreferenceRepository) {
                HabitViewModel.factory(
                    repository = repository,
                    reminderScheduler = reminderScheduler,
                    themePreferenceRepository = themePreferenceRepository,
                )
            }
            val habitViewModel: HabitViewModel = viewModel(factory = factory)
            val uiState by habitViewModel.uiState.collectAsStateWithLifecycle()
            val useDarkTheme = uiState.themeMode.resolveDarkTheme(isSystemInDarkTheme())

            // Keep status and navigation bar icon contrast synchronized with in-app theme overrides.
            DisposableEffect(useDarkTheme) {
                val barStyle = if (useDarkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                onDispose {}
            }

            TeckFirstHebitHelperTheme(darkTheme = useDarkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HabitTrackerRoute(habitViewModel = habitViewModel)
                }
            }
        }
    }
}

/**
 * Stateful screen route binding [HabitViewModel] to the stateless [HabitTrackerScreen]
 * and [HabitDetailScreen].
 *
 * Bridges Android lifecycle and side-effect concerns:
 * - Refreshes due statuses and notification permission state on `ON_RESUME`.
 * - Polls every 60 seconds while composed so countdown and prescheduled badges update automatically.
 * - Coordinates the Undo snackbar with [HabitUiState.pendingUndoDelete].
 * - Presents an explanatory rationale dialog before requesting `POST_NOTIFICATIONS` on Android 13+.
 */
@Composable
fun HabitTrackerRoute(
    habitViewModel: HabitViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by habitViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var hasNotificationPermission by remember {
        mutableStateOf(HabitNotificationPublisher.hasNotificationPermission(context))
    }
    var showNotificationRationale by remember { mutableStateOf(false) }
    var pendingEnableReminderAfterPermission by remember { mutableStateOf(false) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted
        if (pendingEnableReminderAfterPermission) {
            pendingEnableReminderAfterPermission = false
            if (granted) {
                habitViewModel.onDialogReminderEnabledChange(true)
            } else {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        message = "Notifications are off — you can enable them anytime in Settings.",
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        habitViewModel.setBackupInProgress(true)
        coroutineScope.launch {
            val exportResult = runCatching {
                val jsonPayload = habitViewModel.createBackupJson()
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("Unable to open destination file.")
                    stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(jsonPayload)
                    }
                }
            }
            habitViewModel.onBackupExportCompleted(
                success = exportResult.isSuccess,
                errorMessage = exportResult.exceptionOrNull()?.message,
            )
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        habitViewModel.setBackupInProgress(true)
        coroutineScope.launch {
            val readResult = runCatching {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("Unable to open selected backup file.")
                    stream.bufferedReader(Charsets.UTF_8).use { reader ->
                        reader.readText()
                    }
                }
            }
            habitViewModel.setBackupInProgress(false)
            readResult
                .onSuccess { jsonText -> pendingImportJson = jsonText }
                .onFailure { error ->
                    habitViewModel.onBackupExportCompleted(
                        success = false,
                        errorMessage = error.message ?: "Could not read backup file.",
                    )
                }
        }
    }

    val handleReminderToggle: (Boolean) -> Unit = { enabled ->
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            pendingEnableReminderAfterPermission = true
            showNotificationRationale = true
        } else {
            habitViewModel.onDialogReminderEnabledChange(enabled)
        }
    }

    // Recompute cycle rollovers and re-check notification permission whenever returning to foreground.
    DisposableEffect(lifecycleOwner, habitViewModel, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = HabitNotificationPublisher.hasNotificationPermission(context)
                habitViewModel.refreshForCurrentDate()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Periodic 60-second tick keeps countdowns and prescheduled slot transitions live while the screen stays open.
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

    LaunchedEffect(uiState.pendingRecoveryMessage) {
        val message = uiState.pendingRecoveryMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = SnackbarDuration.Short,
        )
        habitViewModel.dismissRecoveryNotice()
    }

    val selectedDetail = uiState.selectedHabitDetail
    BackHandler(enabled = uiState.isSettingsOpen || selectedDetail != null) {
        when {
            uiState.isSettingsOpen -> habitViewModel.closeSettings()
            selectedDetail != null -> habitViewModel.closeHabitDetail()
        }
    }

    when {
        uiState.isSettingsOpen -> {
            HabitSettingsScreen(
                themeMode = uiState.themeMode,
                activeHabitCount = uiState.habits.size,
                totalCompletions = uiState.totalCompletions,
                isBackupInProgress = uiState.isBackupInProgress,
                backupStatusNotice = uiState.backupStatusNotice,
                onNavigateBack = habitViewModel::closeSettings,
                onSelectThemeMode = habitViewModel::setThemeMode,
                onExportBackupClick = {
                    exportBackupLauncher.launch(habitViewModel.suggestedBackupFileName())
                },
                onImportBackupClick = {
                    importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onDismissBackupNotice = habitViewModel::dismissBackupNotice,
                modifier = modifier,
            )
        }

        selectedDetail != null -> {
            HabitDetailScreen(
                detailState = selectedDetail,
                onNavigateBack = habitViewModel::closeHabitDetail,
                onEditHabit = { habitViewModel.openEditHabitDialog(selectedDetail.habit.id) },
                onOpenBounceBack = { habitViewModel.openBounceBackDialog(selectedDetail.habit.id) },
                onChooseMakeUp = { habitViewModel.chooseTemporaryMakeUp(selectedDetail.habit.id) },
                onExtendDeadline = { habitViewModel.extendTemporaryDeadline(selectedDetail.habit.id) },
                onLogMakeUpSession = { habitViewModel.completeMakeUpSession(selectedDetail.habit.id) },
                onUndoLatestCompletion = { habitViewModel.undoLatestCompletion(selectedDetail.habit.id) },
                onOpenRetroactiveLogDialog = habitViewModel::openRetroactiveLogDialog,
                onRetroactiveDateChange = habitViewModel::onRetroactiveDateChange,
                onRetroactiveTimeChange = habitViewModel::onRetroactiveTimeChange,
                onRetroactiveStatusChange = habitViewModel::onRetroactiveStatusChange,
                onSaveRetroactiveLog = habitViewModel::saveRetroactiveLogFromDialog,
                onDismissRetroactiveLog = habitViewModel::dismissRetroactiveLogDialog,
                modifier = modifier,
            )

            uiState.editorDialog?.let { dialogState ->
                HabitEditorDialog(
                    dialogState = dialogState,
                    onTitleChange = habitViewModel::onDialogTitleChange,
                    onIntervalValueChange = habitViewModel::onDialogIntervalValueChange,
                    onIntervalUnitChange = habitViewModel::onDialogIntervalUnitChange,
                    onToggleScheduledDay = habitViewModel::onDialogToggleScheduledDay,
                    onScheduledDaysChange = habitViewModel::onDialogScheduledDaysChange,
                    onAddScheduledTime = habitViewModel::onDialogAddScheduledTime,
                    onRemoveScheduledTime = habitViewModel::onDialogRemoveScheduledTime,
                    onEndTypeChange = habitViewModel::onDialogEndTypeChange,
                    onTargetSessionsChange = habitViewModel::onDialogTargetSessionsChange,
                    onEndDateChange = habitViewModel::onDialogEndDateChange,
                    onReminderEnabledChange = handleReminderToggle,
                    onReminderMessageChange = habitViewModel::onDialogReminderMessageChange,
                    onConfirm = habitViewModel::saveHabitFromDialog,
                    onDismiss = habitViewModel::dismissHabitDialog,
                )
            }
        }

        else -> {
            HabitTrackerScreen(
                uiState = uiState,
                snackbarHostState = snackbarHostState,
                onToggleCompleted = habitViewModel::toggleHabitCompleted,
                onOpenHabitDetail = habitViewModel::openHabitDetail,
                onOpenBounceBack = habitViewModel::openBounceBackDialog,
                onChooseTemporaryMakeUp = habitViewModel::chooseTemporaryMakeUp,
                onExtendTemporaryDeadline = habitViewModel::extendTemporaryDeadline,
                onCompleteMakeUpSession = habitViewModel::completeMakeUpSession,
                onOpenSettings = habitViewModel::openSettings,
                onOpenCreateDialog = habitViewModel::openCreateHabitDialog,
                onOpenEditDialog = habitViewModel::openEditHabitDialog,
                onDeleteHabit = habitViewModel::deleteHabit,
                onDialogTitleChange = habitViewModel::onDialogTitleChange,
                onDialogIntervalValueChange = habitViewModel::onDialogIntervalValueChange,
                onDialogIntervalUnitChange = habitViewModel::onDialogIntervalUnitChange,
                onDialogToggleScheduledDay = habitViewModel::onDialogToggleScheduledDay,
                onDialogScheduledDaysChange = habitViewModel::onDialogScheduledDaysChange,
                onDialogAddScheduledTime = habitViewModel::onDialogAddScheduledTime,
                onDialogRemoveScheduledTime = habitViewModel::onDialogRemoveScheduledTime,
                onDialogEndTypeChange = habitViewModel::onDialogEndTypeChange,
                onDialogTargetSessionsChange = habitViewModel::onDialogTargetSessionsChange,
                onDialogEndDateChange = habitViewModel::onDialogEndDateChange,
                onDialogReminderEnabledChange = handleReminderToggle,
                onDialogReminderMessageChange = habitViewModel::onDialogReminderMessageChange,
                onSaveDialog = habitViewModel::saveHabitFromDialog,
                onDismissDialog = habitViewModel::dismissHabitDialog,
                modifier = modifier,
            )
        }
    }

    pendingImportJson?.let { rawJson ->
        ConfirmBackupImportDialog(
            onConfirm = {
                pendingImportJson = null
                habitViewModel.importBackupJson(rawJson)
            },
            onDismiss = { pendingImportJson = null },
        )
    }

    uiState.bounceBackDialog?.let { recoveryDialog ->
        BounceBackRecoveryDialog(
            dialogState = recoveryDialog,
            onCompleteNow = {
                habitViewModel.recoverHabit(recoveryDialog.habitId, BounceBackMode.COMPLETE_NOW)
            },
            onResetForward = {
                habitViewModel.recoverHabit(recoveryDialog.habitId, BounceBackMode.RESET_FORWARD)
            },
            onChooseMakeUp = {
                habitViewModel.chooseTemporaryMakeUp(recoveryDialog.habitId)
            },
            onExtendDeadline = {
                habitViewModel.extendTemporaryDeadline(recoveryDialog.habitId)
            },
            onDismiss = habitViewModel::dismissBounceBackDialog,
        )
    }

    if (showNotificationRationale) {
        NotificationPermissionRationaleDialog(
            onConfirm = {
                showNotificationRationale = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onDismiss = {
                showNotificationRationale = false
                pendingEnableReminderAfterPermission = false
            },
        )
    }
}

/**
 * Stateless Material 3 Habit Tracker screen rendered from [uiState].
 *
 * Displays either [EmptyHabitsState] or a scrollable `LazyColumn` containing
 * [TotalCompletionsCard], an optional [OverdueRecoveryBannerCard], a "Due Now" section,
 * a "Completed" section, an optional "Finished Temporary Habits" section, and the optional
 * [HabitEditorDialog].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitTrackerScreen(
    uiState: HabitUiState,
    snackbarHostState: SnackbarHostState,
    onToggleCompleted: (String) -> Unit,
    onOpenHabitDetail: (String) -> Unit,
    onOpenBounceBack: (String) -> Unit,
    onChooseTemporaryMakeUp: (String) -> Unit,
    onExtendTemporaryDeadline: (String) -> Unit,
    onCompleteMakeUpSession: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCreateDialog: () -> Unit,
    onOpenEditDialog: (String) -> Unit,
    onDeleteHabit: (String) -> Unit,
    onDialogTitleChange: (String) -> Unit,
    onDialogIntervalValueChange: (String) -> Unit,
    onDialogIntervalUnitChange: (IntervalUnit) -> Unit,
    onDialogToggleScheduledDay: (DayOfWeek) -> Unit,
    onDialogScheduledDaysChange: (Set<DayOfWeek>) -> Unit,
    onDialogAddScheduledTime: (LocalTime) -> Unit,
    onDialogRemoveScheduledTime: (LocalTime) -> Unit,
    onDialogEndTypeChange: (HabitEndType) -> Unit,
    onDialogTargetSessionsChange: (String) -> Unit,
    onDialogEndDateChange: (LocalDate) -> Unit,
    onDialogReminderEnabledChange: (Boolean) -> Unit,
    onDialogReminderMessageChange: (String) -> Unit,
    onSaveDialog: () -> Unit,
    onDismissDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("TeckFirst Habit Helper") },
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semantics {
                            contentDescription = "Open settings and backup"
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings and backup",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onOpenCreateDialog,
                modifier = Modifier.semantics { contentDescription = "Add habit" },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add habit",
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
                        totalHabitsCount = uiState.activeHabitsCount,
                        finishedTemporaryCount = uiState.finishedTemporaryHabits.size,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (uiState.hasOverdueHabits && uiState.overdueBannerMessage.isNotBlank()) {
                    item(key = "overdue_banner") {
                        OverdueRecoveryBannerCard(
                            overdueCount = uiState.overdueCount,
                            message = uiState.overdueBannerMessage,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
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
                            onOpenDetail = { onOpenHabitDetail(habit.id) },
                            onGetBackOnTrack = { onOpenBounceBack(habit.id) },
                            onChooseMakeUp = { onChooseTemporaryMakeUp(habit.id) },
                            onExtendDeadline = { onExtendTemporaryDeadline(habit.id) },
                            onLogMakeUpSession = { onCompleteMakeUpSession(habit.id) },
                            onEditClick = { onOpenEditDialog(habit.id) },
                            onDeleteClick = { onDeleteHabit(habit.id) },
                            modifier = Modifier.animateItem(),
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
                            onOpenDetail = { onOpenHabitDetail(habit.id) },
                            onGetBackOnTrack = { onOpenBounceBack(habit.id) },
                            onChooseMakeUp = { onChooseTemporaryMakeUp(habit.id) },
                            onExtendDeadline = { onExtendTemporaryDeadline(habit.id) },
                            onLogMakeUpSession = { onCompleteMakeUpSession(habit.id) },
                            onEditClick = { onOpenEditDialog(habit.id) },
                            onDeleteClick = { onDeleteHabit(habit.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }

                if (uiState.finishedTemporaryHabits.isNotEmpty()) {
                    item(key = "finished_temporary_header") {
                        SectionHeader(
                            title = "Finished Temporary Habits (${uiState.finishedTemporaryHabits.size})",
                        )
                    }
                    items(
                        items = uiState.finishedTemporaryHabits,
                        key = { it.id },
                    ) { habit ->
                        HabitRowCard(
                            habit = habit,
                            onToggleCompleted = { onToggleCompleted(habit.id) },
                            onOpenDetail = { onOpenHabitDetail(habit.id) },
                            onGetBackOnTrack = { onOpenBounceBack(habit.id) },
                            onChooseMakeUp = { onChooseTemporaryMakeUp(habit.id) },
                            onExtendDeadline = { onExtendTemporaryDeadline(habit.id) },
                            onLogMakeUpSession = { onCompleteMakeUpSession(habit.id) },
                            onEditClick = { onOpenEditDialog(habit.id) },
                            onDeleteClick = { onDeleteHabit(habit.id) },
                            modifier = Modifier.animateItem(),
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
                onToggleScheduledDay = onDialogToggleScheduledDay,
                onScheduledDaysChange = onDialogScheduledDaysChange,
                onAddScheduledTime = onDialogAddScheduledTime,
                onRemoveScheduledTime = onDialogRemoveScheduledTime,
                onEndTypeChange = onDialogEndTypeChange,
                onTargetSessionsChange = onDialogTargetSessionsChange,
                onEndDateChange = onDialogEndDateChange,
                onReminderEnabledChange = onDialogReminderEnabledChange,
                onReminderMessageChange = onDialogReminderMessageChange,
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
    finishedTemporaryCount: Int = 0,
) {
    val subtitle = if (finishedTemporaryCount > 0) {
        "$completedCount of $totalHabitsCount active on track • $finishedTemporaryCount finished"
    } else {
        "$completedCount of $totalHabitsCount on track"
    }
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
                    text = subtitle,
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

/** Pill badge showing a habit's due status (accented in tertiary colors when [isDueNow]). */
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
        border = if (isDueNow) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
 * Gentle, non-judgmental encouragement banner surfaced at the top of the habit list when
 * one or more habits are overdue, reassuring the user that cumulative progress is never wiped out.
 */
@Composable
fun OverdueRecoveryBannerCard(
    overdueCount: Int,
    message: String,
    modifier: Modifier = Modifier,
) {
    val heading = if (overdueCount == 1) {
        "1 habit ready for a fresh start"
    } else {
        "$overdueCount habits ready for a fresh start"
    }
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

/**
 * Interactive card for a single habit displaying its completion checkbox, cadence/schedule label,
 * lifetime completion count, optional temporary habit progress (e.g., `"3 of 7 sessions"` or
 * `"Ends Dec 31, 2026"`), due-status badge, supportive completion or missed-session prompts
 * ("Make It Up" / "Extend Deadline" for temporary habits, "Get Back on Track" for ongoing habits),
 * and History/Edit/Delete actions.
 */
@Composable
fun HabitRowCard(
    habit: HabitItemUiState,
    onToggleCompleted: () -> Unit,
    onOpenDetail: () -> Unit,
    onGetBackOnTrack: () -> Unit,
    onChooseMakeUp: () -> Unit,
    onExtendDeadline: () -> Unit,
    onLogMakeUpSession: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetContainerColor = when {
        habit.isTemporaryFinished || habit.isCompletedToday -> MaterialTheme.colorScheme.surfaceContainerHighest
        habit.isOverdue -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        label = "habitCardContainerColor",
    )
    // Date-expired temporary habits are read-only until extended/edited; session-finished habits can be unchecked to reopen.
    val checkboxEnabled = !(habit.isTemporaryFinished && habit.endType == HabitEndType.DATE)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .animateContentSize(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Checkbox(
                    checked = habit.isCompletedToday || habit.isTemporaryFinished,
                    enabled = checkboxEnabled,
                    onCheckedChange = { onToggleCompleted() },
                    modifier = Modifier.semantics {
                        contentDescription = when {
                            habit.isTemporaryFinished && habit.endType == HabitEndType.SESSIONS ->
                                "Uncheck final session to reopen ${habit.title}"
                            habit.isTemporaryFinished ->
                                "${habit.title} has finished"
                            habit.isCompletedToday ->
                                "Mark ${habit.title} as not completed"
                            else ->
                                "Mark ${habit.title} as completed"
                        }
                    },
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            onClickLabel = "Open history for ${habit.title}",
                            onClick = onOpenDetail,
                        )
                        .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Text(
                        text = habit.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (habit.isCompletedToday || habit.isTemporaryFinished) {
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
                    if (!habit.temporaryProgressLabel.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = habit.temporaryProgressLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        habit.sessionProgressFraction?.let { fraction ->
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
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
            }
            AnimatedVisibility(
                visible = habit.isOverdue && habit.recoveryMessage.isNotBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 10.dp, end = 12.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics {
                                            contentDescription = "Make up missed session for ${habit.title}"
                                        },
                                ) {
                                    Text("Make It Up")
                                }
                                OutlinedButton(
                                    onClick = onExtendDeadline,
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics {
                                            contentDescription = "Extend deadline for ${habit.title}"
                                        },
                                ) {
                                    Text("Extend Deadline")
                                }
                            }
                        } else {
                            Button(
                                onClick = onGetBackOnTrack,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, end = 12.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Make-up session unlocked — log an extra check-off anytime before this habit ends.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Button(
                            onClick = onLogMakeUpSession,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = "Log make-up session for ${habit.title}"
                                },
                        ) {
                            Text("Log Make-Up Session")
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = !habit.isTemporaryFinished && habit.isCompletedToday && habit.completionMessage.isNotBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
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
                if (habit.isTemporaryFinished && habit.endType == HabitEndType.DATE) {
                    TextButton(
                        onClick = onExtendDeadline,
                        modifier = Modifier.semantics {
                            contentDescription = "Extend deadline for ${habit.title}"
                        },
                    ) {
                        Text("Extend")
                    }
                }
                TextButton(
                    onClick = onOpenDetail,
                    modifier = Modifier.semantics {
                        contentDescription = "View history for ${habit.title}"
                    },
                ) {
                    Text("History")
                }
                TextButton(
                    onClick = onEditClick,
                    modifier = Modifier.semantics {
                        contentDescription = "Edit ${habit.title}"
                    },
                ) {
                    Text("Edit")
                }
                TextButton(
                    onClick = onDeleteClick,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.semantics {
                        contentDescription = "Delete ${habit.title}"
                    },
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
            text = "Start small and build momentum. Tap + below to create a daily, interval, prescheduled, or temporary habit.",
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
 * Modal dialog for creating or editing a habit across `Days`, `Hours`, and `Scheduled`
 * (prescheduled weekdays + multiple time-of-day chips via Material 3 `TimePicker`) modes,
 * optional Temporary Habit duration (`Ongoing`, `End after sessions`, or `End on date`),
 * and optional motivational reminders.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalTime::class)
@Composable
fun HabitEditorDialog(
    dialogState: HabitEditorDialogState,
    onTitleChange: (String) -> Unit,
    onIntervalValueChange: (String) -> Unit,
    onIntervalUnitChange: (IntervalUnit) -> Unit,
    onToggleScheduledDay: (DayOfWeek) -> Unit,
    onScheduledDaysChange: (Set<DayOfWeek>) -> Unit,
    onAddScheduledTime: (LocalTime) -> Unit,
    onRemoveScheduledTime: (LocalTime) -> Unit,
    onEndTypeChange: (HabitEndType) -> Unit,
    onTargetSessionsChange: (String) -> Unit,
    onEndDateChange: (LocalDate) -> Unit,
    onReminderEnabledChange: (Boolean) -> Unit,
    onReminderMessageChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showTimePicker by remember { mutableStateOf(false) }
    var showEndDatePicker by remember { mutableStateOf(false) }

    val parsedValue = dialogState.intervalValueInput.toIntOrNull()
    val schedulePreview = when (dialogState.intervalUnit) {
        IntervalUnit.PRESCHEDULED -> HabitScheduler.formatIntervalLabel(
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = dialogState.scheduledDays,
            scheduledTimes = dialogState.scheduledTimes,
        )

        IntervalUnit.HOURS, IntervalUnit.DAYS -> {
            if (parsedValue != null && parsedValue >= 1) {
                HabitScheduler.formatIntervalLabel(parsedValue, dialogState.intervalUnit)
            } else {
                "Enter a positive number"
            }
        }

        IntervalUnit.UNSCHEDULED -> "Unscheduled"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (dialogState.isEditing) "Edit Habit" else "New Habit")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    text = "Schedule type",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = dialogState.intervalUnit == IntervalUnit.DAYS,
                        onClick = { onIntervalUnitChange(IntervalUnit.DAYS) },
                        label = { Text("Days") },
                    )
                    FilterChip(
                        selected = dialogState.intervalUnit == IntervalUnit.HOURS,
                        onClick = { onIntervalUnitChange(IntervalUnit.HOURS) },
                        label = { Text("Hours") },
                    )
                    FilterChip(
                        selected = dialogState.intervalUnit == IntervalUnit.PRESCHEDULED,
                        onClick = { onIntervalUnitChange(IntervalUnit.PRESCHEDULED) },
                        label = { Text("Scheduled") },
                    )
                }

                if (dialogState.intervalUnit == IntervalUnit.PRESCHEDULED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Days of week",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                val allSelected = dialogState.scheduledDays.size == DayOfWeek.entries.size
                                onScheduledDaysChange(
                                    if (allSelected) {
                                        setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
                                    } else {
                                        DayOfWeek.entries.toSet()
                                    },
                                )
                            },
                        ) {
                            Text(
                                if (dialogState.scheduledDays.size == DayOfWeek.entries.size) {
                                    "M/W/F"
                                } else {
                                    "Every day"
                                },
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = day in dialogState.scheduledDays,
                                onClick = { onToggleScheduledDay(day) },
                                label = { Text(day.shortChipLabel()) },
                            )
                        }
                    }

                    Text(
                        text = "Times of day",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        dialogState.scheduledTimes.forEach { time ->
                            InputChip(
                                selected = true,
                                onClick = { onRemoveScheduledTime(time) },
                                label = { Text("${HabitScheduler.formatLocalTime(time)} ×") },
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("+ Add time")
                    }

                    if (dialogState.showScheduleError) {
                        Text(
                            text = "Select at least one day and one time",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text(
                            text = "Schedule: $schedulePreview",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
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
                        Text(
                            text = if (dialogState.intervalUnit == IntervalUnit.HOURS) "hour(s)" else "day(s)",
                            style = MaterialTheme.typography.bodyLarge,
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

                HorizontalDivider()

                Text(
                    text = "Duration (optional)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HabitEndType.entries.forEach { mode ->
                        FilterChip(
                            selected = dialogState.endType == mode,
                            onClick = { onEndTypeChange(mode) },
                            label = { Text(mode.displayLabel) },
                        )
                    }
                }

                when (dialogState.endType) {
                    HabitEndType.ONGOING -> {
                        Text(
                            text = "Repeats indefinitely until you edit or delete it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HabitEndType.SESSIONS -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = dialogState.targetSessionsInput,
                                onValueChange = onTargetSessionsChange,
                                singleLine = true,
                                isError = dialogState.showTargetSessionsError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(96.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "session(s)",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        val parsedTarget = dialogState.targetSessionsInput.toIntOrNull()
                        Text(
                            text = if (dialogState.showTargetSessionsError) {
                                "Enter at least 1 session"
                            } else if (parsedTarget != null && parsedTarget >= 1) {
                                "Temporary habit — finishes cleanly after $parsedTarget ${if (parsedTarget == 1) "session" else "sessions"}."
                            } else {
                                "Enter how many total sessions to complete"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (dialogState.showTargetSessionsError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    HabitEndType.DATE -> {
                        val selectedDate = dialogState.endDate
                        OutlinedButton(
                            onClick = { showEndDatePicker = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (selectedDate != null) {
                                    "End date: ${HabitScheduler.formatLocalDate(selectedDate)}"
                                } else {
                                    "Pick end date"
                                },
                            )
                        }
                        Text(
                            text = if (dialogState.showEndDateError) {
                                "Please pick an end date"
                            } else if (selectedDate != null) {
                                "Active through ${HabitScheduler.formatLocalDate(selectedDate)} (inclusive)."
                            } else {
                                "Choose the final active calendar date"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (dialogState.showEndDateError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Motivational reminder",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = "Encouraging nudge when due",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = dialogState.isReminderEnabled,
                        onCheckedChange = onReminderEnabledChange,
                    )
                }

                if (dialogState.isReminderEnabled) {
                    OutlinedTextField(
                        value = dialogState.draftReminderMessage,
                        onValueChange = onReminderMessageChange,
                        label = { Text("Custom reminder message (optional)") },
                        placeholder = { Text("Leave blank for a warm default nudge") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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

    if (showTimePicker) {
        // Default first time slot to 8:00 AM and subsequent slots to 6:00 PM for quick morning/evening setup.
        val defaultHour = if (dialogState.scheduledTimes.isEmpty()) 8 else 18
        val timePickerState = rememberTimePickerState(
            initialHour = defaultHour,
            initialMinute = 0,
            is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Pick a time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                Button(
                    onClick = {
                        onAddScheduledTime(LocalTime(timePickerState.hour, timePickerState.minute))
                        showTimePicker = false
                    },
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showEndDatePicker) {
        // Material 3 DatePicker interprets timestamps at UTC midnight for the selected calendar date.
        val initialUtcMillis = dialogState.endDate?.let { date ->
            LocalDateTime(date, LocalTime(0, 0))
                .toInstant(TimeZone.UTC)
                .toEpochMilliseconds()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showEndDatePicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcMillis ->
                            val pickedDate = Instant.fromEpochMilliseconds(utcMillis)
                                .toLocalDateTime(TimeZone.UTC)
                                .date
                            onEndDateChange(pickedDate)
                        }
                        showEndDatePicker = false
                    },
                ) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndDatePicker = false }) {
                    Text("Cancel")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

/**
 * Supportive modal dialog offering two guilt-free recovery options for an overdue habit:
 * - Ongoing habits: "Complete Now" (`COMPLETED_LATE`) or "Reset Forward (Fresh Start)".
 * - Temporary habits: "Make It Up" (keeps original deadline & unlocks an extra check-off) or
 *   "Extend Deadline" (pushes the deadline forward by 1 schedule interval without cramming).
 */
@Composable
fun BounceBackRecoveryDialog(
    dialogState: BounceBackDialogState,
    onCompleteNow: () -> Unit,
    onResetForward: () -> Unit,
    onChooseMakeUp: () -> Unit = {},
    onExtendDeadline: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (dialogState.isTemporary) "Missed Session — Zero Guilt" else "Get Back on Track")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "${dialogState.habitTitle} • ${dialogState.overdueSummary}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = dialogState.encouragementMessage,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Your ${dialogState.completedCount} total completions are safe — nothing resets to zero.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (dialogState.isTemporary) {
                    Button(
                        onClick = onChooseMakeUp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Make It Up (Keep Deadline)")
                    }
                    OutlinedButton(
                        onClick = onExtendDeadline,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val extendLabel = if (dialogState.extendedEndDateLabel != null) {
                            "Extend to ${dialogState.extendedEndDateLabel}"
                        } else {
                            "Extend Deadline (+1 Interval)"
                        }
                        Text(extendLabel)
                    }
                } else {
                    Button(
                        onClick = onCompleteNow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Complete Now")
                    }
                    OutlinedButton(
                        onClick = onResetForward,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Reset Forward (Fresh Start)")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/**
 * Explanatory rationale dialog displayed before invoking the Android 13+ `POST_NOTIFICATIONS`
 * system permission dialog so users understand how reminders work.
 */
@Composable
fun NotificationPermissionRationaleDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enable Gentle Reminders?") },
        text = {
            Text(
                "Allow notifications so TeckFirst Habit Helper can send warm, encouraging nudges " +
                    "when your habits are due — and let you tap \"Mark Done\" right from the notification.",
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Continue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not Now")
            }
        },
    )
}

private fun DayOfWeek.shortChipLabel(): String = when (this) {
    DayOfWeek.MONDAY -> "Mon"
    DayOfWeek.TUESDAY -> "Tue"
    DayOfWeek.WEDNESDAY -> "Wed"
    DayOfWeek.THURSDAY -> "Thu"
    DayOfWeek.FRIDAY -> "Fri"
    DayOfWeek.SATURDAY -> "Sat"
    DayOfWeek.SUNDAY -> "Sun"
}

@Preview(showBackground = true, name = "Habit Tracker - Light Mode")
@Preview(
    showBackground = true,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
    name = "Habit Tracker - Dark Mode",
)
@Composable
private fun HabitTrackerScreenPopulatedPreview() {
    val dueNow = listOf(
        HabitItemUiState(
            id = "1",
            title = "Thursday Physical Therapy",
            isCompletedToday = false,
            completedCount = 3,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.THURSDAY),
            scheduledTimes = listOf(LocalTime(18, 0)),
            intervalLabel = "Thu • 6:00 PM",
            dueStatusBadge = "Missed Thu 6:00 PM",
            isReminderEnabled = true,
            isOverdue = true,
            overdueSummary = "Missed Thu 6:00 PM",
            recoveryMessage = HabitRecoveryEngine.OVERDUE_BANNER_MESSAGE,
            endType = HabitEndType.SESSIONS,
            targetSessions = 7,
            temporaryProgressLabel = "3 of 7 sessions",
        ),
        HabitItemUiState(
            id = "2",
            title = "December Mobility Sprint",
            isCompletedToday = false,
            completedCount = 9,
            intervalUnit = IntervalUnit.DAYS,
            intervalLabel = "Daily",
            dueStatusBadge = "Due now",
            isReminderEnabled = true,
            endType = HabitEndType.DATE,
            endDateEpochDay = LocalDate(2026, 12, 31).toEpochDays(),
            makeUpPendingCount = 1,
            temporaryProgressLabel = "Ends Dec 31, 2026",
        ),
    )
    val completed = listOf(
        HabitItemUiState(
            id = "3",
            title = "Morning Meditation",
            isCompletedToday = true,
            completedCount = 24,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0)),
            intervalLabel = "Mon, Wed, Fri • 8:00 AM",
            dueStatusBadge = "Next: Wed at 8:00 AM",
            completionMessage = HabitViewModel.COMPLETION_MESSAGE,
        ),
    )
    val finishedTemporary = listOf(
        HabitItemUiState(
            id = "4",
            title = "7-Day Hydration Reset",
            isCompletedToday = true,
            completedCount = 7,
            intervalUnit = IntervalUnit.DAYS,
            intervalLabel = "Daily",
            dueStatusBadge = "Finished",
            endType = HabitEndType.SESSIONS,
            targetSessions = 7,
            temporaryProgressLabel = "7 of 7 sessions",
            isTemporaryFinished = true,
        ),
    )
    TeckFirstHebitHelperTheme {
        HabitTrackerScreen(
            uiState = HabitUiState(
                habits = dueNow + completed + finishedTemporary,
                remainingToday = dueNow,
                completedToday = completed,
                finishedTemporaryHabits = finishedTemporary,
                overdueBannerMessage = HabitRecoveryEngine.OVERDUE_BANNER_MESSAGE,
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onToggleCompleted = {},
            onOpenHabitDetail = {},
            onOpenBounceBack = {},
            onChooseTemporaryMakeUp = {},
            onExtendTemporaryDeadline = {},
            onCompleteMakeUpSession = {},
            onOpenSettings = {},
            onOpenCreateDialog = {},
            onOpenEditDialog = {},
            onDeleteHabit = {},
            onDialogTitleChange = {},
            onDialogIntervalValueChange = {},
            onDialogIntervalUnitChange = {},
            onDialogToggleScheduledDay = {},
            onDialogScheduledDaysChange = {},
            onDialogAddScheduledTime = {},
            onDialogRemoveScheduledTime = {},
            onDialogEndTypeChange = {},
            onDialogTargetSessionsChange = {},
            onDialogEndDateChange = {},
            onDialogReminderEnabledChange = {},
            onDialogReminderMessageChange = {},
            onSaveDialog = {},
            onDismissDialog = {},
        )
    }
}

@Preview(showBackground = true, name = "Bounce-Back Recovery Dialog")
@Composable
private fun BounceBackRecoveryDialogPreview() {
    TeckFirstHebitHelperTheme {
        BounceBackRecoveryDialog(
            dialogState = BounceBackDialogState(
                habitId = "1",
                habitTitle = "Daily Walk",
                completedCount = 12,
                overdueSummary = "2 days past due",
                encouragementMessage = HabitRecoveryEngine.OVERDUE_BANNER_MESSAGE,
            ),
            onCompleteNow = {},
            onResetForward = {},
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true, name = "Habit Editor Dialog - Temporary Sessions")
@Preview(
    showBackground = true,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
    name = "Habit Editor Dialog - Temporary Sessions (Dark)",
)
@Composable
private fun HabitEditorDialogPrescheduledPreview() {
    TeckFirstHebitHelperTheme {
        HabitEditorDialog(
            dialogState = HabitEditorDialogState(
                draftTitle = "Thursday Physical Therapy",
                intervalUnit = IntervalUnit.PRESCHEDULED,
                scheduledDays = setOf(DayOfWeek.THURSDAY),
                scheduledTimes = listOf(LocalTime(18, 0)),
                endType = HabitEndType.SESSIONS,
                targetSessionsInput = "7",
                endDate = LocalDate(2026, 12, 31),
                isReminderEnabled = true,
                draftReminderMessage = "Gentle stretch before therapy!",
            ),
            onTitleChange = {},
            onIntervalValueChange = {},
            onIntervalUnitChange = {},
            onToggleScheduledDay = {},
            onScheduledDaysChange = {},
            onAddScheduledTime = {},
            onRemoveScheduledTime = {},
            onEndTypeChange = {},
            onTargetSessionsChange = {},
            onEndDateChange = {},
            onReminderEnabledChange = {},
            onReminderMessageChange = {},
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true, name = "Notification Permission Rationale Dialog")
@Composable
private fun NotificationPermissionRationaleDialogPreview() {
    TeckFirstHebitHelperTheme {
        NotificationPermissionRationaleDialog(
            onConfirm = {},
            onDismiss = {},
        )
    }
}
