package com.drivecockpit.config;

/**
 * Compile-time configuration for the universal, publishable DriveCockpit Android car launcher.
 * Works on any aftermarket Android head unit or landscape tablet/phone with customizable vehicle profile.
 */
public final class VariantConfig {
    public static final String VARIANT_ID = "general";
    public static final String APP_DISPLAY_NAME = "DriveCockpit";
    public static final String ASSISTANT_NAME = "Drive Co-Pilot";
    public static final String DEFAULT_VEHICLE_NAME = "DRIVE  COCKPIT";
    public static final String NOTIFICATION_CHANNEL_ID = "drivecockpit_voice";
    public static final String PREFS_UI = "drivecockpit_ui";
    public static final String PREFS_TELEMETRY = "drivecockpit_telemetry";
    public static final String PREFS_APP_ORDER = "drivecockpit_app_order";
    public static final String TRIPS_DB_NAME = "drivecockpit_trips.db";
    public static final String VOICE_MODEL_ALT_DIR = "/sdcard/DriveCockpit/voice-model";

    /** False on generic Android head units (skips FlyAudio-specific Binder probes & vendor shortcuts). */
    public static final boolean IS_FLYAUDIO_HARDWARE = false;
    /** Default transmission profile: automatic (user can switch to Manual 5-spd / 6-spd in Settings). */
    public static final int DEFAULT_TRANSMISSION = VehicleProfile.TRANS_AUTO;
    /** Default accent theme preset: refined titanium silver for neutral vehicle pairing. */
    public static final int DEFAULT_ACCENT_PRESET = VehicleProfile.ACCENT_TITANIUM;
    /** Default OBD-II mode: disabled until user selects Bluetooth v1.5 or Wi-Fi adapter. */
    public static final int DEFAULT_OBD_MODE = 0;
    /** Expose vehicle name, transmission & accent customization in Settings. */
    public static final boolean ALLOW_VEHICLE_CUSTOMIZATION = true;
    /** Wake hints shown in UI. */
    public static final String WAKE_HINT_PRIMARY = "Say Car / Hey Car";
    public static final String WAKE_GUIDE_LINE = "Wake phrases:  \"Car\"   •   \"Hey Car\"   •   \"Okay Car\" (works over Maps/Music/Video):";

    private VariantConfig() {}
}
