# AGENTS.md — TeckFirst Habit Helper

## Project Overview
- **App Name:** TeckFirst Habit Helper
- **Organization:** TeckFirst
- **Root Package Name:** `com.TeckFirst.TeckFirstHabitHelper`
- **Mission:** A habit-building application focused on flexible intervals, completion tracking, and bounce-back recovery.
- **Target Platform:** Android (`minSdk = 26`, targeting Android 16 / API 36).

## Tech Stack & Architecture
- **Language:** Kotlin (`2.2.10`)
- **Android Gradle Plugin (AGP):** `9.5.3` (configured in `gradle/libs.versions.toml`)
- **UI Framework:** Jetpack Compose with Material Design 3 (M3), managed via Compose BOM (`2026.02.01`)
- **Architecture:** MVVM + Unidirectional Data Flow (UDF)
  - Expose UI state via immutable data classes wrapped in `StateFlow`.
  - Send user interactions from Composables to ViewModels via explicit UI event methods or sealed event interfaces.
- **Persistence:** Room (scheduled for V0.2+; keep domain models clean and decoupled from Room `@Entity` classes so core logic can move to a shared module in V0.9 and KMP in V5.0).
- **Dependency Injection:** Manual constructor injection (pass dependencies explicitly via constructors/simple factories; keep DI simple and avoid heavy DI frameworks unless needed later).
- **Async / Concurrency:** Kotlin Coroutines & Flow (`viewModelScope`, structured concurrency).

## Incremental Release Roadmap (Strict Scope Guardrail)
Build strictly in **0.1 incremental releases**. Do **not** scaffold future-version features prematurely unless explicitly requested for the current milestone:
- **V0.1 (Current Baseline):** Single daily habit tracking in-memory.
- **V0.2:** Local Room database persistence.
- **V0.3:** Multi-habit CRUD (Create, Read, Update, Delete).
- **V0.4:** Flexible intervals (hourly and multi-day intervals).
- **V0.5:** Prescheduled times of day.
- **V0.6:** Historical completion logs.
- **V0.7:** Smart notifications & reminders.
- **V0.8:** Bounce-back recovery workflows (missed-habit grace and recovery mechanics).
- **V0.9:** UI polish + extract domain/data logic into a shared core module (prepping for KMP).
- **V1.0:** Production readiness and Google Play Store release.
- **Future Major Releases (Out of Scope Until V1.0 Ships):** V2.0 Struggle & bounce-back analytics, V3.0 Reverse Habit Builder, V4.0 Cloud sync / Wear OS / subscription, V5.0 iOS via Kotlin & Compose Multiplatform, V6.0 Habit Breaker & accountability, V7.0 Rest analysis.

## Coding & Testing Conventions
- **Root Package:** Use `com.TeckFirst.TeckFirstHabitHelper` as the base package for new code and tests.
- **Composables:** Keep Composables stateless where possible (hoist state to screen-level route Composables). Include `@Preview` functions for all reusable UI components.
- **KMP Readiness:** Avoid Android-framework dependencies (`Context`, `android.util.*`, Room annotations) inside domain models and use cases so extraction in V0.9 is straightforward.
- **Test-First & Testing Stack:** Start simple with JUnit (`junit`) and lightweight fakes/state checks. Write unit tests first for new state transitions, habit interval logic, and bounce-back behavior before implementing the corresponding production logic.
- **Build & Test Commands:**
  - `./gradlew testDebugUnitTest` — Run unit tests before finalizing changes.
  - `./gradlew assembleDebug` — Verify clean debug compilation.

## Agent Behavior Rules
- Propose focused, incremental diffs aligned with the active `0.x` version milestone.
- Prefer simple, readable, idiomatic Kotlin over over-engineered abstractions.
- When introducing a new dependency, check `gradle/libs.versions.toml` first and use version catalog aliases.

## Code Comments
- Add clear KDoc (`/** ... */`) to public classes, interfaces, data models, ViewModels, DAOs, and non-trivial functions explaining purpose, contracts, and edge cases.
- Use concise `//` inline comments only for non-obvious intent, domain rules, scheduling/rollover edge cases, or test assumptions—avoid line-by-line comments that merely restate code.
- Keep comments accurate when modifying existing code, and avoid unrelated edits to untouched code solely for commenting unless requested.
