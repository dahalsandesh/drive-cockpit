package com.drivecockpit;

import com.drivecockpit.R;
import com.drivecockpit.config.VariantConfig;
import com.drivecockpit.config.VehicleProfile;
import com.drivecockpit.data.NepaliDate;
import com.drivecockpit.data.TripStore;
import com.drivecockpit.media.LocalAudioPlayer;
import com.drivecockpit.media.MediaBridge;
import com.drivecockpit.obd.ObdAlertEngine;
import com.drivecockpit.obd.ObdClient;
import com.drivecockpit.obd.ObdDtcDictionary;
import com.drivecockpit.system.AppsLauncherHelper;
import com.drivecockpit.system.CockpitLogger;
import com.drivecockpit.system.HardwareBridge;
import com.drivecockpit.system.RearCameraController;
import com.drivecockpit.system.TelemetryEngine;
import com.drivecockpit.ui.CameraOverlayView;
import com.drivecockpit.ui.CarWorkspacePager;
import com.drivecockpit.ui.CockpitGamesDialog;
import com.drivecockpit.ui.CockpitTheme;
import com.drivecockpit.ui.DigitalLuxuryClockView;
import com.drivecockpit.ui.FallbackAppIconDrawable;
import com.drivecockpit.ui.GForceTiltView;
import com.drivecockpit.ui.HomeObdCockpitView;
import com.drivecockpit.ui.ObdLiveClusterView;
import com.drivecockpit.ui.TeslaDriveStageView;
import com.drivecockpit.voice.CoPilotBrain;
import com.drivecockpit.voice.OfflineTtsEngine;
import com.drivecockpit.voice.VoiceAssistantService;
import com.drivecockpit.voice.VoiceCommandEngine;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Clean, swipeable Android Luxury Car Home Launcher tailored for the Ford EcoSport:
 * - Page 0: Studio Chocolate-Brown EcoSport hero, digital clock & speed, easy audio/volume,
 *           and 4 recognizable real Android app-icon shortcuts.
 * - Page 1+: Genuine horizontal-swipe Android App Grid (Maps, Radio, Phone, CarPlay, YouTube,
 *           Chrome Browser, Play Store, Gallery, Music, Sound EQ, Settings, etc.).
 * - Camera Overlay & Pro Telemetry: Safely hidden behind Settings toggles when not needed.
 * - Physical Home Bezel Routing: onNewIntent smoothly snaps straight back to Home Page 0.
 */
public class MainActivity extends Activity implements VoiceAssistantService.UiListener {
    private static final String PREF_UI = VariantConfig.PREFS_UI;
    private static final String KEY_AUTO_NIGHT = "auto_night";
    private static final String KEY_PRO_MODE = "pro_mode_enabled";
    private static final String KEY_SHOW_CAMERA = "show_camera_btn";
    private static final String KEY_SHOW_SPEED = "show_speed_dial";
    private static final String KEY_AUTO_FAN = "auto_thermal_fan";
    private static final String KEY_SPEED_LIMIT = "speed_limit_kmh";
    private static final String KEY_SETUP_SHOWN = "setup_wizard_shown";
    private static final String KEY_DATE_FORMAT = "date_format_mode";

    private VehicleProfile vehicleProfile;
    private HardwareBridge hw;
    private TripStore tripStore;
    private TelemetryEngine telemetry;
    private ObdClient obdClient;
    private MediaBridge mediaBridge;
    private VoiceAssistantService voiceSvc;
    private boolean serviceBound;
    private AudioManager audioManager;
    private RearCameraController rearCamCtrl;
    private SharedPreferences uiPrefs;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean proMode = false;
    private boolean showCameraBtn = false;
    private boolean autoNightEnabled = true;
    private boolean showSpeedDial = true;
    private int dateFormatMode = NepaliDate.MODE_GREGORIAN;
    private boolean autoFanEnabled = true;
    private int speedLimitKmh = 0;
    private long lastOverspeedChimeMs = 0L;
    private Boolean lastHeadLampNight = null;
    private View nightVeilView;
    private FrameLayout blackoutOverlay;

    // Workspace & pages
    private CarWorkspacePager workspacePager;
    private LinearLayout dotsRow;
    private final List<View> pageDots = new ArrayList<>();
    private final List<View> workspacePages = new ArrayList<>();

    // Page 0 (Home) widgets
    private TeslaDriveStageView driveStageView;
    private DigitalLuxuryClockView digitalClockView;
    private TextView tvHomeTrackTitle;
    private TextView tvHomeVolLabel;
    private TextView tvHomePlayBtn;
    private View homeVoiceDot;
    private TextView tvHomeVoiceStatus;

    // Optional Pro Telemetry page (hidden unless enabled in Settings)
    private View proPageView;
    private int proPageIndex = -1;
    private GForceTiltView gForceView;
    private TextView tvProTripStats;
    private TextView tvProObdStatus;
    private ObdLiveClusterView obdClusterView;
    private View proDetailContainer;
    private TextView tvProTabSport;
    private TextView tvProTabDetail;
    private TextView tvProDetailSensors;
    private boolean proDetailMode = false;
    private TextView tvProObdToggle;
    private TextView tvProObdDemo;
    private TextView tvProObdDtcs;
    private TextView tvProTripHistory;
    private TextView tvProHwLine;
    private TextView tvHomeCarName;
    private TextView tvHomeAlertPill;
    private HomeObdCockpitView homeObdCockpitView;
    private View homeShortcutsContainer;
    private FrameLayout criticalAlertBanner;
    private TextView tvCriticalTitle;
    private TextView tvCriticalAdvice;
    private String lastCriticalCodeShown = "";
    private long lastCriticalShownMs = 0L;

    // Camera overlay
    private FrameLayout cameraOverlay;
    private SurfaceView rearSurfaceView;
    private CameraOverlayView camOverlayView;
    private TextView tvCamBanner;
    private TextView tvCamGuides;
    private LinearLayout proCameraBtns;
    private boolean cameraOpen;

    // Bottom Dock
    private View dockVoiceDot;
    private TextView tvDockHome;
    private TextView tvDockApps;
    private TextView tvDockVoice;
    private TextView tvDockCamera;

    private long lastSlowPollMs = 0L;
    private HardwareBridge.Snapshot lastSnap = new HardwareBridge.Snapshot();
    private BroadcastReceiver pkgReceiver;

    private final ServiceConnection svcConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            VoiceAssistantService.LocalBinder b = (VoiceAssistantService.LocalBinder) service;
            voiceSvc = b.getService();
            serviceBound = true;
            voiceSvc.setUiListener(MainActivity.this);
            voiceSvc.setMainActivityVisible(true);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
            voiceSvc = null;
        }
    };

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            onTick();
            handler.postDelayed(this, 300L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        CockpitTheme.initFonts(this);
        CockpitLogger.init(getApplicationContext());
        try {
            String ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            CockpitLogger.logStartupBanner(VariantConfig.APP_DISPLAY_NAME, ver);
        } catch (Throwable ignored) {}
        vehicleProfile = new VehicleProfile(this);
        CockpitTheme.applyAccentColor(VehicleProfile.resolveAccentColor(vehicleProfile.getAccentPreset()));
        hw = new HardwareBridge(this);
        tripStore = new TripStore(this);
        telemetry = new TelemetryEngine(this, tripStore);
        obdClient = new ObdClient(this);
        obdClient.setTransmissionMode(vehicleProfile.getTransmission());
        mediaBridge = new MediaBridge(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        uiPrefs = getSharedPreferences(PREF_UI, MODE_PRIVATE);

        autoNightEnabled = uiPrefs.getBoolean(KEY_AUTO_NIGHT, VariantConfig.IS_FLYAUDIO_HARDWARE);
        proMode = uiPrefs.getBoolean(KEY_PRO_MODE, false);
        showCameraBtn = uiPrefs.getBoolean(KEY_SHOW_CAMERA, false);
        showSpeedDial = uiPrefs.getBoolean(KEY_SHOW_SPEED, true);
        dateFormatMode = uiPrefs.getInt(KEY_DATE_FORMAT,
                VariantConfig.IS_FLYAUDIO_HARDWARE ? NepaliDate.MODE_BOTH : NepaliDate.MODE_GREGORIAN);
        autoFanEnabled = uiPrefs.getBoolean(KEY_AUTO_FAN, VariantConfig.IS_FLYAUDIO_HARDWARE);
        speedLimitKmh = uiPrefs.getInt(KEY_SPEED_LIMIT, 0);

        setContentView(buildRootLayout());
        requestNeededPermissions();
        refreshProTripHistory();
        applyVisibilitySettings();
        registerPackageRefreshReceiver();
        startAndBindVoiceService();
        // Delay OBD BT auto-connect by 6s so wireless CarPlay / Android Auto handshake finishes cleanly first
        if (obdClient.isEnabled() && obdClient.isAutoReconnect()) {
            handler.postDelayed(new Runnable() {
                @Override public void run() { obdClient.autoConnectIfEnabled(MainActivity.this); }
            }, 6000L);
        }
        if (!uiPrefs.getBoolean(KEY_SETUP_SHOWN, false)) {
            uiPrefs.edit().putBoolean(KEY_SETUP_SHOWN, true).apply();
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!isFinishing() && !hasAllTakeoverPermissions()) showSetupWizardDialog();
                }
            }, 900L);
        }
    }

    private void startAndBindVoiceService() {
        Intent si = new Intent(this, VoiceAssistantService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(si);
            else startService(si);
            bindService(si, svcConn, Context.BIND_AUTO_CREATE);
        } catch (Throwable ignored) {}
    }

    private void registerPackageRefreshReceiver() {
        if (pkgReceiver != null) return;
        pkgReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                handler.post(new Runnable() {
                    @Override public void run() { rebuildWorkspacePagesKeepIndex(); }
                });
            }
        };
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pf.addDataScheme("package");
        try { registerReceiver(pkgReceiver, pf); } catch (Throwable ignored) {}
    }

    private void rebuildWorkspacePagesKeepIndex() {
        if (workspacePager == null) return;
        int prev = workspacePager.getCurrentPage();
        workspacePager.clearPages();
        populateWorkspacePages();
        applyVisibilitySettings();
        int target = Math.max(0, Math.min(prev, Math.max(0, workspacePager.getPageCount() - 1)));
        workspacePager.goToPage(target, false);
        updateDockHighlight(target);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra("sim_voice")) {
            final String sv = intent.getStringExtra("sim_voice");
            if (sv != null && !sv.trim().isEmpty() && voiceSvc != null) {
                voiceSvc.onSpeechRecognized(sv.trim());
            }
            return;
        }
        if (intent != null && intent.hasExtra("copilot_action")) {
            String act = intent.getStringExtra("copilot_action");
            try {
                handleLauncherAction(CoPilotBrain.IntentType.valueOf(act));
            } catch (Throwable ignored) {}
            return;
        }
        // Pressing physical bezel Home key from anywhere returns cleanly to Home Page 0
        if (cameraOpen) closeCameraView();
        if (workspacePager != null) workspacePager.goToPage(0, true);
    }

    private void handleLauncherAction(CoPilotBrain.IntentType type) {
        if (type == CoPilotBrain.IntentType.HOME) {
            closeCameraView();
            if (workspacePager != null) workspacePager.goToPage(0, true);
        } else if (type == CoPilotBrain.IntentType.APPS) {
            closeCameraView();
            if (workspacePager != null) workspacePager.goToPage(1, true);
        } else if (type == CoPilotBrain.IntentType.CAMERA) {
            openCameraView();
        } else if (type == CoPilotBrain.IntentType.CLOSE_CAMERA) {
            closeCameraView();
        } else if (type == CoPilotBrain.IntentType.DISPLAY_OFF) {
            setBlackoutMode(true);
        } else if (type == CoPilotBrain.IntentType.DISPLAY_ON) {
            setBlackoutMode(false);
        } else if (type == CoPilotBrain.IntentType.OBD_ENABLE) {
            obdClient.setMode(ObdClient.MODE_BLUETOOTH);
            obdClient.autoConnectIfEnabled(this);
            enableProAndShow();
        } else if (type == CoPilotBrain.IntentType.OBD_DISABLE) {
            obdClient.setMode(ObdClient.MODE_DISABLED);
            refreshObdToggleText();
        } else if (type == CoPilotBrain.IntentType.OBD_DEMO) {
            obdClient.startDemoSimulation();
            enableProAndShow();
        } else if (type == CoPilotBrain.IntentType.OBD_DTC_SCAN) {
            if (obdClient.data.connected) obdClient.requestReadDtcs();
            enableProAndShow();
        } else if (type == CoPilotBrain.IntentType.OPEN_DIAGNOSTICS) {
            enableProAndShow();
        }
    }

    private void enableProAndShow() {
        if (!proMode) {
            proMode = true;
            uiPrefs.edit().putBoolean(KEY_PRO_MODE, true).apply();
            applyVisibilitySettings();
        }
        refreshObdToggleText();
        if (proPageIndex >= 0 && workspacePager != null) {
            closeCameraView();
            workspacePager.goToPage(proPageIndex, true);
        }
    }

    private void setBlackoutMode(boolean enable) {
        if (blackoutOverlay != null) {
            blackoutOverlay.setVisibility(enable ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        telemetry.start();
        if (voiceSvc != null) voiceSvc.setMainActivityVisible(true);
        if (cameraOpen) {
            rearSurfaceView.setVisibility(View.VISIBLE);
            rearCamCtrl.start(rearCamCtrl.getChannel());
        }
        handler.removeCallbacks(tickRunnable);
        handler.post(tickRunnable);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tickRunnable);
        if (voiceSvc != null) voiceSvc.setMainActivityVisible(false);
        if (cameraOpen) closeCameraView();
        telemetry.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (pkgReceiver != null) {
            try { unregisterReceiver(pkgReceiver); } catch (Throwable ignored) {}
            pkgReceiver = null;
        }
        if (serviceBound) {
            if (voiceSvc != null) voiceSvc.setUiListener(null);
            try { unbindService(svcConn); } catch (Throwable ignored) {}
            serviceBound = false;
        }
        obdClient.disconnect();
        tripStore.close();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE) {
            try { getWindow().getDecorView().destroyDrawingCache(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onBackPressed() {
        if (cameraOpen) {
            closeCameraView();
        } else if (workspacePager != null && workspacePager.getCurrentPage() != 0) {
            workspacePager.goToPage(0, true);
        }
    }

    private void requestNeededPermissions() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
        perms.add(Manifest.permission.CAMERA);
        perms.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 31) {
            perms.add("android.permission.BLUETOOTH_CONNECT");
            perms.add("android.permission.BLUETOOTH_SCAN");
        } else {
            perms.add(Manifest.permission.BLUETOOTH);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add("android.permission.POST_NOTIFICATIONS");
            perms.add("android.permission.READ_MEDIA_AUDIO");
            perms.add("android.permission.READ_MEDIA_VIDEO");
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        List<String> missing = new ArrayList<>();
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                missing.add(p);
            }
        }
        if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), 101);
    }

    private TextView setupRtStatusBtn;

    private boolean hasAllRuntimePermissions() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
        perms.add(Manifest.permission.CAMERA);
        perms.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 31) {
            perms.add("android.permission.BLUETOOTH_CONNECT");
            perms.add("android.permission.BLUETOOTH_SCAN");
        } else {
            perms.add(Manifest.permission.BLUETOOTH);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add("android.permission.POST_NOTIFICATIONS");
            perms.add("android.permission.READ_MEDIA_AUDIO");
            perms.add("android.permission.READ_MEDIA_VIDEO");
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        telemetry.startGps();
        if (voiceSvc != null) {
            voiceSvc.ensureForegroundStarted();
            voiceSvc.rescanMedia();
        }
        if (setupRtStatusBtn != null) {
            boolean rtOk = hasAllRuntimePermissions();
            setupRtStatusBtn.setText(rtOk ? "Granted" : "Allow All");
            setupRtStatusBtn.setTextColor(rtOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);
        }
        if (cameraOpen) rearCamCtrl.start(rearCamCtrl.getChannel());
        if (obdClient != null && obdClient.isEnabled() && obdClient.isAutoReconnect()) {
            obdClient.autoConnectIfEnabled(this);
        }
    }

    private View buildRootLayout() {
        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(CockpitTheme.BG_OBSIDIAN);

        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setPadding(CockpitTheme.dp(this, 14f), CockpitTheme.dp(this, 8f),
                CockpitTheme.dp(this, 14f), CockpitTheme.dp(this, 6f));

        workspacePager = new CarWorkspacePager(this);
        workspacePager.setPageListener(new CarWorkspacePager.PageListener() {
            @Override
            public void onPageChanged(int page) {
                updatePageDots(page);
                updateDockHighlight(page);
            }
        });
        populateWorkspacePages();
        mainCol.addView(workspacePager, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        rebuildPageDots();
        mainCol.addView(dotsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(this, 16f)));

        mainCol.addView(buildBottomDock(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(this, 44f)));

        rootFrame.addView(mainCol, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        cameraOverlay = buildCameraOverlay();
        cameraOverlay.setVisibility(View.GONE);
        rootFrame.addView(cameraOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Windshield-safe warm obsidian veil when headlights active at night (non-blocking touches)
        nightVeilView = new View(this);
        nightVeilView.setBackgroundColor(0x52000000);
        nightVeilView.setClickable(false);
        nightVeilView.setFocusable(false);
        nightVeilView.setVisibility(View.GONE);
        rootFrame.addView(nightVeilView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Full Screen Calm / Blackout overlay (keeps music, GPS, & "Car" voice active; tap anywhere to wake)
        blackoutOverlay = new FrameLayout(this);
        blackoutOverlay.setBackgroundColor(0xF6040404);
        blackoutOverlay.setVisibility(View.GONE);
        blackoutOverlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setBlackoutMode(false); }
        });
        TextView wakeHint = CockpitTheme.label(this, "Screen Calm  •  Tap anywhere to wake",
                12f, CockpitTheme.INK_FAINT, CockpitTheme.FONT_LIGHT);
        wakeHint.setGravity(Gravity.CENTER);
        blackoutOverlay.addView(wakeHint, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        rootFrame.addView(blackoutOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Proper dismissible CRITICAL danger warning overlay (overheat, critical battery, misfire DTC)
        criticalAlertBanner = new FrameLayout(this);
        criticalAlertBanner.setVisibility(View.GONE);
        LinearLayout alertCard = new LinearLayout(this);
        alertCard.setOrientation(LinearLayout.HORIZONTAL);
        alertCard.setGravity(Gravity.CENTER_VERTICAL);
        alertCard.setBackground(CockpitTheme.borderlessSurface(0xF23A1210, 12f, this));
        int ap = CockpitTheme.dp(this, 14f);
        alertCard.setPadding(ap, CockpitTheme.dp(this, 11f), ap, CockpitTheme.dp(this, 11f));

        LinearLayout alertTextCol = new LinearLayout(this);
        alertTextCol.setOrientation(LinearLayout.VERTICAL);
        tvCriticalTitle = CockpitTheme.label(this, "CRITICAL ALERT", 13.5f, 0xFFFFD6D6, CockpitTheme.FONT_MEDIUM);
        tvCriticalTitle.setLetterSpacing(0.08f);
        tvCriticalAdvice = CockpitTheme.label(this, "Pull over safely", 11.5f, 0xFFE6B5B2, CockpitTheme.FONT_LIGHT);
        alertTextCol.addView(tvCriticalTitle);
        alertTextCol.addView(tvCriticalAdvice);
        alertCard.addView(alertTextCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnViewCluster = CockpitTheme.touchAction(this, "Cluster", 11.5f, 0xFFFFD6D6, true);
        btnViewCluster.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                criticalAlertBanner.setVisibility(View.GONE);
                enableProAndShow();
            }
        });
        alertCard.addView(btnViewCluster);

        TextView btnDismiss = CockpitTheme.touchAction(this, "Dismiss", 11.5f, CockpitTheme.INK_PRIMARY, true);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dLp.leftMargin = CockpitTheme.dp(this, 8f);
        btnDismiss.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { criticalAlertBanner.setVisibility(View.GONE); }
        });
        alertCard.addView(btnDismiss, dLp);

        FrameLayout.LayoutParams cabLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        cabLp.leftMargin = CockpitTheme.dp(this, 24f);
        cabLp.rightMargin = CockpitTheme.dp(this, 24f);
        cabLp.topMargin = CockpitTheme.dp(this, 14f);
        criticalAlertBanner.addView(alertCard, cabLp);
        rootFrame.addView(criticalAlertBanner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        return rootFrame;
    }

    private void populateWorkspacePages() {
        workspacePages.clear();

        View homePage = buildHomePage();
        workspacePager.addPage(homePage);
        workspacePages.add(homePage);

        List<AppsLauncherHelper.AppEntry> apps = new ArrayList<>(AppsLauncherHelper.loadInstalledApps(this));
        if (showCameraBtn) {
            apps.add(new AppsLauncherHelper.AppEntry("Camera", "__CAM__", null,
                    getResources().getDrawable(R.drawable.ic_camera_tile, null), 18));
        }
        if (proMode) {
            apps.add(new AppsLauncherHelper.AppEntry("Drive Stats", "__PRO__", null,
                    getResources().getDrawable(R.drawable.ic_drive_tile, null), 99));
        }
        apps.add(new AppsLauncherHelper.AppEntry("Games", "__GAMES__", null,
                new FallbackAppIconDrawable("Games", CockpitTheme.ACCENT_BRONZE), 98));

        final int perPage = 10;
        for (int start = 0; start < apps.size(); start += perPage) {
            int end = Math.min(apps.size(), start + perPage);
            View appPage = buildAppGridPage(apps.subList(start, end));
            workspacePager.addPage(appPage);
            workspacePages.add(appPage);
        }

        proPageView = buildProDrivePage();
        proPageIndex = workspacePages.size();
        workspacePager.addPage(proPageView);
        workspacePages.add(proPageView);
    }

    private View buildHomePage() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(CockpitTheme.dp(this, 6f), CockpitTheme.dp(this, 6f),
                CockpitTheme.dp(this, 6f), CockpitTheme.dp(this, 6f));

        LinearLayout carCol = new LinearLayout(this);
        carCol.setOrientation(LinearLayout.VERTICAL);
        carCol.setGravity(Gravity.CENTER);

        driveStageView = new TeslaDriveStageView(this);
        driveStageView.setManualTransmission(vehicleProfile.isManual());
        driveStageView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (proMode && proPageIndex >= 0) workspacePager.goToPage(proPageIndex, true);
            }
        });
        FrameLayout stageWrap = new FrameLayout(this);
        stageWrap.addView(driveStageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Sleek floating OBD warning pill (invisible when nominal so Home stays calm & minimalist)
        tvHomeAlertPill = CockpitTheme.label(this, "", 10.5f, 0xFFFFD8A8, CockpitTheme.FONT_MEDIUM);
        tvHomeAlertPill.setLetterSpacing(0.08f);
        tvHomeAlertPill.setPadding(CockpitTheme.dp(this, 11f), CockpitTheme.dp(this, 5f),
                CockpitTheme.dp(this, 11f), CockpitTheme.dp(this, 5f));
        tvHomeAlertPill.setBackground(CockpitTheme.borderlessSurface(0xCC5A241E, 14f, this));
        tvHomeAlertPill.setVisibility(View.GONE);
        tvHomeAlertPill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { enableProAndShow(); }
        });
        FrameLayout.LayoutParams apLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        apLp.topMargin = CockpitTheme.dp(this, 10f);
        apLp.rightMargin = CockpitTheme.dp(this, 10f);
        stageWrap.addView(tvHomeAlertPill, apLp);

        carCol.addView(stageWrap, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        tvHomeCarName = CockpitTheme.microLabel(this, vehicleProfile.getVehicleName(), CockpitTheme.INK_FAINT);
        tvHomeCarName.setLetterSpacing(0.28f);
        tvHomeCarName.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cnLp.bottomMargin = CockpitTheme.dp(this, 6f);
        carCol.addView(tvHomeCarName, cnLp);

        row.addView(carCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.12f));

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setPadding(CockpitTheme.dp(this, 14f), CockpitTheme.dp(this, 4f),
                CockpitTheme.dp(this, 4f), CockpitTheme.dp(this, 4f));

        digitalClockView = new DigitalLuxuryClockView(this);
        digitalClockView.setDateFormatMode(dateFormatMode);
        digitalClockView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (obdClient != null && obdClient.data.connected) {
                    proDetailMode = false;
                    applyProSubView();
                    enableProAndShow();
                    return;
                }
                showSpeedDial = !showSpeedDial;
                uiPrefs.edit().putBoolean(KEY_SHOW_SPEED, showSpeedDial).apply();
                digitalClockView.updateState(telemetry.speedKmh, showSpeedDial, telemetry.hasGpsFix);
                Toast.makeText(MainActivity.this,
                        showSpeedDial ? "Speedometer active" : "Analog clock active",
                        Toast.LENGTH_SHORT).show();
            }
        });
        infoCol.addView(digitalClockView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(this, 132f)));

        infoCol.addView(CockpitTheme.hDivider(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        LinearLayout mediaStrip = new LinearLayout(this);
        mediaStrip.setOrientation(LinearLayout.VERTICAL);
        mediaStrip.setPadding(0, CockpitTheme.dp(this, 10f), 0, CockpitTheme.dp(this, 10f));

        LinearLayout metaLine = new LinearLayout(this);
        metaLine.setOrientation(LinearLayout.HORIZONTAL);
        metaLine.setGravity(Gravity.CENTER_VERTICAL);

        tvHomeTrackTitle = CockpitTheme.label(this, "Cabin Audio", 13f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        tvHomeTrackTitle.setSingleLine(true);
        tvHomeTrackTitle.setEllipsize(TextUtils.TruncateAt.END);
        metaLine.addView(tvHomeTrackTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout voicePill = new LinearLayout(this);
        voicePill.setOrientation(LinearLayout.HORIZONTAL);
        voicePill.setGravity(Gravity.CENTER_VERTICAL);
        voicePill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (voiceSvc != null) voiceSvc.listenOnce();
            }
        });
        homeVoiceDot = makeCircleDot(7f, CockpitTheme.INK_FAINT);
        LinearLayout.LayoutParams hdl = new LinearLayout.LayoutParams(CockpitTheme.dp(this, 7f), CockpitTheme.dp(this, 7f));
        hdl.rightMargin = CockpitTheme.dp(this, 6f);
        voicePill.addView(homeVoiceDot, hdl);
        tvHomeVoiceStatus = CockpitTheme.label(this, "Voice", 11.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_REGULAR);
        voicePill.addView(tvHomeVoiceStatus);
        metaLine.addView(voicePill);
        mediaStrip.addView(metaLine);

        LinearLayout ctrlLine = new LinearLayout(this);
        ctrlLine.setOrientation(LinearLayout.HORIZONTAL);
        ctrlLine.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(this, 44f));
        clp.topMargin = CockpitTheme.dp(this, 4f);

        addCleanCtrl(ctrlLine, "|<", 13f, CockpitTheme.INK_SECONDARY, 0.8f, new View.OnClickListener() {
            @Override public void onClick(View v) { dispatchMediaPrev(); }
        });
        tvHomePlayBtn = addCleanCtrl(ctrlLine, "Play", 13.5f, CockpitTheme.ACCENT_BRONZE, 1.0f, new View.OnClickListener() {
            @Override public void onClick(View v) { dispatchMediaPlayPause(); }
        });
        addCleanCtrl(ctrlLine, ">|", 13f, CockpitTheme.INK_SECONDARY, 0.8f, new View.OnClickListener() {
            @Override public void onClick(View v) { dispatchMediaNext(); }
        });

        View vDiv = CockpitTheme.vDivider(this);
        LinearLayout.LayoutParams vdl = new LinearLayout.LayoutParams(1, CockpitTheme.dp(this, 20f));
        vdl.leftMargin = CockpitTheme.dp(this, 6f);
        vdl.rightMargin = CockpitTheme.dp(this, 6f);
        ctrlLine.addView(vDiv, vdl);

        addCleanCtrl(ctrlLine, "−", 18f, CockpitTheme.INK_PRIMARY, 0.7f, new View.OnClickListener() {
            @Override public void onClick(View v) { stepVolume(-1); }
        });
        tvHomeVolLabel = addCleanCtrl(ctrlLine, "Vol --", 12f, CockpitTheme.INK_SECONDARY, 1.0f, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleMute(); }
        });
        addCleanCtrl(ctrlLine, "+", 17f, CockpitTheme.INK_PRIMARY, 0.7f, new View.OnClickListener() {
            @Override public void onClick(View v) { stepVolume(+1); }
        });
        mediaStrip.addView(ctrlLine, clp);
        infoCol.addView(mediaStrip);

        infoCol.addView(CockpitTheme.hDivider(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        // Lower Home zone auto-swaps:
        //   OBD OFF  → Calm 4 big shortcut icons (dead simple for normal drivers)
        //   OBD LIVE → Full-height Porsche/Polestar concentric Tach+Speed+Gear & 3 micro-dials!
        FrameLayout homeLowerFrame = new FrameLayout(this);

        homeObdCockpitView = new HomeObdCockpitView(this);
        homeObdCockpitView.setVisibility(View.GONE);
        homeObdCockpitView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                proDetailMode = false;
                applyProSubView();
                enableProAndShow();
            }
        });
        homeLowerFrame.addView(homeObdCockpitView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout shortcutsCol = new LinearLayout(this);
        shortcutsCol.setOrientation(LinearLayout.VERTICAL);
        homeShortcutsContainer = shortcutsCol;

        LinearLayout shortcutsRow = new LinearLayout(this);
        shortcutsRow.setOrientation(LinearLayout.HORIZONTAL);
        shortcutsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        srLp.topMargin = CockpitTheme.dp(this, 10f);

        List<AppsLauncherHelper.HomeSlot> slots = AppsLauncherHelper.getHomeSlots(this);
        for (int i = 0; i < slots.size(); i++) {
            AppsLauncherHelper.HomeSlot slot = slots.get(i);
            addHomeAppIconTile(shortcutsRow, i, slot.label, slot.pkg, slot.cls);
        }
        shortcutsCol.addView(shortcutsRow, srLp);

        TextView swipeHint = CockpitTheme.label(this, "Swipe left for all apps  ›",
                11f, CockpitTheme.INK_FAINT, CockpitTheme.FONT_LIGHT);
        swipeHint.setGravity(Gravity.END);
        shortcutsCol.addView(swipeHint);

        homeLowerFrame.addView(shortcutsCol, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        infoCol.addView(homeLowerFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        row.addView(infoCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));
        return row;
    }

    private void addHomeAppIconTile(LinearLayout parent, final int slotIdx, final String label, final String pkg, final String cls) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(null);
        int p = CockpitTheme.dp(this, 6f);
        tile.setPadding(p, p, p, p);

        ImageView iv = new ImageView(this);
        Drawable icon = AppsLauncherHelper.getIconOrFallback(this, label, pkg, CockpitTheme.ACCENT_BRONZE);
        iv.setImageDrawable(icon);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int iconSz = CockpitTheme.dp(this, 48f);
        tile.addView(iv, new LinearLayout.LayoutParams(iconSz, iconSz));

        TextView tv = CockpitTheme.label(this, label, 11.5f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        tv.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = CockpitTheme.dp(this, 5f);
        tile.addView(tv, tlp);

        tile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { AppsLauncherHelper.launch(MainActivity.this, pkg, cls); }
        });
        tile.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showHomeSlotReplaceDialog(slotIdx, label);
                return true;
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = CockpitTheme.dp(this, 4f);
        lp.rightMargin = CockpitTheme.dp(this, 4f);
        parent.addView(tile, lp);
    }

    private View buildAppGridPage(List<AppsLauncherHelper.AppEntry> entries) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(CockpitTheme.dp(this, 16f), CockpitTheme.dp(this, 16f),
                CockpitTheme.dp(this, 16f), CockpitTheme.dp(this, 12f));

        final int cols = 5;
        final int rows = 2;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r == 0) rlp.bottomMargin = CockpitTheme.dp(this, 12f);

            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx < entries.size()) {
                    final AppsLauncherHelper.AppEntry app = entries.get(idx);
                    LinearLayout item = new LinearLayout(this);
                    item.setOrientation(LinearLayout.VERTICAL);
                    item.setGravity(Gravity.CENTER);
                    item.setBackground(null);
                    int p = CockpitTheme.dp(this, 8f);
                    item.setPadding(p, p, p, p);

                    ImageView iv = new ImageView(this);
                    if (app.icon != null) iv.setImageDrawable(app.icon);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    int sz = CockpitTheme.dp(this, 58f);
                    item.addView(iv, new LinearLayout.LayoutParams(sz, sz));

                    TextView lbl = CockpitTheme.label(this, app.label, 12.5f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
                    lbl.setSingleLine(true);
                    lbl.setEllipsize(TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    llp.topMargin = CockpitTheme.dp(this, 8f);
                    item.addView(lbl, llp);

                    item.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if ("__CAM__".equals(app.pkg)) {
                                openCameraView();
                            } else if ("__GAMES__".equals(app.pkg)) {
                                CockpitGamesDialog.show(MainActivity.this,
                                        new CockpitGamesDialog.Speaker() {
                                            @Override public void speak(String text) {
                                                if (voiceSvc != null) voiceSvc.speakAloud(text);
                                            }
                                        },
                                        new CockpitGamesDialog.SpeedProvider() {
                                            @Override public float getSpeedKmh() {
                                                return obdClient != null && obdClient.isDemoRunning() && obdClient.data.ecuSpeedKmh >= 0
                                                        ? obdClient.data.ecuSpeedKmh : telemetry.speedKmh;
                                            }
                                        });
                            } else if ("__PRO__".equals(app.pkg)) {
                                if (!proMode) {
                                    proMode = true;
                                    uiPrefs.edit().putBoolean(KEY_PRO_MODE, true).apply();
                                    applyVisibilitySettings();
                                }
                                if (proPageIndex >= 0) workspacePager.goToPage(proPageIndex, true);
                            } else {
                                AppsLauncherHelper.launch(MainActivity.this, app.pkg, app.activity);
                            }
                        }
                    });
                    item.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            if (!app.pkg.startsWith("__")) showAppArrangeDialog(app);
                            return true;
                        }
                    });
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                    ilp.leftMargin = CockpitTheme.dp(this, 6f);
                    ilp.rightMargin = CockpitTheme.dp(this, 6f);
                    row.addView(item, ilp);
                } else {
                    LinearLayout spacer = new LinearLayout(this);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                    ilp.leftMargin = CockpitTheme.dp(this, 6f);
                    ilp.rightMargin = CockpitTheme.dp(this, 6f);
                    row.addView(spacer, ilp);
                }
            }
            page.addView(row, rlp);
        }
        return page;
    }

    private void applyProSubView() {
        if (obdClusterView != null) obdClusterView.setVisibility(proDetailMode ? View.GONE : View.VISIBLE);
        if (proDetailContainer != null) proDetailContainer.setVisibility(proDetailMode ? View.VISIBLE : View.GONE);
        if (tvProTabSport != null) tvProTabSport.setTextColor(proDetailMode ? CockpitTheme.INK_FAINT : CockpitTheme.INK_PRIMARY);
        if (tvProTabDetail != null) tvProTabDetail.setTextColor(proDetailMode ? CockpitTheme.INK_PRIMARY : CockpitTheme.INK_FAINT);
    }

    private View buildProDrivePage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF050505);

        // Razor-minimal top header: SPORT | DETAIL tabs on left, Demo | On/Off | Connect on right
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(CockpitTheme.dp(this, 14f), CockpitTheme.dp(this, 4f),
                CockpitTheme.dp(this, 14f), CockpitTheme.dp(this, 4f));

        tvProTabSport = CockpitTheme.touchAction(this, "SPORT", 10.5f, CockpitTheme.INK_PRIMARY, false);
        tvProTabSport.setLetterSpacing(0.18f);
        tvProTabSport.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { proDetailMode = false; applyProSubView(); }
        });
        hdr.addView(tvProTabSport);

        TextView sep = CockpitTheme.label(this, "·", 12f, CockpitTheme.INK_FAINT, CockpitTheme.FONT_LIGHT);
        hdr.addView(sep);

        tvProTabDetail = CockpitTheme.touchAction(this, "DETAIL", 10.5f, CockpitTheme.INK_FAINT, false);
        tvProTabDetail.setLetterSpacing(0.18f);
        tvProTabDetail.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { proDetailMode = true; applyProSubView(); }
        });
        hdr.addView(tvProTabDetail);

        tvProObdStatus = CockpitTheme.label(this, obdClient.data.status, 10.5f, CockpitTheme.INK_FAINT, CockpitTheme.FONT_LIGHT);
        tvProObdStatus.setGravity(Gravity.CENTER);
        tvProObdStatus.setSingleLine(true);
        tvProObdStatus.setEllipsize(TextUtils.TruncateAt.END);
        hdr.addView(tvProObdStatus, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        tvProObdDemo = CockpitTheme.touchAction(this,
                obdClient.isDemoRunning() ? "Stop" : "Demo", 10.5f,
                obdClient.isDemoRunning() ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_SECONDARY, true);
        tvProObdDemo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (obdClient.isDemoRunning()) {
                    obdClient.stopDemoSimulation();
                    obdClient.disconnect();
                } else {
                    obdClient.startDemoSimulation();
                }
                refreshObdToggleText();
            }
        });
        hdr.addView(tvProObdDemo);

        tvProObdToggle = CockpitTheme.touchAction(this,
                obdClient.isEnabled() ? "On" : "Off", 10.5f,
                obdClient.isEnabled() ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY, true);
        LinearLayout.LayoutParams togLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        togLp.leftMargin = CockpitTheme.dp(this, 6f);
        tvProObdToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (obdClient.isEnabled()) {
                    obdClient.setMode(ObdClient.MODE_DISABLED);
                } else {
                    obdClient.setMode(ObdClient.MODE_BLUETOOTH);
                    obdClient.autoConnectIfEnabled(MainActivity.this);
                }
                refreshObdToggleText();
            }
        });
        hdr.addView(tvProObdToggle, togLp);

        TextView btnObd = CockpitTheme.touchAction(this, "Connect", 10.5f, CockpitTheme.ACCENT_BRONZE, true);
        LinearLayout.LayoutParams bObdLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bObdLp.leftMargin = CockpitTheme.dp(this, 6f);
        btnObd.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showObdDevicePicker(); }
        });
        hdr.addView(btnObd, bObdLp);
        root.addView(hdr);

        root.addView(CockpitTheme.hDivider(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        // 1. Default SPORT view: Full-bleed Porsche 911 / Taycan 3-dial precision cluster
        FrameLayout body = new FrameLayout(this);
        obdClusterView = new ObdLiveClusterView(this);
        obdClusterView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { proDetailMode = true; applyProSubView(); }
        });
        body.addView(obdClusterView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 2. DETAIL view: Clean Swiss-typography sensor table + DTC + Incline + Trip Logbook
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(CockpitTheme.dp(this, 12f), CockpitTheme.dp(this, 8f),
                CockpitTheme.dp(this, 12f), CockpitTheme.dp(this, 8f));
        col.setVisibility(View.GONE);
        proDetailContainer = col;

        tvProHwLine = CockpitTheme.label(this, "Hardware Telemetry", 10.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlLp.bottomMargin = CockpitTheme.dp(this, 6f);
        col.addView(tvProHwLine, hlLp);

        LinearLayout midRow = new LinearLayout(this);
        midRow.setOrientation(LinearLayout.HORIZONTAL);

        // Left: Extended OBD-II Sensor Sheet + DTC Scan/Clear
        LinearLayout sensorCard = CockpitTheme.makePanel(this, LinearLayout.VERTICAL);
        sensorCard.addView(CockpitTheme.microLabel(this, "LIVE ECU SENSORS & DIAGNOSTICS", CockpitTheme.INK_SECONDARY));
        ScrollView sensSv = new ScrollView(this);
        tvProDetailSensors = CockpitTheme.label(this, "Connect ELM327 v1.5 or tap Demo to inspect all sensor PIDs.",
                11.8f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        tvProDetailSensors.setLineSpacing(CockpitTheme.dp(this, 3f), 1.0f);
        sensSv.addView(tvProDetailSensors);
        LinearLayout.LayoutParams ssvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        ssvLp.topMargin = CockpitTheme.dp(this, 8f);
        sensorCard.addView(sensSv, ssvLp);

        LinearLayout obdBtns = new LinearLayout(this);
        obdBtns.setOrientation(LinearLayout.HORIZONTAL);
        obdBtns.setGravity(Gravity.CENTER_VERTICAL);
        tvProObdDtcs = CockpitTheme.label(this, "DTC: --", 10.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        obdBtns.addView(tvProObdDtcs, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        addProAction(obdBtns, "Scan DTC", false, 0.55f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!obdClient.data.connected) {
                    Toast.makeText(MainActivity.this, "Connect OBD-II adapter first", Toast.LENGTH_SHORT).show();
                    return;
                }
                obdClient.requestReadDtcs();
                Toast.makeText(MainActivity.this, "Scanning engine fault codes...", Toast.LENGTH_SHORT).show();
            }
        });
        addProAction(obdBtns, "Clear", false, 0.4f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!obdClient.data.connected) return;
                new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Clear Fault Codes?")
                        .setMessage("Send OBD-II Mode 04 reset to clear stored DTCs and Check Engine light?")
                        .setPositiveButton("Clear", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                obdClient.requestClearDtcs();
                                Toast.makeText(MainActivity.this, "DTC clear sent", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        sensorCard.addView(obdBtns);

        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f);
        scLp.rightMargin = CockpitTheme.dp(this, 10f);
        midRow.addView(sensorCard, scLp);

        // Right: Inclinometer + Trip & Logbook
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        gForceView = new GForceTiltView(this);
        LinearLayout.LayoutParams gfLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(this, 148f));
        gfLp.bottomMargin = CockpitTheme.dp(this, 8f);
        rightCol.addView(gForceView, gfLp);

        LinearLayout tripCard = CockpitTheme.makePanel(this, LinearLayout.VERTICAL);
        tvProTripStats = CockpitTheme.label(this, "Trip 0.00 km   •   Odo 0.0 km\nAvg 0 km/h   •   Max 0 km/h",
                11.5f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        tripCard.addView(tvProTripStats);

        LinearLayout tripBtns = new LinearLayout(this);
        tripBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tbLp.topMargin = CockpitTheme.dp(this, 6f);
        addProAction(tripBtns, "Calibrate", true, 1f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                telemetry.calibrateFlat();
                Toast.makeText(MainActivity.this, "Inclinometer zeroed", Toast.LENGTH_SHORT).show();
            }
        });
        addProAction(tripBtns, "Save Trip", false, 0.9f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean saved = telemetry.saveTripIfMeaningful(true);
                refreshProTripHistory();
                Toast.makeText(MainActivity.this, saved ? "Trip saved" : "Drive 50m+ first", Toast.LENGTH_SHORT).show();
            }
        });
        addProAction(tripBtns, "Reset", false, 0.7f, new View.OnClickListener() {
            @Override public void onClick(View v) { telemetry.resetTripCounters(); }
        });
        tripCard.addView(tripBtns, tbLp);

        ScrollView sv = new ScrollView(this);
        tvProTripHistory = CockpitTheme.label(this, "No trips logged yet.", 10.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        sv.addView(tvProTripHistory);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        svLp.topMargin = CockpitTheme.dp(this, 6f);
        tripCard.addView(sv, svLp);

        rightCol.addView(tripCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        midRow.addView(rightCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        col.addView(midRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        applyProSubView();
        return root;
    }

    private View buildBottomDock() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.addView(CockpitTheme.hDivider(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        tvDockHome = addDockTab(bar, "Home", new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeCameraView();
                workspacePager.goToPage(0, true);
            }
        });
        tvDockApps = addDockTab(bar, "Apps", new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeCameraView();
                workspacePager.goToPage(1, true);
            }
        });

        LinearLayout voiceBtn = new LinearLayout(this);
        voiceBtn.setOrientation(LinearLayout.HORIZONTAL);
        voiceBtn.setGravity(Gravity.CENTER);
        dockVoiceDot = makeCircleDot(7f, CockpitTheme.INK_FAINT);
        LinearLayout.LayoutParams vdl = new LinearLayout.LayoutParams(CockpitTheme.dp(this, 7f), CockpitTheme.dp(this, 7f));
        vdl.rightMargin = CockpitTheme.dp(this, 6f);
        voiceBtn.addView(dockVoiceDot, vdl);
        tvDockVoice = CockpitTheme.label(this, "Voice", 12.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_MEDIUM);
        voiceBtn.addView(tvDockVoice);
        voiceBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (voiceSvc != null) voiceSvc.listenOnce();
            }
        });
        voiceBtn.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { showSettingsDialog(); return true; }
        });
        bar.addView(voiceBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        tvDockCamera = addDockTab(bar, "Camera", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (cameraOpen) closeCameraView();
                else openCameraView();
            }
        });
        tvDockCamera.setVisibility(showCameraBtn ? View.VISIBLE : View.GONE);

        addDockTab(bar, "Settings", new View.OnClickListener() {
            @Override public void onClick(View v) { showSettingsDialog(); }
        });

        outer.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return outer;
    }

    private FrameLayout buildCameraOverlay() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xFF040404);

        rearSurfaceView = new SurfaceView(this);
        rearSurfaceView.setVisibility(View.GONE);
        frame.addView(rearSurfaceView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        camOverlayView = new CameraOverlayView(this);
        frame.addView(camOverlayView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        rearCamCtrl = new RearCameraController(hw, new RearCameraController.Listener() {
            @Override
            public void onCameraState(final String bannerText, final boolean liveSignal) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (tvCamBanner != null) {
                            tvCamBanner.setText(bannerText);
                            tvCamBanner.setTextColor(liveSignal ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_PRIMARY);
                        }
                    }
                });
            }
        });
        rearCamCtrl.attachSurface(rearSurfaceView);

        LinearLayout topHud = new LinearLayout(this);
        topHud.setOrientation(LinearLayout.HORIZONTAL);
        topHud.setGravity(Gravity.CENTER_VERTICAL);
        topHud.setBackground(CockpitTheme.borderlessSurface(0xCC0A0909, 10f, this));
        int hp = CockpitTheme.dp(this, 10f);
        topHud.setPadding(hp, hp, hp, hp);

        tvCamBanner = CockpitTheme.label(this, "Rear Camera", 12.5f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        topHud.addView(tvCamBanner, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        proCameraBtns = new LinearLayout(this);
        proCameraBtns.setOrientation(LinearLayout.HORIZONTAL);
        addCameraBtn(proCameraBtns, "Rear CH0", new View.OnClickListener() {
            @Override public void onClick(View v) { rearCamCtrl.switchChannel(0); }
        });
        addCameraBtn(proCameraBtns, "Assist CH1", new View.OnClickListener() {
            @Override public void onClick(View v) { rearCamCtrl.switchChannel(1); }
        });
        topHud.addView(proCameraBtns);

        tvCamGuides = addCameraBtn(topHud, "Guides On", new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean next = !camOverlayView.isShowingGuides();
                camOverlayView.setShowGuides(next);
                tvCamGuides.setText(next ? "Guides On" : "Guides Off");
            }
        });
        addCameraBtn(topHud, "Close", new View.OnClickListener() {
            @Override public void onClick(View v) { closeCameraView(); }
        });

        FrameLayout.LayoutParams hudLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hudLp.gravity = Gravity.TOP;
        hudLp.setMargins(CockpitTheme.dp(this, 14f), CockpitTheme.dp(this, 12f),
                CockpitTheme.dp(this, 14f), 0);
        frame.addView(topHud, hudLp);
        return frame;
    }

    private void openCameraView() {
        cameraOpen = true;
        cameraOverlay.setVisibility(View.VISIBLE);
        rearSurfaceView.setVisibility(View.VISIBLE);
        rearCamCtrl.setProMode(proMode);
        rearCamCtrl.start(rearCamCtrl.getChannel());
        updateDockHighlight(-1);
    }

    private void closeCameraView() {
        cameraOpen = false;
        if (rearCamCtrl != null) rearCamCtrl.stop();
        if (rearSurfaceView != null) rearSurfaceView.setVisibility(View.GONE);
        if (cameraOverlay != null) cameraOverlay.setVisibility(View.GONE);
        if (workspacePager != null) updateDockHighlight(workspacePager.getCurrentPage());
    }

    private void applyVisibilitySettings() {
        if (tvDockCamera != null) {
            tvDockCamera.setVisibility(showCameraBtn ? View.VISIBLE : View.GONE);
        }
        if (proPageIndex >= 0 && workspacePager != null) {
            workspacePager.setPageVisible(proPageIndex, proMode);
        }
        if (proCameraBtns != null) {
            proCameraBtns.setVisibility(proMode ? View.VISIBLE : View.GONE);
        }
        if (rearCamCtrl != null) rearCamCtrl.setProMode(proMode);
        rebuildPageDots();
        updatePageDots(workspacePager != null ? workspacePager.getCurrentPage() : 0);
    }

    private void rebuildPageDots() {
        if (dotsRow == null || workspacePager == null) return;
        dotsRow.removeAllViews();
        pageDots.clear();
        int count = workspacePager.getPageCount();
        int sz = CockpitTheme.dp(this, 6f);
        for (int i = 0; i < count; i++) {
            View dot = makeCircleDot(6f, CockpitTheme.INK_FAINT);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.leftMargin = CockpitTheme.dp(this, 4f);
            lp.rightMargin = CockpitTheme.dp(this, 4f);
            dotsRow.addView(dot, lp);
            pageDots.add(dot);
        }
    }

    private void updatePageDots(int active) {
        for (int i = 0; i < pageDots.size(); i++) {
            GradientDrawable d = (GradientDrawable) pageDots.get(i).getBackground();
            d.setColor(i == active ? CockpitTheme.ACCENT_BRONZE : 0x33D6CBC1);
        }
    }

    private void updateDockHighlight(int page) {
        if (cameraOpen) {
            tvDockHome.setTextColor(CockpitTheme.INK_SECONDARY);
            tvDockApps.setTextColor(CockpitTheme.INK_SECONDARY);
            if (tvDockCamera != null) tvDockCamera.setTextColor(CockpitTheme.ACCENT_BRONZE);
            return;
        }
        if (tvDockCamera != null) tvDockCamera.setTextColor(CockpitTheme.INK_SECONDARY);
        tvDockHome.setTextColor(page == 0 ? CockpitTheme.INK_PRIMARY : CockpitTheme.INK_SECONDARY);
        tvDockApps.setTextColor(page >= 1 ? CockpitTheme.INK_PRIMARY : CockpitTheme.INK_SECONDARY);
    }

    private void onTick() {
        long now = System.currentTimeMillis();
        if (now - lastSlowPollMs >= 1000L) {
            lastSlowPollMs = now;
            lastSnap = hw.poll("");

            if (lastSnap.backCar && cameraOpen) {
                rearCamCtrl.stop();
                tvCamBanner.setText("Reverse Gear Active");
            } else if (cameraOpen) {
                rearCamCtrl.updateStatusBanner();
            }

            if (autoNightEnabled) {
                if (lastHeadLampNight == null || lastHeadLampNight != lastSnap.headLamp) {
                    lastHeadLampNight = lastSnap.headLamp;
                    hw.setScreenBrightness(lastSnap.headLamp ? 72 : 210);
                    if (nightVeilView != null) {
                        nightVeilView.setVisibility(lastSnap.headLamp ? View.VISIBLE : View.GONE);
                    }
                }
            } else if (nightVeilView != null && nightVeilView.getVisibility() == View.VISIBLE) {
                nightVeilView.setVisibility(View.GONE);
            }

            if (autoFanEnabled && lastSnap.socTempC > 0f) {
                if (lastSnap.socTempC >= 68f && !lastSnap.fanOn) {
                    hw.setFansEnable(true);
                } else if (lastSnap.socTempC <= 58f && lastSnap.fanOn) {
                    hw.setFansEnable(false);
                }
            }

            MediaBridge.NowPlaying np = mediaBridge.query(lastSnap.activeMedia);
            LocalAudioPlayer lp = voiceSvc != null ? voiceSvc.getLocalPlayer() : null;
            if (lp != null && lp.isActive()) {
                if (tvHomeTrackTitle != null) tvHomeTrackTitle.setText(lp.getCurrentTitle());
                if (tvHomePlayBtn != null) tvHomePlayBtn.setText(lp.isPlaying() ? "Pause" : "Play");
            } else {
                if (tvHomeTrackTitle != null) tvHomeTrackTitle.setText(np.title);
                if (tvHomePlayBtn != null) tvHomePlayBtn.setText(np.playing ? "Pause" : "Play");
            }
            refreshVolumeLabel();

            if (voiceSvc != null) {
                voiceSvc.updateCarContext(
                        telemetry.speedKmh,
                        (float) telemetry.tripDistKm,
                        (float) telemetry.getLifetimeOdoKm(),
                        lastSnap.socTempC,
                        lastSnap.fanOn,
                        lastSnap.headLamp,
                        telemetry.hasGpsFix,
                        telemetry.lastLat,
                        telemetry.lastLon,
                        telemetry.satsUsed,
                        np.title);
                ObdClient.ObdData odSnap = obdClient.data;
                int dtcN = odSnap.dtcCodes != null ? odSnap.dtcCodes.size() : 0;
                voiceSvc.updateObdTelemetry(
                        odSnap.connected, odSnap.rpm, odSnap.coolantC, odSnap.batteryV,
                        odSnap.fuelLevelPct, odSnap.estimatedGear, dtcN,
                        ObdAlertEngine.summarizeHealth(odSnap, vehicleProfile.getTransmission()),
                        telemetry.getCompassCardinal(), telemetry.altitudeM, telemetry.smoothScore);
                if (odSnap.connected && !obdClient.isDemoRunning()) {
                    ObdAlertEngine.Alert top = ObdAlertEngine.highest(odSnap, vehicleProfile.getTransmission());
                    if ((top.severity == ObdAlertEngine.Severity.CRITICAL || top.severity == ObdAlertEngine.Severity.WARN)
                            && top.spoken != null && !top.spoken.isEmpty()) {
                        voiceSvc.announceProactiveAlert(top.code, top.spoken);
                    }
                }
            }

            if (homeObdCockpitView != null && homeShortcutsContainer != null) {
                boolean live = obdClient.data.connected;
                if (live) {
                    homeObdCockpitView.updateState(obdClient.data, telemetry.speedKmh, telemetry.longG,
                            vehicleProfile.getTransmission(), speedLimitKmh);
                } else {
                    homeObdCockpitView.updateState(null, 0f, 0f, vehicleProfile.getTransmission(), speedLimitKmh);
                }
                homeObdCockpitView.setVisibility(live ? View.VISIBLE : View.GONE);
                homeShortcutsContainer.setVisibility(live ? View.GONE : View.VISIBLE);
            }

            if (tvHomeAlertPill != null) {
                ObdClient.ObdData odHome = obdClient.data;
                if (odHome.connected) {
                    ObdAlertEngine.Alert top = ObdAlertEngine.highest(odHome, vehicleProfile.getTransmission());
                    if (top.severity == ObdAlertEngine.Severity.CRITICAL) {
                        tvHomeAlertPill.setText("⚠  " + top.title);
                        tvHomeAlertPill.setBackground(CockpitTheme.borderlessSurface(0xE07A1C1C, 14f, this));
                        tvHomeAlertPill.setTextColor(0xFFFFD6D6);
                        tvHomeAlertPill.setVisibility(View.VISIBLE);
                        if (criticalAlertBanner != null
                                && (!top.code.equals(lastCriticalCodeShown) || (now - lastCriticalShownMs) > 60_000L)) {
                            lastCriticalCodeShown = top.code;
                            lastCriticalShownMs = now;
                            tvCriticalTitle.setText("⚠  " + top.title);
                            tvCriticalAdvice.setText(top.advice);
                            criticalAlertBanner.setVisibility(View.VISIBLE);
                            playCriticalDoubleChime();
                        }
                    } else if (top.severity == ObdAlertEngine.Severity.WARN) {
                        tvHomeAlertPill.setText("▲  " + top.title);
                        tvHomeAlertPill.setBackground(CockpitTheme.borderlessSurface(0xD85A3F14, 14f, this));
                        tvHomeAlertPill.setTextColor(0xFFFFE2B3);
                        tvHomeAlertPill.setVisibility(View.VISIBLE);
                    } else {
                        tvHomeAlertPill.setVisibility(View.GONE);
                        if (criticalAlertBanner != null && criticalAlertBanner.getVisibility() == View.VISIBLE) {
                            criticalAlertBanner.setVisibility(View.GONE);
                            lastCriticalCodeShown = "";
                        }
                    }
                } else {
                    tvHomeAlertPill.setVisibility(View.GONE);
                    if (criticalAlertBanner != null && criticalAlertBanner.getVisibility() == View.VISIBLE) {
                        criticalAlertBanner.setVisibility(View.GONE);
                    }
                }
            }

            if (proMode && tvProHwLine != null) {
                tvProHwLine.setText(String.format(Locale.ROOT,
                        "SoC %.0f°C   •   GPS %d/%d Sat   •   RAM %d MB free   •   Fan %s",
                        lastSnap.socTempC > 0 ? lastSnap.socTempC : 0f,
                        telemetry.satsUsed, telemetry.satsVisible,
                        lastSnap.availRamMb, lastSnap.fanOn ? "On" : "Off"));
            }
        }

        telemetry.decayStaleSpeed();
        float displaySpeedKmh = telemetry.speedKmh;
        if (obdClient.isDemoRunning() && obdClient.data.ecuSpeedKmh >= 0) {
            displaySpeedKmh = obdClient.data.ecuSpeedKmh;
        } else if (!telemetry.hasGpsFix && obdClient.data.connected && obdClient.data.ecuSpeedKmh >= 0) {
            displaySpeedKmh = obdClient.data.ecuSpeedKmh;
        }
        if (digitalClockView != null) {
            digitalClockView.updateObdAmbient(obdClient.data.connected, obdClient.data.rpm, obdClient.data.estimatedGear);
            digitalClockView.updateState(displaySpeedKmh, showSpeedDial,
                    telemetry.hasGpsFix || (obdClient.data.connected && obdClient.data.ecuSpeedKmh >= 0),
                    telemetry.altitudeM,
                    (telemetry.hasGpsFix && telemetry.speedKmh >= 3f) ? telemetry.getCompassCardinal() : "",
                    speedLimitKmh);
        }
        if (homeObdCockpitView != null && obdClient.data.connected) {
            homeObdCockpitView.updateState(obdClient.data, displaySpeedKmh, telemetry.longG,
                    vehicleProfile.getTransmission(), speedLimitKmh);
        }
        if (speedLimitKmh > 0 && displaySpeedKmh >= speedLimitKmh && (now - lastOverspeedChimeMs) > 15000L) {
            lastOverspeedChimeMs = now;
            try {
                final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35);
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, 90);
                handler.postDelayed(new Runnable() {
                    @Override public void run() { try { tg.release(); } catch (Throwable ignored) {} }
                }, 220);
            } catch (Throwable ignored) {}
        }
        if (driveStageView != null) {
            driveStageView.setSpeedKmh(displaySpeedKmh);
        }

        if (proMode && workspacePager != null && workspacePager.getCurrentPage() == proPageIndex) {
            gForceView.updateState(telemetry.pitchDeg, telemetry.rollDeg, telemetry.gradePct,
                    telemetry.latG, telemetry.longG, telemetry.smoothScore);
            int sec = telemetry.getTripDurationSec();
            tvProTripStats.setText(String.format(Locale.ROOT,
                    "Trip %.2f km (%02d:%02d)   •   Odo %.1f km\nAvg %.1f km/h   •   Max %.0f km/h\nMax Climb %.1f%%   •   Max Decel %.2f G",
                    telemetry.tripDistKm, sec / 60, sec % 60, telemetry.getLifetimeOdoKm(),
                    telemetry.getTripAvgKmh(), telemetry.maxSpeedKmh, telemetry.maxClimbPct, telemetry.maxBrakeG));
            refreshObdToggleText();
            ObdClient.ObdData od = obdClient.data;
            tvProObdStatus.setText(od.status);
            tvProObdStatus.setTextColor(od.connected ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_FAINT);
            if (obdClusterView != null) {
                obdClusterView.updateState(od, displaySpeedKmh, telemetry.longG, vehicleProfile.getTransmission());
            }
            if (proDetailMode && tvProDetailSensors != null) {
                tvProDetailSensors.setText(formatDetailSensors(od));
            }
            if (tvProObdDtcs != null) {
                List<String> dtcs = od.dtcCodes;
                if (!od.connected) tvProObdDtcs.setText("DTC: --");
                else if (dtcs == null || dtcs.isEmpty()) tvProObdDtcs.setText("DTC: Clear");
                else {
                    String first = dtcs.get(0);
                    String extra = dtcs.size() > 1 ? (" (+" + (dtcs.size() - 1) + ")") : "";
                    tvProObdDtcs.setText(ObdDtcDictionary.formatWithMeaning(first) + extra);
                }
            }
        }
    }

    private void dispatchMediaPlayPause() {
        LocalAudioPlayer lp = voiceSvc != null ? voiceSvc.getLocalPlayer() : null;
        if (lp != null && lp.isActive()) {
            lp.togglePlayPause();
        } else if (lp != null && voiceSvc != null && voiceSvc.getMediaIndex() != null
                && !mediaBridge.query(lastSnap.activeMedia).playing
                && lp.resumeSavedOrFirst(voiceSvc.getMediaIndex().getAllAudio())) {
            // Resumes last played local USB song seamlessly after car restart
        } else {
            mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        }
        lastSlowPollMs = 0L;
    }

    private void dispatchMediaNext() {
        LocalAudioPlayer lp = voiceSvc != null ? voiceSvc.getLocalPlayer() : null;
        if (lp != null && lp.isActive()) lp.next();
        else mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
        lastSlowPollMs = 0L;
    }

    private void dispatchMediaPrev() {
        LocalAudioPlayer lp = voiceSvc != null ? voiceSvc.getLocalPlayer() : null;
        if (lp != null && lp.isActive()) lp.prev();
        else mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        lastSlowPollMs = 0L;
    }

    @Override
    public void onServiceVoiceState(final boolean modelReady, final boolean listeningCmd,
                                    final int wakeMode, final String statusText, final String engineName) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                int col = listeningCmd ? CockpitTheme.ACCENT_SAGE
                        : (wakeMode != VoiceCommandEngine.WAKE_TAP_ONLY ? CockpitTheme.ACCENT_BRONZE
                        : (modelReady ? CockpitTheme.INK_SECONDARY : CockpitTheme.INK_FAINT));
                if (homeVoiceDot != null) ((GradientDrawable) homeVoiceDot.getBackground()).setColor(col);
                if (dockVoiceDot != null) ((GradientDrawable) dockVoiceDot.getBackground()).setColor(col);
                if (tvHomeVoiceStatus != null) tvHomeVoiceStatus.setText(statusText);
                if (tvDockVoice != null) {
                    tvDockVoice.setText(listeningCmd ? "Listening..." : "Voice");
                    tvDockVoice.setTextColor(listeningCmd ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
                }
            }
        });
    }

    @Override
    public void onServiceLauncherAction(final CoPilotBrain.IntentType action, String payload) {
        handler.post(new Runnable() {
            @Override public void run() { handleLauncherAction(action); }
        });
    }

    @Override
    public void onAudioChanged() {
        handler.post(new Runnable() {
            @Override public void run() { lastSlowPollMs = 0L; }
        });
    }

    private String wakeModeLabel(int m) {
        if (m == VoiceCommandEngine.WAKE_HEY_CAR_FORD) return "Car / Hey Car";
        if (m == VoiceCommandEngine.WAKE_SINGLE_HEY) return "Car / Hey (1-Word)";
        return "Tap Only";
    }

    private String speakModeLabel(int m) {
        if (m == OfflineTtsEngine.MODE_FULL) return "Full Talk-Back";
        if (m == OfflineTtsEngine.MODE_BRIEF) return "Brief";
        return "Muted";
    }

    private void showAppArrangeDialog(final AppsLauncherHelper.AppEntry app) {
        String[] opts = new String[]{
                "Move Earlier (◀)",
                "Move Later (▶)",
                "Pin to Home Slot 1",
                "Pin to Home Slot 2",
                "Pin to Home Slot 3",
                "Pin to Home Slot 4",
                "Reset Default App Order"
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Arrange: " + app.label)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            AppsLauncherHelper.moveAppRelative(MainActivity.this, app.pkg, -1);
                        } else if (which == 1) {
                            AppsLauncherHelper.moveAppRelative(MainActivity.this, app.pkg, +1);
                        } else if (which >= 2 && which <= 5) {
                            AppsLauncherHelper.setHomeSlot(MainActivity.this, which - 2, app.label, app.pkg, app.activity);
                            Toast.makeText(MainActivity.this, app.label + " pinned to Home slot " + (which - 1), Toast.LENGTH_SHORT).show();
                        } else if (which == 6) {
                            AppsLauncherHelper.resetCustomOrder(MainActivity.this);
                            Toast.makeText(MainActivity.this, "Default order restored", Toast.LENGTH_SHORT).show();
                        }
                        rebuildWorkspacePagesKeepIndex();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showHomeSlotReplaceDialog(final int slotIdx, String currentLabel) {
        final List<AppsLauncherHelper.AppEntry> apps = AppsLauncherHelper.loadInstalledApps(this);
        if (apps.isEmpty()) return;
        final String[] names = new String[apps.size() + 1];
        for (int i = 0; i < apps.size(); i++) names[i] = apps.get(i).label;
        names[apps.size()] = "Reset All Home Shortcuts";
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Home Slot " + (slotIdx + 1) + " (" + currentLabel + ")")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == apps.size()) {
                            AppsLauncherHelper.resetCustomOrder(MainActivity.this);
                        } else {
                            AppsLauncherHelper.AppEntry chosen = apps.get(which);
                            AppsLauncherHelper.setHomeSlot(MainActivity.this, slotIdx, chosen.label, chosen.pkg, chosen.activity);
                        }
                        rebuildWorkspacePagesKeepIndex();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showSettingsDialog() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = CockpitTheme.makePanel(this, LinearLayout.VERTICAL);
        box.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 16f, this));
        int p = CockpitTheme.dp(this, 20f);
        box.setPadding(p, p, p, p);

        box.addView(CockpitTheme.microLabel(this, VariantConfig.APP_DISPLAY_NAME.toUpperCase(Locale.ROOT) + " SETTINGS", CockpitTheme.INK_SECONDARY));

        // 0. Vehicle Profile Customization (General publishable variant)
        if (VariantConfig.ALLOW_VEHICLE_CUSTOMIZATION) {
            final TextView tvVehName = addSettingRow(box, "Vehicle Display Name", vehicleProfile.getVehicleName(), null);
            tvVehName.setTextColor(CockpitTheme.ACCENT_BRONZE);
            tvVehName.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showVehicleNameDialog(tvVehName); }
            });

            final TextView tvTrans = addSettingRow(box, "Transmission Profile", vehicleProfile.getTransmissionLabel(), null);
            tvTrans.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int next = (vehicleProfile.getTransmission() + 1) % 3;
                    vehicleProfile.setTransmission(next);
                    obdClient.setTransmissionMode(next);
                    if (driveStageView != null) driveStageView.setManualTransmission(vehicleProfile.isManual());
                    tvTrans.setText(vehicleProfile.getTransmissionLabel());
                }
            });

            final TextView tvAccent = addSettingRow(box, "Theme Accent", vehicleProfile.getAccentLabel(), null);
            tvAccent.setTextColor(CockpitTheme.ACCENT_BRONZE);
            tvAccent.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int next = (vehicleProfile.getAccentPreset() + 1) % 4;
                    vehicleProfile.setAccentPreset(next);
                    CockpitTheme.applyAccentColor(VehicleProfile.resolveAccentColor(next));
                    tvAccent.setText(vehicleProfile.getAccentLabel());
                    tvAccent.setTextColor(CockpitTheme.ACCENT_BRONZE);
                    rebuildWorkspacePagesKeepIndex();
                }
            });
        }

        // 0b. Date Format (Gregorian / Nepali BS / Both) + OBD-II Mode
        final TextView tvDateFmt = addSettingRow(box, "Date Format", NepaliDate.modeLabel(dateFormatMode), null);
        tvDateFmt.setTextColor(dateFormatMode != NepaliDate.MODE_GREGORIAN ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
        tvDateFmt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dateFormatMode = (dateFormatMode + 1) % 3;
                uiPrefs.edit().putInt(KEY_DATE_FORMAT, dateFormatMode).apply();
                if (digitalClockView != null) digitalClockView.setDateFormatMode(dateFormatMode);
                tvDateFmt.setText(NepaliDate.modeLabel(dateFormatMode));
                tvDateFmt.setTextColor(dateFormatMode != NepaliDate.MODE_GREGORIAN ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
            }
        });

        final TextView tvObdMode = addSettingRow(box, "OBD-II Telemetry", ObdClient.modeLabel(obdClient.getMode()), null);
        tvObdMode.setTextColor(obdClient.isEnabled() ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
        tvObdMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int next = (obdClient.getMode() + 1) % 3;
                obdClient.setMode(next);
                refreshObdToggleText();
                tvObdMode.setText(ObdClient.modeLabel(next));
                tvObdMode.setTextColor(next != ObdClient.MODE_DISABLED ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
                if (next != ObdClient.MODE_DISABLED && !proMode) {
                    proMode = true;
                    uiPrefs.edit().putBoolean(KEY_PRO_MODE, true).apply();
                    applyVisibilitySettings();
                }
            }
        });

        final TextView tvObdAuto = addSettingRow(box, "OBD-II Auto-Connect",
                obdClient.isAutoReconnect() ? "On" : "Off", null);
        tvObdAuto.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean next = !obdClient.isAutoReconnect();
                obdClient.setAutoReconnect(next);
                tvObdAuto.setText(next ? "On" : "Off");
                tvObdAuto.setTextColor(next ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
            }
        });

        addSettingRow(box, "OBD-II Adapter Setup", "Select / Pair", new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); showObdDevicePicker(); }
        }).setTextColor(CockpitTheme.ACCENT_BRONZE);

        // 1. Voice Wake Word Mode
        final int curWake = voiceSvc != null ? voiceSvc.getWakeMode() : VoiceCommandEngine.WAKE_HEY_CAR_FORD;
        final TextView tvWakeVal = addSettingRow(box, "Voice Activation Phrase", wakeModeLabel(curWake), null);
        tvWakeVal.setTextColor(curWake != VoiceCommandEngine.WAKE_TAP_ONLY
                ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
        tvWakeVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int base = voiceSvc != null ? voiceSvc.getWakeMode() : VoiceCommandEngine.WAKE_HEY_CAR_FORD;
                int next = (base + 1) % 3;
                if (voiceSvc != null) voiceSvc.setWakeMode(next);
                tvWakeVal.setText(wakeModeLabel(next));
                tvWakeVal.setTextColor(next != VoiceCommandEngine.WAKE_TAP_ONLY
                        ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
            }
        });

        // 1b. Co-Pilot Spoken Talk-Back Mode
        final int curSpeak = voiceSvc != null ? voiceSvc.getSpeakMode() : OfflineTtsEngine.MODE_FULL;
        final TextView tvSpeakVal = addSettingRow(box, "Co-Pilot Voice Reply", speakModeLabel(curSpeak), null);
        tvSpeakVal.setTextColor(curSpeak != OfflineTtsEngine.MODE_MUTED
                ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
        tvSpeakVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int base = voiceSvc != null ? voiceSvc.getSpeakMode() : OfflineTtsEngine.MODE_FULL;
                int next = (base + 1) % 3;
                if (voiceSvc != null) voiceSvc.setSpeakMode(next);
                tvSpeakVal.setText(speakModeLabel(next));
                tvSpeakVal.setTextColor(next != OfflineTtsEngine.MODE_MUTED
                        ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
            }
        });

        // 1b2. Voice Mic Sensitivity (tunes energy gate across quiet EVs vs noisy diesel/highway cabins)
        final String sensLbl = voiceSvc != null ? voiceSvc.getMicGateLabel()
                : VoiceCommandEngine.sensitivityLabel(VoiceCommandEngine.SENS_BALANCED);
        final TextView tvSensVal = addSettingRow(box, "Voice Mic Sensitivity", sensLbl, null);
        tvSensVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int base = voiceSvc != null ? voiceSvc.getWakeSensitivity() : VoiceCommandEngine.SENS_BALANCED;
                int next = (base + 1) % 3;
                if (voiceSvc != null) voiceSvc.setWakeSensitivity(next);
                tvSensVal.setText(voiceSvc != null ? voiceSvc.getMicGateLabel()
                        : VoiceCommandEngine.sensitivityLabel(next));
            }
        });

        final TextView tvCalib = addSettingRow(box, "Calibrate External Mic", "Auto (3s Quiet)", null);
        tvCalib.setTextColor(CockpitTheme.ACCENT_BRONZE);
        tvCalib.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (voiceSvc == null || voiceSvc.getVoiceEngine() == null) return;
                tvCalib.setText("Measuring...");
                Toast.makeText(MainActivity.this,
                        "Stay quiet for 3 seconds to measure cabin noise...", Toast.LENGTH_SHORT).show();
                voiceSvc.autoCalibrateMic(new VoiceCommandEngine.CalibrationListener() {
                    @Override public void onCalibrated(double floorDb, double gateDb) {
                        tvCalib.setText(String.format(Locale.ROOT, "Floor %.0f → %.0f dB", floorDb, gateDb));
                        tvSensVal.setText(voiceSvc.getMicGateLabel());
                        Toast.makeText(MainActivity.this,
                                String.format(Locale.ROOT, "Mic calibrated: floor %.0f dB, gate %.0f dB", floorDb, gateDb),
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });

        // 1b3. Voice Model & Universal Device Capability Diagnostics
        String modelLabel = (voiceSvc != null && voiceSvc.getVoiceEngine() != null)
                ? voiceSvc.getVoiceEngine().getModelTierLabel() : "Optional";
        addSettingRow(box, "Offline Voice & Device Info", modelLabel, new View.OnClickListener() {
            @Override public void onClick(View v) { showDeviceDiagnosticsDialog(); }
        }).setTextColor(CockpitTheme.ACCENT_SAGE);

        addSettingRow(box, "Setup & Full Permissions",
                hasAllTakeoverPermissions() ? "Complete" : "Action Needed",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dlg.dismiss(); showSetupWizardDialog(); }
                }).setTextColor(hasAllTakeoverPermissions() ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);

        // 1c. Save Current GPS as Offline Home Destination
        addSettingRow(box, "Offline Home Place (GPS)",
                telemetry.hasGpsFix ? "Save Now" : "Need GPS",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (voiceSvc != null && telemetry.hasGpsFix) {
                            voiceSvc.getNavStore().savePlace("home", telemetry.lastLat, telemetry.lastLon);
                            Toast.makeText(MainActivity.this, "Saved current GPS as Home for offline navigation", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "Wait for GPS lock first", Toast.LENGTH_SHORT).show();
                        }
                    }
                });

        // 1d. Reset Custom App Icon Order
        addSettingRow(box, "App Icon Order", "Reset Default", new View.OnClickListener() {
            @Override public void onClick(View v) {
                AppsLauncherHelper.resetCustomOrder(MainActivity.this);
                rebuildWorkspacePagesKeepIndex();
                Toast.makeText(MainActivity.this, "App order reset (long-press any icon to arrange)", Toast.LENGTH_SHORT).show();
            }
        });

        // 2. Show/Hide Camera Button (Hidden by default when camera only powered in reverse)
        final TextView tvCamVal = addSettingRow(box, "Show Rear Camera Shortcut",
                showCameraBtn ? "Visible" : "Hidden", null);
        tvCamVal.setTextColor(showCameraBtn ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
        tvCamVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showCameraBtn = !showCameraBtn;
                uiPrefs.edit().putBoolean(KEY_SHOW_CAMERA, showCameraBtn).apply();
                rebuildWorkspacePagesKeepIndex();
                tvCamVal.setText(showCameraBtn ? "Visible" : "Hidden");
                tvCamVal.setTextColor(showCameraBtn ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
            }
        });

        // 3. Auto Night Brightness (FlyAudio headlight wire only)
        final TextView tvNightVal = VariantConfig.IS_FLYAUDIO_HARDWARE
                ? addSettingRow(box, "Headlight Auto Night Dimmer", autoNightEnabled ? "On" : "Off", null)
                : null;
        if (tvNightVal != null) {
            tvNightVal.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    autoNightEnabled = !autoNightEnabled;
                    uiPrefs.edit().putBoolean(KEY_AUTO_NIGHT, autoNightEnabled).apply();
                    lastHeadLampNight = null;
                    tvNightVal.setText(autoNightEnabled ? "On" : "Off");
                    tvNightVal.setTextColor(autoNightEnabled ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
                }
            });
        }

        // 4. Brightness - / +
        LinearLayout brRow = new LinearLayout(this);
        brRow.setOrientation(LinearLayout.HORIZONTAL);
        brRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                CockpitTheme.dp(this, 480f), LinearLayout.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = CockpitTheme.dp(this, 10f);
        final TextView brLbl = CockpitTheme.label(this, "Screen Brightness (" + hw.getScreenBrightness() + ")",
                13f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        brRow.addView(brLbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView bM = CockpitTheme.touchAction(this, "−", 15f, CockpitTheme.INK_PRIMARY, true);
        bM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                adjustBrightness(-35);
                brLbl.setText("Screen Brightness (" + hw.getScreenBrightness() + ")");
                if (tvNightVal != null) tvNightVal.setText("Off");
            }
        });
        brRow.addView(bM);
        TextView bP = CockpitTheme.touchAction(this, "+", 15f, CockpitTheme.INK_PRIMARY, true);
        LinearLayout.LayoutParams bplp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bplp.leftMargin = CockpitTheme.dp(this, 8f);
        bP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                adjustBrightness(+35);
                brLbl.setText("Screen Brightness (" + hw.getScreenBrightness() + ")");
                if (tvNightVal != null) tvNightVal.setText("Off");
            }
        });
        brRow.addView(bP, bplp);
        box.addView(brRow, brLp);

        // 5. Speed Auto Volume
        final TextView tvSvcVal = addSettingRow(box, "Auto Volume at Highway Speed",
                telemetry.svcEnabled ? "On" : "Off", null);
        tvSvcVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                telemetry.setSvcEnabled(!telemetry.svcEnabled);
                tvSvcVal.setText(telemetry.svcEnabled ? "On" : "Off");
                tvSvcVal.setTextColor(telemetry.svcEnabled ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
            }
        });

        // 6. Cooling Fan (FlyAudio hardware only)
        if (VariantConfig.IS_FLYAUDIO_HARDWARE) {
            final TextView tvFanVal = addSettingRow(box, "Thermal Cooling Fan",
                    autoFanEnabled ? "Auto (>=68°C)" : (lastSnap.fanOn ? "Manual On" : "Manual Off"), null);
            tvFanVal.setTextColor((autoFanEnabled || lastSnap.fanOn) ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
            tvFanVal.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (autoFanEnabled) {
                        autoFanEnabled = false;
                        hw.setFansEnable(true);
                        tvFanVal.setText("Manual On");
                    } else if (lastSnap.fanOn) {
                        hw.setFansEnable(false);
                        tvFanVal.setText("Manual Off");
                    } else {
                        autoFanEnabled = true;
                        tvFanVal.setText("Auto (>=68°C)");
                    }
                    uiPrefs.edit().putBoolean(KEY_AUTO_FAN, autoFanEnabled).apply();
                    lastSlowPollMs = 0L;
                    tvFanVal.setTextColor((autoFanEnabled || lastSnap.fanOn) ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
                }
            });
        }

        // 6b. Speed Limit Chime
        final TextView tvLimVal = addSettingRow(box, "Speed Limit Alert",
                speedLimitKmh > 0 ? (speedLimitKmh + " km/h") : "Off", null);
        tvLimVal.setTextColor(speedLimitKmh > 0 ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_SECONDARY);
        tvLimVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (speedLimitKmh == 0) speedLimitKmh = 80;
                else if (speedLimitKmh == 80) speedLimitKmh = 90;
                else if (speedLimitKmh == 90) speedLimitKmh = 100;
                else speedLimitKmh = 0;
                uiPrefs.edit().putInt(KEY_SPEED_LIMIT, speedLimitKmh).apply();
                tvLimVal.setText(speedLimitKmh > 0 ? (speedLimitKmh + " km/h") : "Off");
                tvLimVal.setTextColor(speedLimitKmh > 0 ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_SECONDARY);
            }
        });

        // 6c. One-Tap Screen Calm (Blackout keeps music/voice active with minimal windshield glare)
        addSettingRow(box, "Night Windshield Blackout", "Screen Calm", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                setBlackoutMode(true);
            }
        }).setTextColor(CockpitTheme.ACCENT_BRONZE);

        // 7. Background RAM Cleanup (for low-RAM / multi-task responsiveness)
        final TextView tvRamVal = addSettingRow(box,
                "Background Memory (" + (lastSnap.availRamMb > 0 ? lastSnap.availRamMb + " MB free" : "Ready") + ")",
                "Boost Now", null);
        tvRamVal.setTextColor(CockpitTheme.ACCENT_SAGE);
        tvRamVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HardwareBridge.TrimResult tr = hw.trimBackgroundMemory(null);
                lastSlowPollMs = 0L;
                tvRamVal.setText(tr.afterFreeMb + " MB free");
                Toast.makeText(MainActivity.this,
                        "Cleared " + tr.trimmedPackages + " background tasks (" + tr.afterFreeMb + " MB free)",
                        Toast.LENGTH_SHORT).show();
            }
        });

        // 8. Pro Telemetry & Diagnostics Toggle (Abstracted!)
        final TextView tvProVal = addSettingRow(box, "Show Pro Telemetry & ECU Tools",
                proMode ? "Enabled" : "Hidden", null);
        tvProVal.setTextColor(proMode ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
        tvProVal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                proMode = !proMode;
                uiPrefs.edit().putBoolean(KEY_PRO_MODE, proMode).apply();
                applyVisibilitySettings();
                tvProVal.setText(proMode ? "Enabled" : "Hidden");
                tvProVal.setTextColor(proMode ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_SECONDARY);
            }
        });

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = CockpitTheme.dp(this, 14f);

        TextView btnVoiceHelp = CockpitTheme.touchAction(this, "Voice Guide", 12.5f, CockpitTheme.ACCENT_BRONZE, true);
        btnVoiceHelp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); showVoiceGuideDialog(); }
        });
        actRow.addView(btnVoiceHelp, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnHome = CockpitTheme.touchAction(this, "Switch Launcher", 12.5f, CockpitTheme.INK_PRIMARY, true);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = CockpitTheme.dp(this, 8f);
        btnHome.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); } catch (Throwable ignored) {}
            }
        });
        actRow.addView(btnHome, hlp);

        TextView btnDone = CockpitTheme.touchAction(this, "Close", 12.5f, CockpitTheme.INK_SECONDARY, true);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f);
        dlp.leftMargin = CockpitTheme.dp(this, 8f);
        btnDone.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actRow.addView(btnDone, dlp);
        box.addView(actRow, arlp);

        sv.addView(box);
        dlg.setContentView(sv);
        dlg.show();
    }

    private TextView addSettingRow(LinearLayout parent, String title, String val, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                CockpitTheme.dp(this, 480f), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = CockpitTheme.dp(this, 10f);
        r.addView(CockpitTheme.label(this, title, 13f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = CockpitTheme.touchAction(this, val, 12f, CockpitTheme.INK_SECONDARY, true);
        if (click != null) v.setOnClickListener(click);
        r.addView(v);
        parent.addView(r, lp);
        return v;
    }

    private void showVoiceGuideDialog() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);

        LinearLayout box = CockpitTheme.makePanel(this, LinearLayout.VERTICAL);
        box.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 16f, this));
        int p = CockpitTheme.dp(this, 20f);
        box.setPadding(p, p, p, p);

        String engineInfo = voiceSvc != null && voiceSvc.getVoiceEngine() != null
                ? voiceSvc.getVoiceEngine().getEngineName() : "Initializing";
        String ttsInfo = voiceSvc != null && voiceSvc.getTtsEngine() != null && voiceSvc.getTtsEngine().isNeuralReady()
                ? "Instant Offline Voice" : "Visual HUD";
        int songs = voiceSvc != null && voiceSvc.getMediaIndex() != null ? voiceSvc.getMediaIndex().getAudioCount() : 0;
        int vids = voiceSvc != null && voiceSvc.getMediaIndex() != null ? voiceSvc.getMediaIndex().getVideoCount() : 0;

        box.addView(CockpitTheme.microLabel(this, VariantConfig.ASSISTANT_NAME.toUpperCase(Locale.ROOT) + " (" + engineInfo + "  •  " + ttsInfo + ")", CockpitTheme.INK_SECONDARY));
        String list = VariantConfig.WAKE_GUIDE_LINE + "\n\n" +
                "Full Sentences & Categories (Offline • " + songs + " songs, " + vids + " videos):\n" +
                "   \"Play Nepali song\"  •  \"Play Lok Dohori\"  •  \"Play Bhajan\"  •  \"Full / Low volume\"  •  \"Mute / Unmute\"\n" +
                "   \"Open music and play When December Ends\"  •  \"Play FM\"  •  \"Free memory\"\n\n" +
                "Offline Maps, Hardware & Conversation:\n" +
                "   \"Navigate to New Road\"  •  \"What is the time?\"  •  \"How fast am I going?\"\n\n" +
                "Online (Only When Asked):   \"Open YouTube and search Nepali news\"  •  \"Open Spotify\"";
        TextView body = CockpitTheme.label(this, list, 12.2f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                CockpitTheme.dp(this, 600f), LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = CockpitTheme.dp(this, 12f);
        blp.bottomMargin = CockpitTheme.dp(this, 14f);
        box.addView(body, blp);

        TextView close = CockpitTheme.touchAction(this, "Done", 12.5f, CockpitTheme.ACCENT_BRONZE, true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        box.addView(close);

        dlg.setContentView(box);
        dlg.show();
    }

    private void stepVolume(int delta) {
        if (audioManager == null) return;
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        int next = Math.max(0, Math.min(max, cur + delta));
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0);
        if (next > 0 && audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        }
        refreshVolumeLabel();
    }

    private void toggleMute() {
        if (audioManager == null) return;
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
        refreshVolumeLabel();
    }

    private void refreshVolumeLabel() {
        if (tvHomeVolLabel == null || audioManager == null) return;
        int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean muted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC) || cur == 0;
        tvHomeVolLabel.setText(muted ? "Muted" : "Vol " + cur);
        tvHomeVolLabel.setTextColor(muted ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_SECONDARY);
    }

    private void adjustBrightness(int delta) {
        autoNightEnabled = false;
        uiPrefs.edit().putBoolean(KEY_AUTO_NIGHT, false).apply();
        hw.setScreenBrightness(hw.getScreenBrightness() + delta);
    }

    private void refreshProTripHistory() {
        if (tvProTripHistory == null) return;
        List<TripStore.TripRecord> list = tripStore.getRecentTrips(15);
        if (list.isEmpty()) {
            tvProTripHistory.setText("No saved trips yet.\nLifetime ODO: " +
                    String.format(Locale.ROOT, "%.1f km", telemetry.getLifetimeOdoKm()));
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "Lifetime ODO: %.1f km\n\n", telemetry.getLifetimeOdoKm()));
        SimpleDateFormat df = new SimpleDateFormat("dd MMM HH:mm", Locale.getDefault());
        for (TripStore.TripRecord r : list) {
            sb.append(String.format(Locale.ROOT, "%s  |  %.2f km  |  Avg %.0f / Max %.0f km/h\n",
                    df.format(new Date(r.startMs)), r.distanceKm, r.avgSpeedKmh, r.maxSpeedKmh));
        }
        tvProTripHistory.setText(sb.toString());
    }

    private void playCriticalDoubleChime() {
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_ALARM, 65);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 320);
            handler.postDelayed(new Runnable() {
                @Override public void run() { try { tg.release(); } catch (Throwable ignored) {} }
            }, 520);
        } catch (Throwable ignored) {}
    }

    private String formatDetailSensors(ObdClient.ObdData od) {
        if (od == null || !od.connected) {
            return "OBD-II Standby\n\nConnect your ELM327 v1.5 Bluetooth / Wi-Fi adapter or tap Demo to inspect live ECU sensor PIDs.";
        }
        String rt = od.engineRuntimeSec >= 0 ? String.format(Locale.ROOT, "%dm %02ds", od.engineRuntimeSec / 60, od.engineRuntimeSec % 60) : "--";
        return String.format(Locale.ROOT,
                "RPM                 %s\n"
                        + "ECU Speed           %s\n"
                        + "Gear                %s\n"
                        + "Coolant Temp        %s\n"
                        + "Oil Temp            %s\n"
                        + "Battery Voltage     %s\n"
                        + "Fuel Level          %s\n"
                        + "Throttle            %s\n"
                        + "Engine Load         %s\n"
                        + "Intake Air Temp     %s\n"
                        + "Timing Advance      %s\n"
                        + "MAF Airflow         %s\n"
                        + "Fuel Trim STFT      %s\n"
                        + "Fuel Trim LTFT      %s\n"
                        + "Barometric          %s\n"
                        + "Engine Runtime      %s\n"
                        + "Protocol            %s",
                od.rpm >= 0 ? String.format(Locale.ROOT, "%,d RPM", od.rpm) : "--",
                od.ecuSpeedKmh >= 0 ? (od.ecuSpeedKmh + " km/h") : "--",
                od.estimatedGear != null ? od.estimatedGear : "--",
                od.coolantC > -100 ? (od.coolantC + " °C") : "--",
                od.oilTempC > -100 ? (od.oilTempC + " °C") : "--",
                od.batteryV > 0f ? String.format(Locale.ROOT, "%.1f V", od.batteryV) : "--",
                od.fuelLevelPct >= 0 ? (od.fuelLevelPct + " %") : "--",
                od.throttlePct >= 0 ? (od.throttlePct + " %") : "--",
                od.engineLoadPct >= 0 ? (od.engineLoadPct + " %") : "--",
                od.intakeAirC > -100 ? (od.intakeAirC + " °C") : "--",
                od.timingAdvDeg > -100 ? (od.timingAdvDeg + "°") : "--",
                od.mafGps >= 0f ? String.format(Locale.ROOT, "%.1f g/s", od.mafGps) : "--",
                od.stftPct > -100 ? (od.stftPct + " %") : "--",
                od.ltftPct > -100 ? (od.ltftPct + " %") : "--",
                od.baroKpa > 0 ? (od.baroKpa + " kPa") : "--",
                rt,
                od.protocolName != null && !od.protocolName.isEmpty() ? od.protocolName : "Auto");
    }

    private void refreshObdToggleText() {
        if (tvProObdToggle != null) {
            boolean on = obdClient.isEnabled();
            tvProObdToggle.setText(on ? "On" : "Off");
            tvProObdToggle.setTextColor(on ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_SECONDARY);
        }
        if (tvProObdDemo != null) {
            boolean demo = obdClient.isDemoRunning();
            tvProObdDemo.setText(demo ? "Stop" : "Demo");
            tvProObdDemo.setTextColor(demo ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_SECONDARY);
        }
    }

    private boolean hasAllTakeoverPermissions() {
        boolean overlayOk = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        boolean writeOk = Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this);
        boolean micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean locOk = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean btOk = Build.VERSION.SDK_INT < 31 || checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
        return overlayOk && writeOk && micOk && locOk && btOk;
    }

    private boolean isBatteryUnrestricted() {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isDefaultHomeLauncher() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean hasTtsEngineInstalled() {
        try {
            return !getPackageManager().queryIntentServices(
                    new Intent("android.intent.action.TTS_SERVICE"), 0).isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void showSetupWizardDialog() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = CockpitTheme.makePanel(this, LinearLayout.VERTICAL);
        box.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 16f, this));
        int p = CockpitTheme.dp(this, 20f);
        box.setPadding(p, p, p, p);

        box.addView(CockpitTheme.microLabel(this, "COMPLETE COCKPIT SETUP & PERMISSIONS", CockpitTheme.INK_SECONDARY));
        TextView intro = CockpitTheme.label(this,
                "Grant these once so " + VariantConfig.APP_DISPLAY_NAME + " stays persistent across restarts, "
                        + "runs voice control reliably, and floats OBD danger alerts over Maps / CarPlay / Android Auto.",
                11.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                CockpitTheme.dp(this, 500f), LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = CockpitTheme.dp(this, 6f);
        ilp.bottomMargin = CockpitTheme.dp(this, 4f);
        box.addView(intro, ilp);

        boolean homeOk = isDefaultHomeLauncher();
        addSettingRow(box, "1. Default Home Launcher", homeOk ? "Active" : "Set Default", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); } catch (Throwable ignored) {}
            }
        }).setTextColor(homeOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);

        boolean rtOk = hasAllRuntimePermissions();
        setupRtStatusBtn = addSettingRow(box, "2. Mic, GPS, Camera, BT & Media", rtOk ? "Granted" : "Allow All", new View.OnClickListener() {
            @Override public void onClick(View v) { requestNeededPermissions(); }
        });
        setupRtStatusBtn.setTextColor(rtOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dialog) {
                setupRtStatusBtn = null;
            }
        });

        boolean ovOk = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        addSettingRow(box, "3. Overlay (Alerts over CarPlay/Maps)", ovOk ? "Allowed" : "Enable", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } catch (Throwable ignored) {}
            }
        }).setTextColor(ovOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);

        boolean wsOk = Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this);
        addSettingRow(box, "4. Brightness & Night Dimmer", wsOk ? "Allowed" : "Enable", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Throwable ignored) {}
            }
        }).setTextColor(wsOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);

        addSettingRow(box, "5. Media Notification Access", "Open Settings", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (Throwable ignored) {}
            }
        }).setTextColor(CockpitTheme.ACCENT_BRONZE);

        boolean batOk = isBatteryUnrestricted();
        addSettingRow(box, "6. Background / Restart Persistence", batOk ? "Unrestricted" : "Allow", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Throwable ignored) {
                    try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Throwable ignored2) {}
                }
            }
        }).setTextColor(batOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);

        String proj = AppsLauncherHelper.findInstalledProjectionApp(this);
        addSettingRow(box, "7. CarPlay / Android Auto Bridge",
                proj.isEmpty() ? "Install ZLink/HUR" : "Detected",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { AppsLauncherHelper.launchCarPlayOrAndroidAuto(MainActivity.this); }
                }).setTextColor(proj.isEmpty() ? CockpitTheme.INK_SECONDARY : CockpitTheme.ACCENT_SAGE);

        boolean ttsOk = hasTtsEngineInstalled();
        addSettingRow(box, "8. Speech Engine (Dynamic TTS)",
                ttsOk ? "Installed" : "Install TTS",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (hasTtsEngineInstalled()) {
                            try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Throwable ignored) {}
                            return;
                        }
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse("market://details?id=com.google.android.tts")));
                        } catch (Throwable t1) {
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW,
                                        Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts")));
                            } catch (Throwable t2) {
                                try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Throwable ignored) {}
                            }
                        }
                    }
                }).setTextColor(ttsOk ? CockpitTheme.ACCENT_SAGE : CockpitTheme.ACCENT_AMBER);

        TextView close = CockpitTheme.touchAction(this, "Done", 12.5f, CockpitTheme.ACCENT_BRONZE, true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = CockpitTheme.dp(this, 14f);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        box.addView(close, clp);

        sv.addView(box);
        dlg.setContentView(sv);
        dlg.show();
    }

    private void showDeviceDiagnosticsDialog() {
        String abi = (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0)
                ? Build.SUPPORTED_ABIS[0] : "unknown";
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        String modelTier = (voiceSvc != null && voiceSvc.getVoiceEngine() != null)
                ? voiceSvc.getVoiceEngine().getModelTierLabel() : "Initializing";
        double micDb = (voiceSvc != null && voiceSvc.getVoiceEngine() != null)
                ? voiceSvc.getVoiceEngine().getLastMicDb() : -90.0;
        String msg = "Variant: " + VariantConfig.APP_DISPLAY_NAME + " (" + VariantConfig.VARIANT_ID + ")\n"
                + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "CPU ABI: " + abi + "\n"
                + "Display: " + dm.widthPixels + "x" + dm.heightPixels + " (" + dm.densityDpi + " dpi)\n"
                + "RAM Free: " + lastSnap.availRamMb + " MB / " + lastSnap.totalRamMb + " MB\n"
                + "Voice Model: " + modelTier + "\n"
                + "Live Mic Level: " + String.format(Locale.ROOT, "%.0f dBFS", micDb) + "\n"
                + "Active Mic Gate: " + (voiceSvc != null ? voiceSvc.getMicGateLabel() : "Balanced (-50 dB)") + "\n"
                + "FlyAudio BSP: " + (VariantConfig.IS_FLYAUDIO_HARDWARE ? "Enabled" : "Generic Android") + "\n"
                + "OBD Mode: " + ObdClient.modeLabel(obdClient.getMode())
                + (obdClient.data.adapterVersion.isEmpty() ? "" : " (" + obdClient.data.adapterVersion + ")");
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Voice & Hardware Diagnostics")
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .show();
    }

    private void showVehicleNameDialog(final TextView targetLabel) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(vehicleProfile.getVehicleName());
        input.setHint("e.g. TOYOTA COROLLA");
        input.setTextColor(CockpitTheme.INK_PRIMARY);
        input.setHintTextColor(CockpitTheme.INK_FAINT);
        int pad = CockpitTheme.dp(this, 16f);
        input.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Vehicle Display Name")
                .setView(input)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        vehicleProfile.setVehicleName(input.getText().toString());
                        String n = vehicleProfile.getVehicleName();
                        targetLabel.setText(n);
                        if (tvHomeCarName != null) tvHomeCarName.setText(n);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showObdDevicePicker() {
        if (!obdClient.hasBluetoothConnectPermission(this)) {
            if (Build.VERSION.SDK_INT >= 31) {
                requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN"}, 102);
            }
        }
        final List<BluetoothDevice> cands = obdClient.listPairedCandidates(this);
        final List<String> items = new ArrayList<>();
        items.add(obdClient.isEnabled() ? "Disable OBD-II (Off)" : "Enable OBD-II (Auto BT v1.5)");
        items.add("Pair ELM327 v1.5 in Bluetooth Settings");
        items.add("ESP32 OBD-II Wi-Fi (" + ObdClient.WIFI_ESP32_HOST + ":35000)");
        items.add("Vgate / ELM327 Wi-Fi (" + ObdClient.WIFI_VGATE_HOST + ":35000)");
        for (BluetoothDevice d : cands) {
            String n = "BT Device";
            try { if (d.getName() != null) n = d.getName(); } catch (SecurityException ignored) {}
            String tag = ObdClient.isLikelyObdName(n) ? "  [OBD]" : "";
            items.add("BT: " + n + tag + " (" + d.getAddress() + ")");
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("OBD-II Adapter (" + ObdClient.modeLabel(obdClient.getMode()) + ")")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            if (obdClient.isEnabled()) {
                                obdClient.setMode(ObdClient.MODE_DISABLED);
                                Toast.makeText(MainActivity.this, "OBD-II Disabled", Toast.LENGTH_SHORT).show();
                            } else {
                                obdClient.setMode(ObdClient.MODE_BLUETOOTH);
                                obdClient.autoConnectIfEnabled(MainActivity.this);
                            }
                        } else if (which == 1) {
                            try {
                                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                                Toast.makeText(MainActivity.this, "Pair 'OBDII' / ELM327 v1.5 (PIN 1234 or 0000)", Toast.LENGTH_LONG).show();
                            } catch (Throwable ignored) {}
                        } else if (which == 2) {
                            obdClient.connectTcp(ObdClient.WIFI_ESP32_HOST, ObdClient.WIFI_DEFAULT_PORT);
                        } else if (which == 3) {
                            obdClient.connectTcp(ObdClient.WIFI_VGATE_HOST, ObdClient.WIFI_DEFAULT_PORT);
                        } else {
                            int btIdx = which - 4;
                            if (btIdx >= 0 && btIdx < cands.size()) {
                                obdClient.connectBluetooth(cands.get(btIdx));
                            }
                        }
                        refreshObdToggleText();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private View makeCircleDot(float dp, int color) {
        View v = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        v.setBackground(d);
        return v;
    }

    private TextView addDockTab(LinearLayout parent, String text, View.OnClickListener click) {
        TextView tv = CockpitTheme.touchAction(this, text, 12.5f, CockpitTheme.INK_SECONDARY, false);
        tv.setOnClickListener(click);
        parent.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        return tv;
    }

    private TextView addCleanCtrl(LinearLayout parent, String text, float sp, int color, float weight,
                                  View.OnClickListener click) {
        TextView tv = CockpitTheme.touchAction(this, text, sp, color, false);
        int p = CockpitTheme.dp(this, 4f);
        tv.setPadding(p, p, p, p);
        tv.setOnClickListener(click);
        parent.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight));
        return tv;
    }

    private TextView addProAction(LinearLayout parent, String text, boolean accent, float weight,
                                  View.OnClickListener click) {
        TextView tv = CockpitTheme.touchAction(this, text, 11.5f,
                accent ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_PRIMARY, true);
        tv.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, CockpitTheme.dp(this, 34f), weight);
        lp.rightMargin = CockpitTheme.dp(this, 6f);
        parent.addView(tv, lp);
        return tv;
    }

    private TextView addCameraBtn(LinearLayout parent, String text, View.OnClickListener click) {
        TextView tv = CockpitTheme.touchAction(this, text, 11.5f, CockpitTheme.INK_PRIMARY, true);
        tv.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = CockpitTheme.dp(this, 8f);
        parent.addView(tv, lp);
        return tv;
    }
}
