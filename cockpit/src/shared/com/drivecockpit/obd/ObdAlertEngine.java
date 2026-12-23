package com.drivecockpit.obd;

import com.drivecockpit.config.VehicleProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java automotive warning & danger-level classifier for live ELM327 OBD-II telemetry.
 * Produces prioritized NOMINAL / INFO / WARN / CRITICAL alerts for both visual UI banners
 * and cooldown-gated proactive voice Co-Pilot announcements.
 */
public final class ObdAlertEngine {
    public enum Severity {
        NOMINAL(0),
        INFO(1),
        WARN(2),
        CRITICAL(3);

        public final int rank;
        Severity(int rank) { this.rank = rank; }
    }

    public static final class Alert {
        public final String code;
        public final Severity severity;
        public final String title;
        public final String advice;
        public final String spoken;

        public Alert(String code, Severity severity, String title, String advice, String spoken) {
            this.code = code;
            this.severity = severity;
            this.title = title;
            this.advice = advice;
            this.spoken = spoken;
        }
    }

    private ObdAlertEngine() {}

    public static List<Alert> evaluate(ObdClient.ObdData d, int transmissionMode) {
        List<Alert> alerts = new ArrayList<>();
        if (d == null || !d.connected) return alerts;

        // 1. Coolant temperature (overheat protection)
        if (d.coolantC >= 108) {
            alerts.add(new Alert("ECT_CRIT", Severity.CRITICAL,
                    "OVERHEAT " + d.coolantC + "°C",
                    "Pull over safely & shut off engine",
                    "Critical warning. Engine coolant is overheating at " + d.coolantC + " degrees. Please pull over safely."));
        } else if (d.coolantC >= 103) {
            alerts.add(new Alert("ECT_WARN", Severity.WARN,
                    "HOT ENGINE " + d.coolantC + "°C",
                    "Reduce load & watch temperature",
                    "Caution. Engine temperature is running hot at " + d.coolantC + " degrees."));
        } else if (d.coolantC > -100 && d.coolantC < 65) {
            alerts.add(new Alert("ECT_COLD", Severity.INFO,
                    "WARMING UP " + d.coolantC + "°C",
                    "Avoid high RPM until warm",
                    ""));
        }

        // 2. Battery / alternator voltage
        if (d.batteryV > 0f && d.batteryV < 11.2f) {
            alerts.add(new Alert("VBAT_CRIT", Severity.CRITICAL,
                    String.format(Locale.ROOT, "BATTERY %.1fV", d.batteryV),
                    "Check alternator / charging immediately",
                    String.format(Locale.ROOT, "Critical warning. Battery voltage is very low at %.1f volts.", d.batteryV)));
        } else if (d.batteryV > 15.4f) {
            alerts.add(new Alert("VBAT_OVER", Severity.CRITICAL,
                    String.format(Locale.ROOT, "OVERCHARGE %.1fV", d.batteryV),
                    "Alternator regulator fault — stop soon",
                    String.format(Locale.ROOT, "Critical warning. Charging voltage is too high at %.1f volts.", d.batteryV)));
        } else if (d.batteryV > 0f && d.batteryV < 11.9f) {
            alerts.add(new Alert("VBAT_LOW", Severity.WARN,
                    String.format(Locale.ROOT, "LOW BATTERY %.1fV", d.batteryV),
                    "Turn off heavy loads if engine is off",
                    String.format(Locale.ROOT, "Heads up. Battery voltage is low at %.1f volts.", d.batteryV)));
        } else if (d.batteryV > 14.9f) {
            alerts.add(new Alert("VBAT_HIGH", Severity.WARN,
                    String.format(Locale.ROOT, "HIGH VOLTAGE %.1fV", d.batteryV),
                    "Monitor charging system",
                    String.format(Locale.ROOT, "Caution. Charging voltage is elevated at %.1f volts.", d.batteryV)));
        }

        // 3. Fuel level
        if (d.fuelLevelPct >= 0 && d.fuelLevelPct <= 6) {
            alerts.add(new Alert("FUEL_CRIT", Severity.CRITICAL,
                    "FUEL CRITICAL " + d.fuelLevelPct + "%",
                    "Refuel immediately",
                    "Critical warning. Fuel level is down to " + d.fuelLevelPct + " percent. Please refuel soon."));
        } else if (d.fuelLevelPct >= 0 && d.fuelLevelPct <= 12) {
            alerts.add(new Alert("FUEL_LOW", Severity.WARN,
                    "LOW FUEL " + d.fuelLevelPct + "%",
                    "Plan a fuel stop",
                    "Low fuel alert. You have " + d.fuelLevelPct + " percent fuel remaining."));
        }

        // 4. Diagnostic Trouble Codes (DTCs)
        List<String> dtcs = d.dtcCodes;
        if (dtcs != null && !dtcs.isEmpty()) {
            boolean criticalDtc = false;
            String first = dtcs.get(0);
            for (String code : dtcs) {
                if (isSevereDtc(code)) {
                    criticalDtc = true;
                    first = code;
                    break;
                }
            }
            if (criticalDtc) {
                String meaning = ObdDtcDictionary.describe(first);
                alerts.add(new Alert("DTC_CRIT_" + first, Severity.CRITICAL,
                        "ENGINE FAULT " + first,
                        meaning,
                        "Critical fault " + spellCode(first) + ". " + meaning + "."));
            } else {
                String meaning = ObdDtcDictionary.describe(first);
                alerts.add(new Alert("DTC_WARN_" + first, Severity.WARN,
                        "CHECK ENGINE (" + dtcs.size() + ") " + first,
                        meaning,
                        "Check engine code " + spellCode(first) + ". " + meaning + "."));
            }
        }

        // 5. High intake air temperature
        if (d.intakeAirC >= 62) {
            alerts.add(new Alert("IAT_WARN", Severity.WARN,
                    "HOT INTAKE " + d.intakeAirC + "°C",
                    "Heavy heat soak — expect less power",
                    ""));
        }

        // 6. Manual upshift advisory
        if (transmissionMode != VehicleProfile.TRANS_AUTO && d.rpm >= 3300 && d.ecuSpeedKmh >= 12) {
            alerts.add(new Alert("SHIFT_UP", Severity.INFO,
                    "SHIFT UP ▲",
                    "Upshift for smoother economy",
                    ""));
        }

        alerts.sort((a, b) -> Integer.compare(b.severity.rank, a.severity.rank));
        return alerts;
    }

    public static Alert highest(ObdClient.ObdData d, int transmissionMode) {
        List<Alert> list = evaluate(d, transmissionMode);
        if (list.isEmpty()) {
            return new Alert("OK", Severity.NOMINAL, "ALL SYSTEMS NOMINAL", "No active faults", "");
        }
        return list.get(0);
    }

    public static boolean isSevereDtc(String code) {
        if (code == null || code.length() < 4) return false;
        String c = code.toUpperCase(Locale.ROOT);
        return c.startsWith("P030") // cylinder misfires
                || c.startsWith("P0217") // coolant overtemp
                || c.startsWith("P0524") // low oil pressure
                || c.startsWith("P0562") // system voltage low
                || c.startsWith("P060"); // PCM internal fault
    }

    public static String summarizeHealth(ObdClient.ObdData d, int transmissionMode) {
        if (d == null || !d.connected) {
            return "OBD-II is not connected right now. Turn it on in Settings or say enable OBD demo to preview.";
        }
        Alert top = highest(d, transmissionMode);
        StringBuilder sb = new StringBuilder();
        if (top.severity == Severity.CRITICAL) {
            sb.append("Critical alert: ").append(top.title).append(". ").append(top.advice).append(". ");
        } else if (top.severity == Severity.WARN) {
            sb.append("Warning: ").append(top.title).append(". ");
        } else {
            sb.append("All engine systems look healthy. ");
        }
        if (d.coolantC > -100) sb.append("Coolant ").append(d.coolantC).append(" degrees. ");
        if (d.batteryV > 0f) sb.append(String.format(Locale.ROOT, "Battery %.1f volts. ", d.batteryV));
        if (d.fuelLevelPct >= 0) sb.append("Fuel ").append(d.fuelLevelPct).append(" percent. ");
        if (d.dtcCodes != null && !d.dtcCodes.isEmpty()) {
            String first = d.dtcCodes.get(0);
            sb.append(d.dtcCodes.size()).append(" fault code");
            if (d.dtcCodes.size() > 1) sb.append("s");
            sb.append(": ").append(ObdDtcDictionary.describe(first)).append(".");
        } else {
            sb.append("No fault codes.");
        }
        return sb.toString().trim();
    }

    private static String spellCode(String code) {
        if (code == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(code.charAt(i));
        }
        return sb.toString();
    }
}
