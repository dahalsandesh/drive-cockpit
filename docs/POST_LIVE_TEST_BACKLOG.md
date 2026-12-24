# Post-Live-Test Improvement Backlog

Notes collected during development and emulator review. **Do not tackle piecemeal** — wait for live Ford EcoSport + ELM327 v1.5 test notes and ship everything together in one clean bundle.

---

## 1. Verify Physically on the EcoSport + ELM327 v1.5
- **FlyAudio `BLINK_8800` hooks:** Confirm reverse-gear signal, headlight dimmer/night veil, cooling fan control, and side physical Home button routing.
- **ELM327 v1.5 Bluetooth & CarPlay/AA coexistence:** Verify auto-reconnect after ignition cycle, `6s` startup delay with wireless CarPlay/Android Auto, and reconnect backoff if adapter drops.
- **Actual EcoSport ECU PID support:** Log which PIDs respond reliably vs. skip (`012F` fuel, `010E` timing, `0110` MAF, `015C` oil temp, `0106`/`0107` fuel trims, `0133` baro, `03`/`04` DTC).
- **Manual 5-speed gear ratios:** Compare `ObdClient.estimateGear` against actual EcoSport speeds/RPMs in gears `1–5` and calibrate ratios if any gear reads off.
- **Real cabin mic & road noise:** Test `"hey car"` / `"hey ford"` / `"okay car"` with AC fan on, windows cracked, and music playing; verify `-50 dB` default gate vs. `-42 dB` noisy preset.
- **Night glare & windshield placement:** Verify matte obsidian contrast, amber warning legibility, and `Screen Calm` blackout comfort at eye level in real dark driving.

## 2. UI/UX & Typography Bundle
- **Auto-swap animation:** Replace instant `VISIBLE`/`GONE` switch between 4-icon Home and `HomeObdCockpitView` with a gentle `250 ms` cross-fade.
- **Optional dock shortcut:** Let users pin **Maps** in the bottom dock (`Home · Maps · Apps · Voice · Settings`) so non-voice drivers still have 1-tap navigation when OBD-live Home hides the 4 icons.
- **Hybrid layout toggle:** Optional `Pure Cockpit` (current default) vs. `Cockpit + Slim Quick Rail` (`Maps · Music · Phone · Apps`) setting.
- **Font comparison (optional):** Inter v4 + `tnum` (tabular numerals) is already locked in. If desired later, compare **Barlow** (motorsport/DIN feel) or **Manrope** (warmer Range Rover/Lexus feel) strictly for big clock & hero digits.
- **Accent theme propagation:** Verify all 4 General `DriveCockpit` theme accents update cleanly across `HomeObdCockpitView`, `ObdLiveClusterView`, and top alert pills without restart.
- **DPI / touch-target audit:** Verify spacing on `1024×600` (common budget Android 8 head units) as well as `1280×720`.
- **Single-source icon styling:** Align `Maps` / `Radio` / `Phone` / `Music` icon style consistency on classic 4-icon Home (colorful circular icon vs. monochrome bronze).

## 3. OBD-II & Telemetry Enhancements
- **Live fuel economy (`km/L` / `L/100km`) & estimated range:** Compute from MAF (`0110`), speed (`010D`), and fuel (`012F`) when supported.
- **Battery & alternator health log:** Record cold-start/cranking minimum voltage and charging trend so weak batteries get flagged before stranding you.
- **Fault / warning history log:** Persist timestamped WARN/CRITICAL events and DTC codes (even if cleared later) for mechanic visits.
- **Park / trip-end whisper:** Optional concise summary when speed hits `0` after a drive (`distance · avg km/h · max RPM · smoothness`).
- **Configurable warning thresholds:** Allow per-vehicle coolant / low-voltage / low-fuel thresholds in Settings for General variant.

## 4. Voice & Offline Intelligence
- **Nepali road, place & song names:** Explore custom phonetic alias dictionary + smooth handoff to phone Google Assistant / Siri whenever Android Auto or CarPlay is connected.
- **User-teachable shortcuts:** Simple aliases (e.g., `"home"`, `"office"`, `"my playlist"`) mapped locally without cloud/LLM overhead.
- **Low-memory tuning:** Confirm Vosk `en-in-0.4` (`~145 MB` PSS) behavior under real `2 GB` RAM Android 8 pressure and verify clean recovery after OS trim.

## 5. General / Publishable `DriveCockpit` Polish
- **Selectable vehicle renders:** Ship or allow selecting SUV / hatchback / sedan silhouettes (and custom user studio photo).
- **First-run onboarding flow:** Streamlined setup for Play Store / GitHub users (permissions → Home launcher default → OBD pairing → quick voice test).
- **Release hygiene:** Automated multi-ABI build script + tagged GitHub release notes + store screenshots.
