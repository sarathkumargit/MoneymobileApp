# MoneyMobile — Android Device Management App

Part of the Android Installment Management & Device Control System.

---

## What This App Does

- Installs as **Device Owner** via ADB during the sales process
- **Cannot be uninstalled** by the customer (enforced by Android OS)
- **Checks in with the server about every 60 seconds** with device status, and right away whenever a
  network comes up
- **Detects SIM removal or swap** and locks the phone at once, then reports it to the server. SIM changes
  are not blocked: the customer's own SIM data must keep working.
- **Locks the device** when a payment becomes overdue — on command from the server, or by itself at the
  payment deadline with no internet (see "Offline overdue lock" below)
- **Restores access** automatically after payment is confirmed

---

## Project Structure

```
app/src/main/java/com/moneymobile/installment/
├── MoneyMobileApp.kt              ← Application: API client init + crash reporter
├── admin/                         ← Device Admin receiver + DevicePolicyController (all restrictions, kiosk lock/unlock)
├── api/                           ← Retrofit client (ApiClient) and endpoints (ApiService)
├── enrollment/                    ← Registration with the server
├── model/                         ← Request / response data classes (Models.kt)
├── monitor/                       ← Boot, app-updated, SIM and deadline-alarm receivers; SimWatcher
├── provisioning/                  ← QR provisioning + token-free auto-registration and setup reports
├── security/                      ← Hardware device key, signed check-ins, tamper notice (1.11.0)
├── service/                       ← ManagementService (foreground, always running), HeartbeatWorker, FCM
├── ui/                            ← Splash, enrollment, dashboard + tabs, lock screen, release-code dialog
├── update/                        ← Online self-update (1.10.0)
└── util/                          ← Encrypted prefs, signature checks, offline lock / unlock / release, device info

scripts/
├── setup-windows.bat              ← Windows setup file (new phone: install + Device Owner + register; set-up phone: update app)
├── setup-mac.command              ← Mac setup file (same)
├── config.example.txt             ← Template for config.txt (shop id + secret; the real one is not in git)
└── README.txt                     ← Phone checklist shipped with the setup kit
```

---

## Setup Instructions

### 1. Server address

`app/build.gradle.kts` sets `BASE_URL`: a LAN address for debug builds and the live website for release
builds. The setup file can override it per phone with `SERVER_URL` in `config.txt`.

### 2. Build the APK

```bash
./gradlew assembleRelease
```

On the build Mac, double-click `publish-app.command` instead: it builds the release APK, copies it to
`scripts/MoneyMobile.apk`, and puts it plus the setup files in the website's `setup-kit/` (Install App
page). Release builds must be signed with the same key as earlier builds — see v1.10.0 below.

### 3. Set up a phone (sales workflow)

The full phone checklist (brand-specific steps included) is in `scripts/README.txt`. In short:
- Factory reset the phone, finish the welcome screens, and add NO Google or Samsung account
- Turn on Developer options → USB debugging, connect to Wi-Fi, put the customer's SIM in
- Download `config.txt` for the shop from the website (Settings → Device setup) and keep it next to the
  setup file and `MoneyMobile.apk`
- Connect the phone by USB and run `scripts/setup-windows.bat` (Windows) or `scripts/setup-mac.command` (Mac)

On a new phone the setup file:
1. Installs the APK
2. Sets the app as Device Owner
3. Opens the enrollment screen with the shop id + secret from `config.txt`
4. The phone registers itself to the shop — no token to type

On a phone that is already set up it only updates the app; customer and lock status stay the same.

### 4. What Happens After Enrollment

- App runs silently in the background (foreground service, low-priority notification)
- Checks in about every 60 seconds; a WorkManager job restarts the service every 4 hours if it was killed
- Backend can send `LOCK_DEVICE`, `UNLOCK_DEVICE` or `RELEASE_DEVICE` commands; lock and unlock also
  arrive by Firebase push. Commands and lock state are only applied when the server's signature checks out.
- If device goes offline, commands are queued and executed on reconnect
- **Offline overdue lock:** the server sends the payment deadline (`overdue_lock_at`) and its clock
  (`server_time`) with every heartbeat. `util/OfflineLockGuard.kt` keeps them, and a deadline alarm +
  15-second watcher + boot check lock the phone at the deadline with NO internet. Time is measured as
  server time + uptime, and date/time settings are locked (Device Owner), so moving the date back does
  not help. A shop offline-unlock code is respected (not undone) until the next payment changes the deadline.
- **Lock-time display + reminders:** the dashboard shows "Phone will lock on <date> — in 4 days 3 h"
  (`ui/MainActivity.kt`, read from the stored deadline, so it works offline). `util/LockWarnings.kt`
  shows a notification 48 h and 24 h before the lock (once each per deadline, never after the lock).
  Notification permission is granted silently by Device Owner (`DevicePolicyController.grantNotificationPermission`).

---

## Backend API Expected

| Endpoint | Method | Description |
|----------|--------|-------------|
| `/api/devices/enroll` | POST | Register device with an enrollment token (manual entry) |
| `/api/devices/auto-enroll` | POST | Register device by IMEI + shop secret (setup file / QR) |
| `/api/devices/heartbeat` | POST | Status ping + receive lock state and commands |
| `/api/devices/security-event` | POST | SIM change / tamper reports, offline unlock / release codes used |
| `/api/devices/command-ack` | POST | Confirm command executed |
| `/api/devices/unlock-request` | POST | Customer taps "Request unlock" |
| `/api/devices/app-update` | POST | Progress of an online app update |
| `/api/devices/setup-report` | POST | How setup went (steps + any crash) |
| `/api/devices/attest` | POST | Register the hardware device key (1.11.0) |

---

## Requirements

- Android 8.0+ (API 26)
- Device Owner provisioning via ADB (requires no existing Google account)
- Backend API running at configured `BASE_URL`

---

## Notes

- Factory reset block requires Device Owner privileges
- Device Owner can only be set on a phone with no accounts. Only Release (from the website), an offline
  release code (v1.11.4) or a factory reset removes it.

## v1.7.0 — Apple-style interface
Screens follow Apple's Human Interface Guidelines: system Light/Dark (follows the phone), inset grouped
lists, system blue/green/red/orange, flat cards (no gradients, no emoji), large titles, sentence-case labels.
Colors live in `res/values/colors.xml` (light) and `res/values-night/colors.xml` (dark) as semantic names
(`bg_dark` = grouped background, `surface` = card, `text_primary/secondary/muted` = label levels).
Also: the phone registers itself again if the shop deleted its record (heartbeat 401 -> auto re-register).
Original screens are backed up in `.backup-2026-10-31-apple-ui/`.

## v1.10.0 — Online app updates
The app can now update itself over the internet when shop staff press **Update** on the website (see the web
project's ARCHITECTURE.md, "Online app updates"). Code: `update/AppUpdater.kt`, `update/AppUpdateWorker.kt`,
`update/InstallResultReceiver.kt`, `monitor/AppUpdatedReceiver.kt`. Phones on 1.9.x need one USB update to get this.
**Every release must raise `versionCode` and be signed with the same key** (release builds use the debug keystore at
`~/.android/debug.keystore` on the build Mac — losing it means no phone can ever be updated again without a reset).
Originals of changed files: `.backup-2026-11-02-app-updates/`.

## v1.10.1 — Per-shop reset protection status
Applies the shop's reset-protection Google account(s) only when the server signed the list (`CommandSig.frpOk`) and reports
what Android really holds (`DevicePolicyController.frpStatus`) on every check-in. Originals: `.backup-2026-11-03-reset-protection/`.

## v1.10.9 — Bottom tab bar + Google account
The customer screen has a Home / Google / Help tab bar (`ui/MainTabs.kt`, layout `activity_main.xml`; Home is the original
dashboard, unchanged). The Google tab opens Android's own "Add account" screen for Google (sign in or Create account); once the
account is on the phone, Play Store, Gmail and YouTube use it automatically. Account changes stay allowed
(`DevicePolicyController.allowAccountModification`). The password is typed only on Google's screen. Originals:
`.backup-2026-11-09-google-tabs/`.

## v1.11.0 — Anti-unlock protection (web migrations 0025–0029)
- **Hardware device key** (`security/DeviceKey.kt`): when the server asks (heartbeat `attest_challenge`), the app creates an EC key in
  the phone's secure chip (StrongBox or TEE) with Android key attestation and registers it at `/api/devices/attest`. A reset or
  flash destroys it for good. `security/CheckinSigner.kt` signs every check-in (`X-MM-Ts`, `X-MM-Sig` = ECDSA-SHA256 over
  `"<ts>." + body`); the timestamp always increases (replay guard).
- **Strict USB** (`DevicePolicyController.applyUsbPolicy`): with the shop's policy (signed `usb_policy`), USB debugging and file
  transfer stay blocked even while unlocked; staff can open a 30-minute "USB service" window from Device Mgmt. Release clears it.
- **Shop message** (`applySupportMessages`): shop name + phone on the lock screen and in Android's "blocked by your administrator"
  messages. Cleared on Release.
- **Tamper signs**: the heartbeat reports `key_state`, `adb_enabled`, `dev_options`; a signed `tamper_notice` is shown once
  (`security/SecurityNotice.kt`).
Nothing here can affect locking: every step is isolated. Originals: `.backup-2026-11-10-anti-unlock/`.

## v1.11.1 — Create a new Gmail
On a managed phone Android's own "Add account" screen shows Google's business sign-in, which has no "Create account".
The Google tab now has two buttons: **Sign in with existing Gmail** (Android's add-account screen, as before) and
**Create a new Gmail account** (opens accounts.google.com/signup in Chrome, or any browser). After creating the account
the customer taps Sign in to add it to the phone. Code: `ui/MainTabs.kt` (`openCreateAccount`). Originals:
`.backup-2026-11-11-create-gmail/`.

## v1.11.2 — Gmail creation through Play Store; Google tab off while locked
Google's sign-up page in Chrome stops half-way on a managed phone and hands over to Play Store, where the new address
doesn't exist yet. "Create a new Gmail account" now opens **Play Store**, whose sign-in has "Create account" and creates the
account and adds it to the phone in one go (browser sign-up only if Play Store is missing). While the phone is locked for
payment, both Google buttons are disabled (`MainTabs.bindGoogleLock`). Originals: `.backup-2026-11-11-gmail-playstore/`.

## v1.11.3 — One "Create a new Gmail account" button (Chrome Google search)
On a managed phone neither Android's add-account screen nor Play Store's sign-in offers "Create account", and opening
Google's sign-up page directly hands over to Play Store half-way. The Google tab now has ONE button that opens a normal
Google search for "create new Gmail account" in Chrome; Google's "Create a Google Account" result completes the account in
Chrome. Disabled while the phone is locked. Originals: `.backup-2026-11-11-gmail-search/`.


## v1.11.4 — Offline release code

- New: **Release with shop code**. The shop owner creates a 10-digit code on the website (customer page or
  Device Mgmt → *Offline release code*, owner only, reason required, extra confirmation if money is owed).
  Typed on the phone it removes ALL protection with no internet — reset protection, restrictions, kiosk,
  USB block and Device Owner — so the phone can be factory reset and set up again.
- Where to type it: Help tab → *Shop: release with shop code*, or on the lock screen *Enter unlock code* →
  *Release code*.
- The code is checked on the phone (HMAC of the device token, label `mm-release`, 10-minute steps, valid
  2 hours, one use, 5 wrong tries → 30-minute block). An unlock code can never release a phone.
- The phone reports the release (`OFFLINE_RELEASE_CODE`) as soon as it has internet (WorkManager retries).
  The website marks the phone released; the agreement is closed only if nothing is owed.
- Files: `util/OfflineRelease.kt` (+ `ReleaseReportWorker`), `ui/ReleaseCodeDialog.kt`; web:
  `lib/devices/offline-release.ts`, `app/shop/unlocks/release-actions.ts`, `components/unlocks/release-code-button.tsx`,
  `api/devices/security-event` (handles OFFLINE_RELEASE_CODE).
- Also in 1.11.4: the app reads **both IMEIs** (after granting itself the phone-state permission as Device Owner)
  and sends them at registration and on every check-in. The server finds the phone record by either IMEI, so a
  phone that registered without one (Xiaomi set up without `adb install -g`) links itself on its next check-in.
  Anything that still can't be matched appears in Device Mgmt → **Needs linking** with a Link button (web
  migration `0030_device_linking.sql`, which also makes Reset for resale / Delete phone all-or-nothing).
