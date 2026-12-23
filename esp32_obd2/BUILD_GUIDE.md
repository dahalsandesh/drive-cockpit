# EcoSport ESP32 OBD-II Build Guide (Manual EcoSport, Automotive-Hardened)

EcoSport Cockpit's [ObdClient.java](file:///home/dahal/EcoSportHeadUnit/cockpit/src/com/ecosport/cockpit/ObdClient.java) connects over **Wi-Fi ELM327 TCP (`192.168.4.1:35000`)**, avoiding the FlyAudio `BLINK_8800` Bluetooth stack conflict completely while streaming **RPM, ECU Speed, Estimated Manual Gear (`N/1-5`), Coolant Temp, Alternator Voltage, Fuel Level, Throttle, Load, and DTC Fault Codes**.

---

## 1. Hardened Parts List & Sourcing in Nepal

| Component | Recommended Spec | Est. NPR | Where to Buy |
|---|---|---|---|
| **ESP32 DevKit v1** | 30-pin or 38-pin (CP2102 USB-C) | ~650–850 | Himalayan Solution / Mahabouddha / Electrohub |
| **SN65HVD230 CAN Module** | **3.3V native** CAN transceiver | ~150–350 | Mahabouddha / Daraz Nepal |
| **MP1584EN Buck Converter** | **MP1584EN** (low quiescent draw; prefer over LM2596; adjust & glue/set to `5.0V` before connecting ESP32!) | ~150–200 | Himalayan Solution / Mahabouddha |
| **16-Pin OBD-II Male Pigtail** | Search *"16 pin OBD2 male extension cable"* & cut female end off | ~800–1,300 | Daraz Nepal |
| **Automotive Protection & Filter** | `1× 0.5A` fuse + holder, `1× 1N4007` diode, `1× 100µF 50V` electrolytic cap, `1× 100kΩ`, `1× 22kΩ`, `1× 100nF` ceramic cap | ~100 | Mahabouddha / Sankata |
| **Zero-Drain Optional Upgrade** | `1× Micro2` fuse tap (connect to ignition ACC fuse instead of OBD Pin 16 for **0.0 mA** parked draw) | ~150 | Auto accessories / Daraz |

---

## 2. Wiring & Critical Hardware Checks

### OBD-II Connector (Ford EcoSport HS-CAN @ 500 kbps)
- **Pin 6 (`CAN-H`)** → `SN65HVD230 CANH`
- **Pin 14 (`CAN-L`)** → `SN65HVD230 CANL`
- **Pin 4 + Pin 5 (`Chassis + Signal GND`)** → Tie both together to Common `GND`
- **Pin 16 (`+12V Always-On`)** → `[0.5A Fuse]` → `[1N4007 Diode ->]` → `MP1584EN IN+` (with `100 µF 50V` capacitor across `MP1584EN IN+` to `GND` to absorb alternator spikes).
  - *True 0.0 mA Alternative:* Leave OBD Pin 16 disconnected and feed `[0.5A Fuse -> 1N4007]` from a passenger-side **ACC (ignition-switched)** Micro2 fuse tap. When the key turns off, power drops to `0.0 mA`.

### ESP32 ↔ SN65HVD230 & Voltage Sense
- **MP1584EN Output (`5.0V` verified with multimeter first!)** → `ESP32 5V / VIN`
- **`ESP32 3V3`** → `SN65HVD230 3V3`
- **`ESP32 GPIO 5`** → `SN65HVD230 CTX` (TX)
- **`ESP32 GPIO 4`** → `SN65HVD230 CRX` (RX)
- **`SN65HVD230 Rs` pin:** Verify `Rs` is pulled to **GND** (sets 500 kbps high-speed mode; if floating, it won't transmit).
- **`120Ω` onboard terminator check:** Your EcoSport CAN bus is already terminated at the ECU/BCM. Keep wires short (`< 20 cm`); if you see `CAN ERROR`, desolder the onboard `120Ω` (`R120`) resistor on the SN65HVD230 breakout.
- **Filtered Voltage Divider (`GPIO 34`):**
  - `Protected 12V (after 1N4007)` ── `[100kΩ]` ── **`GPIO 34`** ── `[22kΩ]` ── `GND`
  - **Add `100 nF` ceramic capacitor** directly between **`GPIO 34` and `GND`** to filter ignition noise.
  - Firmware accounts for the **`0.70V` silicon diode drop** (`13.7V` after diode at `14.4V` engine running → `2.47V` on `GPIO 34`).

---

## 3. Firmware Logic & Flashing
1. Firmware file: [ecosport_esp32_obd2.ino](file:///home/dahal/EcoSportHeadUnit/esp32_obd2/ecosport_esp32_obd2.ino).
2. **Primary Sleep Trigger (`15s` CAN Inactivity):** Because EcoSport ECU stops broadcasting within seconds of key-off, `15s` of bus silence puts the ESP32 into deep sleep immediately regardless of battery age/temperature. Every `10s`, it wakes silently in `TWAI_MODE_LISTEN_ONLY` (`180 ms`) and only boots Wi-Fi if live CAN frames or `>= 12.90V` alternator charging appear.
3. Open Arduino IDE → install `esp32 by Espressif Systems` → select **ESP32 Dev Module** → upload over USB.
4. Connect head-unit Wi-Fi to **`EcoSport_OBD2`** (`ecosport123`) → **EcoSport Cockpit → Pro Telemetry → Connect → `ESP32 OBD-II Wi-Fi (192.168.4.1:35000)`**.
