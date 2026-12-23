# DriveCockpit & EcoSport Cockpit

Low-glare, luxury automotive Android car launcher featuring a **Tesla/Porsche-inspired vehicle stage**, **digital speedometer & compass**, **offline voice Co-Pilot (Vosk)**, and **ELM327 v1.5 Bluetooth & Wi-Fi OBD-II telemetry** — structured cleanly into **two build variants** from a shared Java core:

| Variant | Package ID | Target SDK | ABIs | Purpose |
|---|---|---|---|---|
| **EcoSport Cockpit** | `com.ecosport.cockpit` | `28` (Android 10 head units) | `armeabi-v7a` | Personalized manual Ford EcoSport build with Canyon Ridge studio visuals & FlyAudio BSP hooks |
| **DriveCockpit** (General) | `com.drivecockpit.app` | `34` (Android 10–14+) | `armeabi-v7a` + `arm64-v8a` | Universal, unbranded build for **any Android car head unit / tablet**, with customizable vehicle name, transmission & accent theme |

---

## Features

- **Low-Glare Obsidian UI:** Bundled `Inter` typography, minimal chrome, automatic night veil dimmer, and one-tap **Screen Calm** blackout mode (keeps audio & voice active with zero windshield glare).
- **Dynamic Vehicle Stage (`PARKED` / `MOVING` or `P` / `D`):** Studio front 3/4 portrait when parked; transitions smoothly with hysteresis to rear-chase view with speed-synced highway lane lines while moving.
- **Digital Speedometer & Compass:** `260°` speed arc, altitude/heading, speed-limit chime (`Off / 80 / 90 / 100 km/h`), and seamless **OBD-II ECU speed fallback** when GPS signal drops.
- **Live Animated OBD-II Virtual Cockpit & Danger Warnings (`ObdLiveClusterView` + `ObdAlertEngine`):**
  - Smooth interpolated `240°` **RPM tachometer** (accent → amber → pulsing redline), centered **Gear badge** + manual upshift chevron, and real-time horizontal bars for **Throttle**, **Brake / Decel G**, **Coolant Temp**, **Battery Voltage**, and **Fuel Level**.
  - Automatic **`NOMINAL` / `INFO` / `WARN` / `CRITICAL`** classification (overheating, low/overcharge battery, critical fuel, misfire/PCM DTCs) with **pulsing card borders**, a sleek **Home screen warning pill** (hidden when nominal), and cooldown-gated **spoken Co-Pilot safety alerts**.
  - Built-in **`Demo`** simulator right inside Pro Telemetry (or say *"Start OBD demo"*) to preview every live gauge & danger alert before connecting hardware.
- **ELM327 v1.5 OBD-II (Enable / Disable Toggle):**
  - Supports **Bluetooth Classic SPP** (3-stage RFCOMM fallback: secure → insecure → ch.1), **ESP32 Wi-Fi TCP** (`192.168.4.1:35000`), and **commercial Vgate / ELM327 Wi-Fi** (`192.168.0.10:35000`).
  - Master **Off / Bluetooth (v1.5) / Wi-Fi TCP** toggle persisted in Settings & quick **On/Off**, **Demo**, **Connect**, **Scan DTC**, and confirmed **Clear** controls in Pro Telemetry.
  - See [docs/OBD2_SETUP_GUIDE.md](docs/OBD2_SETUP_GUIDE.md).
- **Offline Quantized Voice Co-Pilot (Vosk):**
  - Auto-discovers drop-in quantized models (`en-in ~55MB`, `small en-us ~40MB`, or `lgraph ~128MB` on higher-RAM head units) with tunable **Voice Mic Sensitivity** (`Noisy Cabin / Balanced / Quiet / High`) and **Voice & Hardware Diagnostics** dialog.
  - Answers live car queries (*"Check car health"*, *"Coolant temperature"*, *"Battery voltage"*, *"How much fuel"*, *"What RPM"*, *"What gear"*, *"Where am I"*, *"Trip summary"*) plus fuzzy ASR recovery, Nepali-English commands, dynamic local song/place vocabulary, and soft offline TTS replies.
- **Clean App Grid & Smart Fallback Icons:** Swipeable horizontal launcher with customizable home shortcuts (long-press any icon to rearrange or replace). Missing vendor apps automatically display minimalist vector fallback icons.
- **ESP32 Custom OBD-II Bridge (Optional):** Automotive-hardened HS-CAN `500 kbps` TWAI firmware (`15s` CAN inactivity sleep, `1N4007` diode offset, `TWAI_MODE_LISTEN_ONLY` wake probe) under [esp32_obd2/](esp32_obd2/).

---

## Folder Structure

```text
├── build.sh                          # Convenience wrapper -> cockpit/build.sh
├── cockpit/
│   ├── build.sh                      # Zero-Gradle builder (aapt2 + javac + d8 + zipalign + apksigner)
│   ├── assets/                       # Inter fonts + offline TTS index
│   ├── libs/                         # vosk.jar, jna.jar
│   ├── jni/armeabi-v7a/              # libvosk.so, libjnidispatch.so
│   ├── res-common/                   # Shared drawables
│   ├── src/shared/com/drivecockpit/  # Shared core (config, ui, obd, voice, media, data, system)
│   └── variants/
│       ├── ecosport/                 # Ford EcoSport manifest, VariantConfig, Canyon Ridge visuals
│       └── general/                  # Universal DriveCockpit manifest, VariantConfig, unbranded SUV visuals
├── tests/VerifyHeadUnit.java         # Automated NLU, media, ELM327 v1.5 OBD-II & architecture test suite
├── esp32_obd2/                       # Optional ESP32 CAN-to-Wi-Fi bridge firmware & build guide
└── docs/OBD2_SETUP_GUIDE.md          # Pairing & troubleshooting guide for ELM327 v1.5 BT / Wi-Fi
```

---

## Build Both Variants

Requires Android SDK (`build-tools/35.0.0`, `platforms/android-35`) and JDK (`JAVA_HOME`).

```bash
# Personalized Ford EcoSport APK (armeabi-v7a -> dist/EcoSportCockpit.apk)
./build.sh --variant ecosport

# Universal publishable DriveCockpit APK (universal ARM -> dist/DriveCockpit.apk)
./build.sh --variant general

# Emulator x86_64 builds
./build.sh --variant ecosport --emu
./build.sh --variant general --emu

# Build all 4 targets
./build.sh --all
```

> **Note:** On first build without a keystore, `build.sh` generates a local `cockpit/debug.keystore` (ignored by Git). For Google Play publication, sign `DriveCockpit.apk` with your own release keystore.

---

## Run Tests

```bash
JAVA_HOME=/opt/android-studio/jbr
mkdir -p cockpit/build/tests
"$JAVA_HOME/bin/javac" --release 11 \
  -classpath "$ANDROID_SDK_ROOT/platforms/android-35/android.jar:cockpit/build/general_universal/obj" \
  -d cockpit/build/tests tests/VerifyHeadUnit.java
"$JAVA_HOME/bin/java" \
  -classpath "cockpit/build/tests:cockpit/build/general_universal/obj:$ANDROID_SDK_ROOT/platforms/android-35/android.jar" \
  com.drivecockpit.VerifyHeadUnit
```

---

## License

MIT — free to adapt, customize, and publish.
