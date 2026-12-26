package com.drivecockpit.voice;

import com.drivecockpit.config.VariantConfig;

import com.drivecockpit.system.CockpitLogger;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lightweight, resource-efficient always-on offline voice engine using Vosk (/data/local/vosk-model):
 * - Energy-gated wake listener ("Hey Car / Hey Ford / Okay Car / Hey") keeps idle CPU low.
 * - Expanded automotive command, Q&A, radio, media, Wi-Fi/BT/display grammar for instant response.
 * - Selective open-vocabulary pass for custom "play <song>" / "navigate <place>" phrases.
 */
public class VoiceCommandEngine {
    private static final String TAG = "DriveVoice";

    public static final int WAKE_TAP_ONLY = 0;
    public static final int WAKE_HEY_CAR_FORD = 1;
    public static final int WAKE_SINGLE_HEY = 2;

    public interface Callback {
        void onVoiceState(boolean modelReady, boolean listeningCmd, int wakeMode, String statusText, String engineName);
        void onSpeechRecognized(String transcript);
    }

    private static final String VOSK_DIR_PRIMARY = "/data/local/vosk-model";
    private static final String VOSK_DIR_ALT = VariantConfig.VOICE_MODEL_ALT_DIR;
    private static final String BUNDLED_MODEL_ASSET = "voice-model.zip";
    private static final String BUNDLED_MODEL_MARKER = ".ready";

    private static final int SAMPLE_RATE = 16000;
    private static final long SILENT_TIMEOUT_MS = 4200L;   // Cancel quickly if user said wake word then stayed quiet
    private static final long HARD_LISTEN_CAP_MS = 6000L;  // Hard wall-clock cap even in continuous road noise
    private final Runnable listenWatchdog = new Runnable() {
        @Override
        public void run() {
            if (commandWindowActive) {
                Log.w(TAG, "Listening safety watchdog fired — returning to idle");
                commandWindowActive = false;
                postState(modelReady, false, wakeMode, idleLabel());
            }
        }
    };
    private static final int MAX_UTT_SAMPLES = SAMPLE_RATE * 7;
    private static final int PRE_ROLL_SAMPLES = (SAMPLE_RATE * 300) / 1000; // 300ms for single-breath "Car mute"

    // Require distinct 2-word wake phrases by default so cabin noise / fan hum / normal talk never false-triggers!
    private static final String WAKE_GRAMMAR_PHRASES =
            "[\"hey car\", \"hey ford\", \"okay car\", \"okay ford\", \"[unk]\"]";
    private static final String WAKE_GRAMMAR_HEY =
            "[\"hey car\", \"hey ford\", \"okay car\", \"okay ford\", \"car\", \"hey\", \"ford\", \"[unk]\"]";

    // Guided automotive command grammar prevents random hallucinations like "they song" / "but is the time";
    // "[unk]" still hands unknown/custom phrases (song names, YouTube searches) to full open vocabulary.
    private static final String VOSK_CMD_GRAMMAR = "["
            + "\"full volume\", \"high volume\", \"max volume\", \"maximum volume\", \"loud volume\","
            + "\"low volume\", \"minimum volume\", \"soft volume\", \"quiet volume\", \"medium volume\", \"half volume\", \"normal volume\","
            + "\"volume up\", \"turn up the volume\", \"turn volume up\", \"increase volume\", \"sound up\", \"make it louder\", \"louder\", \"awaj badau\","
            + "\"volume down\", \"turn down the volume\", \"turn volume down\", \"decrease volume\", \"lower volume\", \"sound down\", \"reduce volume\", \"quieter\", \"awaj kam\","
            + "\"mute\", \"mute audio\", \"mute sound\", \"silence\", \"be quiet\","
            + "\"unmute\", \"on mute\", \"un mute\", \"mute off\", \"sound on\", \"volume on\","
            + "\"play fm\", \"open fm\", \"fm radio\", \"play fm radio\", \"play radio\", \"open radio\", \"radio\", \"fm\", \"can you play radio\","
            + "\"play music\", \"open music\", \"local music\", \"music\", \"resume music\", \"play song\", \"play a song\", \"play some song\","
            + "\"play nepali song\", \"play nepali songs\", \"play hindi song\", \"play bhajan\", \"play lok dohori\", \"play evergreen hits\","
            + "\"shuffle\", \"shuffle music\", \"shuffle songs\", \"play random\", \"play random song\", \"play something\","
            + "\"bluetooth music\", \"bluetooth audio\", \"open bluetooth\", \"play bluetooth\","
            + "\"open maps\", \"maps\", \"navigation\", \"navigate home\", \"navigate to new road\", \"save this place as home\","
            + "\"open video\", \"play video\", \"open videos\", \"play random video\", \"shuffle video\","
            + "\"open gallery\", \"open photos\", \"open files\", \"file manager\","
            + "\"car play\", \"open car play\", \"android auto\", \"open android auto\", \"open phone\", \"phone\","
            + "\"open youtube\", \"youtube\", \"open browser\", \"browser\", \"open chrome\","
            + "\"open play store\", \"open spotify\", \"open brave\", \"sound equalizer\", \"open sound\","
            + "\"open settings\", \"settings\", \"car setup\", \"open vehicle\", \"open aux\","
            + "\"open apps\", \"all apps\", \"go home\", \"back home\", \"home\", \"open camera\", \"close camera\", \"hide camera\","
            + "\"next\", \"next song\", \"next track\", \"skip\", \"previous\", \"previous song\", \"previous track\","
            + "\"pause\", \"pause music\", \"stop\", \"stop music\", \"resume\", \"play\","
            + "\"fan on\", \"turn cooling fan on\", \"fan off\", \"turn cooling fan off\","
            + "\"night mode\", \"dim screen\", \"dim the screen\", \"day mode\", \"bright screen\","
            + "\"turn on wifi\", \"turn on the wifi\", \"wifi on\", \"turn off wifi\", \"turn off the wifi\", \"wifi off\","
            + "\"turn on bluetooth\", \"turn on the bluetooth\", \"bluetooth on\", \"turn off bluetooth\", \"turn off the bluetooth\", \"bluetooth off\","
            + "\"turn off display\", \"turn off the display\", \"display off\", \"turn off screen\", \"turn off the screen\", \"screen off\","
            + "\"turn on display\", \"turn on the display\", \"display on\", \"turn on screen\", \"turn on the screen\", \"screen on\", \"wake screen\","
            + "\"free memory\", \"clear memory\", \"clean ram\", \"boost memory\","
            + "\"enable obd\", \"turn on obd\", \"disable obd\", \"turn off obd\", \"start obd demo\", \"demo mode\","
            + "\"car health\", \"engine health\", \"engine status\", \"check engine\", \"scan fault codes\", \"scan error codes\","
            + "\"coolant temperature\", \"engine temperature\", \"battery voltage\", \"how much fuel\", \"what rpm\", \"what gear\","
            + "\"open diagnostics\", \"show telemetry\", \"show gauges\", \"where am i\", \"trip summary\","
            + "\"what time\", \"what is the time\", \"what's the time\", \"tell me the time\", \"current time\", \"time\","
            + "\"what date\", \"what day is it\", \"today\", \"how fast\", \"what is my speed\", \"current speed\","
            + "\"how hot\", \"processor temperature\", \"cpu temperature\", \"car status\", \"system status\","
            + "\"whats playing\", \"what is playing\", \"how many songs\", \"how many videos\","
            + "\"tell me a joke\", \"driving tip\", \"hello\", \"help\", \"what can you do\", \"thank you\", \"[unk]\""
            + "]";

    private final Context appContext;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    public static final int SENS_LOW = 0;
    public static final int SENS_BALANCED = 1;
    public static final int SENS_SENSITIVE = 2;

    private volatile Model voskModel;
    private volatile boolean modelReady;
    private volatile boolean modelLoading;
    private volatile int wakeMode = WAKE_HEY_CAR_FORD;
    private volatile int wakeSensitivity = SENS_BALANCED;
    private volatile double lastMicDb = -90.0;
    private volatile String modelTierLabel = "Optional (Drop-in)";
    private volatile String modelPathLoaded = "";
    private volatile boolean running;
    private volatile boolean externalMicPaused;
    private volatile boolean commandWindowActive;
    private volatile long commandWindowDeadlineMs;
    private volatile long statusHoldUntilMs;
    private volatile String lastStatus = "Loading voice...";
    private volatile String activeEngineName = "Initializing";

    private volatile List<String> dynamicCommandPhrases = Collections.emptyList();
    private volatile boolean grammarDirty = false;
    private Thread worker;
    private volatile AudioRecord activeRecord;

    public VoiceCommandEngine(Context context, Callback callback) {
        this.appContext = context != null ? context.getApplicationContext() : null;
        this.callback = callback;
        initModelsAsync();
    }

    public interface CalibrationListener {
        void onCalibrated(double noiseFloorDb, double thresholdDb);
    }

    private volatile double customThresholdDb = Double.NaN;

    public int getWakeSensitivity() { return wakeSensitivity; }
    public void setWakeSensitivity(int sens) {
        this.wakeSensitivity = Math.max(SENS_LOW, Math.min(SENS_SENSITIVE, sens));
    }
    public void setCustomThresholdDb(double db) {
        this.customThresholdDb = Math.max(-62.0, Math.min(-28.0, db));
    }
    public void clearCustomThresholdDb() {
        this.customThresholdDb = Double.NaN;
    }
    public boolean hasCustomThreshold() {
        return !Double.isNaN(customThresholdDb);
    }
    public double getActiveThresholdDb() {
        return wakeThresholdDb();
    }
    public double getLastMicDb() { return lastMicDb; }
    public String getModelTierLabel() { return modelTierLabel; }
    public String getModelPathLoaded() { return modelPathLoaded; }

    public static String sensitivityLabel(int s) {
        switch (s) {
            case SENS_LOW: return "Noisy Cabin";
            case SENS_SENSITIVE: return "Quiet / High";
            default: return "Balanced";
        }
    }

    private double wakeThresholdDb() {
        if (!Double.isNaN(customThresholdDb)) return customThresholdDb;
        if (wakeSensitivity == SENS_LOW) return -42.0;
        if (wakeSensitivity == SENS_SENSITIVE) return -55.0;
        return -50.0;
    }

    /**
     * Samples the live AudioRecord energy level for durationMs (no extra mic lock,
     * zero extra RAM), computes the 80th-percentile ambient noise floor, and sets
     * the wake gate to floor + 8 dB (clamped -60..-28 dBFS).
     */
    public void calibrateNoiseFloor(final long durationMs, final CalibrationListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Double> samples = new ArrayList<>();
                long endMs = System.currentTimeMillis() + Math.max(1000L, durationMs);
                while (System.currentTimeMillis() < endMs) {
                    double db = lastMicDb;
                    if (db > -89.0) samples.add(db);
                    try { Thread.sleep(100L); } catch (InterruptedException ignored) { break; }
                }
                double floorDb = -58.0;
                if (!samples.isEmpty()) {
                    java.util.Collections.sort(samples);
                    int idx = Math.min(samples.size() - 1, (int) (samples.size() * 0.80));
                    floorDb = samples.get(idx);
                }
                double optimal = Math.max(-60.0, Math.min(-28.0, floorDb + 8.0));
                customThresholdDb = optimal;
                CockpitLogger.i(TAG, String.format(Locale.ROOT,
                        "Mic calibrated: floor=%.1f dBFS -> gate=%.1f dBFS (%d samples)",
                        floorDb, optimal, samples.size()));
                final double fFloor = floorDb;
                final double fOpt = optimal;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (listener != null) listener.onCalibrated(fFloor, fOpt);
                    }
                });
            }
        }, "Mic-Calibrate").start();
    }

    public void initModelsAsync() {
        if (modelLoading || modelReady) return;
        modelLoading = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (tryInitVosk()) {
                        modelReady = true;
                        activeEngineName = "Vosk Lean";
                        CockpitLogger.i(TAG, "Vosk offline model loaded (" + modelTierLabel + " @ " + modelPathLoaded + ")");
                        postState(true, false, wakeMode, idleLabel());
                        if (wakeMode != WAKE_TAP_ONLY && !externalMicPaused) startLoopInternal();
                        return;
                    }
                    modelReady = false;
                    activeEngineName = "Missing";
                    postState(false, false, wakeMode, "Voice ready");
                } finally {
                    modelLoading = false;
                }
            }
        }, "Voice-Model-Init").start();
    }

    private boolean tryInitVosk() {
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            List<File> candidates = new ArrayList<>();
            candidates.add(new File(VOSK_DIR_ALT));
            candidates.add(new File(VOSK_DIR_PRIMARY));
            candidates.add(new File("/sdcard/DriveCockpit/voice-model"));
            candidates.add(new File("/sdcard/EcoSportVoice/model"));
            if (appContext != null) {
                File ext = appContext.getExternalFilesDir(null);
                if (ext != null) candidates.add(new File(ext, "voice-model"));
            }
            File chosen = null;
            for (File f : candidates) {
                if (isValidModelDir(f)) {
                    chosen = f;
                    break;
                }
            }
            boolean fromBundled = false;
            if (chosen == null) {
                chosen = ensureBundledModelExtracted();
                fromBundled = (chosen != null);
            }
            if (chosen == null) return false;
            voskModel = new Model(chosen.getAbsolutePath());
            modelPathLoaded = chosen.getAbsolutePath();
            String hint = modelPathLoaded.toLowerCase(Locale.ROOT);
            if (fromBundled) {
                String marker = readSmallFile(new File(chosen, BUNDLED_MODEL_MARKER)).toLowerCase(Locale.ROOT);
                if (marker.contains("en-in")) modelTierLabel = "Bundled en-IN (~36MB)";
                else if (marker.contains("lgraph")) modelTierLabel = "Bundled LGraph (~128MB)";
                else if (marker.contains("small")) modelTierLabel = "Bundled Small (~40MB)";
                else modelTierLabel = "Bundled Offline Model";
            } else if (hint.contains("en-in")) {
                modelTierLabel = "Quantized en-IN (~55MB)";
            } else if (hint.contains("lgraph")) {
                modelTierLabel = "Pro LGraph (~128MB)";
            } else if (hint.contains("small")) {
                modelTierLabel = "Quantized Small (~40MB)";
            } else {
                modelTierLabel = "Local Quantized Model";
            }
            return true;
        } catch (Throwable t) {
            CockpitLogger.e(TAG, "Vosk init failed", t);
            return false;
        }
    }

    private static boolean isValidModelDir(File dir) {
        return dir != null
                && dir.isDirectory()
                && new File(dir, "am").isDirectory()
                && new File(dir, "conf/model.conf").canRead();
    }

    private File ensureBundledModelExtracted() {
        if (appContext == null) return null;
        File filesDir = appContext.getFilesDir();
        if (filesDir == null) return null;
        File dest = new File(filesDir, "voice-model");
        if (new File(dest, BUNDLED_MODEL_MARKER).isFile() && isValidModelDir(dest)) {
            return dest;
        }
        File tmp = new File(filesDir, "voice-model.tmp");
        deleteRecursively(tmp);
        String topPrefix = "";
        try (InputStream raw = appContext.getAssets().open(BUNDLED_MODEL_ASSET);
             ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw))) {
            postState(false, false, wakeMode, "Preparing voice...");
            CockpitLogger.i(TAG, "Extracting bundled offline voice model...");
            if (!tmp.mkdirs()) return null;
            String tmpCanonical = tmp.getCanonicalPath() + File.separator;
            byte[] buf = new byte[16384];
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (name == null || name.isEmpty()) {
                    zis.closeEntry();
                    continue;
                }
                int slash = name.indexOf('/');
                if (topPrefix.isEmpty() && slash > 0 && name.substring(0, slash).contains("vosk-model")) {
                    topPrefix = name.substring(0, slash + 1);
                }
                String rel = (!topPrefix.isEmpty() && name.startsWith(topPrefix))
                        ? name.substring(topPrefix.length())
                        : name;
                if (rel.isEmpty()) {
                    zis.closeEntry();
                    continue;
                }
                File outFile = new File(tmp, rel);
                if (!outFile.getCanonicalPath().startsWith(tmpCanonical)) {
                    throw new SecurityException("Blocked unsafe zip entry: " + name);
                }
                if (entry.isDirectory()) {
                    if (!outFile.exists() && !outFile.mkdirs()) {
                        throw new IllegalStateException("Cannot create dir: " + outFile);
                    }
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IllegalStateException("Cannot create parent dir: " + parent);
                    }
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        int n;
                        while ((n = zis.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                        }
                    }
                }
                zis.closeEntry();
            }
            if (!isValidModelDir(tmp)) {
                Log.e(TAG, "Bundled voice model archive missing am/ or conf/model.conf");
                deleteRecursively(tmp);
                return null;
            }
            try (FileOutputStream marker = new FileOutputStream(new File(tmp, BUNDLED_MODEL_MARKER))) {
                String id = topPrefix.isEmpty() ? BUNDLED_MODEL_ASSET : topPrefix.replace("/", "");
                marker.write(id.getBytes(StandardCharsets.UTF_8));
            }
            deleteRecursively(dest);
            if (!tmp.renameTo(dest)) {
                Log.e(TAG, "Failed to move extracted voice model into " + dest);
                deleteRecursively(tmp);
                return null;
            }
            Log.i(TAG, "Bundled voice model extracted to " + dest.getAbsolutePath());
            return dest;
        } catch (FileNotFoundException missing) {
            deleteRecursively(tmp);
            return null;
        } catch (Throwable t) {
            CockpitLogger.e(TAG, "Bundled voice model extraction failed", t);
            deleteRecursively(tmp);
            return null;
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static String readSmallFile(File f) {
        if (f == null || !f.isFile()) return "";
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] data = new byte[(int) Math.min(f.length(), 256L)];
            int n = fis.read(data);
            return n > 0 ? new String(data, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    public void setDynamicCommandPhrases(List<String> phrases) {
        if (phrases == null) return;
        Set<String> cleaned = new LinkedHashSet<>();
        for (String p : phrases) {
            if (p == null) continue;
            String norm = p.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]+", " ").replaceAll("\\s+", " ").trim();
            if (norm.length() >= 3 && norm.length() <= 48) {
                cleaned.add(norm);
                if (cleaned.size() >= 120) break;
            }
        }
        this.dynamicCommandPhrases = new ArrayList<>(cleaned);
        this.grammarDirty = true;
    }

    private String buildCmdGrammarJson() {
        List<String> dyn = this.dynamicCommandPhrases;
        if (dyn == null || dyn.isEmpty()) return VOSK_CMD_GRAMMAR;
        String base = VOSK_CMD_GRAMMAR.trim();
        int unkIdx = base.lastIndexOf("\"[unk]\"]");
        if (unkIdx < 0) return VOSK_CMD_GRAMMAR;
        StringBuilder sb = new StringBuilder(base.length() + dyn.size() * 24);
        sb.append(base, 0, unkIdx);
        for (String p : dyn) {
            sb.append('"').append(p).append("\",");
        }
        sb.append("\"[unk]\"]");
        return sb.toString();
    }

    public int getWakeMode() { return wakeMode; }
    public String getEngineName() { return activeEngineName; }
    public boolean isModelReady() { return modelReady; }
    public boolean isSherpaActive() { return false; }

    private boolean hasRecordPermission() {
        return appContext != null
                && appContext.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    public String idleLabel() {
        if (!modelReady) return "Loading...";
        if (!hasRecordPermission()) return "Allow mic";
        if (externalMicPaused) return "Mic yielded";
        if (wakeMode == WAKE_HEY_CAR_FORD) return "Say Hey Car";
        if (wakeMode == WAKE_SINGLE_HEY) return "Say Car / Hey";
        return "Tap to speak";
    }

    public void setWakeMode(int mode) {
        this.wakeMode = mode;
        stopCapture();
        if (!modelReady) {
            postState(false, false, mode, "Loading...");
            return;
        }
        if (mode != WAKE_TAP_ONLY && !externalMicPaused) {
            startLoopInternal();
        }
        statusHoldUntilMs = 0L;
        postState(true, commandWindowActive, mode, idleLabel());
    }

    public void listenForCommandOnce(boolean silentFollowup) {
        if (!modelReady) {
            postState(false, false, wakeMode, "Loading voice...");
            return;
        }
        if (!hasRecordPermission()) {
            postState(true, false, wakeMode, "Allow mic");
            return;
        }
        if (externalMicPaused) {
            postState(true, false, wakeMode, "Mic busy (Call/CarPlay)");
            return;
        }
        if (!silentFollowup && commandWindowActive && running) {
            commandWindowActive = false;
            if (wakeMode == WAKE_TAP_ONLY) stopCapture();
            statusHoldUntilMs = 0L;
            postState(true, false, wakeMode, idleLabel());
            return;
        }
        commandWindowActive = true;
        commandWindowDeadlineMs = System.currentTimeMillis() + HARD_LISTEN_CAP_MS;
        main.removeCallbacks(listenWatchdog);
        main.postDelayed(listenWatchdog, HARD_LISTEN_CAP_MS + 800L);
        if (!silentFollowup) playChime();
        startLoopInternal();
        postState(true, true, wakeMode, "Listening...");
    }

    public synchronized void pauseForExternalMic(String reason) {
        if (externalMicPaused) return;
        externalMicPaused = true;
        commandWindowActive = false;
        stopCapture();
        postState(modelReady, false, wakeMode, reason != null ? reason : "Mic paused");
    }

    public synchronized void resumeFromExternalMic() {
        if (!externalMicPaused) return;
        externalMicPaused = false;
        if (modelReady && wakeMode != WAKE_TAP_ONLY) {
            startLoopInternal();
        }
        postState(modelReady, false, wakeMode, idleLabel());
    }

    public void holdStatus(String text, long durationMs) {
        statusHoldUntilMs = System.currentTimeMillis() + durationMs;
        postState(modelReady, false, wakeMode, text);
    }

    public void shutdown() {
        wakeMode = WAKE_TAP_ONLY;
        commandWindowActive = false;
        stopCapture();
        if (voskModel != null) {
            try { voskModel.close(); } catch (Throwable ignored) {}
            voskModel = null;
        }
        modelReady = false;
    }

    public synchronized void ensureListening() {
        if (!modelReady || externalMicPaused || wakeMode == WAKE_TAP_ONLY) return;
        if (!hasRecordPermission()) {
            postState(true, false, wakeMode, "Allow mic");
            return;
        }
        if (!running) {
            startLoopInternal();
        }
        if (!commandWindowActive) {
            postState(true, false, wakeMode, idleLabel());
        }
    }

    private synchronized void startLoopInternal() {
        if (running || !modelReady || externalMicPaused) return;
        if (!hasRecordPermission()) {
            postState(modelReady, false, wakeMode, "Allow mic");
            return;
        }
        running = true;
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                if (voskModel != null) runVoskLoop();
            }
        }, "Voice-Capture");
        worker.start();
    }

    private synchronized void stopCapture() {
        running = false;
        AudioRecord r = activeRecord;
        if (r != null) {
            try { r.stop(); } catch (Throwable ignored) {}
        }
        Thread t = worker;
        if (t != null) {
            t.interrupt();
            try { t.join(800); } catch (InterruptedException ignored) {}
            worker = null;
        }
    }

    private void runVoskLoop() {
        AudioRecord rec = null;
        Recognizer wakeRec = null;
        Recognizer openRec = null;
        int currentWakeMode = this.wakeMode;
        short[] uttBuf = new short[MAX_UTT_SAMPLES];
        int uttLen = 0;

        try {
            int minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, 4096));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                postState(modelReady, false, wakeMode, "Mic busy");
                return;
            }
            activeRecord = rec;

            String wakeGram = (currentWakeMode == WAKE_SINGLE_HEY) ? WAKE_GRAMMAR_HEY : WAKE_GRAMMAR_PHRASES;
            wakeRec = new Recognizer(voskModel, (float) SAMPLE_RATE, wakeGram);
            // Guided automotive command grammar + dynamic USB song/place phrases;
            // unknown phrases ([unk]) still trigger a fast open-vocab pass on uttBuf.
            openRec = new Recognizer(voskModel, (float) SAMPLE_RATE, buildCmdGrammarJson());
            grammarDirty = false;

            rec.startRecording();
            short[] pcm = new short[1600];
            short[] preRoll = new short[PRE_ROLL_SAMPLES];
            int preRollHead = 0;
            int preRollCount = 0;
            boolean prevCmdMode = commandWindowActive;
            long windowStartMs = commandWindowActive ? System.currentTimeMillis() : 0L;
            long speechDetectedMs = 0L;
            long lastSpeechMs = System.currentTimeMillis();
            long lastWakeMs = 0L;
            boolean heardAnySpeech = false;
            boolean wakeIdle = false;
            String standaloneCand = "";
            long standaloneSinceMs = 0L;

            while (running) {
                long now = System.currentTimeMillis();
                if (grammarDirty && !commandWindowActive) {
                    grammarDirty = false;
                    try { openRec.close(); } catch (Throwable ignored) {}
                    openRec = new Recognizer(voskModel, (float) SAMPLE_RATE, buildCmdGrammarJson());
                }
                if (statusHoldUntilMs > 0L && !commandWindowActive && now >= statusHoldUntilMs) {
                    statusHoldUntilMs = 0L;
                    postState(true, false, wakeMode, idleLabel());
                }

                // Transition check MUST run BEFORE timeout check so windowStartMs is initialized on tap!
                if (commandWindowActive != prevCmdMode) {
                    if (commandWindowActive) {
                        openRec.reset();
                        uttLen = 0;
                        heardAnySpeech = false;
                        windowStartMs = now;
                        commandWindowDeadlineMs = now + HARD_LISTEN_CAP_MS;
                        lastSpeechMs = now;
                        speechDetectedMs = 0L;
                    } else {
                        wakeRec.reset();
                    }
                    prevCmdMode = commandWindowActive;
                }

                boolean silentTimeout = commandWindowActive && !heardAnySpeech
                        && windowStartMs > 0L && (now - windowStartMs) > SILENT_TIMEOUT_MS;
                boolean hardCapHit = commandWindowActive && windowStartMs > 0L
                        && (now > commandWindowDeadlineMs || (now - windowStartMs) > HARD_LISTEN_CAP_MS);
                if (silentTimeout || hardCapHit) {
                    main.removeCallbacks(listenWatchdog);
                    Log.i(TAG, "Command window ended (silent=" + silentTimeout + ", hardCap=" + hardCapHit + ")");
                    String gramText = heardAnySpeech ? parseJsonField(openRec.getFinalResult(), "text") : "";
                    commandWindowActive = false;
                    prevCmdMode = false;
                    heardAnySpeech = false;
                    windowStartMs = 0L;
                    openRec.reset();
                    wakeRec.reset();
                    if (silentTimeout || gramText == null || gramText.trim().isEmpty()) {
                        postState(true, false, wakeMode, idleLabel());
                    } else {
                        emitHybridUtterance(gramText, uttBuf, uttLen);
                    }
                    uttLen = 0;
                    if (wakeMode == WAKE_TAP_ONLY) break;
                }

                int n = rec.read(pcm, 0, pcm.length);
                if (n <= 0) continue;

                double db = computeRmsDb(pcm, n);
                lastMicDb = db;

                if (!commandWindowActive) {
                    // Maintain tiny 300ms pre-roll ring buffer for one-breath "Car mute" / "Car open maps"
                    for (int i = 0; i < n; i++) {
                        preRoll[preRollHead] = pcm[i];
                        preRollHead = (preRollHead + 1) % PRE_ROLL_SAMPLES;
                        if (preRollCount < PRE_ROLL_SAMPLES) preRollCount++;
                    }
                    if (db <= wakeThresholdDb() && (now - lastSpeechMs) > 1200L) {
                        if (!wakeIdle) {
                            wakeRec.reset();
                            wakeIdle = true;
                        }
                        standaloneCand = "";
                        standaloneSinceMs = 0L;
                        continue;
                    }
                    wakeIdle = false;
                    if (db > wakeThresholdDb()) lastSpeechMs = now;

                    boolean isFinal = wakeRec.acceptWaveForm(pcm, n);
                    String text = parseJsonField(isFinal ? wakeRec.getResult() : wakeRec.getPartialResult(),
                            isFinal ? "text" : "partial");

                    boolean isStandalone = (currentWakeMode == WAKE_SINGLE_HEY)
                            && ("car".equals(text) || "ford".equals(text) || "hey".equals(text));
                    if (isStandalone) {
                        if (!text.equals(standaloneCand)) {
                            standaloneCand = text;
                            standaloneSinceMs = now;
                        }
                    } else {
                        standaloneCand = "";
                        standaloneSinceMs = 0L;
                    }

                    boolean standaloneReady = isStandalone && isFinal && (now - standaloneSinceMs) >= 350L;
                    boolean matched = standaloneReady
                            || text.contains("hey car") || text.contains("hey ford")
                            || text.contains("okay car") || text.contains("okay ford");
                    if (matched && (now - lastWakeMs) > 2200L) {
                        CockpitLogger.i(TAG, "Vosk wake matched: [" + text + "]");
                        standaloneCand = "";
                        standaloneSinceMs = 0L;
                        lastWakeMs = now;
                        wakeRec.reset();
                        openRec.reset();
                        uttLen = 0;
                        // Feed 300ms pre-roll only if trailing speech stayed clearly above noise right after wake word
                        if (preRollCount > 0 && db > wakeThresholdDb()) {
                            short[] tail = new short[preRollCount];
                            int start = (preRollHead - preRollCount + PRE_ROLL_SAMPLES) % PRE_ROLL_SAMPLES;
                            for (int i = 0; i < preRollCount; i++) {
                                tail[i] = preRoll[(start + i) % PRE_ROLL_SAMPLES];
                            }
                            openRec.acceptWaveForm(tail, tail.length);
                            int copy = Math.min(tail.length, MAX_UTT_SAMPLES);
                            System.arraycopy(tail, 0, uttBuf, 0, copy);
                            uttLen = copy;
                        }
                        preRollCount = 0;
                        heardAnySpeech = false;
                        statusHoldUntilMs = 0L;
                        commandWindowActive = true;
                        prevCmdMode = true;
                        windowStartMs = System.currentTimeMillis();
                        commandWindowDeadlineMs = windowStartMs + HARD_LISTEN_CAP_MS;
                        lastSpeechMs = windowStartMs;
                        speechDetectedMs = 0L;
                        main.removeCallbacks(listenWatchdog);
                        main.postDelayed(listenWatchdog, HARD_LISTEN_CAP_MS + 800L);
                        playChime();
                        postState(true, true, wakeMode, "Listening...");
                    }
                } else {
                    if (uttLen + n <= MAX_UTT_SAMPLES) {
                        System.arraycopy(pcm, 0, uttBuf, uttLen, n);
                        uttLen += n;
                    }
                    if (db > wakeThresholdDb() - 2.0) {
                        lastSpeechMs = now;
                        if (speechDetectedMs == 0L) speechDetectedMs = now;
                        heardAnySpeech = true;
                    }
                    boolean isFinal = openRec.acceptWaveForm(pcm, n);
                    String partial = !isFinal ? parseJsonField(openRec.getPartialResult(), "partial") : "";
                    if (!partial.isEmpty() && !"[unk]".equals(partial)) {
                        postState(true, true, wakeMode, partial.replace("[unk]", "").trim());
                    }
                    boolean pauseAfterSpeech = heardAnySpeech && speechDetectedMs > 0L
                            && (now - speechDetectedMs) > 550L && (now - lastSpeechMs) > 1100L;
                    if (isFinal || pauseAfterSpeech) {
                        String text = isFinal
                                ? parseJsonField(openRec.getResult(), "text")
                                : parseJsonField(openRec.getFinalResult(), "text");
                        String clean = text != null ? text.trim() : "";
                        if (clean.isEmpty() && !heardAnySpeech) {
                            openRec.reset();
                            continue;
                        }
                        if (clean.length() <= 3 && !"[unk]".equals(clean) && (now - windowStartMs) < 1800L) {
                            continue;
                        }
                        CockpitLogger.i(TAG, "Vosk grammar utterance: [" + clean + "]");
                        main.removeCallbacks(listenWatchdog);
                        commandWindowActive = false;
                        prevCmdMode = false;
                        windowStartMs = 0L;
                        heardAnySpeech = false;
                        openRec.reset();
                        wakeRec.reset();
                        emitHybridUtterance(clean, uttBuf, uttLen);
                        uttLen = 0;
                        if (wakeMode == WAKE_TAP_ONLY) break;
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Vosk loop error", t);
            postState(modelReady, false, wakeMode, "Voice paused");
        } finally {
            running = false;
            activeRecord = null;
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) {}
                try { rec.release(); } catch (Throwable ignored) {}
            }
            if (wakeRec != null) { try { wakeRec.close(); } catch (Throwable ignored) {} }
            if (openRec != null) { try { openRec.close(); } catch (Throwable ignored) {} }
        }
    }

    private void emitHybridUtterance(String gramText, short[] uttBuf, int uttLen) {
        String cleanGram = gramText != null ? gramText.replace("[unk]", " ").replaceAll("\\s+", " ").trim() : "";
        boolean hasUnk = gramText != null && gramText.contains("[unk]");
        if (!hasUnk && !cleanGram.isEmpty()) {
            dispatchSpeech(cleanGram);
            return;
        }
        String freeText = runVoskOpenPass(uttBuf, uttLen);
        CockpitLogger.i(TAG, "Vosk open pass: [" + freeText + "] (gram=[" + gramText + "])");
        String best = !freeText.isEmpty() ? freeText : cleanGram;
        // Ignore tiny 1-2 char open-pass noise artifacts (e.g. "la", "uh") when grammar matched nothing
        if (cleanGram.isEmpty() && best.length() <= 2) {
            postState(true, false, wakeMode, idleLabel());
            return;
        }
        if (!best.isEmpty()) dispatchSpeech(best);
        else postState(true, false, wakeMode, idleLabel());
    }

    private String runVoskOpenPass(short[] uttBuf, int uttLen) {
        if (voskModel == null || uttLen < 1600) return "";
        Recognizer r = null;
        try {
            r = new Recognizer(voskModel, (float) SAMPLE_RATE);
            int pos = 0;
            while (pos < uttLen) {
                int chunk = Math.min(3200, uttLen - pos);
                short[] slice = (pos == 0 && chunk == uttLen) ? uttBuf : java.util.Arrays.copyOfRange(uttBuf, pos, pos + chunk);
                r.acceptWaveForm(slice, chunk);
                pos += chunk;
            }
            return parseJsonField(r.getFinalResult(), "text");
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (r != null) { try { r.close(); } catch (Throwable ignored) {} }
        }
    }

    private static double computeRmsDb(short[] pcm, int n) {
        double sumSq = 0.0;
        for (int i = 0; i < n; i++) {
            double s = pcm[i];
            sumSq += s * s;
        }
        double rms = Math.sqrt(sumSq / n);
        return 20.0 * Math.log10(Math.max(1.0, rms) / 32767.0);
    }

    private static String parseJsonField(String json, String key) {
        if (json == null || json.isEmpty()) return "";
        try {
            return new JSONObject(json).optString(key, "").trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void playChime() {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 24);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 55);
            main.postDelayed(new Runnable() {
                @Override public void run() { try { tg.release(); } catch (Throwable ignored) {} }
            }, 180);
        } catch (Throwable ignored) {}
    }

    private void postState(final boolean ready, final boolean cmd, final int mode, final String text) {
        lastStatus = text;
        if (callback == null) return;
        main.post(new Runnable() {
            @Override public void run() { callback.onVoiceState(ready, cmd, mode, text, activeEngineName); }
        });
    }

    private void dispatchSpeech(final String transcript) {
        if (callback == null) return;
        main.post(new Runnable() {
            @Override public void run() { callback.onSpeechRecognized(transcript); }
        });
    }

    public String getStatusText() {
        return lastStatus;
    }
}
