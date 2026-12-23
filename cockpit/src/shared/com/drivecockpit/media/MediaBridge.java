package com.drivecockpit.media;

import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;

/**
 * Unified cockpit media readout & AVRCP/local playback key dispatcher.
 */
public class MediaBridge {
    private final Context appContext;
    private final AudioManager audioManager;

    public static class NowPlaying {
        public String title;
        public String subtitle;
        public boolean playing;
    }

    public MediaBridge(Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
    }

    public NowPlaying query(String flyActiveMedia) {
        MediaSessionListener.refreshNow(appContext);
        NowPlaying np = new NowPlaying();
        boolean audioActive = audioManager != null && audioManager.isMusicActive();

        if (MediaSessionListener.currentTitle != null && !MediaSessionListener.currentTitle.isEmpty()) {
            np.title = MediaSessionListener.currentTitle;
            np.subtitle = (MediaSessionListener.currentArtist != null && !MediaSessionListener.currentArtist.isEmpty())
                    ? MediaSessionListener.currentArtist
                    : prettyPackage(MediaSessionListener.currentPackage);
            np.playing = MediaSessionListener.currentPlaying || audioActive;
            return np;
        }

        String src = prettySource(flyActiveMedia);
        if (audioActive) {
            np.title = src.isEmpty() ? "Audio Playing" : src;
            np.subtitle = "Playing";
            np.playing = true;
        } else {
            np.title = (src.isEmpty() || "AUX Input".equals(src)) ? "Cabin Audio" : src + " Paused";
            np.subtitle = "Paused";
            np.playing = false;
        }
        return np;
    }

    public void sendMediaKey(int keyCode) {
        if (audioManager == null) return;
        long now = SystemClock.uptimeMillis();
        audioManager.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        audioManager.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    private static String prettySource(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String r = raw.trim().toLowerCase();
        if (r.contains("radio")) return "FM Radio";
        if (r.contains("bt") || r.contains("a2dp")) return "Bluetooth Audio";
        if (r.contains("music")) return "USB Music";
        if (r.contains("video")) return "Video Player";
        if (r.contains("aux")) return "AUX Input";
        if (r.contains("carletter")) return "CarPlay";
        return raw.trim();
    }

    private static String prettyPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "Media";
        if (pkg.contains("youtube")) return "YouTube";
        if (pkg.contains("spotify")) return "Spotify";
        if (pkg.contains("flyaudio.media.music")) return "USB Music";
        if (pkg.contains("flyaudio.btmusic")) return "BT Music";
        int idx = pkg.lastIndexOf('.');
        return idx >= 0 ? pkg.substring(idx + 1) : pkg;
    }
}
