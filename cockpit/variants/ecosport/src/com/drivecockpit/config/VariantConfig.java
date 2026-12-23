package com.drivecockpit.config;

/**
 * Compile-time configuration for the personalized Ford EcoSport (Manual) head-unit variant.
 */
public final class VariantConfig {
    public static final String VARIANT_ID = "ecosport";
    public static final String APP_DISPLAY_NAME = "EcoSport Cockpit";
    public static final String ASSISTANT_NAME = "EcoSport Co-Pilot";
    public static final String DEFAULT_VEHICLE_NAME = "FORD  ECOSPORT";
    public static final String NOTIFICATION_CHANNEL_ID = "ecosport_copilot_voice";
    public static final String PREFS_UI = "ecosport_ui";
    public static final String PREFS_TELEMETRY = "ecosport_telemetry";
    public static final String PREFS_APP_ORDER = "ecosport_app_order";
    public static final String TRIPS_DB_NAME = "ecosport_trips.db";
    public static final String VOICE_MODEL_ALT_DIR = "/sdcard/EcoSportVoice/model";

    /** True on the FlyAudio/RK3326 EcoSport head unit (enables BSP binder calls & FlyAudio app defaults). */
    public static final boolean IS_FLYAUDIO_HARDWARE = true;
    /** Default transmission profile: 5-speed manual EcoSport. */
    public static final int DEFAULT_TRANSMISSION = VehicleProfile.TRANS_MANUAL_5;
    /** Default accent theme preset. */
    public static final int DEFAULT_ACCENT_PRESET = VehicleProfile.ACCENT_BRONZE;
    /** Default OBD-II mode: disabled until user enables it (avoids BLINK_8800 BT conflicts by default). */
    public static final int DEFAULT_OBD_MODE = 0;
    /** Show vehicle customization controls inside Settings. */
    public static final boolean ALLOW_VEHICLE_CUSTOMIZATION = false;
    /** Extra wake label shown in UI hints. */
    public static final String WAKE_HINT_PRIMARY = "Say Car / Hey Car";
    public static final String WAKE_GUIDE_LINE = "Wake phrases:  \"Car\"   •   \"Ford\"   •   \"Hey Car\"   •   \"Hey Ford\" (works over Maps/Music/Radio):";

    private VariantConfig() {}
}
