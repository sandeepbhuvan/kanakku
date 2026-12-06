# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Kanakku is a voice-first Android expense tracker. It is a single Gradle module (`app`) written in Kotlin with Jetpack Compose. The package is `dev.sandeep.kanakku`, minSdk is 29, and there is no backend. README.md has the feature list and a code map.

## Commands

Run these from Git Bash. JAVA_HOME must point to JDK 21:

```bash
export JAVA_HOME="/c/Program Files/Microsoft/jdk-21.0.13.102-hotspot"
./gradlew.bat testDebugUnitTest assembleRelease -q       # all unit tests + minified release APK
./gradlew.bat testDebugUnitTest --tests "dev.sandeep.kanakku.CardCycleTest"            # one class
./gradlew.bat testDebugUnitTest --tests "dev.sandeep.kanakku.SplitTest.someTestName"   # one test
```

- **Tests:** they are plain JVM JUnit 4 tests in `app/src/test` (`unitTests.isReturnDefaultValues = true`). There are no instrumented tests and no lint step.
- **Release signing:** releases are signed with the `KANAKKU_*` properties in `~/.gradle/gradle.properties`. If those are missing, the build falls back to this PC's debug key, and that key's SHA-1 is the one registered for Drive sign-in. Never commit key material.
- **Test phone:** a Xiaomi with adb serial `8c2e249e`.
  - Install and open the app:
    - `adb -s 8c2e249e install -r app/build/outputs/apk/release/*.apk`
    - `adb -s 8c2e249e shell am start -n dev.sandeep.kanakku/.MainActivity`
  - Check for crashes with `adb -s 8c2e249e logcat -b crash -d`.
  - Screenshots via `exec-out screencap -p` are fine. Don't drive the phone with `adb shell input` taps.
- **Releases:**
  - Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
  - Copy the APK to `dist/Kanakku-<version>.apk`. `dist/` is gitignored.
  - Tag `v<version>`, then `gh release create v<version> dist/Kanakku-<version>.apk --repo sandeepbhuvan/kanakku`.
  - Commit, push or release only when the user asks.

## Architecture

**Wiring.** `KanakkuApp` (in `AppContainer.kt`) owns a single `AppContainer`, which screens and workers reach through `context.app`. It holds:
- the Room `db`
- `settings` (DataStore)
- `gemini()`
- `rates` (exchange rates)
- the voice→draft pipeline
- `catchUp()`, which adds due recurring entries and EMIs and cleans up old clips. It runs on app start, from WorkManager and on pull-to-refresh.

There is no DI framework and almost no ViewModels. `SplitViewModel` is the exception. Screens collect Room `Flow`s directly with `collectAsState`.

**Draft → Expense.** Every way of adding an entry builds a `Draft` (AppContainer.kt): voice, typing, a split share, the editor. `Draft.toExpense()` and `app.save(draft)` turn it into an entry.
- **Category:** `CategoryPick.resolve` maps a name to one of the user's own categories, falling back to "Others". If there's no Others category, the entry has no category and Save stays blocked until one is picked.
- **Account:** `withDefaultAccount` / `newDraft()` fill in the default account from Settings. SMS and file imports deliberately don't.

**Voice pipeline** (`voice/VoiceCaptureActivity` → `AppContainer.processClip`):
1. A WAV clip goes to `GeminiClient.parseVoice`.
2. The system instruction is `Prompts.voiceSystem(ctx)`: the fixed `VOICE_RULES` plus the user's categories and accounts with their alias words. The response schema limits `category` and `account` to the user's names (`Prompts.expenseSchema`).
3. Gemini only reports a `calc` string; the app does the arithmetic (`ai/Calc.kt`). Dates are resolved by `DateResolver`.
4. On any failure (no key, offline, quota), `OnDeviceTranscriber` turns the clip into text and the rule-based `LocalVoiceParser` reads it. The clip is kept, and `Jobs.improve` later asks Gemini and stores any disagreement as `aiSuggestion` on the entry.

**Categories.**
- `DefaultCategories` (`data/KanakkuDb.kt`) holds:
  - `list`: the seeded categories
  - `optional`: categories offered in Settings, as name + icon key
  - `palette`: colours from the design system's `cat-*` tokens
- Icons are string keys mapped in `ui/Components.kt` (`categoryIcon` / `categoryIconKeys`). A new key must be added to both.
- `voice/CategoryKeywords` maps words to category names. Earlier entries win, and the optional categories come first. Always pass the user's category names as `available`; otherwise a word can match a category the user doesn't have.
- "Travel" was merged into Transport (`AppContainer.mergeTravel`). It runs once at startup and after a restore, and `CategoryPick` also maps "Travel" to Transport.

**Money and dates.**
- Amounts are `Long`s in minor units (paise), in the currency set in Settings (`util/Money`, `util/Currency`).
- An amount in another currency is converted when it's entered, and the original goes into the note ("$20 at ₹93.08").
- Timestamps are epoch millis in the phone's time zone (`util/Time` inside `Money.kt`).

**Payee memory** (`data/PayeeMemory.kt`). Nothing is trained. A `PayeeRule` saved on the Payees screen wins over Gemini's category unless the user names a category out loud. Without a rule, the category or account learned from past entries (at least 2 entries and 60% of them) fills in. The top payees also go into Gemini's system instruction. `AppContainer.withPayeeMemory` applies this to voice and typed drafts before the default account.

**Reminders** (`work/Reminders.kt`). A daily worker runs at about 9 am and sends:
- card bill reminders from 3 days before the due date, until "Mark as paid" (the `paid_bills` setting)
- a nudge about who still owes you from past splits

`Alerts.checkBudgets` runs after saves and sends each 80% and 100% budget alert once a month (`budget_alerts`).

**Credit cards and EMIs.**
- Bill cycles are worked out on the fly in `util/CardCycle.kt` and never stored. A purchase made after the statement day goes on the next bill, and a bill is named after the month it's due in.
- EMIs are `RecurringRule`s with `isEmi = true` and a `remaining` count. `Jobs.runRecurring` adds them and deduplicates by key.

**Database.**
- Room `KanakkuDb` is at version 5 and only uses `AutoMigration`s. Schemas are exported to `app/schemas/`; commit the new JSON whenever an entity changes.
- Backups (`data/Backup.kt`) are versioned JSON (`BackupFile.version`). New fields must have defaults so older backups still restore. Restore only applies settings fields when `version` is new enough.

**UI.**
- `MainActivity` hosts a Navigation Compose graph. The `tabs` route is a pager with the bottom bar (Home, Expenses, Split, More) and a centre mic button. Other screens are string routes (`edit/{id}`, `card/{id}`, `accounts` and so on).
- Colours and type come from the `K` object (`ui/theme`), built on the Kanakku design system. Its tokens are in `design/system/tokens.json`, and the 1.0 screen designs are in `design/screens/`. The theme follows the system setting unless the user picks light or dark.
- Home-screen widgets are Glance (`widget/Widgets.kt`). Call `Widgets.updateAllNow` / `Widgets.refresh` after changing data they show.

**Other modules.**
- `sms/SmsParser`: on-device bank SMS parsing. The app declares no SMS permission; messages arrive by share or paste.
- `importer/`: xlsx, CSV and JSON reading without heavy libraries.
- `split/`: bill splitting. Amounts are in paise and leftover paise go to the largest shares.
- `backup/`: automatic backups to a phone folder (SAF) or Google Drive (`drive.file` scope, over OkHttp).

## Conventions

- **App text:** plain, short and specific, e.g. "Goes on the January bill · due 20 Jan". Keep that voice in new strings.
- **Editing files:** multi-line Kotlin edits have gone more reliably through small Python patch scripts written to the scratchpad with raw strings than through bash heredocs.
- **Git identity:** this repo is public under the sandeepbhuvan GitHub account. Check that `git config user.email` is the personal Gmail address before committing.
