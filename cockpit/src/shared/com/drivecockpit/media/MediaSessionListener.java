package com.drivecockpit.media;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.List;

/**
 * Optional NotificationListenerService that captures active Android MediaSession
 * track titles and playback state across Spotify, YouTube, and media players.
 */
public class MediaSessionListener extends NotificationListenerService {
    public static volatile String currentTitle = "";
    public static volatile String currentArtist = "";
    public static volatile String currentPackage = "";
    public static volatile boolean currentPlaying = false;

    private MediaSessionManager sessionManager;
    private final MediaSessionManager.OnActiveSessionsChangedListener listener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    updateFromControllers(controllers);
                }
            };

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            sessionManager = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sessionManager != null) {
                ComponentName cn = new ComponentName(this, MediaSessionListener.class);
                sessionManager.addOnActiveSessionsChangedListener(listener, cn);
                updateFromControllers(sessionManager.getActiveSessions(cn));
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        try {
            if (sessionManager != null) {
                sessionManager.removeOnActiveSessionsChangedListener(listener);
            }
        } catch (Throwable ignored) {}
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        refreshNow(this);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        refreshNow(this);
    }

    public static void refreshNow(Context context) {
        try {
            MediaSessionManager mgr = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (mgr == null) return;
            ComponentName cn = new ComponentName(context, MediaSessionListener.class);
            updateFromControllers(mgr.getActiveSessions(cn));
        } catch (Throwable ignored) {}
    }

    private static void updateFromControllers(List<MediaController> controllers) {
        if (controllers == null || controllers.isEmpty()) {
            currentTitle = "";
            currentArtist = "";
            currentPackage = "";
            currentPlaying = false;
            return;
        }
        MediaController chosen = controllers.get(0);
        for (MediaController mc : controllers) {
            PlaybackState st = mc.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                chosen = mc;
                break;
            }
        }
        MediaMetadata meta = chosen.getMetadata();
        PlaybackState state = chosen.getPlaybackState();
        currentPackage = chosen.getPackageName() != null ? chosen.getPackageName() : "";
        currentPlaying = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        if (meta != null) {
            String t = meta.getString(MediaMetadata.METADATA_KEY_TITLE);
            String a = meta.getString(MediaMetadata.METADATA_KEY_ARTIST);
            currentTitle = t != null ? t.trim() : "";
            currentArtist = a != null ? a.trim() : "";
        } else {
            currentTitle = "";
            currentArtist = "";
        }
    }
}
