package com.TeckFirst.TeckFirstHabitHelper

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.sortedForDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID

class HabitViewModel(
    private val repository: HabitRepository = InMemoryHabitRepository(),
    private val currentDateProvider: () -> LocalDate = { LocalDate.now() },
    private val currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val persistMutex = Mutex()
    private var activeHabitsById: Map<String, Habit> = emptyMap()
    private var lastDeletedHabit: Habit? = null

    private val _uiState = MutableStateFlow(HabitUiState())
    val uiState: StateFlow<HabitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeActiveHabits().collect { habits ->
                activeHabitsById = habits.associateBy { it.id }
                syncUiStateFromHabits(habits)
            }
        }
    }

    fun refreshForCurrentDate() {
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    fun openCreateHabitDialog() {
        _uiState.update { current ->
            current.copy(
                editorDialog = HabitEditorDialogState(
                    habitId = null,
                    draftTitle = "",
                    showValidationError = false,
                ),
            )
        }
    }

    fun openEditHabitDialog(habitId: String) {
        val habit = activeHabitsById[habitId] ?: return
        _uiState.update { current ->
            current.copy(
                editorDialog = HabitEditorDialogState(
                    habitId = habit.id,
                    draftTitle = habit.title,
                    showValidationError = false,
                ),
            )
        }
    }

    fun onDialogTitleChange(newTitle: String) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    draftTitle = newTitle,
                    showValidationError = false,
                ),
            )
        }
    }

    fun dismissHabitDialog() {
        _uiState.update { current ->
            current.copy(editorDialog = null)
        }
    }

    fun saveHabitFromDialog() {
        val dialog = _uiState.value.editorDialog ?: return
        val trimmed = dialog.draftTitle.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { current ->
                current.copy(
                    editorDialog = dialog.copy(showValidationError = true),
                )
            }
            return
        }

        if (dialog.habitId == null) {
            createHabit(trimmed)
        } else {
            updateHabitTitle(dialog.habitId, trimmed)
        }
        dismissHabitDialog()
    }

    fun createHabit(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return

        val newHabit = Habit(
            id = idGenerator(),
            title = trimmed,
            lastCompletedEpochDay = null,
            completedCount = 0,
            updatedAt = currentTimeMillisProvider(),
            isDeleted = false,
        )
        activeHabitsById = activeHabitsById + (newHabit.id to newHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList())
        persistHabit(newHabit)
    }

    fun updateHabitTitle(habitId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        val existing = activeHabitsById[habitId] ?: return

        val updatedHabit = existing.copy(
            title = trimmed,
            updatedAt = currentTimeMillisProvider(),
        )
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList())
        persistHabit(updatedHabit)
    }

    fun toggleHabitCompleted(habitId: String) {
        val existing = activeHabitsById[habitId] ?: return
        val todayEpochDay = currentDateProvider().toEpochDay()
        val wasCompletedToday = existing.isCompletedOn(todayEpochDay)
        val nextCompleted = !wasCompletedToday
        val nextCount = if (nextCompleted) {
            existing.completedCount + 1
        } else {
            (existing.completedCount - 1).coerceAtLeast(0)
        }

        val updatedHabit = existing.copy(
            lastCompletedEpochDay = if (nextCompleted) todayEpochDay else null,
            completedCount = nextCount,
            updatedAt = currentTimeMillisProvider(),
        )
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), todayEpochDay)
        persistHabit(updatedHabit)
    }

    fun deleteHabit(habitId: String) {
        val existing = activeHabitsById[habitId] ?: return
        val deletedHabit = existing.copy(
            isDeleted = true,
            updatedAt = currentTimeMillisProvider(),
        )
        lastDeletedHabit = deletedHabit
        activeHabitsById = activeHabitsById - habitId
        syncUiStateFromHabits(
            habits = activeHabitsById.values.toList(),
            pendingUndoOverride = DeletedHabitNotice(
                habitId = deletedHabit.id,
                title = deletedHabit.title,
            ),
        )
        persistHabit(deletedHabit)
    }

    fun undoDeleteHabit() {
        val deleted = lastDeletedHabit ?: return
        val restoredHabit = deleted.copy(
            isDeleted = false,
            updatedAt = currentTimeMillisProvider(),
        )
        lastDeletedHabit = null
        activeHabitsById = activeHabitsById + (restoredHabit.id to restoredHabit)
        syncUiStateFromHabits(
            habits = activeHabitsById.values.toList(),
            clearPendingUndo = true,
        )
        persistHabit(restoredHabit)
    }

    fun dismissUndoDelete() {
        lastDeletedHabit = null
        _uiState.update { current ->
            current.copy(pendingUndoDelete = null)
        }
    }

    private fun syncUiStateFromHabits(
        habits: List<Habit>,
        todayEpochDay: Long = currentDateProvider().toEpochDay(),
        pendingUndoOverride: DeletedHabitNotice? = null,
        clearPendingUndo: Boolean = false,
    ) {
        val sortedItems = habits
            .sortedForDay(todayEpochDay)
            .map { habit ->
                val completedToday = habit.isCompletedOn(todayEpochDay)
                HabitItemUiState(
                    id = habit.id,
                    title = habit.title,
                    isCompletedToday = completedToday,
                    completedCount = habit.completedCount,
                    completionMessage = if (completedToday) COMPLETION_MESSAGE else "",
                )
            }
        val (completed, remaining) = sortedItems.partition { it.isCompletedToday }

        _uiState.update { current ->
            current.copy(
                habits = sortedItems,
                remainingToday = remaining,
                completedToday = completed,
                pendingUndoDelete = when {
                    clearPendingUndo -> null
                    pendingUndoOverride != null -> pendingUndoOverride
                    else -> current.pendingUndoDelete
                },
            )
        }
    }

    private fun persistHabit(habit: Habit) {
        viewModelScope.launch {
            persistMutex.withLock {
                repository.upsertHabit(habit)
            }
        }
    }

    companion object {
        const val COMPLETION_MESSAGE = "Great job showing up today!"

        fun factory(
            repository: HabitRepository,
            currentDateProvider: () -> LocalDate = { LocalDate.now() },
            currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
            idGenerator: () -> String = { UUID.randomUUID().toString() },
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(HabitViewModel::class.java)) {
                    return HabitViewModel(
                        repository = repository,
                        currentDateProvider = currentDateProvider,
                        currentTimeMillisProvider = currentTimeMillisProvider,
                        idGenerator = idGenerator,
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
