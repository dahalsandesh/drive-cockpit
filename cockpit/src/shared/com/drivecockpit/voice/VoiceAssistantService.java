package com.drivecockpit.voice;

import com.drivecockpit.MainActivity;
import com.drivecockpit.R;
import com.drivecockpit.config.VariantConfig;
import com.drivecockpit.data.OfflineNavStore;
import com.drivecockpit.media.LocalAudioPlayer;
import com.drivecockpit.media.LocalMediaIndex;
import com.drivecockpit.media.MediaBridge;
import com.drivecockpit.system.AppsLauncherHelper;
import com.drivecockpit.system.CockpitLogger;
import com.drivecockpit.system.HardwareBridge;
import com.drivecockpit.ui.CockpitTheme;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.SearchManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.StrictMode;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Always-on foreground background service hosting EcoSport's Voice Co-Pilot,
 * Neural Piper TTS, Offline Media Index/Player, and minimal floating Voice HUD.
 * Keeps listening while Maps, Music, Video, or Radio are open, while yielding the mic
 * cleanly during Bluetooth phone calls or CarPlay/Android Auto voice sessions.
 */
public class VoiceAssistantService extends Service implements VoiceCommandEngine.Callback {
    private static final String TAG = "DriveVoiceSvc";
    private static final String CH_ID = VariantConfig.NOTIFICATION_CHANNEL_ID;
    private static final int NOTIF_ID = 4041;

    private static final String PREF_UI = VariantConfig.PREFS_UI;
    private static final String KEY_WAKE_MODE = "wake_mode";
    private static final String KEY_WAKE_SENS = "wake_sensitivity";
    private static final String KEY_CUSTOM_MIC_DB = "voice_custom_mic_db";
    private static final String KEY_SPEAK_MODE = "speak_mode";
    private final java.util.Map<String, Long> lastAlertSpokenMs = new java.util.HashMap<>();

    public interface UiListener {
        void onServiceVoiceState(boolean ready, boolean listening, int wakeMode, String status, String engine);
        void onServiceLauncherAction(CoPilotBrain.IntentType action, String payload);
        void onAudioChanged();
    }

    public class LocalBinder extends Binder {
        public VoiceAssistantService getService() { return VoiceAssistantService.this; }
    }

    private final IBinder binder = new LocalBinder();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private HardwareBridge hw;
    private AudioManager audioManager;
    private MediaBridge mediaBridge;
    private LocalMediaIndex mediaIndex;
    private LocalAudioPlayer localPlayer;
    private OfflineNavStore navStore;
    private OfflineTtsEngine ttsEngine;
    private CoPilotBrain brain;
    private VoiceCommandEngine voiceEngine;
    private SharedPreferences prefs;

    private volatile UiListener uiListener;
    private volatile boolean mainActivityVisible = false;
    private volatile boolean ttsSpeaking = false;
    private volatile long ttsEpoch = 0L;
    private volatile CoPilotBrain.CarContext liveCarCtx = new CoPilotBrain.CarContext();

    // Minimal Tesla-style floating top HUD pill when backgrounded
    private WindowManager wm;
    private LinearLayout hudPill;
    private View hudDot;
    private TextView hudText;
    private boolean hudAttached = false;
    private BroadcastReceiver mediaMountReceiver;

    private final Runnable conflictWatchRunnable = new Runnable() {
        @Override
        public void run() {
            checkMicYieldState();
            handler.postDelayed(this, 700L);
        }
    };

    private final Runnable hideHudRunnable = new Runnable() {
        @Override
        public void run() {
            if (hudPill != null) hudPill.setVisibility(View.GONE);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        CockpitLogger.init(getApplicationContext());
        CockpitLogger.i(TAG, "VoiceAssistantService created");
        // Allow file:// URIs if a USB flash drive track/video has not been scanned into MediaStore yet
        try {
            StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        } catch (Throwable ignored) {}

        CockpitTheme.initFonts(this);
        prefs = getSharedPreferences(PREF_UI, MODE_PRIVATE);
        hw = new HardwareBridge(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        mediaBridge = new MediaBridge(this);
        mediaIndex = new LocalMediaIndex(this);
        localPlayer = new LocalAudioPlayer(this);
        navStore = new OfflineNavStore(this);
        ttsEngine = new OfflineTtsEngine(this, localPlayer);
        ttsEngine.setSpeakMode(prefs.getInt(KEY_SPEAK_MODE, OfflineTtsEngine.MODE_BRIEF));
        brain = new CoPilotBrain();

        startInForeground();

        voiceEngine = new VoiceCommandEngine(this, this);
        int savedWake = prefs.getInt(KEY_WAKE_MODE, VoiceCommandEngine.WAKE_HEY_CAR_FORD);
        voiceEngine.setWakeMode(savedWake);
        int savedSens = prefs.getInt(KEY_WAKE_SENS, VoiceCommandEngine.SENS_BALANCED);
        voiceEngine.setWakeSensitivity(savedSens);
        if (prefs.contains(KEY_CUSTOM_MIC_DB)) {
            voiceEngine.setCustomThresholdDb(prefs.getFloat(KEY_CUSTOM_MIC_DB, -50f));
        }
        CockpitLogger.i(TAG, "Voice cfg: wakeMode=" + savedWake + " sens=" + savedSens
                + " gateDb=" + Math.round(voiceEngine.getActiveThresholdDb())
                + " speakMode=" + ttsEngine.getSpeakMode());
        rescanMedia();

        initFloatingHud();
        registerMediaChangeReceiver();
        handler.postDelayed(conflictWatchRunnable, 1000L);
    }

    private void registerMediaChangeReceiver() {
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_MEDIA_MOUNTED);
            f.addAction(Intent.ACTION_MEDIA_EJECT);
            f.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
            f.addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED);
            f.addDataScheme("file");
            mediaMountReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    handler.postDelayed(new Runnable() {
                        @Override public void run() { rescanMedia(); }
                    }, 1000L);
                }
            };
            registerReceiver(mediaMountReceiver, f);
        } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra("sim_voice")) {
            String sim = intent.getStringExtra("sim_voice");
            if (sim != null && !sim.trim().isEmpty()) {
                onSpeechRecognized(sim.trim());
            }
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(conflictWatchRunnable);
        handler.removeCallbacks(hideHudRunnable);
        if (mediaMountReceiver != null) {
            try { unregisterReceiver(mediaMountReceiver); } catch (Throwable ignored) {}
            mediaMountReceiver = null;
        }
        detachFloatingHud();
        if (voiceEngine != null) voiceEngine.shutdown();
        if (ttsEngine != null) ttsEngine.shutdown();
        if (localPlayer != null) localPlayer.shutdown();
        super.onDestroy();
    }

    public void setUiListener(UiListener listener) {
        this.uiListener = listener;
        if (listener != null && voiceEngine != null) {
            listener.onServiceVoiceState(
                    voiceEngine.isModelReady(), false, voiceEngine.getWakeMode(),
                    voiceEngine.getStatusText(), voiceEngine.getEngineName());
        }
    }

    public void setMainActivityVisible(boolean visible) {
        this.mainActivityVisible = visible;
        if (visible && hudPill != null) hudPill.setVisibility(View.GONE);
    }

    public int getWakeSensitivity() {
        return voiceEngine != null ? voiceEngine.getWakeSensitivity() : VoiceCommandEngine.SENS_BALANCED;
    }

    public void setWakeSensitivity(int sens) {
        prefs.edit().putInt(KEY_WAKE_SENS, sens).remove(KEY_CUSTOM_MIC_DB).apply();
        if (voiceEngine != null) {
            voiceEngine.clearCustomThresholdDb();
            voiceEngine.setWakeSensitivity(sens);
        }
    }

    public String getMicGateLabel() {
        if (voiceEngine == null) return "Balanced (-50 dB)";
        int gate = (int) Math.round(voiceEngine.getActiveThresholdDb());
        if (voiceEngine.hasCustomThreshold()) return "Auto (" + gate + " dB)";
        return VoiceCommandEngine.sensitivityLabel(voiceEngine.getWakeSensitivity()) + " (" + gate + " dB)";
    }

    public void autoCalibrateMic(final VoiceCommandEngine.CalibrationListener listener) {
        if (voiceEngine == null) return;
        voiceEngine.calibrateNoiseFloor(2500L, new VoiceCommandEngine.CalibrationListener() {
            @Override
            public void onCalibrated(double noiseFloorDb, double thresholdDb) {
                prefs.edit().putFloat(KEY_CUSTOM_MIC_DB, (float) thresholdDb).apply();
                if (listener != null) listener.onCalibrated(noiseFloorDb, thresholdDb);
            }
        });
    }

    public void updateObdTelemetry(boolean connected, int rpm, int coolantC, float batteryV,
                                   int fuelPct, String gear, int dtcCount, String healthSummary,
                                   String headingCardinal, double altitudeM, int smoothScore) {
        CoPilotBrain.CarContext c = liveCarCtx;
        if (c == null) c = new CoPilotBrain.CarContext();
        c.obdConnected = connected;
        c.obdRpm = rpm;
        c.obdCoolantC = coolantC;
        c.obdBatteryV = batteryV;
        c.obdFuelPct = fuelPct;
        c.obdGear = gear != null ? gear : "--";
        c.obdDtcCount = dtcCount;
        c.obdHealthSummary = healthSummary != null ? healthSummary : "";
        c.headingCardinal = headingCardinal != null ? headingCardinal : "";
        c.altitudeM = altitudeM;
        c.smoothScore = smoothScore;
        this.liveCarCtx = c;
    }

    /** Cooldown-gated proactive voice safety warning (speaks once per 90s per alert code). */
    public void announceProactiveAlert(String alertCode, String spoken) {
        if (alertCode == null || spoken == null || spoken.trim().isEmpty()) return;
        long now = System.currentTimeMillis();
        Long prev = lastAlertSpokenMs.get(alertCode);
        if (prev != null && (now - prev) < 90_000L) return;
        lastAlertSpokenMs.put(alertCode, now);
        showHudPill(0xFFD9534F, spoken, 5500L);
        if (ttsEngine != null) ttsEngine.speak(spoken, spoken, null);
    }

    /** Speaks a short prompt aloud (e.g., Family Quiz / Antakshari / Math Sprint) with audio ducking. */
    public void speakAloud(String text) {
        if (ttsEngine != null && text != null && !text.trim().isEmpty()) {
            ttsEngine.speak(text, text, null);
        }
    }

    public void updateCarContext(float speedKmh, float tripKm, float odoKm, float socTempC,
                                 boolean fanOn, boolean headLamp, boolean hasGpsFix,
                                 double lat, double lon, int satsUsed, String mediaTitle) {
        CoPilotBrain.CarContext c = new CoPilotBrain.CarContext();
        c.speedKmh = speedKmh;
        c.tripKm = tripKm;
        c.odoKm = odoKm;
        c.socTempC = socTempC;
        c.fanOn = fanOn;
        c.headLamp = headLamp;
        c.hasGpsFix = hasGpsFix;
        c.lat = lat;
        c.lon = lon;
        c.satsUsed = satsUsed;
        c.nowPlayingTitle = (localPlayer != null && localPlayer.isPlaying())
                ? localPlayer.getCurrentTitle() : mediaTitle;
        c.audioPlaying = localPlayer != null && localPlayer.isPlaying();
        c.localAudioCount = mediaIndex != null ? mediaIndex.getAudioCount() : 0;
        c.localVideoCount = mediaIndex != null ? mediaIndex.getVideoCount() : 0;
        c.networkOnline = isNetworkOnline();
        if (liveCarCtx != null) {
            c.obdConnected = liveCarCtx.obdConnected;
            c.obdRpm = liveCarCtx.obdRpm;
            c.obdCoolantC = liveCarCtx.obdCoolantC;
            c.obdBatteryV = liveCarCtx.obdBatteryV;
            c.obdFuelPct = liveCarCtx.obdFuelPct;
            c.obdGear = liveCarCtx.obdGear;
            c.obdDtcCount = liveCarCtx.obdDtcCount;
            c.obdHealthSummary = liveCarCtx.obdHealthSummary;
            c.headingCardinal = liveCarCtx.headingCardinal;
            c.altitudeM = liveCarCtx.altitudeM;
            c.smoothScore = liveCarCtx.smoothScore;
        }
        this.liveCarCtx = c;
    }

    public VoiceCommandEngine getVoiceEngine() { return voiceEngine; }
    public LocalAudioPlayer getLocalPlayer() { return localPlayer; }
    public LocalMediaIndex getMediaIndex() { return mediaIndex; }
    public OfflineNavStore getNavStore() { return navStore; }
    public OfflineTtsEngine getTtsEngine() { return ttsEngine; }

    public int getWakeMode() { return voiceEngine != null ? voiceEngine.getWakeMode() : VoiceCommandEngine.WAKE_HEY_CAR_FORD; }

    public void setWakeMode(int mode) {
        prefs.edit().putInt(KEY_WAKE_MODE, mode).apply();
        if (voiceEngine != null) voiceEngine.setWakeMode(mode);
    }

    public int getSpeakMode() { return ttsEngine != null ? ttsEngine.getSpeakMode() : OfflineTtsEngine.MODE_FULL; }

    public void setSpeakMode(int mode) {
        prefs.edit().putInt(KEY_SPEAK_MODE, mode).apply();
        if (ttsEngine != null) ttsEngine.setSpeakMode(mode);
    }

    public void listenOnce() {
        if (voiceEngine != null) voiceEngine.listenForCommandOnce(false);
    }

    public void rescanMedia() {
        if (mediaIndex == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                mediaIndex.rescanSync();
                refreshDynamicVoiceVocabulary();
            }
        }, "MediaIdx-Sync").start();
    }

    public void refreshDynamicVoiceVocabulary() {
        if (voiceEngine == null || mediaIndex == null) return;
        List<String> hints = new java.util.ArrayList<>(mediaIndex.extractVoicePhraseHints(80));
        if (navStore != null) {
            for (String key : navStore.getSavedPlaces().keySet()) {
                hints.add("navigate to " + key);
            }
        }
        voiceEngine.setDynamicCommandPhrases(hints);
    }

    private void checkMicYieldState() {
        if (voiceEngine == null || ttsSpeaking) return;
        boolean shouldYield = false;
        String reason = "Call/CarPlay mic active";

        if (audioManager != null) {
            int mode = audioManager.getMode();
            if (mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION
                    || mode == AudioManager.MODE_RINGTONE) {
                shouldYield = true;
            }
        }
        String callState = hw.getSysProp("fly.app.callstate", "7");
        if (!"7".equals(callState) && !"0".equals(callState) && !callState.isEmpty()) {
            shouldYield = true;
        }
        try {
            ContentResolver cr = getContentResolver();
            if (Settings.System.getInt(cr, "carletter_telephone_state", 0) != 0) {
                shouldYield = true;
            }
        } catch (Throwable ignored) {}

        if (shouldYield) voiceEngine.pauseForExternalMic(reason);
        else voiceEngine.resumeFromExternalMic();
    }

    @Override
    public void onVoiceState(boolean modelReady, boolean listeningCmd, int wakeMode, String statusText, String engineName) {
        if (listeningCmd && !mainActivityVisible) {
            showHudPill(CockpitTheme.ACCENT_SAGE, statusText, 0L);
        }
        UiListener l = uiListener;
        if (l != null) {
            l.onServiceVoiceState(modelReady, listeningCmd, wakeMode, statusText, engineName);
        }
    }

    @Override
    public void onSpeechRecognized(String transcript) {
        CockpitLogger.i(TAG, "CoPilot heard: [" + transcript + "]");
        CoPilotBrain.CarContext ctx = this.liveCarCtx;
        ctx.localAudioCount = mediaIndex != null ? mediaIndex.getAudioCount() : 0;
        ctx.localVideoCount = mediaIndex != null ? mediaIndex.getVideoCount() : 0;
        ctx.networkOnline = isNetworkOnline();

        CoPilotBrain.BrainDecision decision = brain.process(transcript, ctx);
        final boolean willSpeak = !decision.spokenReply.isEmpty() && ttsEngine != null;
        final List<CoPilotBrain.CommandStep> deferredMuteSteps = new ArrayList<>();
        for (CoPilotBrain.CommandStep step : decision.steps) {
            if (willSpeak && step.type == CoPilotBrain.IntentType.MUTE) {
                deferredMuteSteps.add(step);
            } else {
                executeStep(step, decision, ctx);
            }
        }

        String displayPill = "“" + transcript + "”";
        if (voiceEngine != null) voiceEngine.holdStatus(displayPill, 2800L);
        if (!mainActivityVisible) {
            String hudMsg = !decision.briefReply.isEmpty()
                    ? displayPill + "  •  " + decision.briefReply : displayPill;
            showHudPill(CockpitTheme.ACCENT_BRONZE, hudMsg, 2800L);
        }

        final boolean followUp = decision.keepListeningFollowup;
        if (willSpeak) {
            final long myEpoch = ++ttsEpoch;
            ttsSpeaking = true;
            if (voiceEngine != null) voiceEngine.pauseForExternalMic("Speaking...");

            final Runnable finishTts = new Runnable() {
                private boolean handled = false;
                @Override
                public void run() {
                    if (handled || myEpoch != ttsEpoch) return;
                    handled = true;
                    ttsSpeaking = false;
                    for (CoPilotBrain.CommandStep muteStep : deferredMuteSteps) {
                        executeStep(muteStep, decision, ctx);
                    }
                    // Delay mic resume briefly so cabin/speaker echo clears and never triggers a self-wake loop
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (myEpoch != ttsEpoch || ttsSpeaking) return;
                            if (voiceEngine != null) {
                                voiceEngine.resumeFromExternalMic();
                                if (followUp) {
                                    handler.postDelayed(new Runnable() {
                                        @Override public void run() {
                                            if (voiceEngine != null && !ttsSpeaking) voiceEngine.listenForCommandOnce(true);
                                        }
                                    }, 240L);
                                }
                            }
                        }
                    }, 1500L);
                }
            };
            // Safety watchdog in case Android TTS stalls without firing onDone
            handler.postDelayed(finishTts, 4800L);
            ttsEngine.speak(decision.spokenReply, decision.briefReply, finishTts);
        } else if (followUp && voiceEngine != null) {
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (voiceEngine != null) voiceEngine.listenForCommandOnce(true);
                }
            }, 250L);
        }
    }

    private void executeStep(CoPilotBrain.CommandStep step, CoPilotBrain.BrainDecision decision, CoPilotBrain.CarContext ctx) {
        switch (step.type) {
            case VOL_UP: stepVolume(+3); break;
            case VOL_DOWN: stepVolume(-3); break;
            case VOL_HIGH: setVolumePercent(0.80f); break;
            case VOL_MID: setVolumePercent(0.50f); break;
            case VOL_LOW: setVolumePercent(0.20f); break;
            case MUTE:
                if (audioManager != null) {
                    if (Build.VERSION.SDK_INT >= 23) {
                        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
                    } else if (!audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
                        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
                    }
                }
                break;
            case UNMUTE:
                if (audioManager != null) {
                    if (Build.VERSION.SDK_INT >= 23) {
                        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                    } else if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
                        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
                    }
                    int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                    int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    if (cur <= 0) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(3, max / 4), 0);
                    }
                }
                break;
            case PAUSE:
                if (localPlayer != null && localPlayer.isPlaying()) localPlayer.pause();
                else mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
                notifyAudioChanged();
                break;
            case RESUME:
                if (localPlayer != null && localPlayer.isActive()) localPlayer.resume();
                else if (localPlayer != null && localPlayer.resumeSavedOrFirst(mediaIndex.getAllAudio())) {}
                else mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                notifyAudioChanged();
                break;
            case NEXT:
                if (localPlayer != null && localPlayer.isActive()) localPlayer.next();
                else mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
                notifyAudioChanged();
                break;
            case PREV:
                if (localPlayer != null && localPlayer.isActive()) localPlayer.prev();
                else mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                notifyAudioChanged();
                break;

            case HOME:
            case APPS:
            case CAMERA:
            case CLOSE_CAMERA:
            case OBD_ENABLE:
            case OBD_DISABLE:
            case OBD_DEMO:
            case OBD_DTC_SCAN:
            case OPEN_DIAGNOSTICS:
                forwardLauncherAction(step.type, step.payload);
                break;

            case FAN_ON: hw.setFansEnable(true); break;
            case FAN_OFF: hw.setFansEnable(false); break;
            case NIGHT_MODE: hw.setScreenBrightness(72); break;
            case DAY_MODE: hw.setScreenBrightness(210); break;
            case WIFI_ON: toggleWifi(true, decision); break;
            case WIFI_OFF: toggleWifi(false, decision); break;
            case BT_ON: toggleBluetooth(true, decision); break;
            case BT_OFF: toggleBluetooth(false, decision); break;
            case DISPLAY_OFF:
                if (VariantConfig.IS_FLYAUDIO_HARDWARE) sendBroadcast(new Intent("flyaudio.intent.action.SET_SCREEN_OFF"));
                forwardLauncherAction(CoPilotBrain.IntentType.DISPLAY_OFF, "");
                break;
            case DISPLAY_ON:
                if (VariantConfig.IS_FLYAUDIO_HARDWARE) sendBroadcast(new Intent("flyaudio.intent.action.SET_SCREEN_ON"));
                forwardLauncherAction(CoPilotBrain.IntentType.DISPLAY_ON, "");
                break;
            case CLEAN_RAM: {
                HardwareBridge.TrimResult tr = hw.trimBackgroundMemory(null);
                decision.spokenReply = "Background memory cleared. " + tr.afterFreeMb + " megabytes available.";
                decision.briefReply = tr.afterFreeMb + " MB free";
                break;
            }

            case OPEN_MAPS:
                AppsLauncherHelper.launch(this, "com.google.android.apps.maps", "com.google.android.maps.MapsActivity");
                break;
            case NAVIGATE_TO:
                handleOfflineFirstNavigation(step.payload, decision, ctx);
                break;
            case SAVE_PLACE:
                handleSaveCurrentPlace(step.payload, decision, ctx);
                break;

            case OPEN_RADIO:
                if (localPlayer != null && localPlayer.isPlaying()) localPlayer.pause();
                AppsLauncherHelper.launch(this, "com.flyaudio.media.radio", "com.flyaudio.media.radio.activity.RadioActivity");
                break;
            case OPEN_MUSIC:
                if (localPlayer != null && localPlayer.isPlaying()) localPlayer.pause();
                AppsLauncherHelper.launch(this, "com.flyaudio.media.music", "com.flyaudio.media.music.ui.main.activity.MainActivity");
                handler.postDelayed(new Runnable() {
                    @Override public void run() { mediaBridge.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); }
                }, 450L);
                break;
            case PLAY_LOCAL_MUSIC:
                handlePlayLocalSong(step.payload, decision, ctx);
                break;
            case PLAY_RANDOM_MUSIC:
                handlePlayRandomSong(decision);
                break;
            case OPEN_VIDEO:
                AppsLauncherHelper.launch(this, "com.flyaudio.media.videoplayer", null);
                break;
            case PLAY_LOCAL_VIDEO:
                handlePlayLocalVideo(step.payload, decision);
                break;
            case PLAY_RANDOM_VIDEO:
                handlePlayRandomVideo(decision);
                break;

            case OPEN_BT_AUDIO:
                AppsLauncherHelper.launch(this, "com.flyaudio.btmusic", "com.flyaudio.btmusic.activity.ActivityBtMusic");
                break;
            case OPEN_CARPLAY:
                AppsLauncherHelper.launchCarPlayOrAndroidAuto(this);
                break;
            case OPEN_PHONE:
                AppsLauncherHelper.launch(this, "com.flyaudio.phone", "com.flyaudio.phone.main.activity.ActivityMain");
                break;
            case OPEN_GALLERY:
                AppsLauncherHelper.launch(this, "com.flyaudio.gallery", null);
                break;
            case OPEN_FILES:
                AppsLauncherHelper.launch(this, "com.flyaudio.flyfilemanager", null);
                break;
            case OPEN_SOUND_EQ:
                AppsLauncherHelper.launch(this, "com.flyaudio.soundeffect", "com.flyaudio.soundeffect.activity.MainActivity");
                break;
            case OPEN_SETTINGS:
                try {
                    Intent si = new Intent(Settings.ACTION_SETTINGS);
                    si.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(si);
                } catch (Throwable ignored) {
                    AppsLauncherHelper.launch(this, "com.flyaudio.settings", null);
                }
                break;
            case OPEN_VEHICLE:
                AppsLauncherHelper.launch(this, "com.flyaudio.car", null);
                break;
            case OPEN_AUX:
                AppsLauncherHelper.launch(this, "com.flyaudio.aux", null);
                break;

            case OPEN_YOUTUBE:
                AppsLauncherHelper.launch(this, "com.google.android.youtube", "com.google.android.youtube.app.honeycomb.Shell$HomeActivity");
                break;
            case PLAY_YOUTUBE:
                try {
                    Intent yt = new Intent(Intent.ACTION_SEARCH);
                    yt.setPackage("com.google.android.youtube");
                    yt.putExtra(SearchManager.QUERY, step.payload);
                    yt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(yt);
                } catch (Throwable ignored) {
                    AppsLauncherHelper.launch(this, "com.google.android.youtube", "com.google.android.youtube.app.honeycomb.Shell$HomeActivity");
                }
                break;
            case PLAY_SPOTIFY:
                try {
                    Intent sp = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
                    sp.setPackage("com.spotify.music");
                    sp.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
                    sp.putExtra(SearchManager.QUERY, step.payload);
                    sp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(sp);
                } catch (Throwable ignored) {
                    decision.spokenReply = "Spotify is not installed yet. Opening Play Store.";
                    AppsLauncherHelper.launch(this, "com.android.vending", null);
                }
                break;
            case OPEN_BROWSER:
                AppsLauncherHelper.launch(this, "com.android.chrome", null);
                break;
            case OPEN_PLAY_STORE:
                AppsLauncherHelper.launch(this, "com.android.vending", null);
                break;
            case SEARCH_WEB:
                try {
                    Intent web = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://www.google.com/search?q=" + Uri.encode(step.payload)));
                    web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(web);
                } catch (Throwable ignored) {}
                break;
            case OPEN_APP_BY_NAME:
                openInstalledAppByName(step.payload, decision);
                break;
            default:
                break;
        }
    }

    private void handlePlayRandomSong(CoPilotBrain.BrainDecision decision) {
        if (mediaIndex.getAudioCount() == 0) mediaIndex.rescanSync();
        List<LocalMediaIndex.MediaItem> all = mediaIndex.getAllAudio();
        if (all != null && !all.isEmpty()) {
            int idx = (int) (Math.random() * all.size());
            LocalMediaIndex.MediaItem pick = all.get(idx);
            localPlayer.playTrack(pick, all);
            notifyAudioChanged();
            decision.spokenReply = "Playing " + pick.title + ".";
            decision.briefReply = "▶ " + pick.title;
        } else {
            AppsLauncherHelper.launch(this, "com.flyaudio.media.music", "com.flyaudio.media.music.ui.main.activity.MainActivity");
            decision.spokenReply = "Opening Music.";
            decision.briefReply = "Music.";
        }
    }

    private void handlePlayRandomVideo(CoPilotBrain.BrainDecision decision) {
        if (mediaIndex.getVideoCount() == 0) mediaIndex.rescanSync();
        List<LocalMediaIndex.MediaItem> all = mediaIndex.getAllVideos();
        if (all != null && !all.isEmpty()) {
            int idx = (int) (Math.random() * all.size());
            LocalMediaIndex.MediaItem pick = all.get(idx);
            try {
                if (localPlayer != null && localPlayer.isPlaying()) localPlayer.pause();
                Intent vi = new Intent(Intent.ACTION_VIEW);
                vi.setDataAndType(pick.uri, "video/*");
                vi.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(vi);
                decision.spokenReply = "Playing video " + pick.title + ".";
                decision.briefReply = "▶ " + pick.title;
                return;
            } catch (Throwable ignored) {}
        }
        AppsLauncherHelper.launch(this, "com.flyaudio.media.videoplayer", null);
        decision.spokenReply = "Opening Video player.";
        decision.briefReply = "Video.";
    }

    private void handlePlayLocalSong(String query, CoPilotBrain.BrainDecision decision, CoPilotBrain.CarContext ctx) {
        if (mediaIndex.getAudioCount() == 0) mediaIndex.rescanSync();
        LocalMediaIndex.MatchResult hit = mediaIndex.findBestAudio(query);
        if (hit == null) {
            // Re-scan once on miss so newly added USB/local songs play immediately
            mediaIndex.rescanSync();
            hit = mediaIndex.findBestAudio(query);
        }
        if (hit != null) {
            localPlayer.playTrack(hit.item, mediaIndex.getAllAudio());
            notifyAudioChanged();
            decision.spokenReply = "Playing " + hit.item.title + ".";
            decision.briefReply = "▶ " + hit.item.title;
        } else if (ctx.networkOnline) {
            brain.offerYoutubeFallback(query, decision);
        } else {
            decision.spokenReply = "I couldn't find " + query + " in your local or USB music. You have "
                    + mediaIndex.getAudioCount() + " songs indexed.";
            decision.briefReply = "Song not found.";
        }
    }

    private void handlePlayLocalVideo(String query, CoPilotBrain.BrainDecision decision) {
        if (mediaIndex.getVideoCount() == 0) mediaIndex.rescanSync();
        LocalMediaIndex.MatchResult hit = mediaIndex.findBestVideo(query);
        if (hit == null) {
            mediaIndex.rescanSync();
            hit = mediaIndex.findBestVideo(query);
        }
        if (hit != null) {
            try {
                if (localPlayer != null && localPlayer.isPlaying()) localPlayer.pause();
                Intent vi = new Intent(Intent.ACTION_VIEW);
                vi.setDataAndType(hit.item.uri, "video/*");
                vi.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(vi);
                decision.spokenReply = "Playing video " + hit.item.title + ".";
                decision.briefReply = "▶ " + hit.item.title;
                return;
            } catch (Throwable t) {
                Log.w(TAG, "Video launch err", t);
            }
        }
        AppsLauncherHelper.launch(this, "com.flyaudio.media.videoplayer", null);
        decision.spokenReply = "I couldn't find a video matching " + query + ", so I opened the Video player.";
        decision.briefReply = "Video player.";
    }

    private void handleOfflineFirstNavigation(String query, CoPilotBrain.BrainDecision decision, CoPilotBrain.CarContext ctx) {
        OfflineNavStore.Place saved = navStore.resolve(query);
        if (saved != null) {
            launchMapsCoords(saved.lat, saved.lon, saved.label);
            decision.spokenReply = "Starting directions to " + saved.label + ".";
            decision.briefReply = "Nav → " + saved.label;
            return;
        }
        String dest = OfflineNavStore.extractDestination(query);
        if (ctx.networkOnline) {
            try {
                Intent nav = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)));
                nav.setPackage("com.google.android.apps.maps");
                nav.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(nav);
                decision.spokenReply = "Navigating to " + dest + ".";
                decision.briefReply = "Nav → " + dest;
            } catch (Throwable ignored) {
                AppsLauncherHelper.launch(this, "com.google.android.apps.maps", "com.google.android.maps.MapsActivity");
            }
            return;
        }
        decision.spokenReply = "You are offline and " + dest + " is not in your saved places yet. Save it while parked or connect hotspot once.";
        decision.briefReply = "Offline: place not saved.";
    }

    private void launchMapsCoords(double lat, double lon, String label) {
        try {
            Intent nav = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(String.format(Locale.US, "google.navigation:q=%.6f,%.6f", lat, lon)));
            nav.setPackage("com.google.android.apps.maps");
            nav.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(nav);
            return;
        } catch (Throwable ignored) {}
        try {
            Intent geo = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", lat, lon, lat, lon, Uri.encode(label))));
            geo.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(geo);
        } catch (Throwable ignored) {}
    }

    private void handleSaveCurrentPlace(String name, CoPilotBrain.BrainDecision decision, CoPilotBrain.CarContext ctx) {
        double lat = ctx.lat;
        double lon = ctx.lon;
        boolean valid = ctx.hasGpsFix && (Math.abs(lat) > 0.01 || Math.abs(lon) > 0.01);
        if (!valid) {
            try {
                LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
                Location loc = lm != null ? lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) : null;
                if (loc != null) {
                    lat = loc.getLatitude();
                    lon = loc.getLongitude();
                    valid = true;
                }
            } catch (SecurityException ignored) {}
        }
        if (valid) {
            navStore.savePlace(name, lat, lon);
            decision.spokenReply = "Saved your current location as " + name + " for offline navigation.";
            decision.briefReply = "Saved " + name;
        } else {
            decision.spokenReply = "Waiting for GPS lock before saving " + name + ".";
            decision.briefReply = "No GPS fix yet.";
        }
    }

    private void openInstalledAppByName(String rawQuery, CoPilotBrain.BrainDecision decision) {
        String q = rawQuery.toLowerCase(Locale.ROOT).trim();
        List<AppsLauncherHelper.AppEntry> apps = AppsLauncherHelper.loadInstalledApps(this);
        AppsLauncherHelper.AppEntry best = null;
        for (AppsLauncherHelper.AppEntry app : apps) {
            String lbl = app.label != null ? app.label.toLowerCase(Locale.ROOT) : "";
            String pkg = app.pkg != null ? app.pkg.toLowerCase(Locale.ROOT) : "";
            if (lbl.equals(q) || pkg.equals(q)) { best = app; break; }
            if (best == null && (lbl.contains(q) || pkg.contains(q))) best = app;
        }
        if (best != null) {
            AppsLauncherHelper.launch(this, best.pkg, best.activity);
            decision.spokenReply = "Opening " + best.label + ".";
            decision.briefReply = best.label;
        } else {
            decision.spokenReply = rawQuery + " is not installed yet.";
            decision.briefReply = "Not installed.";
        }
    }

    private void forwardLauncherAction(CoPilotBrain.IntentType type, String payload) {
        UiListener l = uiListener;
        if (mainActivityVisible && l != null) {
            l.onServiceLauncherAction(type, payload);
            return;
        }
        Intent home = new Intent(this, MainActivity.class);
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        home.putExtra("copilot_action", type.name());
        home.putExtra("copilot_payload", payload);
        startActivity(home);
    }

    private void stepVolume(int delta) {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= 23 && delta > 0) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        }
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        int next = Math.max(0, Math.min(max, cur + delta));
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0);
        if (next > 0 && audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
        }
    }

    private void setVolumePercent(float pct) {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= 23) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        } else if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
        }
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int target = Math.max(2, Math.min(max, Math.round(max * pct)));
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
    }

    private boolean isNetworkOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
            return ni != null && ni.isConnected();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void notifyAudioChanged() {
        UiListener l = uiListener;
        if (l != null) l.onAudioChanged();
    }

    private void startInForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CH_ID, VariantConfig.ASSISTANT_NAME, NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_ID)
                : new Notification.Builder(this);
        Notification n = nb.setContentTitle(VariantConfig.ASSISTANT_NAME)
                .setContentText(VariantConfig.WAKE_HINT_PRIMARY)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34 && getApplicationInfo().targetSdkVersion >= 34) {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
                } else {
                    Log.w(TAG, "Deferring microphone FGS until RECORD_AUDIO is granted");
                }
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t) {
            Log.w(TAG, "startForeground skipped: " + t.getMessage());
        }
    }

    public void ensureForegroundStarted() {
        startInForeground();
        if (voiceEngine != null) {
            voiceEngine.ensureListening();
        }
    }

    private void initFloatingHud() {
        try {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return;
            wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            hudPill = new LinearLayout(this);
            hudPill.setOrientation(LinearLayout.HORIZONTAL);
            hudPill.setGravity(Gravity.CENTER_VERTICAL);
            hudPill.setBackground(CockpitTheme.borderlessSurface(0xE6141211, 20f, this));
            int px = CockpitTheme.dp(this, 16f);
            int py = CockpitTheme.dp(this, 9f);
            hudPill.setPadding(px, py, px, py);

            hudDot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(CockpitTheme.ACCENT_BRONZE);
            hudDot.setBackground(dotBg);
            int dsz = CockpitTheme.dp(this, 8f);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dsz, dsz);
            dlp.rightMargin = CockpitTheme.dp(this, 9f);
            hudPill.addView(hudDot, dlp);

            hudText = CockpitTheme.label(this, "Listening...", 13f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_REGULAR);
            hudText.setSingleLine(true);
            hudText.setEllipsize(TextUtils.TruncateAt.END);
            hudText.setMaxWidth(CockpitTheme.dp(this, 560f));
            hudPill.addView(hudText);

            hudPill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { hudPill.setVisibility(View.GONE); }
            });
            hudPill.setVisibility(View.GONE);

            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = CockpitTheme.dp(this, 14f);
            wm.addView(hudPill, lp);
            hudAttached = true;
        } catch (Throwable t) {
            Log.w(TAG, "Floating HUD skipped (overlay perm): " + t.getMessage());
        }
    }

    private void showHudPill(int dotColor, String text, long autoHideMs) {
        if (!hudAttached || hudPill == null) {
            if (autoHideMs > 0 && mainActivityVisible) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
            return;
        }
        handler.removeCallbacks(hideHudRunnable);
        ((GradientDrawable) hudDot.getBackground()).setColor(dotColor);
        hudText.setText(text);
        hudPill.setVisibility(View.VISIBLE);
        if (autoHideMs > 0L) {
            handler.postDelayed(hideHudRunnable, autoHideMs);
        }
    }

    private void toggleWifi(boolean enable, CoPilotBrain.BrainDecision decision) {
        try {
            WifiManager wmWifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wmWifi == null || !wmWifi.setWifiEnabled(enable)) {
                decision.spokenReply = "Unable to change Wi-Fi state right now.";
                decision.briefReply = "Wi-Fi unchanged.";
            }
        } catch (Throwable t) {
            decision.spokenReply = "Wi-Fi toggle is restricted by the system.";
            decision.briefReply = "Wi-Fi error.";
        }
    }

    private void toggleBluetooth(boolean enable, CoPilotBrain.BrainDecision decision) {
        // BLINK_8800 on this FlyAudio unit runs on /dev/ttyS1; BluetoothAdapter.enable/disable crashes com.android.bluetooth.
        try {
            Intent bt = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            bt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (getPackageManager().resolveActivity(bt, 0) != null) {
                startActivity(bt);
                decision.spokenReply = enable
                        ? "Opening Bluetooth settings to connect."
                        : "Opening Bluetooth settings.";
                decision.briefReply = "Opening Bluetooth.";
                return;
            }
        } catch (Throwable ignored) {}
        AppsLauncherHelper.launch(this, "com.flyaudio.btmusic", "com.flyaudio.btmusic.activity.ActivityBtMusic");
        decision.spokenReply = "Opening Bluetooth audio.";
        decision.briefReply = "Opening Bluetooth.";
    }

    private void detachFloatingHud() {
        if (hudAttached && wm != null && hudPill != null) {
            try { wm.removeView(hudPill); } catch (Throwable ignored) {}
            hudAttached = false;
        }
    }
}
