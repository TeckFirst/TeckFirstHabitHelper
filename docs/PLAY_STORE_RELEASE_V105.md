# TeckFirst Habit Helper — Google Play Store Release Guide (V105)

- **Publisher:** TeckFirst
- **Application ID:** `com.TeckFirst.TeckFirstHabitHelper`
- **Version:** `105` (`versionCode = 105`, `versionName = "105"`)
- **Platform Targets:** `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36` (Android 16)
- **Distribution Format:** Signed Android App Bundle (`.aab`) with R8 minification, resource shrinking, and 16 KB page-size alignment

---

## 1. Google Play Store Listing Copy

### App Title *(22 / 30 characters)*
```text
TeckFirst Habit Helper
```

### Short Description *(73 / 80 characters)*
```text
Flexible interval habits & guilt-free bounce-back tracking. 100% offline.
```

### Full Description *(~1,750 / 4,000 characters)*
```text
Build lasting routines without rigid streaks or guilt. TeckFirst Habit Helper is a 100% offline-first Android habit tracker designed around real life—supporting flexible intervals, limited-time temporary habits, and compassionate bounce-back recovery when life gets busy.

WHY TECKFIRST HABIT HELPER?
Most habit trackers assume every habit happens once a day and punish you the moment you miss a day. TeckFirst Habit Helper adapts to how real routines work:

• Flexible Intervals That Fit Your Life
  Track daily habits, every-N-days routines (e.g., water plants every 3 days), hourly intervals (e.g., stretch every 4 hours), or prescheduled days and times (e.g., Monday/Wednesday/Friday at 7:00 AM).

• Zero-Guilt Bounce-Back Recovery
  Missed a scheduled habit? Instead of shaming you with a broken streak, TeckFirst Habit Helper guides you through a calm bounce-back choice—log a late completion, skip cleanly, or restart your next slot on your terms.

• Temporary Habits for Short-Term Goals
  Running a 7-session physio routine, a 14-day medication course, or a month-long study sprint? Set an optional session count or end date. If you miss a session, choose "Make It Up" to keep your deadline or "Extend Deadline" by one schedule interval—no cramming, no guilt. Finished temporary habits archive cleanly with full history preserved.

• Smart On-Device Reminders
  Enable per-habit notifications with optional custom reminder messages and a quick "Mark Done" notification action. Reminders automatically stop when temporary habits finish and restore cleanly after device restarts.

• Complete History & Local JSON Backup
  Review your completion logs and habit progress anytime. Export or import a full JSON backup directly to your device storage whenever you want—no account required.

• 100% Offline-First & Private by Design
  All data stays strictly on your device. TeckFirst Habit Helper requires no account, requests no internet permission, shows no ads, and collects zero personal data.

• Clean Material 3 Design
  Choose System Default, Light, or Dark mode for a comfortable experience day or night.
```

### Suggested Store Metadata
- **Category:** Productivity (or Health & Fitness)
- **Tags:** Habit tracker, Productivity, Offline, Routine planner, Reminders
- **Release Notes ("What's new in this release"):**
```text
Version 105 — Initial Production Release!
• Flexible habit schedules: daily, every N days, every N hours, and specific days/times.
• Temporary habits with session caps or end dates, plus guilt-free Make It Up and Extend Deadline options.
• Zero-guilt bounce-back recovery for missed habits.
• Local-only JSON backup & restore, Light/Dark/System themes, and on-device reminders.
• 100% offline-first with zero personal data collection.
```

---

## 2. Google Play Data Safety Form Answers

Use the following answers in **Google Play Console → App content → Data safety**:

| Play Console Question | Answer | Notes / Verification |
|---|---|---|
| **Does your app collect or share any of the required user data types?** | **No** | App has no `INTERNET` permission, no analytics, no ads, and no telemetry SDKs. |
| **Is all of the user data collected by your app encrypted in transit?** | *Not applicable* | No user data is transmitted off the device. |
| **Do you provide a way for users to request that their data is deleted?** | *Not applicable* | No accounts or server-side data exist; users can delete individual habits or clear local app data on-device at any time. |
| **Data Collected (Location, Personal info, Financial, Health, Messages, Files, App activity, Device IDs, etc.)** | **None (0 types collected)** | Room database (`teckfirst_habit_helper.db`) and `SharedPreferences` remain strictly on-device. |
| **Data Shared with Third Parties** | **None (0 types shared)** | Zero third-party SDKs or ad networks. |

### Android Manifest Permissions Justification (for Play Console Review)
- `android.permission.POST_NOTIFICATIONS`: Used strictly to deliver optional, user-enabled local habit reminders on Android 13+.
- `android.permission.RECEIVE_BOOT_COMPLETED`: Used by `HabitBootReceiver` to re-register local habit reminders after device reboot, app update, or time/timezone change.
- `android.permission.SCHEDULE_EXACT_ALARM`: Used to deliver timely local reminders for user-configured hourly and prescheduled time-of-day habits. *(Declare under **Play Console → App content → Alarms & reminders** if prompted, noting that the app gracefully falls back to WorkManager if exact alarm access is revoked.)*
- `android.permission.INTERNET`: **Not declared.**

### Privacy Policy Snippet (Host at your TeckFirst Privacy Policy URL)
> **TeckFirst Habit Helper Privacy Policy (Version 105)**
> TeckFirst Habit Helper is a 100% offline-first application published by TeckFirst. All habits, schedules, completion logs, reminder settings, and theme preferences are stored exclusively on your device. TeckFirst Habit Helper does not require an account, does not connect to the internet, does not include ads or analytics SDKs, and collects, stores, or shares **zero personal data**. Optional JSON backups exported via Android's system file picker remain solely in the storage location you choose.

---

## 3. Closed Testing & Pre-Launch Verification Checklist

### A. Build, Signing & Play Console Readiness
- [ ] Configure release signing (`signingConfigs.release` via local untracked keystore / environment variables — never commit keystore credentials to Git).
- [ ] Build signed release bundle: `./gradlew bundleRelease` (`app/build/outputs/bundle/release/app-release.aab`).
- [ ] Upload R8 deobfuscation mapping file (`app/build/outputs/mapping/release/mapping.txt`) with the AAB in Play Console for readable crash stack traces.
- [ ] Verify Play Console pre-launch report shows **targetSdk 36**, **16 KB page-size compatibility**, and **0 crashes/ANRs** on minified release build.
- [ ] Prepare store graphics: App icon (`512×512 PNG`), Feature graphic (`1024×500 PNG`), and Phone/Tablet screenshots (both Light and Dark mode).
- [ ] Complete Play Console declarations: Content Rating, Target Audience, Ads (`No, my app does not contain ads`), Data Safety (`No data collected or shared`), Privacy Policy URL, and Closed Testing track enrollment.

### B. Notifications After Reboot & Time Changes
- [ ] Install the **minified release build** on a physical Android 14–16 device (not only an emulator).
- [ ] Grant notification permission (`POST_NOTIFICATIONS`) and create:
  - One daily habit with reminder enabled.
  - One prescheduled time-of-day habit with a custom reminder message.
  - One temporary habit (end after 2 sessions).
- [ ] **Reboot the device** completely and unlock it.
- [ ] Confirm `HabitBootReceiver` reschedules active reminders and notifications fire at the scheduled time after reboot.
- [ ] Tap **"Mark Done"** directly from a notification; verify the habit updates in the Room database and advances its next due time without launching the app.
- [ ] Complete the final session of the temporary habit and confirm no further reminders fire.

### C. Battery Optimization, Doze Mode & Exact Alarm Permissions
- [ ] Test reminder delivery with Android's default **Optimized** battery setting and with the device idle (Doze mode / `adb shell dumpsys deviceidle force-idle`).
- [ ] Revoke **"Alarms & reminders"** special access in Android System Settings for TeckFirst Habit Helper and verify creating/editing/completing a habit does **not** crash and falls back cleanly to WorkManager.
- [ ] Re-grant **"Alarms & reminders"** and confirm `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` triggers `HabitBootReceiver` to restore exact alarms.

### D. Dark Mode, Light Mode & UI Polish
- [ ] Switch between **System Default**, **Light**, and **Dark** in Settings and verify immediate theme transition and persistence after force-closing and relaunching the app.
- [ ] Verify legible contrast and edge-to-edge system bar insets in both Light and Dark modes across:
  - Home screen (empty state, active habits, overdue bounce-back card, and **Finished Temporary Habits** section).
  - Create / Edit Habit dialog (interval units, prescheduled day/time chips, Duration selector, Material 3 DatePickerDialog).
  - Habit Detail screen (completion history logs, temporary progress bar, Make It Up / Extend Deadline actions).
  - Settings screen (**Appearance**, **Local Backup & Restore**, **Offline Data Summary**, and **About & Privacy** showing **Version 105** and zero-data-collection notice).

### E. JSON Backup Export & Import (R8 / `kotlinx.serialization` End-to-End Check)
- [ ] Create habits covering all types (daily, hourly, prescheduled, temporary session-capped, temporary end-date, plus completion logs and Dark mode).
- [ ] In **Settings → Export Backup (JSON)**, save a `.json` file via Android's Storage Access Framework (SAF).
- [ ] Inspect the exported JSON file to verify all fields (`schemaVersion`, `themeMode`, `habits`, `endType`, `targetSessions`, `endDateEpochDay`, `makeUpPendingCount`, `completionLogs`) are cleanly serialized (confirming R8 did not obfuscate/strip `kotlinx.serialization` serializers or field names).
- [ ] Clear app storage (or install on a second test device) and run **Settings → Import Backup (JSON)** using the exported file; confirm all habits, history logs, temporary habit progress, and theme preference restore accurately.
- [ ] Attempt to import a malformed/corrupted `.json` file and confirm an error banner is shown while existing local data remains untouched.
- [ ] Test importing an older V0.9/V0.9.1 JSON backup (without temporary habit fields) and confirm habits import cleanly as `ongoing`.

### F. Database Migration & Minified Runtime Integrity
- [ ] Verify fresh install on release build creates Room v6 database cleanly (`libsqliteJni.so` loads cleanly on 16 KB & 4 KB devices).
- [ ] If upgrading from an earlier closed-testing build (V98 or older), confirm Room migrations preserve all existing habits and completion logs without data loss.
