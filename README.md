# EchoTrace

**Guided eSIM self-diagnosis inside the operator app — Telethon Hackathon, Challenge 2.2**

مساعد داخل تطبيق المشغّل يكتشف سبب فشل تفعيل eSIM أو نقلها، ويعطي العميل السبب والحل خلال دقائق، حتى بدون إنترنت.

## The problem

When an eSIM activation or transfer fails, the customer sees one vague message ("the SIM doesn't work"), while the real cause is one of five: unsupported or locked phone, wrong settings (roaming / data line), a QR code already used, a stuck transfer, or an operator-side fault. The customer calls support or visits a branch.

## How it works

1. **Collects evidence from three sources** — the phone (eSIM support, lock, roaming, data line, network registration), the operator (eSIM profile state on SM-DP+, plan, roaming), and the customer (one two-tap question only when needed).
2. **Explainable rules engine** — evidence → one cause with a confidence score.
3. **Fix** — guided steps, or an instant operator action (e.g. re-issue the eSIM, install without QR).
4. **Verify** — the case is closed only after the phone is actually connected.
5. **Channel ladder** — internet → SMS → fully offline (on-device diagnosis + case code, report auto-sent when a connection returns).
6. **Agent dashboard** — unresolved or low-confidence cases reach an agent with the full evidence.

**iPhone:** iOS does not let apps read SIM state, so on iPhone the diagnosis relies on operator data plus the question; installation can be done in-app (carrier entitlement) or via Apple's eSIM setup link, without scanning a QR code.

## Repository

| Folder | Contents |
|---|---|
| `android/` | Kotlin Android app — reads real phone settings (see `android/README.md`) |
| `web/` | Web prototype: `index.html` (Arabic + English toggle). Open in any browser; agent dashboard at `#agent` |

## Run

- **Web:** open `web/index.html` on a phone or computer. Use the "لوحة العرض / Demo panel" button to pick a customer case and connection mode.
- **Android:** open `android/` in Android Studio and run on a real phone (Android 9+), allowing the Phone permission.

## Real vs simulated

| Part | Status |
|---|---|
| Phone readings (Android app) | Real |
| Rules engine, questions, steps, verification, hand-off | Working |
| Offline queue and channel detection | Working |
| Operator systems (SM-DP+, BSS/CRM), SMS reply, re-issue | Simulated — needs operator integration |
| Phone readings in the web version | Simulated (browsers cannot read SIM settings) |

## Team

| Name | Role |
|---|---|
| Haya Altamimi | UX/UI design |
| Njoud Alsaheel | Software development |
| Jumanah Bin Rajeh | Analysis engineering |
| Hashim Hasan | Business model & integration |
