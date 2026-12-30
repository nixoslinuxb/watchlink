# Watch Link

A Kotlin + Jetpack Compose app that connects a **Redmi Note 13 Pro+ 5G** to a
**Xiaomi Watch 2 Pro**, plus a companion app that runs *on the watch* and reports
heart rate and steps through **Health Services**.

<p align="center">
  <img src="branding/icon.svg" width="128" alt="Watch Link icon">
</p>

```
watch/
├── mobile/     # phone app  (minSdk 36 = Android 16 only)
├── wear/       # watch app  (minSdk 30 = Wear OS 3.x)
├── branding/   # icon.svg source artwork
└── LICENSE     # MIT
```

---

## What it does (Mi Fitness-style, local-only)

Watch Link is a local-first companion app: **no account, no cloud, no telemetry**.
Nothing is uploaded anywhere; health records, routes and workout history live in the
phone app's private storage (`files/health/`, `files/routes/`).

| Area | Phone | Watch |
| --- | --- | --- |
| Health dashboard | Steps ring + goal, heart rate (latest / min / max / sparkline), distance, calories, floors, 7-day chart, 30-day history | Steps ring, heart rate, km / kcal / floors, battery |
| Local history | One JSON file per day, step goal in settings | Daily totals persisted in SharedPreferences |
| Workouts | Workout list (type, duration, km, steps, calories, avg HR) + MapLibre route map | Spor picker (walking, running, biking, hiking, free workout), live workout screen with pause/resume/end via Health Services `ExerciseClient` |
| Calls | Dialer bridge: outbound, incoming, answer/decline/hang up | Keypad, incoming-call screen, speaker + microphone |
| Phone notifications | User-enabled Notification access forwards title/text; removals dismiss | Mirrored notification with app label |
| Device tools | Ring watch, ring phone, connection details, nearby scan | "Bul" button rings the phone |
| Privacy | No analytics SDK, no account, no cloud; INTERNET is only for MapLibre map tiles | No analytics, no Xiaomi services |

Permissions you will be asked for: Bluetooth (phone), calls (phone), notification
access (phone, optional for the notification bridge), body sensors / activity
recognition / location / notifications (watch).

Not included (because Wear OS 4 / Health Services 1.1 does not expose them to
third-party apps): sleep stages, SpO2, stress, Xiaomi watch-face store, firmware
updates. The preloaded Xiaomi watch faces keep working.

---

## Read this first: two hard constraints

**1. `minSdk = 36` means Android 16 only.**
The phone app refuses to install on anything older. The Redmi Note 13 Pro+ 5G
shipped with Android 13 and currently runs HyperOS on Android 14/15, so unless
your phone has been updated to Android 16 this app will not install. Since you
asked for Android 16 only, that is the default. To run it today, lower one line
in `mobile/build.gradle.kts`:

```kotlin
minSdk = 36   // -> 33, 34 or 35
```

Nothing else depends on API 36; the code works from API 33 up.

**2. The watch is Wear OS, and Xiaomi's own sensor protocol is not public.**
The Xiaomi Watch 2 Pro runs Wear OS 3.5, so it is *not* a plain Bluetooth
heart-rate strap. No third-party phone app can read its sensors over GATT, and
Xiaomi's Mi Fitness protocol is proprietary. What a third-party app *can* do is
what this one does:

| Signal | Works without watch app? | How |
| --- | --- | --- |
| Is the watch paired / bonded | yes | `BluetoothAdapter.bondedDevices` |
| Is the Bluetooth link actually up | yes | `ACTION_ACL_CONNECTED` / `ACTION_ACL_DISCONNECTED` |
| Nearby device scan + RSSI | yes | BLE scan |
| Live two-way messaging | no | Watch Link's own Bluetooth RFCOMM link |
| Watch battery / charging | no | watch app reads `BatteryManager` |
| Heart rate / steps | no | watch app reads **Health Services** |

So the phone app is useful on its own, and becomes fully featured once you
install the `wear` APK on the watch.

### No Wear OS companion app, no Google play-services-wearable

The phone <-> watch transport is our own: a Bluetooth RFCOMM socket over the
existing classic Bluetooth bond, with a tiny length-prefixed frame format
(`mobile/…/data/PhoneLink.kt` + `wear/…/WearLink.kt`). This replaces Google's
Wearable Data Layer, which on Android 16 refuses to work unless the official
`com.google.android.wearable.app` package is installed on the phone (Play
Store could not update our signed stub of that package and GMS Wearable
reported `MISSING_COMPANION_APP` after Mi Fitness was removed).

Now the watch app is its own companion: no Wear OS by Google app, no stub, no
`play-services-wearable` dependency, and Play Store has nothing to update.
The whole `/watchlink/*` message protocol is unchanged, so health, workouts,
route recording, notifications, calling and "find my phone/watch" keep working.
The phone listens in `CallMonitorService` (foreground service); the watch keeps
its side alive in `WearLinkService` (foreground, `connectedDevice`).

---

## Health data on the watch

The watch module reads sensors through
[Health Services](https://developer.android.com/training/wearables/health-services),
the only supported path on Wear OS 3+ (direct `SensorManager` access is blocked
for third-party apps on the watch).

| Value | API | Permission |
| --- | --- | --- |
| Heart rate (bpm) | `MeasureClient.registerMeasureCallback(DataType.HEART_RATE_BPM, …)` | `BODY_SENSORS` |
| Steps today | `PassiveMonitoringClient` + `PassiveListenerConfig(setOf(DataType.STEPS_DAILY), …)` | `ACTIVITY_RECOGNITION` |

* Passive monitoring (`STEPS_DAILY`) is gated by Google for third-party apps. When
  the watch reports that capability as unavailable, `WearHealth` falls back to the
  raw `TYPE_STEP_COUNTER` sensor and keeps a per-midnight baseline in
  `SharedPreferences` so the number still means "steps today".
* Health values are cached in a process-wide `HealthSnapshot` object because
  `WearMessageHandler` runs on `WearLink`'s socket thread and cannot reach the
  `WearHealth` instance owned by the activity.
* The watch UI asks for `BODY_SENSORS` + `ACTIVITY_RECOGNITION` on first launch and
  re-registers the callbacks once they are granted.

Values reach the phone in the `/watchlink/pong` JSON reply:

```json
{ "battery": 71, "charging": false, "watchName": "Xiaomi Watch 2 Pro",
  "heartRate": 68, "steps": 4210, "stepsSource": "Health Services", "ts": 1761... }
```

The phone polls the watch every 10 s while a node is connected and sends a status
ping every second tick, so the health tiles refresh without pressing anything.

### Background step sync

Steps keep flowing even when the watch app is closed. The watch registers a
`PassiveListenerService`, which Health Services starts on its own whenever new
`STEPS_DAILY` batches are available:

* `WearPassiveListenerService` — the service itself. Health Services binds to it
  with the `com.google.android.wearable.healthservices.permission.PASSIVE_DATA_BINDING`
  permission (declared in the manifest, with **no** intent filter, per the docs).
  Each `onNewDataPointsReceived` picks the newest `STEPS_DAILY` datapoint, stores
  it in `HealthSnapshot` and pushes `{ steps, source, ts }` to the phone on
  `/watchlink/steps`.
* `PassiveSteps.kt` — builds the `PassiveListenerConfig`, checks
  `getCapabilities()` and wraps `setPassiveListenerServiceAsync(…)`.
* `WearHealth` registers **both** the foreground `setPassiveListenerCallback`
  (instant UI updates) and the background service. Duplicates are harmless: both
  paths write to the same `HealthSnapshot`.
* `HealthSnapshot` persists `steps` (not heart rate, which is live-only) in
  `watchlink_health_snapshot`, so the last known count survives process death.
* Registrations do **not** survive a reboot, so `BootReceiver` listens for
  `BOOT_COMPLETED` (`RECEIVE_BOOT_COMPLETED` permission) and enqueues a
  `RestorePassiveMonitoringWorker` via WorkManager, which re-registers the
  service.

On the phone, `WatchRepository` handles `/watchlink/steps` alongside the usual
`/watchlink/pong`, updates the step tile and logs `Background step sync: N steps`.
If the phone app happens to be closed when a batch arrives the value is simply
skipped; the next 20 s ping returns the current count anyway.

---

## Design

* **Brand palette** — blue `#2F5BE8` → teal `#12B5A0`, defined once in
  `mobile/…/ui/theme/Theme.kt` (Material You / dynamic colour is off by default).
* **Launcher icon** — adaptive icon with a gradient background, a white watch case
  with a teal ECG trace, and a dedicated `<monochrome>` layer for Android 13+
  themed icons. Source artwork: [`branding/icon.svg`](branding/icon.svg).
* **Splash screen** — `androidx.core:core-splashscreen` with an
  `<animated-vector>`: the ECG trace inside the watch case pulses while the first
  frame loads, then `postSplashScreenTheme` hands over to the Compose theme.
* **Phone UI** — gradient background, gradient hero card with a `Canvas` battery
  ring, heart-rate / steps tiles (with a thin step-goal progress bar) and
  rounded, subtly bordered cards. Icons are hand-rolled vector drawables, so there
  is no dependency on the deprecated `material-icons-core`.
* Both light and dark schemes are provided; the splash background follows
  `values-night`.

---

## Toolchain

Built and linted on this machine with the versions below (`0 errors` in both
modules; the only warning is the intentional `targetSdk 36`).

| Component | Version |
| --- | --- |
| AGP | 9.5.0 |
| Kotlin | 2.4.21 (built into AGP 9, Compose compiler plugin only) |
| Gradle | 9.8.2 (wrapper included) |
| JDK | 21 |
| compileSdk | 37 |
| minSdk | 36 (phone) / 30 (watch) |
| targetSdk | 36 |
| Compose BOM | 2026.09.00 |
| core-ktx | 1.19.1 |
| core-splashscreen | 1.2.0 |
| lifecycle | 2.11.0 |
| activity-compose | 1.13.0 |
| health-services-client | 1.1.0 |
| work-runtime-ktx | 2.12.0 |

`play-services-wearable` is intentionally no longer a dependency; the link is
the RFCOMM transport described above.

`compileSdk` is 37 because the current AndroidX/Compose releases require it;
`minSdk`/`targetSdk` stay at 36 so the app itself is Android 16 only.

### Build

```sh
JAVA_HOME=/home/yhcramo/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 \
  ./gradlew :mobile:assembleDebug :wear:assembleDebug :mobile:lintDebug :wear:lintDebug
```

The system JDK 27 is too new for Gradle, so point `JAVA_HOME` at 21. The SDK path
lives in `local.properties` (`/home/yhcramo/sdk`).

Or just open the `watch` folder in **Android Studio** and run the `mobile`
configuration (use Studio's bundled JDK, not the system JDK 27).

Outputs:

- `mobile/build/outputs/apk/debug/mobile-debug.apk` — `minSdk 36`, `targetSdk 36`
- `wear/build/outputs/apk/debug/wear-debug.apk` — `minSdk 30`, `targetSdk 36`

## Pairing and installing the watch app

1. The watch must already be paired (Xiaomi's first-time provisioning uses Mi
   Fitness once, before it is removed). After that Watch Link works on its own with
   **Mi Fitness uninstalled**. Give the phone app the *Nearby devices* permission
   when it asks.
2. On the watch: **Settings → System → About →** tap the build number 7 times to
   unlock developer options, then enable **ADB debugging** and **Wireless
   debugging** over Wi-Fi.
3. From the machine that has `adb`:

   ```sh
   adb connect <watch-ip>:5555
   adb install -r wear/build/outputs/apk/debug/wear-debug.apk
   adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk   # on the phone
   ```

   (Or publish both APKs to Play Store internal testing with the same
   `applicationId`.)
4. Open **Watch Link** on the watch once, accept the health permissions, then press
   *Ping watch* on the phone.

The two apps may keep the same `applicationId` (`com.yhcramo.watchlink`); the
link is keyed on the Bluetooth bond and the RFCOMM service UUID, not on the
package name.

---

## How it works

```
WatchRepository (mobile)
├── bond + ACL broadcast receiver   -> paired / ACL state
├── PhoneLink (RFCOMM server)       -> live link, /watchlink/ping (every 2 min)
└── WatchLinkBus (singleton)  <---- LinkMessageDispatcher (PhoneLink read loop)
                                     ▲
                                     │  /watchlink/pong, /watchlink/hello
                              WearLink (watch) + WearMessageHandler
                              ├── BatteryManager   -> battery, charging, model
                              └── HealthSnapshot   <- WearHealth
                                     ▲               ├── MeasureClient (heart rate)
                                     │               └── PassiveMonitoring / step sensor (steps)
                                     │
                              WearPassiveListenerService (wear, background)
                              └── STEPS_DAILY batch -> /watchlink/steps -> phone
```

Steps additionally arrive on `/watchlink/steps` from the background
`WearPassiveListenerService`, independent of the wear activity being open.

`WatchLinkBus` exists because `LinkMessageDispatcher` is reached from
`PhoneLink`'s socket thread (started by the foreground service), so it cannot
reach the repository instance owned by the ViewModel; it publishes into a
`MutableSharedFlow` instead.

The UI (`ui/WatchLinkScreen.kt`) shows the merged status, heart-rate and step
tiles, a details table, a BLE scan list ("watch" devices are highlighted and
selectable), and an activity log.

## Extending

- **Background heart rate:** background passive monitoring supports a limited set
  of data types; heart rate is currently live-only via `MeasureClient`. Check
  `supportedDataTypesPassiveMonitoring` before assuming a batch type is available.
- **Triggers / goals:** add `PassiveGoal` entries to `PassiveListenerConfig` for
  "goal completed" callbacks.
- **Notifications from the watch:** add a `DataClient`/`MessageClient` push path and
  a notification channel on the phone.

## Files worth opening

- `mobile/src/main/java/com/yhcramo/watchlink/data/WatchRepository.kt` — all connection logic
- `mobile/src/main/java/com/yhcramo/watchlink/ui/WatchLinkScreen.kt` — phone UI
- `mobile/src/main/java/com/yhcramo/watchlink/ui/theme/Theme.kt` — palette + hero gradient
- `wear/src/main/java/com/yhcramo/watchlink/wear/WearHealth.kt` — Health Services integration
- `wear/src/main/java/com/yhcramo/watchlink/wear/WearPassiveListenerService.kt` — background step sync
- `wear/src/main/java/com/yhcramo/watchlink/wear/PassiveSteps.kt` — passive config + registration
- `wear/src/main/java/com/yhcramo/watchlink/wear/BootReceiver.kt` — reboot restore via WorkManager
- `wear/src/main/java/com/yhcramo/watchlink/wear/WearMainActivity.kt` — watch UI
- `mobile/src/main/java/com/yhcramo/watchlink/data/PhoneLink.kt` — phone side of the RFCOMM link
- `wear/src/main/java/com/yhcramo/watchlink/wear/WearLink.kt` — watch side of the RFCOMM link
- `wear/src/main/java/com/yhcramo/watchlink/wear/WearMessageHandler.kt` — ping reply + incoming phone messages
- `branding/icon.svg` — icon source

---

## License

[MIT](LICENSE) © 2026 yhcramo
