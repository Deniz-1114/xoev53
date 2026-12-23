# XO EV53 Companion

A production-ready **Android companion app** for the XO EV53 Bluetooth
headphones, written in **Kotlin** with **Jetpack Compose (Material 3)**.

The EV53 firmware is hardcoded — it exposes no custom BLE characteristics for
ANC or touch remapping — so this app is a *smart software companion* built on
standard Android APIs only:

| Capability | How it works |
|---|---|
| Auto-detect connection | `BluetoothDevice.ACTION_ACL_CONNECTED` / `ACTION_ACL_DISCONNECTED`, filtered to devices named “XO EV53” (case-insensitive substring), plus an initial A2DP/Headset profile query |
| Battery level | `BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED` (0–100 %) |
| 5-band EQ ±10 dB | `android.media.audiofx.Equalizer`, global output session `0` |
| Bass Boost 0–1000 | `android.media.audiofx.BassBoost`, same session |
| Presets + persistence | Flat / Bass Boost / Vocals / Pop / Custom, saved in DataStore |

Because session `0` is Android's output-mix session, the software EQ colours
audio from **all** media apps while attached — that is the intended behaviour
for a software companion to fixed-firmware headphones, and the UI says so.
ANC and touch behaviour stay on the headphone's own controls.

## Features

- **Device dashboard** — drawn headphone illustration, connection-status pill
  (green/amber/gray), dynamic battery gauge with percentage.
- **Live detection** — connected devices are picked up automatically; the
  initial state is `Searching`, then `Connected`/`Disconnected`.
- **Equalizer** — 5 horizontal sliders (60 Hz – 14 kHz nominal, or the band
  frequencies your device actually reports) with dB readouts, a live curve
  preview, and a master on/off toggle for instant bypass.
- **Presets** — Flat, Bass Boost, Vocals, Pop/Electronic, and Custom (any
  manual slider move switches to Custom). Selecting a preset turns EQ on.
- **Persistence** — preset, band gains, bass strength and toggle state survive
  restarts (Preferences DataStore, debounced writes while dragging).
- **Modern permissions** — on Android 12+ the app requests `BLUETOOTH_CONNECT`
  with an in-app rationale dialog first, a permanent-denial path to Settings,
  and re-checks on resume.
- **Graceful edges** — Bluetooth off, missing radio, denied permission, and
  devices/emulators without a session-0 AudioFX implementation all degrade
  to informational banners instead of crashes.

## Architecture (MVVM + StateFlow)

```
MainActivity ──► HomeScreen (Compose, Material 3 dark)
                     │ collects uiState: StateFlow<MainUiState>
                     ▼
               MainViewModel (AndroidViewModel)
                 ├── BluetoothStateRepository ──► BluetoothReceiver
                 │      ACL connect/disconnect · battery · adapter state
                 ├── AudioFxController          ──► Equalizer + BassBoost (session 0)
                 └── EqSettingsRepository       ──► Preferences DataStore
```

| File | Responsibility |
|---|---|
| `MainActivity.kt` | Single-activity host, edge-to-edge, `by viewModels()` |
| `ui/HomeScreen.kt` | Dashboard UI + permission dialog flow; pure `HomeScreenContent` for previews |
| `ui/Theme.kt` | Dark Material 3 scheme |
| `viewmodel/MainViewModel.kt` | `MainUiState`, attach-on-connect / release-on-disconnect, debounced persistence |
| `data/BluetoothReceiver.kt` | Typed `BroadcastReceiver` → callbacks |
| `data/BluetoothStateRepository.kt` | Name filtering, `StateFlow<BluetoothConnectionSnapshot>`, permission-safe lookups |
| `audio/AudioFxController.kt` | Session-0 Equalizer/BassBoost lifecycle, band mapping & clamping |
| `data/EqSettingsRepository.kt` | DataStore load/save with corruption-tolerant parsing |
| `model/EqModels.kt` | `EqPreset`, `EqSettings`, band constants |

Key design decisions:

- **No DI framework, no navigation library.** One screen and a three-object
  graph are clearer wired by hand in the ViewModel than through Hilt/NavHost
  boilerplate.
- **Dynamic receiver, not manifest-declared.** `BluetoothStateRepository`
  registers `BluetoothReceiver` with `RECEIVER_NOT_EXPORTED` (Android 13+
  requirement; protected system broadcasts are still delivered) and
  unregisters in `ViewModel.onCleared()`.
- **Device band counts vary.** Not every phone exposes exactly 5 bands.
  Logical UI bands map to the nearest device band (`mapLogicalBandToDeviceBand`,
  unit-tested), gains clamp to the device range ∩ ±10 dB, and band labels use
  device-reported frequencies when the count matches.
- **Battery on API 26–27.** `ACTION_BATTERY_LEVEL_CHANGED` is API 28+, so the
  wire strings are spelled out as constants instead of referencing the fields.

## Project structure

```
app/src/main/
├── AndroidManifest.xml
├── java/com/xoev53/companion/
│   ├── MainActivity.kt
│   ├── model/      EqModels.kt
│   ├── data/       BluetoothReceiver.kt · BluetoothStateRepository.kt · EqSettingsRepository.kt
│   ├── audio/      AudioFxController.kt
│   ├── viewmodel/  MainViewModel.kt
│   └── ui/         HomeScreen.kt · Theme.kt
└── res/            adaptive launcher icon, dark theme, strings
app/src/test/       EqModelsTest.kt (pure JVM unit tests)
```

## CI — download the APK

`.github/workflows/build-apk.yml` builds on every push and pull request
(JDK 17, Android SDK 34, Gradle 8.7 — the wrapper jar is generated in CI,
since it's a Gradle-produced binary):

- **Artifacts** (Actions tab → latest run): `xo-ev53-debug-apk`
  (installable, debug-signed — use this one) and
  `xo-ev53-release-apk-unsigned` (unsigned until a signing keystore is added).
- **Tags:** pushing `v1.0.0` additionally publishes a **GitHub Release**
  with the debug APK attached, ready to sideload.

## Build & run

Requirements: **JDK 17**, **Android SDK 34** (compile/target), Gradle 8.7.

```bash
# 1. Generate the Gradle wrapper jar (one time — the generated
#    gradle-wrapper.jar is a binary produced by Gradle/Android Studio;
#    gradle/wrapper/gradle-wrapper.properties is already checked in).
gradle wrapper          # or just open the project in Android Studio

# 2. Point the build at your SDK if ANDROID_HOME isn't set:
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

# 3. Unit tests (no device needed)
./gradlew test

# 4. Debug APK / install on a connected phone or emulator
./gradlew installDebug
```

Or open the folder in **Android Studio** (Ladybug or newer), let it sync,
and press Run. Minimum supported Android version is **8.0 (API 26)**.

> ⚠️ The equalizer needs a *real device* (or an emulator image with an
> audio-effects implementation): most emulator images throw when creating a
> session-0 `Equalizer`. The app handles that — you’ll see the
> “Equalizer not supported” banner, while connection/battery UI still works.

### Manual test checklist (real EV53)

1. Pair the headphones in Android Bluetooth settings as “XO EV53”.
2. Launch the app → grant “Nearby devices” → header shows **Connected**.
3. Play music, drag the 60 Hz slider up → bass audibly increases; move it
   back → preset switches to **Custom**; kill & relaunch → settings restored.
4. Toggle Equalizer off → sound goes flat instantly; on → curve re-applies.
5. Power the headphones off → header flips to **Disconnected**, battery
   clears, effects release (other output is no longer coloured).
6. Power them back on → auto-reconnects to the applied EQ.
7. Deny the permission, then use the banner → rationale → system prompt;
   deny permanently → banner routes to Settings.

## Permissions

| Permission | Since | Purpose |
|---|---|---|
| `BLUETOOTH_CONNECT` | API 31+ (runtime) | Read connected devices / names |
| `BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION` | ≤ API 30 (`maxSdkVersion`) | Legacy install-time equivalents |
| `MODIFY_AUDIO_SETTINGS` | all | Required to create `Equalizer`/`BassBoost` |

No `BLUETOOTH_SCAN`, no location access, no network permission — the app
never scans, pairs, or talks to the internet.

## Notes & limitations

- **Battery reporting is best-effort.** Android only broadcasts
  `ACTION_BATTERY_LEVEL_CHANGED` when the stack learns a new level (often on
  connect or when the level changes). Until then the UI shows “Battery —”.
- **Session-0 EQ is global.** While attached it affects speaker output too.
  That’s why effects are released on disconnect and when the app is closed.
- **Firmware features stay firmware.** ANC modes, touch gestures and
  multipoint are controlled by the EV53’s own buttons; the platform exposes
  no standard API — and the EV53 no custom BLE writes — to change them.
