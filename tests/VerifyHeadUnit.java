package com.drivecockpit;

import com.drivecockpit.config.VehicleProfile;
import com.drivecockpit.data.NepaliDate;
import com.drivecockpit.media.LocalMediaIndex;
import com.drivecockpit.obd.ObdAlertEngine;
import com.drivecockpit.obd.ObdClient;
import com.drivecockpit.obd.ObdDtcDictionary;
import com.drivecockpit.voice.CoPilotBrain;
import com.drivecockpit.voice.VoiceCommandEngine;

import java.nio.file.*;
import java.util.*;

/**
 * Automated verification suite for DriveCockpit & EcoSport Cockpit variants:
 * - Offline Co-Pilot NLU & Romanized Nepali/English voice intents
 * - LocalMediaIndex folder-aware & phonetic fuzzy matching
 * - ELM327 v1.5 Bluetooth/Wi-Fi OBD-II parser, gear estimator, DTC scanner, live TCP mock
 * - Architecture invariants for both EcoSport and General publishable variants
 */
public class VerifyHeadUnit {
    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            System.out.println("PASS: " + name);
        } else {
            failed++;
            System.out.println("FAIL: " + name + " -> " + detail);
        }
    }

    static String stepInfo(CoPilotBrain.BrainDecision d) {
        if (d.steps.isEmpty()) return "empty spoken=[" + d.spokenReply + "]";
        return d.steps.get(0).type + ":" + d.steps.get(0).payload;
    }

    public static void main(String[] args) throws Exception {
        final String root = Files.isDirectory(Paths.get("/home/dahal/EcoSportHeadUnit"))
                ? "/home/dahal/EcoSportHeadUnit"
                : Paths.get(".").toAbsolutePath().normalize().toString();
        final String shared = root + "/cockpit/src/shared/com/drivecockpit";

        CoPilotBrain brain = new CoPilotBrain();
        CoPilotBrain.CarContext ctx = new CoPilotBrain.CarContext();
        ctx.speedKmh = 42f;
        ctx.socTempC = 58f;
        ctx.networkOnline = true;
        ctx.localAudioCount = 257;
        ctx.localVideoCount = 439;

        CoPilotBrain.BrainDecision d;

        // 1. Core & conversational
        d = brain.process("what is the time", ctx);
        check("01_time", d.spokenReply.startsWith("It is "), d.spokenReply);
        d = brain.process("what is the date today", ctx);
        check("02_date", d.spokenReply.startsWith("Today is "), d.spokenReply);
        d = brain.process("how hot is the processor", ctx);
        check("03_soc_temp", d.spokenReply.contains("58"), d.spokenReply);

        // 2. Full sentences & wake word stripping
        d = brain.process("Jarvis open maps please", ctx);
        check("04_jarvis_open_maps", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OPEN_MAPS, stepInfo(d));
        d = brain.process("car open maps", ctx);
        check("04b_single_word_car_open_maps", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OPEN_MAPS, stepInfo(d));
        d = brain.process("car play", ctx);
        check("04c_carplay_preserved", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OPEN_CARPLAY, stepInfo(d));

        d = brain.process("Jarvis unmute the audio", ctx);
        check("05_unmute_clean", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.UNMUTE, stepInfo(d));
        d = brain.process("on mute", ctx);
        check("05b_asr_on_mute_to_unmute", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.UNMUTE, stepInfo(d));
        d = brain.process("full volume", ctx);
        check("05c_full_volume", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_HIGH, stepInfo(d));
        d = brain.process("high volume", ctx);
        check("05d_high_volume", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_HIGH, stepInfo(d));
        d = brain.process("low volume", ctx);
        check("05e_low_volume", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_LOW, stepInfo(d));

        d = brain.process("can you do radio", ctx);
        check("06_can_you_do_radio", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OPEN_RADIO, stepInfo(d));
        d = brain.process("can you play fm radio for me", ctx);
        check("07_can_you_play_fm", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OPEN_RADIO, stepInfo(d));
        d = brain.process("make it louder please", ctx);
        check("08_louder_sentence", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_UP, stepInfo(d));
        d = brain.process("could you lower the sound", ctx);
        check("09_lower_sound", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_DOWN, stepInfo(d));
        d = brain.process("newt", ctx);
        check("10_asr_newt_to_mute", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.MUTE, stepInfo(d));

        // 3. Romanized Nepali-English car commands
        d = brain.process("awaj badau", ctx);
        check("11_nepali_awaj_badau", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_UP, stepInfo(d));
        d = brain.process("volume kam", ctx);
        check("12_nepali_volume_kam", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.VOL_DOWN, stepInfo(d));
        d = brain.process("geet bajau", ctx);
        check("13_nepali_geet_bajau", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_RANDOM_MUSIC, stepInfo(d));
        d = brain.process("arko bajau", ctx);
        check("14_nepali_arko_bajau", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.NEXT, stepInfo(d));
        d = brain.process("banda gara", ctx);
        check("15_nepali_banda_gara", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PAUSE, stepInfo(d));

        // 4. Online & offline media requests
        d = brain.process("open youtube and search for nepalese songs", ctx);
        check("16_yt_search_nepali", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_YOUTUBE && d.steps.get(0).payload.equals("nepali songs"), stepInfo(d));
        d = brain.process("search Sajjan Raj Vaidya on YouTube", ctx);
        check("17_yt_artist_on_yt", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_YOUTUBE && d.steps.get(0).payload.contains("sajjan"), stepInfo(d));
        d = brain.process("open music and play When December Ends", ctx);
        check("18_compound_local_song", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_LOCAL_MUSIC && d.steps.get(0).payload.contains("december"), stepInfo(d));
        d = brain.process("can you play some nepali songs", ctx);
        check("19_play_nepali_category", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_LOCAL_MUSIC && d.steps.get(0).payload.contains("nepali"), stepInfo(d));
        d = brain.process("play lok dohori", ctx);
        check("20_play_dohori", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_LOCAL_MUSIC && d.steps.get(0).payload.contains("dohori"), stepInfo(d));
        d = brain.process("play peaceful bhajan", ctx);
        check("21_play_bhajan", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_LOCAL_MUSIC && d.steps.get(0).payload.contains("bhajan"), stepInfo(d));
        d = brain.process("play random video", ctx);
        check("22_random_video", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_RANDOM_VIDEO, stepInfo(d));

        // 5. System & multi-turn follow-up
        d = brain.process("turn on bluetooth", ctx);
        check("23_bt_on", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.BT_ON, stepInfo(d));
        d = brain.process("free memory", ctx);
        check("24_free_memory", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.CLEAN_RAM, stepInfo(d));
        d = brain.process("navigate to New Road", ctx);
        check("25_nav_new_road", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.NAVIGATE_TO && d.steps.get(0).payload.contains("new road"), stepInfo(d));
        d = brain.process("play a song", ctx);
        check("26_ask_song_followup", d.keepListeningFollowup && brain.getPendingState() == CoPilotBrain.PendingState.ASK_SONG_NAME, d.spokenReply);
        d = brain.process("Chitthi Bhitra", ctx);
        check("27_followup_song_answer", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.PLAY_LOCAL_MUSIC && d.steps.get(0).payload.contains("chitthi"), stepInfo(d));
        d = brain.process("random background cabin talk about dinner", ctx);
        check("28_miss_silenced", d.steps.isEmpty() && d.spokenReply.isEmpty(), d.spokenReply);

        // 6. LocalMediaIndex matching
        List<LocalMediaIndex.MediaItem> lib = Arrays.asList(
                new LocalMediaIndex.MediaItem("Nira", "Kali Prasad Baskota", null, "/storage/4C78-6751/04_Audio_Nepali/Nira_-_Kali_Prasad_Baskota.mp3", false),
                new LocalMediaIndex.MediaItem("Chitthi Bhitra", "Sajjan Raj Vaidya", null, "/storage/4C78-6751/04_Audio_Nepali/Sajjan_Raj_Vaidya_-_Chitthi_Bhitra.mp3", false),
                new LocalMediaIndex.MediaItem("Achyutam Keshavam", "", null, "/storage/4C78-6751/07_Audio_Peaceful_Bhajans/Achyutam_Keshavam.mp3", false),
                new LocalMediaIndex.MediaItem("Salaijo", "Pashupati Sharma", null, "/storage/4C78-6751/14_Nepali_Lok_Dohori_And_Folk/Salaijo.mp3", false),
                new LocalMediaIndex.MediaItem("Tum Hi Ho", "Arijit Singh", null, "/storage/4C78-6751/05_Audio_Hindi/Tum_Hi_Ho.mp3", false),
                new LocalMediaIndex.MediaItem("When December Ends", "", null, "/storage/emulated/0/Music/When_December_Ends.ogg", false)
        );
        check("29_media_folder_nepali", LocalMediaIndex.findBest(lib, "nepali song").item.filePath.contains("Nepali"), "mismatch");
        check("30_media_folder_bhajan", LocalMediaIndex.findBest(lib, "bhajan").item.filePath.contains("Bhajans"), "mismatch");
        check("31_media_folder_dohori", LocalMediaIndex.findBest(lib, "lok dohori").item.filePath.contains("Dohori"), "mismatch");
        check("32_media_folder_hindi", LocalMediaIndex.findBest(lib, "hindi music").item.filePath.contains("Hindi"), "mismatch");
        check("33_media_phonetic_nira", LocalMediaIndex.findBest(lib, "neera kali prashad").item.title.equals("Nira"), "mismatch");
        check("34_media_phonetic_chitthi", LocalMediaIndex.findBest(lib, "chitti bitra").item.title.equals("Chitthi Bhitra"), "mismatch");

        // 7. OBD-II ELM327 v1.5 unit tests
        check("35_obd_mode_labels",
                "Disabled".equals(ObdClient.modeLabel(ObdClient.MODE_DISABLED))
                        && ObdClient.modeLabel(ObdClient.MODE_BLUETOOTH).contains("v1.5")
                        && ObdClient.modeLabel(ObdClient.MODE_WIFI_TCP).contains("Wi-Fi"),
                "bad mode labels");
        check("36_obd_name_detection",
                ObdClient.isLikelyObdName("OBDII")
                        && ObdClient.isLikelyObdName("ELM327 v1.5")
                        && ObdClient.isLikelyObdName("Vgate iCar Pro")
                        && ObdClient.isLikelyObdName("KONNWEI")
                        && !ObdClient.isLikelyObdName("JBL Flip 5")
                        && !ObdClient.isLikelyObdName("My iPhone"),
                "bad OBD name detection");

        int[] parsedRpm = ObdClient.parsePidBytes("SEARCHING...\rBUS INIT: OK\r41 0C 1F 40", 0x41, 0x0C);
        check("37_obd_parse_searching_rpm", parsedRpm != null && parsedRpm.length == 2 && (((parsedRpm[0] * 256) + parsedRpm[1]) / 4) == 2000,
                Arrays.toString(parsedRpm));
        check("38_obd_reject_no_data", ObdClient.parsePidBytes("NO DATA", 0x41, 0x0C) == null, "should be null");
        check("39_obd_reject_can_error", ObdClient.parsePidBytes("CAN ERROR", 0x41, 0x0C) == null, "should be null");
        check("40_obd_reject_question", ObdClient.parsePidBytes("?", 0x41, 0x2F) == null, "should be null");
        check("41_obd_parse_voltage", Math.abs(ObdClient.parseVoltage("14.3V") - 14.3f) < 0.01f
                && ObdClient.parseVoltage("99.9V") == null, "bad voltage parser");

        List<String> dtcs = ObdClient.parseDtcs("SEARCHING...\r43 01 33 43 02 00 00");
        check("42_obd_parse_dtcs", dtcs.size() == 2 && "P0133".equals(dtcs.get(0)) && "C0302".equals(dtcs.get(1)), dtcs.toString());

        check("43_gear_manual_5_n", "N".equals(ObdClient.estimateManualGear(800, 0)), ObdClient.estimateManualGear(800, 0));
        check("44_gear_manual_5_1st", "1".equals(ObdClient.estimateManualGear(2400, 20)), ObdClient.estimateManualGear(2400, 20));
        check("45_gear_manual_5_3rd", "3".equals(ObdClient.estimateManualGear(2500, 50)), ObdClient.estimateManualGear(2500, 50));
        check("46_gear_manual_5_5th", "5".equals(ObdClient.estimateManualGear(2200, 85)), ObdClient.estimateManualGear(2200, 85));
        check("47_gear_manual_6_6th", "6".equals(ObdClient.estimateGear(2100, 100, VehicleProfile.TRANS_MANUAL_6)), "expected 6");
        check("48_gear_auto_p_d",
                "P".equals(ObdClient.estimateGear(0, 0, VehicleProfile.TRANS_AUTO))
                        && "P/N".equals(ObdClient.estimateGear(800, 0, VehicleProfile.TRANS_AUTO))
                        && "D".equals(ObdClient.estimateGear(2000, 50, VehicleProfile.TRANS_AUTO)),
                "auto gear mismatch");

        // 8. End-to-end localhost ELM327 v1.5 TCP handshake + DTC scan/clear test
        try (java.net.ServerSocket ss = new java.net.ServerSocket(0)) {
            int port = ss.getLocalPort();
            final boolean[] dtcCleared = {false};
            Thread srv = new Thread(() -> {
                try (java.net.Socket s = ss.accept()) {
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()));
                    java.io.OutputStream out = s.getOutputStream();
                    StringBuilder cur = new StringBuilder();
                    int ch;
                    while ((ch = br.read()) != -1) {
                        if (ch == '\r') {
                            String c = cur.toString().trim().toUpperCase();
                            cur.setLength(0);
                            String rep = "OK";
                            if ("ATZ".equals(c)) rep = "ELM327 v1.5";
                            else if ("ATDP".equals(c)) rep = "AUTO, ISO 15765-4 (CAN 11/500)";
                            else if ("0100".equals(c)) rep = "4100BE1FA813";
                            else if ("010C".equals(c)) rep = "410C1F40"; // 2000 RPM
                            else if ("010D".equals(c)) rep = "410D32";   // 50 km/h
                            else if ("0111".equals(c)) rep = "411140";
                            else if ("0105".equals(c)) rep = "410582";   // 90C
                            else if ("ATRV".equals(c)) rep = "14.2V";
                            else if ("0104".equals(c)) rep = "410455";
                            else if ("010F".equals(c)) rep = "410F41";
                            else if ("012F".equals(c)) rep = "412FB4";
                            else if ("03".equals(c)) rep = dtcCleared[0] ? "NO DATA" : "430133000000";
                            else if ("04".equals(c)) { dtcCleared[0] = true; rep = "44"; }
                            out.write((rep + "\r\r>").getBytes());
                            out.flush();
                        } else if (ch != '\n') {
                            cur.append((char) ch);
                        }
                    }
                } catch (Throwable ignored) {}
            });
            srv.setDaemon(true);
            srv.start();

            ObdClient client = new ObdClient();
            client.setTransmissionMode(VehicleProfile.TRANS_MANUAL_5);
            client.connectTcp("127.0.0.1", port);
            for (int t = 0; t < 40 && (client.data.rpm < 0 || client.data.coolantC < 0); t++) Thread.sleep(100);
            client.requestReadDtcs();
            for (int t = 0; t < 50 && client.data.dtcCodes.isEmpty(); t++) Thread.sleep(100);
            boolean readOk = client.data.connected && client.data.rpm == 2000 && client.data.ecuSpeedKmh == 50
                    && "4".equals(client.data.estimatedGear) && client.data.coolantC == 90
                    && Math.abs(client.data.batteryV - 14.2f) < 0.05f
                    && client.data.adapterVersion.contains("v1.5")
                    && client.data.protocolName.contains("ISO 15765-4")
                    && client.data.dtcCodes.contains("P0133");
            client.requestClearDtcs();
            for (int t = 0; t < 50 && (!dtcCleared[0] || !client.data.dtcCodes.isEmpty()); t++) Thread.sleep(100);
            boolean clearOk = dtcCleared[0] && client.data.dtcCodes.isEmpty();
            client.setMode(ObdClient.MODE_DISABLED);
            boolean disableOk = !client.isEnabled() && !client.data.connected && "OBD Disabled".equals(client.data.status);
            check("49_live_elm327_v15_handshake_and_dtc", readOk && clearOk && disableOk,
                    "readOk=" + readOk + " clearOk=" + clearOk + " disableOk=" + disableOk
                            + " ver=" + client.data.adapterVersion + " proto=" + client.data.protocolName + " dtc=" + client.data.dtcCodes);
        }

        // 9. Source & Two-Variant Architecture Checks
        String obdSrc = Files.readString(Paths.get(shared + "/obd/ObdClient.java"));
        check("50_obd_3stage_rfcomm_fallback", obdSrc.contains("createInsecureRfcommSocketToServiceRecord")
                && obdSrc.contains("createRfcommSocket") && obdSrc.contains("ATAT1"), "Missing 3-stage RFCOMM");

        String vce = Files.readString(Paths.get(shared + "/voice/VoiceCommandEngine.java"));
        check("51_hybrid_cmd_grammar_plus_open_fallback", vce.contains("VOSK_CMD_GRAMMAR") && vce.contains("runVoskOpenPass") && vce.contains("PRE_ROLL_SAMPLES"), "Missing hybrid grammar");

        String vas = Files.readString(Paths.get(shared + "/voice/VoiceAssistantService.java"));
        check("52_tts_echo_guard_and_fgs_safe", !vas.contains("import android.bluetooth.BluetoothAdapter")
                && vas.contains("ACTION_BLUETOOTH_SETTINGS") && vas.contains("FOREGROUND_SERVICE_TYPE_MICROPHONE"), "Missing BT/FGS guard");

        String ma = Files.readString(Paths.get(shared + "/MainActivity.java"));
        check("53_main_obd_toggle_and_fallback_icons", ma.contains("getIconOrFallback") && ma.contains("OBD-II Telemetry")
                && ma.contains("WIFI_VGATE_HOST") && ma.contains("ALLOW_VEHICLE_CUSTOMIZATION"), "Missing UI hooks");

        String ecoMan = Files.readString(Paths.get(root + "/cockpit/variants/ecosport/AndroidManifest.xml"));
        String genMan = Files.readString(Paths.get(root + "/cockpit/variants/general/AndroidManifest.xml"));
        String ecoCfg = Files.readString(Paths.get(root + "/cockpit/variants/ecosport/src/com/drivecockpit/config/VariantConfig.java"));
        String genCfg = Files.readString(Paths.get(root + "/cockpit/variants/general/src/com/drivecockpit/config/VariantConfig.java"));
        check("54_variant_ecosport_config", ecoMan.contains("targetSdkVersion=\"28\"") && ecoCfg.contains("IS_FLYAUDIO_HARDWARE = true"), "Bad EcoSport config");
        check("55_variant_general_publishable", genMan.contains("targetSdkVersion=\"34\"")
                && genMan.contains("BLUETOOTH_CONNECT")
                && genMan.contains("FOREGROUND_SERVICE_MICROPHONE")
                && genCfg.contains("IS_FLYAUDIO_HARDWARE = false")
                && genCfg.contains("ALLOW_VEHICLE_CUSTOMIZATION = true")
                && !genCfg.toLowerCase().contains("ecosport"), "Bad General config");

        String ino = Files.readString(Paths.get(root + "/esp32_obd2/ecosport_esp32_obd2.ino"));
        check("56_esp32_firmware_and_guide", ino.contains("twai_driver_install") && ino.contains("esp_deep_sleep_start")
                && Files.exists(Paths.get(root + "/esp32_obd2/BUILD_GUIDE.md")), "Missing ESP32 files");
        check("57_obd_setup_guide_exists", Files.exists(Paths.get(root + "/docs/OBD2_SETUP_GUIDE.md")), "Missing OBD2_SETUP_GUIDE.md");

        // 10. OBD Alert Danger Engine & Voice Diagnostics Q&A Tests
        ObdClient.ObdData healthy = new ObdClient.ObdData();
        healthy.connected = true;
        healthy.rpm = 2100;
        healthy.ecuSpeedKmh = 55;
        healthy.coolantC = 90;
        healthy.batteryV = 14.2f;
        healthy.fuelLevelPct = 60;
        check("58_alert_nominal", ObdAlertEngine.highest(healthy, VehicleProfile.TRANS_AUTO).severity == ObdAlertEngine.Severity.NOMINAL, "expected nominal");

        ObdClient.ObdData warnFuel = new ObdClient.ObdData();
        warnFuel.connected = true;
        warnFuel.coolantC = 92;
        warnFuel.batteryV = 14.0f;
        warnFuel.fuelLevelPct = 10;
        check("59_alert_warn_low_fuel", ObdAlertEngine.highest(warnFuel, VehicleProfile.TRANS_AUTO).severity == ObdAlertEngine.Severity.WARN, "expected warn");

        ObdClient.ObdData critHeat = new ObdClient.ObdData();
        critHeat.connected = true;
        critHeat.coolantC = 111;
        critHeat.batteryV = 14.0f;
        critHeat.fuelLevelPct = 40;
        ObdAlertEngine.Alert heatAlert = ObdAlertEngine.highest(critHeat, VehicleProfile.TRANS_AUTO);
        check("60_alert_critical_overheat", heatAlert.severity == ObdAlertEngine.Severity.CRITICAL && heatAlert.title.contains("111"), heatAlert.title);

        ObdClient.ObdData critDtc = new ObdClient.ObdData();
        critDtc.connected = true;
        critDtc.coolantC = 90;
        critDtc.batteryV = 14.0f;
        critDtc.dtcCodes = Arrays.asList("P0301");
        check("61_alert_critical_misfire_dtc", ObdAlertEngine.highest(critDtc, VehicleProfile.TRANS_AUTO).severity == ObdAlertEngine.Severity.CRITICAL, "expected critical misfire");

        check("62_health_summary_text", ObdAlertEngine.summarizeHealth(healthy, VehicleProfile.TRANS_MANUAL_5).contains("healthy"), ObdAlertEngine.summarizeHealth(healthy, VehicleProfile.TRANS_MANUAL_5));

        ctx.obdConnected = true;
        ctx.obdRpm = 2400;
        ctx.obdCoolantC = 91;
        ctx.obdBatteryV = 14.1f;
        ctx.obdFuelPct = 44;
        ctx.obdGear = "3";
        ctx.obdHealthSummary = "All engine systems look healthy.";
        ctx.hasGpsFix = true;
        ctx.headingCardinal = "NE";
        ctx.altitudeM = 1350;

        d = brain.process("check my cool ant temperature", ctx);
        check("63_fuzzy_coolant_qa", d.spokenReply.contains("91"), d.spokenReply);
        d = brain.process("what is my bat try voltage", ctx);
        check("64_fuzzy_battery_qa", d.spokenReply.contains("14.1"), d.spokenReply);
        d = brain.process("how much petrol is left", ctx);
        check("65_fuel_petrol_qa", d.spokenReply.contains("44"), d.spokenReply);
        d = brain.process("turn on ob d", ctx);
        check("66_fuzzy_obd_enable", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OBD_ENABLE, stepInfo(d));
        d = brain.process("start obd demo", ctx);
        check("67_voice_obd_demo", d.steps.size() == 1 && d.steps.get(0).type == CoPilotBrain.IntentType.OBD_DEMO, stepInfo(d));
        d = brain.process("where am i", ctx);
        check("68_voice_where_am_i", d.spokenReply.contains("1350") && d.spokenReply.contains("NE"), d.spokenReply);

        ObdClient demoClient = new ObdClient();
        demoClient.startDemoSimulation();
        Thread.sleep(280);
        boolean demoOk = demoClient.isDemoRunning() && demoClient.data.connected && demoClient.data.rpm >= 700;
        demoClient.stopDemoSimulation();
        demoClient.disconnect();
        check("69_obd_demo_simulator_live", demoOk, "rpm=" + demoClient.data.rpm);

        check("70_voice_sensitivity_labels",
                "Noisy Cabin".equals(VoiceCommandEngine.sensitivityLabel(VoiceCommandEngine.SENS_LOW))
                        && "Balanced".equals(VoiceCommandEngine.sensitivityLabel(VoiceCommandEngine.SENS_BALANCED))
                        && "Quiet / High".equals(VoiceCommandEngine.sensitivityLabel(VoiceCommandEngine.SENS_SENSITIVE)),
                "bad sensitivity labels");

        // 11. Driver-First Reliability, DTC Dictionary, Boot Persistence & Projection Tests
        check("71_dtc_dictionary_plain_english",
                ObdDtcDictionary.describe("P0133").contains("O2 Sensor")
                        && ObdDtcDictionary.describe("P0301").contains("Cylinder 1")
                        && ObdDtcDictionary.describe("P0420").contains("Catalytic")
                        && ObdDtcDictionary.describe("U0100").contains("ECU")
                        && ObdDtcDictionary.describe("C9999").contains("Chassis"),
                ObdDtcDictionary.describe("P0133"));

        check("72_voice_never_sticks_listening",
                vce.contains("SILENT_TIMEOUT_MS") && vce.contains("HARD_LISTEN_CAP_MS") && vce.contains("listenWatchdog"),
                "Missing listening timeout/watchdog");

        String ttsSrc = Files.readString(Paths.get(shared + "/voice/OfflineTtsEngine.java"));
        check("73_tts_default_brief_sweet_female",
                ttsSrc.contains("speakMode = MODE_BRIEF") && ttsSrc.contains("female") && ttsSrc.contains("1.10f"),
                "Missing brief/female TTS default");

        check("74_boot_receiver_both_manifests",
                ecoMan.contains("RECEIVE_BOOT_COMPLETED") && ecoMan.contains("BootReceiver")
                        && ecoMan.contains("QUICKBOOT_POWERON")
                        && genMan.contains("RECEIVE_BOOT_COMPLETED") && genMan.contains("BootReceiver")
                        && genMan.contains("QUICKBOOT_POWERON"),
                "Missing BootReceiver/QuickBoot");

        String appsSrc = Files.readString(Paths.get(shared + "/system/AppsLauncherHelper.java"));
        check("75_universal_carplay_android_auto",
                appsSrc.contains("com.zjinnova.zlink") && appsSrc.contains("cn.manstep.phonemirrorBox")
                        && appsSrc.contains("gb.xxy.hr") && appsSrc.contains("com.carletter.car"),
                "Missing universal projection detection");

        check("76_setup_takeover_wizard",
                ma.contains("showSetupWizardDialog") && ma.contains("ACTION_HOME_SETTINGS")
                        && ma.contains("ACTION_MANAGE_OVERLAY_PERMISSION")
                        && ma.contains("ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"),
                "Missing Setup Wizard takeover checklist");

        check("77_extra_obd_pids",
                obdSrc.contains("010E") && obdSrc.contains("0110") && obdSrc.contains("0133")
                        && obdSrc.contains("0106") && obdSrc.contains("0107") && obdSrc.contains("015C"),
                "Missing extra OBD-II PIDs");

        check("78_porsche_sport_detail_and_critical_popup",
                ma.contains("tvProTabSport") && ma.contains("tvProTabDetail")
                        && ma.contains("criticalAlertBanner") && ma.contains("playCriticalDoubleChime")
                        && ma.contains("homeObdCockpitView") && ma.contains("homeShortcutsContainer")
                        && ma.contains("6000L"),
                "Missing Sport/Detail, critical popup, Home auto-swap cockpit, or 6s CarPlay delay");

        String clSrc = Files.readString(Paths.get(shared + "/ui/ObdLiveClusterView.java"));
        check("79_cluster_3dial_idle_throttle",
                clSrc.contains("drawTachHeroDial") && clSrc.contains("drawSpeedDial")
                        && clSrc.contains("drawAuxDial") && clSrc.contains("slowTick"),
                "Missing 3-dial cluster or idle throttle");

        String hcSrc = Files.readString(Paths.get(shared + "/ui/HomeObdCockpitView.java"));
        check("80_home_obd_cockpit_auto_swap",
                hcSrc.contains("drawHeroTachSpeedDial") && hcSrc.contains("drawMiniDial")
                        && hcSrc.contains("slowTick")
                        && !ma.contains("tvHomeObdStrip"),
                "Missing Home OBD cockpit view or stale Home strip");

        String buildSrc = Files.readString(Paths.get(root + "/cockpit/build.sh"));
        check("81_bundled_voice_model_and_16kb_build",
                vce.contains("BUNDLED_MODEL_ASSET")
                        && vce.contains("ensureBundledModelExtracted")
                        && vce.contains("isValidModelDir")
                        && buildSrc.contains("voice-model.zip")
                        && buildSrc.contains("zipalign\" -P 16"),
                "Missing bundled voice model extraction or 16KB zipalign in build.sh");

        check("82_mute_deferred_until_after_tts",
                vas.contains("deferredMuteSteps")
                        && vas.contains("step.type == CoPilotBrain.IntentType.MUTE"),
                "MUTE should run after spoken reply finishes");

        check("83_mic_permission_guard_and_resume_after_grant",
                vce.contains("hasRecordPermission()")
                        && vce.contains("ensureListening()")
                        && vas.contains("voiceEngine.ensureListening()")
                        && ma.contains("hasAllRuntimePermissions()"),
                "Missing RECORD_AUDIO guard or post-grant voice resume");

        String logSrc = Files.readString(Paths.get(shared + "/system/CockpitLogger.java"));
        check("84_persistent_reboot_proof_logger",
                logSrc.contains("setDefaultUncaughtExceptionHandler")
                        && logSrc.contains("getExternalFilesDir(\"logs\")")
                        && logSrc.contains("rotateLocked")
                        && ma.contains("CockpitLogger.init(")
                        && vas.contains("CockpitLogger.init("),
                "Missing reboot-proof rotating logger or crash handler");

        NepaliDate.BsDate bs2026 = NepaliDate.fromAd(2026, 12, 26);
        NepaliDate.BsDate bs2024 = NepaliDate.fromAd(2024, 4, 13);
        check("85_nepali_bs_date_converter",
                bs2026 != null && bs2026.year == 2083 && bs2026.month == 9 && bs2026.day == 11
                        && bs2024 != null && bs2024.year == 2081 && bs2024.month == 1 && bs2024.day == 1,
                "BS date mismatch: 2026-12-26=" + (bs2026 != null ? bs2026.formatUpper() : "null"));

        String gamesSrc = Files.readString(Paths.get(shared + "/ui/CockpitGamesDialog.java"));
        check("86_cockpit_games_parked_lock",
                gamesSrc.contains("getSpeedKmh() >= 3.0f")
                        && gamesSrc.contains("Theme_Black_NoTitleBar_Fullscreen")
                        && gamesSrc.contains("showFlappy")
                        && gamesSrc.contains("showTicTacToe")
                        && gamesSrc.contains("show2048")
                        && gamesSrc.contains("showReaction")
                        && gamesSrc.contains("ToneGenerator")
                        && !gamesSrc.contains("showQuiz")
                        && ma.contains("__GAMES__"),
                "Missing full-screen lean parked Games hub (Flappy/TTT/2048/Reaction + SFX)");

        check("87_tts_setup_check",
                ma.contains("hasTtsEngineInstalled()") && ma.contains("TTS_SETTINGS")
                        && vas.contains("speakAloud("),
                "Missing TTS setup check or speakAloud helper");

        String ttsSrc2 = Files.readString(Paths.get(shared + "/voice/OfflineTtsEngine.java"));
        check("88_brief_mode_uses_piper_clips",
                ttsSrc2.contains("normClipKey(fullText)")
                        && ttsSrc2.contains("Piper OGG:")
                        && ttsSrc2.contains("System TTS:"),
                "MODE_BRIEF should fall back to fullText cached Piper OGG clip");

        CoPilotBrain.BrainDecision dt1 = brain.process("the time", ctx);
        CoPilotBrain.BrainDecision dt2 = brain.process("nepali date", ctx);
        check("89_voice_the_time_and_nepali_date",
                !dt1.briefReply.isEmpty() && !dt1.briefReply.contains("Didn't catch")
                        && dt2.briefReply.contains("BS"),
                "Missing 'the time' or 'nepali date' voice intent");

        check("90_mic_auto_calibration",
                vce.contains("calibrateNoiseFloor")
                        && vce.contains("customThresholdDb")
                        && vas.contains("autoCalibrateMic")
                        && ma.contains("Calibrate External Mic"),
                "Missing auto mic noise-floor calibration");

        check("91_universal_tts_store_link_and_games_polish",
                ma.contains("com.google.android.tts")
                        && gamesSrc.contains("highlightWinLine")
                        && gamesSrc.contains("undo()")
                        && gamesSrc.contains("performHapticFeedback"),
                "Missing direct Google TTS Play Store link or Games polish (win highlight / undo / haptics)");

        System.out.println("SUMMARY: " + passed + "/" + (passed + failed) + " passed");
        if (failed > 0) System.exit(1);
    }
}
