# Kanakku (കണക്ക്)

A voice-first expense tracker for Android. Tap the mic (in the app or on the home-screen widget) and say what you spent, for example "lunch at Paragon 450 yesterday 2pm" or "auto 80 innale vaikittu 6 manikku". The entry lands on the date and time you said. If you don't say a time, it uses now.

## What it does

- **Voice:** Gemini (your own free AI Studio key) turns the clip into JSON. It understands English, Malayalam, Manglish, Hindi and Hinglish. You check the result on a confirm sheet before it saves.
- **Without AI** (no key, offline, quota used up): the phone transcribes the clip itself and a rule-based parser reads the amount, date, time, payee, account and category. If "Improve with AI later" is on, Gemini checks these offline saves once you're back online and only asks you about a save when it disagrees.
- **Date rules:**
  - Time only means today.
  - Date only means 12:00 on that date.
  - "Yesterday", "innale", "last Saturday" and "the 5th" are worked out from today.
- **Quick Settings and app icon:** a "Say an expense" tile, and long-press shortcuts to say, type or split.
- **Payees:** Kanakku remembers each payee's usual category and account. Fix a payee everywhere at once from More › Payees.
- **Dashboard:** spent, received, and net (received − spent: green when positive, red when negative), a category donut, and per-category totals with budget bars. It also shows what you can spend per day for the rest of the month, and how you compare with last month by the same day.
- **Reminders:** card bills from 3 days before they're due (with "Mark as paid"), budget alerts at 80% and 100%, and who still owes you from past splits.
- **Expenses:** grouped by day or by category, with filters for type and account. Tap an entry to edit it, or swipe it left to delete; you get an Undo. Entries can have a photo of the bill.
- **Recurring:** its own tab. Rent, subscriptions and salary are added on the due date, and you get a notification.
- **Accounts:** a bank plus a mode (cash, savings/UPI, debit card, credit card, net banking, wallet, prepaid). Kerala banks are listed first. Co-operative banks go in through "Other".
- **Bank SMS import:** select messages in your Messages app, share them to Kanakku (or paste them in), check the list, and import. The app has no SMS permission and never reads your inbox. The phone parses common Indian bank formats itself. If you allow it, Gemini reads only the messages the phone can't.
- **Home-screen widgets** (pick Mono, Mint, Lavender or Peach when you place one; each follows light/dark mode):
  - mic (1×1)
  - mic + add with today's total and what's left for today (2×1)
  - recent entries (4×2, resizable)
  - category donut with a budget ring (2×2, stretches to 4×2 with received and net)
  - quick add (4×1): your three most repeated entries, or three chips you set in Settings
  - An eye button hides amounts on the money widgets.
- **Split a bill:** type it, say it, or photograph the bill. Shares per person, sent to WhatsApp in one tap, with an optional history of who still owes you and a Remind button.
- **Import / export:** Excel (.xlsx), CSV and JSON in; Excel and CSV out.
- **Backups:** a manual `.kanakku.json` file, plus automatic backups (hourly, daily or weekly) to a phone folder or to your own Google Drive. Photos aren't included.
- **Privacy:** no server, accounts, ads or analytics. See the [privacy policy](https://sandeepbhuvan.github.io/kanakku/privacy.html).

## Build

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.102-hotspot"
.\gradlew.bat testDebugUnitTest assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

On Xiaomi phones, turn on Developer options > Install via USB, and accept the prompt on the phone.

## Release builds for friends

Sign every release with the same key, or friends can't install updates over the old version. Create the key once and keep it outside the repo:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -v -keystore "$HOME\keys\kanakku-release.jks" -alias kanakku -keyalg RSA -keysize 4096 -validity 10000
```

Then add these four lines to `%USERPROFILE%\.gradle\gradle.properties`. That file is not in this repo, so never commit these values:

```
KANAKKU_STORE_FILE=C:/Users/<you>/keys/kanakku-release.jks
KANAKKU_STORE_PASSWORD=...
KANAKKU_KEY_ALIAS=kanakku
KANAKKU_KEY_PASSWORD=...
```

`.\gradlew.bat assembleRelease` then signs with that key. If the properties are missing, it falls back to the debug key. A phone that has a debug build installed must uninstall it before it can install the release build.

**Friends' installs:** send `app-release.apk` through Drive or WhatsApp, or attach it to a GitHub release. Because the app declares no SMS permission, Play Protect's sideloading block in India doesn't apply to it.

## First run

1. Get a free API key at aistudio.google.com/apikey and paste it in. The app lists the models your key can use and picks the newest Flash model; you can change it in Settings.
2. Allow the microphone and notifications.
3. Add your accounts (with last-4 digits, so SMS imports match them), then import this month's bank SMS.
4. Long-press the home screen > Widgets > Kanakku, and add the mic (1×1) or the mic with today's total (2×1).

## Code map

| Path | What |
|---|---|
| `ai/` | Gemini REST client, prompts and JSON schemas, date rules |
| `voice/` | WAV recorder, on-device transcriber, offline parser, capture screen |
| `sms/SmsParser.kt` | Bank and UPI SMS parsing on the phone |
| `data/` | Room database, settings (key encrypted with the Android Keystore), banks, backup |
| `work/` | Recurring entries, clip cleanup, "improve later" |
| `ui/` | Compose screens; colours come from the Kanakku design system |
| `widget/` | Glance home-screen widgets |

## Licence

All rights reserved. The source is public to read, but it may not be copied, modified or redistributed without permission. You may install the released APK for personal use. See [LICENSE](LICENSE).
