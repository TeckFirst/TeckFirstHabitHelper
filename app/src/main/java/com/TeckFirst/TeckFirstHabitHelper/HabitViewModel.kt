package com.TeckFirst.TeckFirstHabitHelper

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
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
    private var currentHabit: Habit? = null

    private val _uiState = MutableStateFlow(HabitUiState())
    val uiState: StateFlow<HabitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            if (repository.getPrimaryHabit() == null) {
                val seededHabit = createDefaultHabit()
                currentHabit = seededHabit
                persistMutex.withLock {
                    repository.upsertHabit(seededHabit)
                }
            }
            repository.observePrimaryHabit().collect { habit ->
                if (habit != null) {
                    currentHabit = habit
                    syncUiStateFromHabit(habit)
                }
            }
        }
    }

    fun refreshForCurrentDate() {
        val habit = currentHabit ?: return
        syncUiStateFromHabit(habit)
    }

    fun toggleCompletedToday() {
        val todayEpochDay = currentDateProvider().toEpochDay()
        val baseHabit = currentHabit ?: createDefaultHabit()
        val wasCompletedToday = baseHabit.isCompletedOn(todayEpochDay)
        val nextCompleted = !wasCompletedToday
        val nextCount = if (nextCompleted) {
            baseHabit.completedCount + 1
        } else {
            (baseHabit.completedCount - 1).coerceAtLeast(0)
        }
        val updatedHabit = baseHabit.copy(
            lastCompletedEpochDay = if (nextCompleted) todayEpochDay else null,
            completedCount = nextCount,
            updatedAt = currentTimeMillisProvider(),
        )
        currentHabit = updatedHabit
        syncUiStateFromHabit(updatedHabit, todayEpochDay)
        persistHabit(updatedHabit)
    }

    fun startEditingTitle() {
        _uiState.update { current ->
            current.copy(
                isEditingTitle = true,
                draftTitle = current.habitTitle,
            )
        }
    }

    fun onDraftTitleChange(newDraft: String) {
        _uiState.update { current ->
            current.copy(draftTitle = newDraft)
        }
    }

    fun saveHabitTitle() {
        val baseHabit = currentHabit ?: createDefaultHabit()
        val trimmed = _uiState.value.draftTitle.trim()
        val finalTitle = trimmed.ifEmpty { baseHabit.title }
        val updatedHabit = baseHabit.copy(
            title = finalTitle,
            updatedAt = currentTimeMillisProvider(),
        )
        currentHabit = updatedHabit
        _uiState.update { current ->
            current.copy(
                habitTitle = finalTitle,
                draftTitle = finalTitle,
                isEditingTitle = false,
            )
        }
        persistHabit(updatedHabit)
    }

    fun cancelEditingTitle() {
        _uiState.update { current ->
            current.copy(
                draftTitle = current.habitTitle,
                isEditingTitle = false,
            )
        }
    }

    private fun createDefaultHabit(): Habit = Habit(
        id = idGenerator(),
        title = Habit.DEFAULT_TITLE,
        lastCompletedEpochDay = null,
        completedCount = 0,
        updatedAt = currentTimeMillisProvider(),
        isDeleted = false,
    )

    private fun syncUiStateFromHabit(
        habit: Habit,
        todayEpochDay: Long = currentDateProvider().toEpochDay(),
    ) {
        val completedToday = habit.isCompletedOn(todayEpochDay)
        _uiState.update { current ->
            current.copy(
                habitTitle = habit.title,
                isCompletedToday = completedToday,
                completedCount = habit.completedCount,
                draftTitle = if (current.isEditingTitle) current.draftTitle else habit.title,
                completionMessage = if (completedToday) COMPLETION_MESSAGE else "",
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
