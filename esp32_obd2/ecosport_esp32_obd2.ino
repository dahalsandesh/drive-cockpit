/*
 * Ford EcoSport (Manual) ESP32 OBD-II Wi-Fi ELM327 Bridge
 * Hardware:
 *   - ESP32 DevKit v1 (GPIO 5 = CAN TX, GPIO 4 = CAN RX, GPIO 34 = VBat ADC)
 *   - SN65HVD230 3.3V CAN Transceiver (Rs tied to GND for high-speed 500 kbps)
 *   - MP1584EN 12V->5V Buck + 0.5A Fuse + 1N4007 Diode + 100uF 50V Input Cap
 *   - 100k/22k Resistor Divider on GPIO 34 + 100nF ceramic cap from GPIO 34 to GND
 * Protocol:
 *   - ISO 15765-4 (11-bit CAN @ 500 kbps) -> ELM327 TCP 192.168.4.1:35000
 * Zero-Battery-Drain Protection:
 *   - Primary trigger: 15s of CAN bus inactivity (ignition/ECU off)
 *   - Wake check: wakes briefly in TWAI LISTEN_ONLY mode every 10s (starts Wi-Fi AP
 *     only when live CAN traffic or >=12.90V alternator charging is detected).
 */

#include <WiFi.h>
#include "driver/twai.h"
#include "esp_sleep.h"

// ---- Hardware Pinout ----
#define CAN_TX_PIN      GPIO_NUM_5
#define CAN_RX_PIN      GPIO_NUM_4
#define VBAT_ADC_PIN    34          // Protected 12V -> [100k] -> GPIO34 -> [22k || 100nF] -> GND
#define STATUS_LED_PIN  2

// ---- Wi-Fi AP & ELM327 TCP Settings ----
const char* AP_SSID = "EcoSport_OBD2";
const char* AP_PASS = "ecosport123";
WiFiServer elmServer(35000);
WiFiClient client;

// ---- Battery & Sleep Tuning ----
const float VBAT_CAL_RATIO = (100.0f + 22.0f) / 22.0f; // 5.545x
const float DIODE_DROP_V   = 0.70f;                     // 1N4007 silicon forward drop
const float ALT_ACTIVE_V   = 12.90f;                    // Alternator running
const uint32_t CAN_IDLE_SLEEP_MS = 15000UL;             // Primary sleep trigger: 15s bus silence
uint32_t lastCanActivityMs = 0;

float readBatteryVoltage() {
  uint32_t sum = 0;
  for (int i = 0; i < 12; i++) {
    sum += analogReadMilliVolts(VBAT_ADC_PIN);
    delay(2);
  }
  float pinV = (sum / 12.0f) / 1000.0f;
  return (pinV * VBAT_CAL_RATIO) + DIODE_DROP_V;
}

bool startTwai(twai_mode_t mode) {
  twai_general_config_t g_cfg = TWAI_GENERAL_CONFIG_DEFAULT(CAN_TX_PIN, CAN_RX_PIN, mode);
  twai_timing_config_t t_cfg = TWAI_TIMING_CONFIG_500KBITS();
  twai_filter_config_t f_cfg = TWAI_FILTER_CONFIG_ACCEPT_ALL();
  if (twai_driver_install(&g_cfg, &t_cfg, &f_cfg) != ESP_OK) return false;
  return twai_start() == ESP_OK;
}

void stopTwai() {
  twai_stop();
  twai_driver_uninstall();
}

void enterBatterySafeSleep() {
  digitalWrite(STATUS_LED_PIN, LOW);
  stopTwai();
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_OFF);
  esp_sleep_enable_timer_wakeup(10ULL * 1000000ULL); // 10s deep sleep check cycle
  esp_deep_sleep_start();
}

// Listen briefly in silent mode so waking from sleep never transmits on a sleeping car bus
bool probeIgnitionActive() {
  if (readBatteryVoltage() >= ALT_ACTIVE_V) return true;
  if (!startTwai(TWAI_MODE_LISTEN_ONLY)) return false;
  bool seenFrame = false;
  twai_message_t rx;
  uint32_t until = millis() + 180;
  while (millis() < until) {
    if (twai_receive(&rx, pdMS_TO_TICKS(30)) == ESP_OK) {
      seenFrame = true;
      break;
    }
  }
  stopTwai();
  return seenFrame;
}

String queryObdPidHex(uint8_t mode, uint8_t pid, bool hasPid) {
  twai_message_t tx = {};
  tx.identifier = 0x7DF;
  tx.extd = 0;
  tx.data_length_code = 8;
  tx.data[0] = hasPid ? 0x02 : 0x01;
  tx.data[1] = mode;
  tx.data[2] = hasPid ? pid : 0x00;
  for (int i = 3; i < 8; i++) tx.data[i] = 0xAA;

  if (twai_transmit(&tx, pdMS_TO_TICKS(60)) != ESP_OK) return "CAN ERROR";

  uint32_t deadline = millis() + 180;
  twai_message_t rx;
  while (millis() < deadline) {
    if (twai_receive(&rx, pdMS_TO_TICKS(20)) == ESP_OK) {
      if (rx.data_length_code > 0) lastCanActivityMs = millis();
      if (rx.identifier >= 0x7E8 && rx.identifier <= 0x7EF && rx.data_length_code >= 3) {
        uint8_t pciLen = rx.data[0] & 0x0F;
        if (rx.data[1] == (mode + 0x40) && (!hasPid || rx.data[2] == pid)) {
          String hex = "";
          for (int i = 1; i <= pciLen && i < 8; i++) {
            char b[4];
            snprintf(b, sizeof(b), "%02X", rx.data[i]);
            hex += b;
          }
          return hex;
        }
      }
    }
  }
  return "NO DATA";
}

String handleAtOrObdCommand(String cmd) {
  cmd.trim();
  cmd.toUpperCase();
  if (cmd.length() == 0) return "";
  if (cmd == "ATZ") return "ELM327 v1.5 EcoSport-ESP32";
  if (cmd == "ATE0" || cmd == "ATL0" || cmd == "ATS0" || cmd == "ATH0" || cmd == "ATSP0") return "OK";
  if (cmd == "ATRV") {
    char buf[16];
    snprintf(buf, sizeof(buf), "%.1fV", readBatteryVoltage());
    return String(buf);
  }
  if (cmd == "03") return queryObdPidHex(0x03, 0x00, false);
  if (cmd == "04") return queryObdPidHex(0x04, 0x00, false);

  if (cmd.length() == 4) {
    uint8_t mode = strtol(cmd.substring(0, 2).c_str(), nullptr, 16);
    uint8_t pid  = strtol(cmd.substring(2, 4).c_str(), nullptr, 16);
    return queryObdPidHex(mode, pid, true);
  }
  return "?";
}

void setup() {
  pinMode(STATUS_LED_PIN, OUTPUT);
  analogReadResolution(12);

  if (esp_sleep_get_wakeup_cause() == ESP_SLEEP_WAKEUP_TIMER) {
    if (!probeIgnitionActive()) {
      esp_sleep_enable_timer_wakeup(10ULL * 1000000ULL);
      esp_deep_sleep_start();
    }
  }

  WiFi.mode(WIFI_AP);
  WiFi.softAP(AP_SSID, AP_PASS);
  elmServer.begin();
  startTwai(TWAI_MODE_NORMAL);
  lastCanActivityMs = millis();
  digitalWrite(STATUS_LED_PIN, HIGH);
}

void loop() {
  if (!client || !client.connected()) {
    WiFiClient newClient = elmServer.available();
    if (newClient) {
      client = newClient;
      client.print("\r>");
    }
  }

  if (client && client.connected() && client.available()) {
    String line = client.readStringUntil('\r');
    String resp = handleAtOrObdCommand(line);
    if (resp.length() > 0) {
      client.print(resp);
      client.print("\r\r>");
    } else {
      client.print("\r>");
    }
  }

  twai_message_t rx;
  if (twai_receive(&rx, 0) == ESP_OK) {
    lastCanActivityMs = millis();
  }
  // Primary sleep trigger: 15s with zero CAN bus traffic (key off)
  if ((millis() - lastCanActivityMs) > CAN_IDLE_SLEEP_MS) {
    enterBatterySafeSleep();
  }
  delay(2);
}
