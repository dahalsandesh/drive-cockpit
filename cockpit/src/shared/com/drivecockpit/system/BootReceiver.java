package com.drivecockpit.system;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.drivecockpit.voice.VoiceAssistantService;

/**
 * Ensures hands-free voice Co-Pilot & persistent cockpit services restart cleanly
 * after power-off, full reboot, or Chinese head-unit ACC QuickBoot wake-up.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "DriveBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String act = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(act)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(act)
                || "android.intent.action.QUICKBOOT_POWERON".equals(act)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(act)) {
            CockpitLogger.init(context);
            CockpitLogger.i(TAG, "Starting DriveCockpit voice service after " + act);
            try {
                Intent si = new Intent(context, VoiceAssistantService.class);
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(si);
                else context.startService(si);
            } catch (Throwable t) {
                CockpitLogger.w(TAG, "Deferred boot start (likely awaiting first unlock/permission): " + t.getMessage());
            }
        }
    }
}
