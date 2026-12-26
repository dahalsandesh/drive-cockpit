package com.drivecockpit.voice;

import com.drivecockpit.media.LocalAudioPlayer;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import com.drivecockpit.system.CockpitLogger;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Zero-lag offline voice output engine:
 * 1. Instant 0 ms playback of pre-rendered Piper Amy neural OGG clips in assets/tts/ (0% CPU).
 * 2. Fast (< 100 ms) Android TextToSpeech (eSpeak NG / system TTS) for dynamic song titles,
 *    speed, temperature, time, and custom queries.
 */
public class OfflineTtsEngine {
    private static final String TAG = "EcoSportTTS";

    public static final int MODE_FULL = 0;
    public static final int MODE_BRIEF = 1;
    public static final int MODE_MUTED = 2;

    private final Context appContext;
    private final AudioManager audioManager;
    private final LocalAudioPlayer localAudioPlayer;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> cachedClips = new HashMap<>();

    private volatile int speakMode = MODE_BRIEF;
    private volatile TextToSpeech sysTts;
    private volatile boolean sysTtsReady;
    private MediaPlayer activeClipPlayer;

    public OfflineTtsEngine(Context context, LocalAudioPlayer localAudioPlayer) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        this.localAudioPlayer = localAudioPlayer;
        loadCachedClipIndex();
        initAndroidTtsFallback();
    }

    public void setSpeakMode(int mode) {
        this.speakMode = mode;
    }

    public int getSpeakMode() {
        return speakMode;
    }

    public boolean isNeuralReady() {
        return !cachedClips.isEmpty() || sysTtsReady;
    }

    private void loadCachedClipIndex() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(
                    appContext.getAssets().open("tts/index.txt"), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                int tab = line.indexOf('\t');
                if (tab > 0) {
                    cachedClips.put(line.substring(0, tab), "tts/" + line.substring(tab + 1).trim());
                }
            }
            CockpitLogger.i(TAG, "Loaded " + cachedClips.size() + " instant Piper OGG clips");
        } catch (Throwable t) {
            CockpitLogger.w(TAG, "No cached TTS clips found: " + t.getMessage());
        } finally {
            if (br != null) try { br.close(); } catch (Throwable ignored) {}
        }
    }

    private void initAndroidTtsFallback() {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    sysTts = new TextToSpeech(appContext, new TextToSpeech.OnInitListener() {
                        @Override
                        public void onInit(int status) {
                            if (status == TextToSpeech.SUCCESS && sysTts != null) {
                                int r = sysTts.setLanguage(Locale.US);
                                sysTtsReady = (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED);
                                try {
                                    // Prefer a softer female variant (e.g. eSpeak +f3 / Google female) over default bassy voice
                                    Set<Voice> voices = sysTts.getVoices();
                                    if (voices != null) {
                                        for (Voice v : voices) {
                                            String vn = v.getName() != null ? v.getName().toLowerCase(Locale.ROOT) : "";
                                            if (vn.contains("en") && (vn.contains("f3") || vn.contains("f2")
                                                    || vn.contains("female") || vn.contains("sfg") || vn.contains("tpf"))) {
                                                sysTts.setVoice(v);
                                                break;
                                            }
                                        }
                                    }
                                    sysTts.setPitch(1.10f);
                                    sysTts.setSpeechRate(0.95f);
                                } catch (Throwable ignored) {}
                                CockpitLogger.i(TAG, "System fast TTS ready=" + sysTtsReady + " engine=" + sysTts.getDefaultEngine());
                            }
                        }
                    });
                } catch (Throwable ignored) {}
            }
        });
    }

    public void speak(final String fullText, final String briefText, final Runnable onDone) {
        if (speakMode == MODE_MUTED) {
            if (onDone != null) main.post(onDone);
            return;
        }
        final String toSpeak = (speakMode == MODE_BRIEF && briefText != null && !briefText.isEmpty())
                ? briefText : fullText;
        if (toSpeak == null || toSpeak.trim().isEmpty()) {
            if (onDone != null) main.post(onDone);
            return;
        }

        String normKey = normClipKey(toSpeak);
        String assetClip = cachedClips.get(normKey);
        String clipSource = normKey;
        // Brief labels like "Vol +", "Muted", "Done" have no OGG clip; fall back to fullText's studio Piper clip
        // so users hear the sweet neural voice instead of robotic Android eSpeak!
        if (assetClip == null && fullText != null && !fullText.trim().isEmpty()) {
            String fullKey = normClipKey(fullText);
            assetClip = cachedClips.get(fullKey);
            clipSource = fullKey;
            if (assetClip == null) {
                if ("setting volume high.".equals(fullKey)) {
                    assetClip = cachedClips.get("turning volume up.");
                    clipSource = "turning volume up.";
                } else if ("setting volume low.".equals(fullKey)) {
                    assetClip = cachedClips.get("lowering volume.");
                    clipSource = "lowering volume.";
                }
            }
        }
        if (assetClip != null) {
            CockpitLogger.i(TAG, "Piper OGG: [" + clipSource + "]");
            playCachedClip(assetClip, onDone);
            return;
        }
        if (sysTtsReady && sysTts != null) {
            CockpitLogger.i(TAG, "System TTS: [" + toSpeak + "]");
            speakWithAndroidTts(toSpeak, onDone);
            return;
        }
        CockpitLogger.w(TAG, "No TTS engine installed for dynamic reply: [" + toSpeak + "]");
        if (onDone != null) main.post(onDone);
    }

    private static String normClipKey(String s) {
        return s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private synchronized void stopActiveClip() {
        if (activeClipPlayer != null) {
            try { activeClipPlayer.stop(); } catch (Throwable ignored) {}
            try { activeClipPlayer.release(); } catch (Throwable ignored) {}
            activeClipPlayer = null;
        }
    }

    private void playCachedClip(final String assetPath, final Runnable onDone) {
        stopActiveClip();
        if (localAudioPlayer != null) localAudioPlayer.duck(true);
        final AudioFocusRequest req = requestDuckFocus();
        try {
            final AssetFileDescriptor afd = appContext.getAssets().openFd(assetPath);
            final MediaPlayer mp = new MediaPlayer();
            activeClipPlayer = mp;
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            afd.close();
            mp.setVolume(0.88f, 0.88f);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    cleanupClip(m, req, onDone);
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer m, int what, int extra) {
                    cleanupClip(m, req, onDone);
                    return true;
                }
            });
            mp.prepare();
            mp.start();
        } catch (Throwable t) {
            Log.w(TAG, "Cached clip playback error", t);
            abandonDuckFocus(req);
            if (localAudioPlayer != null) localAudioPlayer.duck(false);
            if (onDone != null) main.post(onDone);
        }
    }

    private synchronized void cleanupClip(MediaPlayer m, AudioFocusRequest req, Runnable onDone) {
        if (activeClipPlayer == m) activeClipPlayer = null;
        try { m.release(); } catch (Throwable ignored) {}
        abandonDuckFocus(req);
        if (localAudioPlayer != null) localAudioPlayer.duck(false);
        if (onDone != null) main.post(onDone);
    }

    private void speakWithAndroidTts(String text, final Runnable onDone) {
        if (localAudioPlayer != null) localAudioPlayer.duck(true);
        final AudioFocusRequest req = requestDuckFocus();
        try {
            sysTts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {}
                @Override public void onDone(String utteranceId) { cleanup(); }
                @Override public void onError(String utteranceId) { cleanup(); }
                private void cleanup() {
                    abandonDuckFocus(req);
                    if (localAudioPlayer != null) localAudioPlayer.duck(false);
                    if (onDone != null) main.post(onDone);
                }
            });
            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0.68f);
            sysTts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "eco_" + System.currentTimeMillis());
        } catch (Throwable t) {
            abandonDuckFocus(req);
            if (localAudioPlayer != null) localAudioPlayer.duck(false);
            if (onDone != null) main.post(onDone);
        }
    }

    private AudioFocusRequest requestDuckFocus() {
        if (audioManager == null) return null;
        if (Build.VERSION.SDK_INT >= 26) {
            AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .build();
            audioManager.requestAudioFocus(req);
            return req;
        }
        audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        return null;
    }

    private void abandonDuckFocus(AudioFocusRequest req) {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= 26 && req != null) {
            try { audioManager.abandonAudioFocusRequest(req); } catch (Throwable ignored) {}
        } else {
            try { audioManager.abandonAudioFocus(null); } catch (Throwable ignored) {}
        }
    }

    public void shutdown() {
        stopActiveClip();
        if (sysTts != null) {
            try { sysTts.shutdown(); } catch (Throwable ignored) {}
            sysTts = null;
        }
    }
}
