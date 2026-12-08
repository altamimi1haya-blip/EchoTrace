# EchoTrace — Android app

Guided eSIM self-diagnosis. Arabic and English in one app (in-app language button, or follows the phone language).

## What is real, what is simulated

| Part | Status |
|---|---|
| eSIM support (EuiccManager + system feature) | **Real** |
| Carrier lock (SIM state = network locked) | **Real** when the lock shows in SIM state; otherwise covered by a question |
| Installed lines, which one is eSIM, default data line | **Real** (needs Phone permission) |
| Mobile data on/off, data roaming on/off, roaming now | **Real** |
| Network registration (operator name per line) | **Real** |
| Airplane mode | **Real** |
| Channel detection: internet / other line for SMS / none | **Real** |
| Auto-send of saved reports when internet returns | **Real** trigger, simulated upload |
| SMS to the operator | **Real** SMS composer with the case code; operator reply is simulated |
| Operator side: profile status, re-issue QR, release transfer, outage alert | **Simulated** (`OperatorApi.kt`) — needs operator integration |
| Demo mode (6 customer cases × 3 channels) | **Simulated** — for judges and for emulators, which have no eSIM |

Every evidence line in the app is tagged "real reading", "simulated" or "your answer".

## Build

1. Open the folder in Android Studio (Ladybug or newer). Let it sync; accept the Gradle/AGP upgrade if it offers one.
2. Run on a real Android phone (Android 9+). An emulator works only with **Demo mode**.
3. On first scan, allow the **Phone** permission.

To build an APK to share: *Build › Build App Bundle(s) / APK(s) › Build APK(s)*.

## Files

- `Probe.kt` — real phone readings
- `Engine.kt` — explainable rules: evidence → cause + confidence, asks only what the phone can't tell
- `OperatorApi.kt` — simulated operator back end (replace with real APIs)
- `ReportQueue.kt` — offline report queue, flushed when a validated connection appears
- `Demo.kt` — demo scenarios
- `MainActivity.kt` — all screens
- `res/values` (English) and `res/values-ar` (Arabic) — every string
