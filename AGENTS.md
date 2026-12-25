# DriveCockpit & EcoSport Cockpit — Agent Handover Guide

Project-specific engineering context for AI coding agents and contributors working in this repository.

## Project Overview

A lightweight, zero-Gradle native Android automotive launcher and instrument cockpit built from one shared Java core with two build variants:

| Variant | Package ID | Target SDK | ABIs | Key Differences |
| :--- | :--- | :--- | :--- | :--- |
| **`ecosport`** | `com.ecosport.cockpit` | `28` | `armeabi-v7a` | Ford EcoSport defaults, 5-speed manual, FlyAudio BSP hardware hooks, Canyon Ridge front/rear spare-wheel renders |
| **`general`** | `com.drivecockpit.app` | `34` | `armeabi-v7a`, `arm64-v8a` | Universal car launcher (`minSdkVersion 26` / Android 8.0+), customizable name/transmission/accent, FlyAudio-free, titanium-silver SUV renders |

## Directory Structure

```text
.
├── build.sh                          # Convenience wrapper → cockpit/build.sh
├── cockpit/
│   ├── build.sh                      # Zero-Gradle aapt2/javac/d8/apksigner builder
│   ├── assets/fonts/                 # Bundled Inter v4 fonts (Display-Light, Light, Regular, Medium)
│   ├── assets/tts/                   # Offline TTS assets
│   ├── res-common/                   # Shared drawables/resources
│   ├── variants/
│   │   ├── ecosport/                 # AndroidManifest.xml, VariantConfig, EcoSport res/
│   │   └── general/                  # AndroidManifest.xml, VariantConfig, General res/
│   └── src/shared/com/drivecockpit/
│       ├── MainActivity.java         # Workspace pager, Home auto-swap, dock, Settings, Pro page, alerts
│       ├── config/VehicleProfile.java
│       ├── data/                     # OfflineNavStore, TripStore
│       ├── media/                    # LocalAudioPlayer, LocalMediaIndex, MediaBridge, MediaSessionListener
│       ├── obd/                      # ObdClient, ObdAlertEngine, ObdDtcDictionary
│       ├── system/                   # AppsLauncherHelper, BootReceiver, HardwareBridge, RearCameraController, TelemetryEngine
│       ├── ui/                       # CockpitTheme, TeslaDriveStageView, DigitalLuxuryClockView, HomeObdCockpitView, ObdLiveClusterView, GForceTiltView, CameraOverlayView, CarWorkspacePager, FallbackAppIconDrawable
│       └── voice/                    # VoiceAssistantService, VoiceCommandEngine, CoPilotBrain, OfflineTtsEngine
├── docs/OBD2_SETUP_GUIDE.md          # End-user ELM327 v1.5 setup & hardware guide
├── tests/VerifyHeadUnit.java         # 89-check automated JVM + source-invariant suite
└── dist/                             # Build output APKs (gitignored)
```

## Build Commands

Requires Android SDK (`build-tools/35.0.0`, `platforms/android-35`) and JDK (`JAVA_HOME`). `cockpit/build.sh` automatically fetches 16 KB–aligned `vosk-android` (`0.3.75`) / `jna` (`5.19.1`) AARs into `libs_voice/` and caches/bundles `vosk-model-small-en-us-0.15.zip` under `models_voice/voice-model.zip` (both gitignored) as uncompressed `assets/voice-model.zip`, aligning native libs with `zipalign -P 16`. Pass `--no-voice-model` for a lite build or set `VOSK_MODEL_URL` / `VOSK_MODEL_ZIP` to override the bundled model.

```bash
# Build all 4 APKs (ecosport + general release & x86_64 emulator)
./build.sh --all

# Individual builds
./build.sh --variant ecosport            # dist/EcoSportCockpit.apk (armeabi-v7a)
./build.sh --variant ecosport --emu      # dist/EcoSportCockpit_emu.apk (x86_64)
./build.sh --variant general             # dist/DriveCockpit.apk (universal)
./build.sh --variant general --emu       # dist/DriveCockpit_emu.apk (x86_64)
```

## Test Suite

`VerifyHeadUnit.java` is under `package com.drivecockpit;` and runs against compiled `obj/` + `android.jar`:

```bash
export JAVA_HOME="${JAVA_HOME:-/opt/android-studio/jbr}"
CP="cockpit/build/general_universal/obj:$ANDROID_HOME/platforms/android-35/android.jar"
mkdir -p /tmp/vh_out
"$JAVA_HOME/bin/javac" -cp "$CP" -d /tmp/vh_out tests/VerifyHeadUnit.java
"$JAVA_HOME/bin/java" -cp "/tmp/vh_out:$CP" com.drivecockpit.VerifyHeadUnit
```

Always keep `SUMMARY: 89/89 passed` (or higher when adding checks) before committing.

## Emulator Quick Check

Standard emulator AVD configuration: `1280×720`, `160 dpi`, `-allow-host-audio` (e.g., `emulator -avd ecosport_headunit -allow-host-audio -no-snapshot-load -no-boot-anim -gpu auto -port 5560`).

- Install both variants with `adb install -r dist/EcoSportCockpit_emu.apk` and `dist/DriveCockpit_emu.apk`.
- Pro page contains **Demo**, **On/Off**, and **Connect** controls to preview live OBD-II animations and warning states without physical hardware.

## Architecture & Engineering Invariants

1. **Zero-Gradle, programmatic Java UI:** Keep all UI views pure Android SDK Java (no Jetpack Compose, no heavy third-party UI libraries) to stay fast and lean on 2 GB RAM Android 8 head units.
2. **Low-glare matte automotive design:** Matte obsidian `#050505`/`#070606`, ivory/muted inks (`CockpitTheme`), Inter v4 bundled fonts with OpenType tabular numerals (`tnum`) on live numeric views. Avoid thick card borders, neon colors, or flat progress bars.
3. **Auto-switching Home screen (`MainActivity`):**
   - **OBD Off / Disconnected:** Calm classic Home (clock + mini speed circle + Cabin Audio + 4 shortcut icons).
   - **OBD Live:** Hides the 4 redundant shortcuts and duplicate mini dial; displays full-height `HomeObdCockpitView` (concentric RPM/Speed/Gear dial + 3 horological `TEMP`/`VOLT`/`FUEL` micro-dials). Apps stay 1 tap away in the bottom dock (`Apps`), swipe left, or voice.
   - Compass heading beside `OBD LIVE` must only render when `telemetry.hasGpsFix && telemetry.speedKmh >= 3f` (labeled `HDG <dir>`) so a stationary `0°` heading never looks like Neutral gear `N`.
4. **Idle animation throttling:** Both `HomeObdCockpitView` and `ObdLiveClusterView` animate at 60fps during motion/alerts and throttle to ~12fps (`slowTick`) when steady to save CPU/battery.
5. **OBD-II & CarPlay/AA coexistence (`ObdClient`):**
   - Supports `MODE_DISABLED`, `MODE_BLUETOOTH` (ELM327 v1.5 3-stage RFCOMM fallback), and `MODE_WIFI`.
   - Keep the `6000L` ms startup auto-connect delay so wireless CarPlay/Android Auto finishes handshaking first.
   - `CRITICAL` alerts show dismissible `criticalAlertBanner` with double-chime and auto-clear on recovery to `NOMINAL`.
6. **Voice reliability & low RAM (`VoiceCommandEngine`, `OfflineTtsEngine`):**
   - Default wake phrases require 2 words (`"hey car"`, `"hey ford"`, `"okay car"`, `"okay ford"`), `-50 dB` balanced noise gate, `2200 ms` debounce, and `1500 ms` post-TTS echo cooldown.
   - Never let the command window stick open (`4.2s` silent timeout, `6.0s` hard cap, `6.8s` watchdog). Initialize `windowStartMs` before checking timeouts.
   - Guard Android 14 `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE` checks with `targetSdkVersion >= 34` so the `ecosport` (`targetSdk 28`) build starts cleanly on newer Android versions too.
   - Default TTS reply mode is `MODE_BRIEF` (sweet, concise confirmation).
   - `ensureBundledModelExtracted()` extracts `assets/voice-model.zip` once on first launch into `getFilesDir()/voice-model` (with zip-slip check, atomic rename, `.ready` marker) and skips unreadable external scoped-storage folders by checking `conf/model.conf`.
   - Guard `AudioRecord` startup on `RECORD_AUDIO` (`hasRecordPermission()`) and call `voiceEngine.ensureListening()` from `VoiceAssistantService.ensureForegroundStarted()` so voice starts immediately once the user grants mic permission.
   - Defer `MUTE` command steps until `finishTts.run()` when a spoken reply is queued so `"Muted."` plays audibly before `STREAM_MUSIC` is muted.
7. **Studio vehicle images (`TeslaDriveStageView`):** Flood-fill removes pure-black edges and perimeter feathering blends dark studio floors smoothly into obsidian across both variants.

## Repository Hygiene

- Never commit APKs, keystores (`debug.keystore`), tokens/PATs, pulled device dumps, large offline models (`models_sherpa/`, `models_voice/`, `libs_voice/`), or local scratch notes/backlogs.
- Keep private planning logs and personal test notes local/untracked; only commit clean code, tests, and public documentation.
- Check `git status` and ensure both variants share logic under `cockpit/src/shared/com/drivecockpit/` (keep variant-specific config strictly in `cockpit/variants/<name>/`).
