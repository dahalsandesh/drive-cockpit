package com.drivecockpit.config;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Runtime-customizable vehicle profile & theme preset persisted in SharedPreferences.
 * Defaults come cleanly from each build flavor's {@link VariantConfig}.
 */
public final class VehicleProfile {
    public static final int TRANS_AUTO = 0;
    public static final int TRANS_MANUAL_5 = 1;
    public static final int TRANS_MANUAL_6 = 2;

    public static final int ACCENT_BRONZE = 0;
    public static final int ACCENT_TITANIUM = 1;
    public static final int ACCENT_SAGE = 2;
    public static final int ACCENT_SLATE = 3;

    private static final String KEY_NAME = "vehicle_display_name";
    private static final String KEY_TRANS = "vehicle_transmission";
    private static final String KEY_ACCENT = "ui_accent_preset";

    private final SharedPreferences prefs;

    public VehicleProfile(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(VariantConfig.PREFS_UI, Context.MODE_PRIVATE);
    }

    public String getVehicleName() {
        String raw = prefs.getString(KEY_NAME, VariantConfig.DEFAULT_VEHICLE_NAME);
        if (raw == null || raw.trim().isEmpty()) return VariantConfig.DEFAULT_VEHICLE_NAME;
        return raw.trim();
    }

    public void setVehicleName(String name) {
        String cleaned = (name == null || name.trim().isEmpty())
                ? VariantConfig.DEFAULT_VEHICLE_NAME : name.trim().toUpperCase();
        prefs.edit().putString(KEY_NAME, cleaned).apply();
    }

    public int getTransmission() {
        return prefs.getInt(KEY_TRANS, VariantConfig.DEFAULT_TRANSMISSION);
    }

    public void setTransmission(int mode) {
        if (mode < TRANS_AUTO || mode > TRANS_MANUAL_6) mode = VariantConfig.DEFAULT_TRANSMISSION;
        prefs.edit().putInt(KEY_TRANS, mode).apply();
    }

    public boolean isManual() {
        int t = getTransmission();
        return t == TRANS_MANUAL_5 || t == TRANS_MANUAL_6;
    }

    public String getTransmissionLabel() {
        switch (getTransmission()) {
            case TRANS_MANUAL_5: return "Manual (5-spd)";
            case TRANS_MANUAL_6: return "Manual (6-spd)";
            default: return "Automatic";
        }
    }

    public int getAccentPreset() {
        return prefs.getInt(KEY_ACCENT, VariantConfig.DEFAULT_ACCENT_PRESET);
    }

    public void setAccentPreset(int preset) {
        if (preset < ACCENT_BRONZE || preset > ACCENT_SLATE) preset = VariantConfig.DEFAULT_ACCENT_PRESET;
        prefs.edit().putInt(KEY_ACCENT, preset).apply();
    }

    public String getAccentLabel() {
        switch (getAccentPreset()) {
            case ACCENT_TITANIUM: return "Titanium Silver";
            case ACCENT_SAGE: return "Sage Green";
            case ACCENT_SLATE: return "Ocean Slate";
            default: return "Warm Bronze";
        }
    }

    public static int resolveAccentColor(int preset) {
        switch (preset) {
            case ACCENT_TITANIUM: return 0xFFB0B7C0;
            case ACCENT_SAGE: return 0xFF789E82;
            case ACCENT_SLATE: return 0xFF6B93B5;
            default: return 0xFF9E7456;
        }
    }
}
