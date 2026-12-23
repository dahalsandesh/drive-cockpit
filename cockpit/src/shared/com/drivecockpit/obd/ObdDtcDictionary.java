package com.drivecockpit.obd;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Instant offline OBD-II DTC fault-code dictionary (0 MB RAM overhead, zero LLM required).
 * Translates common P/C/B/U trouble codes into plain-English meanings for drivers.
 */
public final class ObdDtcDictionary {
    private static final Map<String, String> CODES = new HashMap<>();

    static {
        // Fuel & Air Metering
        CODES.put("P0100", "Mass Air Flow circuit fault");
        CODES.put("P0101", "Mass Air Flow sensor range/performance");
        CODES.put("P0106", "MAP / Barometric pressure sensor range");
        CODES.put("P0110", "Intake Air Temp circuit fault");
        CODES.put("P0113", "Intake Air Temp sensor high");
        CODES.put("P0115", "Coolant Temp sensor circuit fault");
        CODES.put("P0118", "Coolant Temp sensor high input");
        CODES.put("P0120", "Throttle Position sensor circuit fault");
        CODES.put("P0128", "Coolant thermostat stuck open (runs cold)");
        CODES.put("P0130", "O2 Sensor circuit fault (Bank 1 Sensor 1)");
        CODES.put("P0133", "O2 Sensor slow response (Bank 1 Sensor 1)");
        CODES.put("P0135", "O2 Sensor heater fault (Bank 1 Sensor 1)");
        CODES.put("P0136", "O2 Sensor circuit fault (Bank 1 Sensor 2)");
        CODES.put("P0171", "Fuel mixture too lean (check air leak)");
        CODES.put("P0172", "Fuel mixture too rich");
        CODES.put("P0191", "Fuel rail pressure sensor range");

        // Overheat & Ignition / Misfire
        CODES.put("P0217", "Engine coolant over-temperature condition");
        CODES.put("P0230", "Fuel pump primary circuit fault");
        CODES.put("P0300", "Random / multiple cylinder misfire");
        CODES.put("P0301", "Cylinder 1 misfire");
        CODES.put("P0302", "Cylinder 2 misfire");
        CODES.put("P0303", "Cylinder 3 misfire");
        CODES.put("P0304", "Cylinder 4 misfire");
        CODES.put("P0325", "Knock sensor circuit fault");
        CODES.put("P0335", "Crankshaft position sensor fault");
        CODES.put("P0340", "Camshaft position sensor fault");

        // Emissions / Exhaust / Catalyst
        CODES.put("P0401", "EGR flow insufficient");
        CODES.put("P0420", "Catalytic converter efficiency below threshold");
        CODES.put("P0442", "EVAP small leak (check fuel cap)");
        CODES.put("P0455", "EVAP large leak (fuel cap loose/off)");

        // Speed, Oil, Voltage, Idle
        CODES.put("P0500", "Vehicle speed sensor fault");
        CODES.put("P0505", "Idle air control system fault");
        CODES.put("P0524", "Engine oil pressure too low");
        CODES.put("P0562", "System voltage low (battery/alternator)");
        CODES.put("P0563", "System voltage high (overcharge)");

        // Computer / Transmission / ABS / Comm
        CODES.put("P0600", "ECU serial communication fault");
        CODES.put("P0606", "ECU internal processor fault");
        CODES.put("P0700", "Transmission control system fault");
        CODES.put("P0715", "Transmission input speed sensor fault");
        CODES.put("C0035", "Front left wheel speed (ABS) sensor");
        CODES.put("C0040", "Front right wheel speed (ABS) sensor");
        CODES.put("U0100", "Lost communication with Engine ECU");
        CODES.put("U0121", "Lost communication with ABS module");
        CODES.put("U0140", "Lost communication with Body Control Module");
    }

    private ObdDtcDictionary() {}

    public static String describe(String code) {
        if (code == null || code.trim().isEmpty()) return "Unknown code";
        String norm = code.trim().toUpperCase(Locale.ROOT);
        String desc = CODES.get(norm);
        if (desc != null) return desc;
        if (norm.startsWith("P03")) return "Ignition / misfire fault";
        if (norm.startsWith("P04")) return "Emissions / exhaust fault";
        if (norm.startsWith("P07")) return "Transmission fault";
        if (norm.startsWith("P")) return "Powertrain fault";
        if (norm.startsWith("C")) return "Chassis / ABS fault";
        if (norm.startsWith("B")) return "Body electrical fault";
        if (norm.startsWith("U")) return "CAN network communication fault";
        return "Diagnostic trouble code";
    }

    public static String formatWithMeaning(String code) {
        return code + " — " + describe(code);
    }
}
