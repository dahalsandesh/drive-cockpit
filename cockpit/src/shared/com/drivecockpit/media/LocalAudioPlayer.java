package com.drivecockpit.media;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.util.Log;

import java.util.Collections;
import java.util.List;

/**
 * Built-in offline MediaPlayer + MediaSession queue for instant exact-track playback
 * of local & USB songs by voice ("Open music and play When December Ends") while keeping
 * Home MediaStrip, MediaBridge, Next/Prev/Pause, and AudioFocus ducking working seamlessly.
 */
public class LocalAudioPlayer implements MediaPlayer.OnCompletionListener, MediaPlayer.OnPreparedListener,
        MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener {
    private static final String TAG = "EcoSportAudio";
    private static final String PREF_AUDIO = "ecosport_audio_state";
    private static final String KEY_LAST_URI = "last_uri";
    private static final String KEY_LAST_POS = "last_pos_ms";

    private final Context appContext;
    private final AudioManager audioManager;
    private final MediaSession mediaSession;
    private final SharedPreferences prefs;
    private MediaPlayer player;
    private AudioFocusRequest focusRequest;
    private int pendingSeekMs = 0;

    private List<LocalMediaIndex.MediaItem> queue = Collections.emptyList();
    private int currentIndex = -1;
    private boolean playing = false;
    private boolean pausedByDuck = false;
    private boolean hasFocus = false;

    public LocalAudioPlayer(Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        this.prefs = appContext.getSharedPreferences(PREF_AUDIO, Context.MODE_PRIVATE);
        this.mediaSession = new MediaSession(appContext, "EcoSportLocalMusic");
        this.mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onStop() { stop(); }
        });
        this.mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        this.mediaSession.setActive(true);
    }

    public synchronized void playTrack(LocalMediaIndex.MediaItem target, List<LocalMediaIndex.MediaItem> allTracks) {
        if (target == null) return;
        this.queue = (allTracks != null && !allTracks.isEmpty()) ? allTracks : Collections.singletonList(target);
        this.currentIndex = 0;
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).uri.equals(target.uri)) {
                currentIndex = i;
                break;
            }
        }
        startCurrentTrack();
    }

    public synchronized boolean isActive() {
        return player != null && currentIndex >= 0 && currentIndex < queue.size();
    }

    public synchronized boolean isPlaying() {
        return playing && player != null;
    }

    public synchronized String getCurrentTitle() {
        if (currentIndex < 0 || currentIndex >= queue.size()) return "";
        return queue.get(currentIndex).title;
    }

    public synchronized void togglePlayPause() {
        if (playing) pause();
        else resume();
    }

    public synchronized void pause() {
        if (player != null && playing) {
            savePlaybackCursor();
            try { player.pause(); } catch (Throwable ignored) {}
            playing = false;
            updateSessionState(PlaybackState.STATE_PAUSED);
        }
    }

    public synchronized boolean resumeSavedOrFirst(List<LocalMediaIndex.MediaItem> library) {
        if (isActive()) {
            resume();
            return true;
        }
        if (library == null || library.isEmpty()) return false;
        String savedUri = prefs.getString(KEY_LAST_URI, "");
        int savedPos = prefs.getInt(KEY_LAST_POS, 0);
        LocalMediaIndex.MediaItem match = library.get(0);
        if (!savedUri.isEmpty()) {
            for (LocalMediaIndex.MediaItem item : library) {
                if (item.uri != null && savedUri.equals(item.uri.toString())) {
                    match = item;
                    pendingSeekMs = Math.max(0, savedPos);
                    break;
                }
            }
        }
        playTrack(match, library);
        return true;
    }

    private void savePlaybackCursor() {
        try {
            if (currentIndex >= 0 && currentIndex < queue.size()) {
                LocalMediaIndex.MediaItem cur = queue.get(currentIndex);
                int pos = (player != null) ? player.getCurrentPosition() : 0;
                prefs.edit()
                        .putString(KEY_LAST_URI, cur.uri != null ? cur.uri.toString() : "")
                        .putInt(KEY_LAST_POS, Math.max(0, pos))
                        .apply();
            }
        } catch (Throwable ignored) {}
    }

    public synchronized void resume() {
        if (player != null && !playing) {
            if (requestAudioFocus()) {
                try {
                    player.setVolume(1.0f, 1.0f);
                    player.start();
                    playing = true;
                    updateSessionState(PlaybackState.STATE_PLAYING);
                } catch (Throwable ignored) {}
            }
        } else if (!isActive() && !queue.isEmpty()) {
            currentIndex = 0;
            startCurrentTrack();
        }
    }

    public synchronized void next() {
        if (queue.isEmpty()) return;
        currentIndex = (currentIndex + 1) % queue.size();
        startCurrentTrack();
    }

    public synchronized void prev() {
        if (queue.isEmpty()) return;
        currentIndex = (currentIndex - 1 + queue.size()) % queue.size();
        startCurrentTrack();
    }

    public synchronized void duck(boolean enable) {
        if (player == null) return;
        try {
            player.setVolume(enable ? 0.22f : 1.0f, enable ? 0.22f : 1.0f);
        } catch (Throwable ignored) {}
    }

    public synchronized void stop() {
        savePlaybackCursor();
        releasePlayerOnly();
        abandonFocus();
        updateSessionState(PlaybackState.STATE_STOPPED);
    }

    public void shutdown() {
        stop();
        try { mediaSession.setActive(false); mediaSession.release(); } catch (Throwable ignored) {}
    }

    private void startCurrentTrack() {
        if (currentIndex < 0 || currentIndex >= queue.size()) return;
        LocalMediaIndex.MediaItem item = queue.get(currentIndex);
        if (item.uri != null) {
            prefs.edit().putString(KEY_LAST_URI, item.uri.toString()).putInt(KEY_LAST_POS, 0).apply();
        }
        releasePlayerOnly();
        if (!requestAudioFocus()) {
            Log.w(TAG, "AudioFocus denied for track: " + item.title);
        }
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build());
            player.setDataSource(appContext, item.uri);
            player.setOnPreparedListener(this);
            player.setOnCompletionListener(this);
            player.setOnErrorListener(this);
            player.prepareAsync();
            updateMetadata(item);
            updateSessionState(PlaybackState.STATE_BUFFERING);
        } catch (Throwable t) {
            Log.e(TAG, "Failed playing " + item.title, t);
            releasePlayerOnly();
        }
    }

    private void releasePlayerOnly() {
        playing = false;
        if (player != null) {
            try { player.stop(); } catch (Throwable ignored) {}
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
    }

    private boolean requestAudioFocus() {
        if (audioManager == null) return true;
        if (hasFocus) return true;
        int res;
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setOnAudioFocusChangeListener(this)
                    .build();
            res = audioManager.requestAudioFocus(focusRequest);
        } else {
            res = audioManager.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        hasFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        return hasFocus;
    }

    private void abandonFocus() {
        if (audioManager == null || !hasFocus) return;
        hasFocus = false;
        if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
            try { audioManager.abandonAudioFocusRequest(focusRequest); } catch (Throwable ignored) {}
        } else {
            try { audioManager.abandonAudioFocus(this); } catch (Throwable ignored) {}
        }
    }

    private void updateMetadata(LocalMediaIndex.MediaItem item) {
        MediaMetadata.Builder mb = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, item.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,
                        item.artist.isEmpty() ? "EcoSport Local Music" : item.artist);
        mediaSession.setMetadata(mb.build());
    }

    private void updateSessionState(int state) {
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP;
        mediaSession.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                .build());
    }

    @Override
    public synchronized void onPrepared(MediaPlayer mp) {
        if (mp != player) return;
        if (pendingSeekMs > 0) {
            try {
                if (pendingSeekMs < mp.getDuration()) mp.seekTo(pendingSeekMs);
            } catch (Throwable ignored) {}
            pendingSeekMs = 0;
        }
        mp.setVolume(1.0f, 1.0f);
        mp.start();
        playing = true;
        pausedByDuck = false;
        updateSessionState(PlaybackState.STATE_PLAYING);
    }

    @Override
    public synchronized void onCompletion(MediaPlayer mp) {
        if (mp != player) return;
        next();
    }

    @Override
    public synchronized boolean onError(MediaPlayer mp, int what, int extra) {
        Log.e(TAG, "MediaPlayer err what=" + what + " extra=" + extra);
        releasePlayerOnly();
        updateSessionState(PlaybackState.STATE_ERROR);
        return true;
    }

    @Override
    public synchronized void onAudioFocusChange(int focusChange) {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
            hasFocus = false;
            stop();
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (playing) {
                pausedByDuck = true;
                pause();
            }
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            duck(true);
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            duck(false);
            if (pausedByDuck) {
                pausedByDuck = false;
                resume();
            }
        }
    }
}
