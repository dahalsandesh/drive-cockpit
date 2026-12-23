# OBD-II Setup Guide (ELM327 v1.5 Bluetooth & Wi-Fi)

Both **EcoSport Cockpit** and **DriveCockpit** include a built-in **ELM327 OBD-II client** with a master **Enable / Disable** toggle so you only run OBD polling when your adapter is plugged in.

---

## 1. ELM327 v1.5 Bluetooth Setup (Recommended for General Head Units)

1. Plug your **ELM327 v1.5 Bluetooth** adapter firmly into the car's 16-pin OBD-II port (typically under the driver-side dash / fuse cover).
2. Turn the **ignition ON** (or start the engine).
3. Open **Android Bluetooth Settings** on the head unit:
   - Scan and pair **`OBDII`** / **`ELM327`** / **`V-LINK`**.
   - Default PIN is usually **`1234`** (some adapters use **`0000`** or **`6789`**).
4. Open **Settings** inside Cockpit:
   - Set **OBD-II Telemetry** → **`Bluetooth (v1.5)`** (this also reveals the **Pro Telemetry** page).
   - Tap **OBD-II Adapter Setup** → choose **`BT: OBDII [OBD]`**.
   - On Android 12–14 head units, allow **Nearby Devices / Bluetooth** permission when prompted.
5. Once connected, you will see **`Connected • ELM327 v1.5 (ISO 15765-4 CAN)`**, live **RPM, ECU Speed, Estimated Gear, Coolant Temp, Battery Voltage, Throttle, Fuel Level**, and **DTC Read / Clear**.

### Compatibility Features Built In
- **3-stage RFCOMM fallback** automatically tries:
  1. Secure SPP (`00001101-...`)
  2. Insecure SPP (fixes auth rejections on aftermarket head units)
  3. Reflection RFCOMM channel `1` (fixes broken SDP discovery on budget v1.5 chips)
- **Adaptive ELM327 init**: `ATZ` → `ATE0` → `ATL0` → `ATS0` → `ATH0` → `ATAT1` → `ATSP0` → `ATDP`.
- **Auto-reconnect with backoff**: handles key-off/on cleanly without freezing the UI.
- **Turn it off anytime**: tap **On/Off** on the Pro Telemetry card or set **Settings → OBD-II Telemetry → Disabled** (stops all sockets and background polling immediately).

---

## 2. Note for FlyAudio / `BLINK_8800` Head Units (YueMi M1 Pro)

Some FlyAudio head units run Bluetooth through a custom `BLINK_8800` serial daemon that restricts non-audio Bluetooth SPP connections.
- Test pairing your ELM327 v1.5 adapter in **Settings → Bluetooth** first.
- If it pairs and streams RPM cleanly, keep it enabled!
- If `BLINK_8800` blocks SPP pairing or disconnects randomly, switch **OBD-II Telemetry** to **`Disabled`** (or use the **Wi-Fi TCP** option below — Wi-Fi completely bypasses the Bluetooth stack):
  - **Custom ESP32 Bridge:** `192.168.4.1:35000` (see [`esp32_obd2/BUILD_GUIDE.md`](../esp32_obd2/BUILD_GUIDE.md))
  - **Vgate / Commercial ELM327 Wi-Fi:** `192.168.0.10:35000`

---

## 3. Troubleshooting Quick Reference

| Symptom | Fix |
|---|---|
| `BT Off — enable Bluetooth for OBD` | Turn Bluetooth ON in Android Settings and pair the adapter once. |
| `Adapter OK — Turn ignition ON` | Adapter responded, but ECU is asleep. Turn key to ON (II) or start the engine. |
| `DTC: Clear` | No stored check-engine fault codes reported by Mode `03`. |
| Fuel % shows `--` | Some vehicles do not expose PID `012F` over OBD-II; the app automatically skips unsupported PIDs to keep RPM polling fast. |
| Random battery drain while parked | Unplug cheap ELM327 v1.5 clones if parked for several days without driving, as many lack true deep-sleep circuitry. |
