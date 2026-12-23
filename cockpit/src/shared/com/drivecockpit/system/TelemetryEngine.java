package com.drivecockpit.system;

import com.drivecockpit.config.VariantConfig;
import com.drivecockpit.data.TripStore;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * Fuses GPS (speed, heading, altitude, ODO, 0-60/0-100 acceleration runs) and
 * the RK3326 board's gs_mma7660 3-axis accelerometer (grade/pitch, roll, G-force,
 * smoothness scoring, and speed-compensated cabin volume).
 */
public class TelemetryEngine implements LocationListener, SensorEventListener {
    private static final String PREFS = VariantConfig.PREFS_TELEMETRY;
    private static final String KEY_BASE_X = "calib_gx";
    private static final String KEY_BASE_Y = "calib_gy";
    private static final String KEY_BASE_Z = "calib_gz";
    private static final String KEY_ODO_EXTRA = "odo_base_km";
    private static final String KEY_SVC_ENABLED = "svc_enabled";

    private final Context appContext;
    private final SharedPreferences prefs;
    private final LocationManager locationManager;
    private final SensorManager sensorManager;
    private final AudioManager audioManager;
    private final TripStore tripStore;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Sensor accelSensor;
    private boolean gpsRegistered;
    private boolean accelRegistered;
    private GnssStatus.Callback gnssCallback;

    // Live GPS metrics
    public volatile float speedKmh;
    public volatile float maxSpeedKmh;
    public volatile float bearingDeg;
    public volatile double altitudeM;
    public volatile double lastLat;
    public volatile double lastLon;
    public volatile float gpsAccuracyM = -1f;
    public volatile int satsVisible;
    public volatile int satsUsed;
    public volatile boolean hasGpsFix;
    public volatile boolean hasLocationPerm = true;

    // Trip & Odometer
    public volatile double tripDistKm;
    public volatile double storedTotalKm;
    public volatile long tripStartMs;
    private Location prevFix;
    private long lastFixMs;
    private boolean tripAutoSaved;

    // Acceleration timer (0-60 / 0-100 km/h)
    private enum AccelState { IDLE, ARMED, RUNNING }
    private AccelState accelState = AccelState.IDLE;
    private long stationarySinceMs;
    private long runStartMs;
    public volatile float last0To60Sec = -1f;
    public volatile float last0To100Sec = -1f;
    public volatile String accelStatusText = "Stop to arm";

    // Accelerometer / Inclinometer (m/s^2 -> G)
    private final float[] rawAccel = new float[]{0f, 0f, 9.81f};
    private final float[] slowGravity = new float[]{0f, 0f, 9.81f};
    private boolean gravityInit;
    private float baseGx = 0f, baseGy = 0f, baseGz = 1f;
    public volatile float pitchDeg;
    public volatile float rollDeg;
    public volatile float gradePct;
    public volatile float latG;
    public volatile float longG;
    public volatile float totalDynG;
    public volatile float maxClimbPct;
    public volatile float maxBrakeG;
    public volatile int smoothScore = 100;
    private double smoothPenalty;
    private long sampleCount;

    // Speed-Compensated Volume
    public volatile boolean svcEnabled;
    private int lastSvcBoost = 0;

    public TelemetryEngine(Context context, TripStore store) {
        this.appContext = context.getApplicationContext();
        this.tripStore = store;
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.locationManager = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
        this.sensorManager = (SensorManager) appContext.getSystemService(Context.SENSOR_SERVICE);
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);

        this.baseGx = prefs.getFloat(KEY_BASE_X, 0f);
        this.baseGy = prefs.getFloat(KEY_BASE_Y, 0f);
        this.baseGz = prefs.getFloat(KEY_BASE_Z, 1f);
        normalizeBase();
        this.svcEnabled = prefs.getBoolean(KEY_SVC_ENABLED, false);
        this.storedTotalKm = store.getTotalDistanceKm() + prefs.getFloat(KEY_ODO_EXTRA, 0f);
        this.tripStartMs = System.currentTimeMillis();
    }

    private void normalizeBase() {
        float n = (float) Math.sqrt(baseGx * baseGx + baseGy * baseGy + baseGz * baseGz);
        if (n < 0.01f) {
            baseGx = 0f; baseGy = 0f; baseGz = 1f;
        } else {
            baseGx /= n; baseGy /= n; baseGz /= n;
        }
    }

    public void start() {
        if (sensorManager != null && !accelRegistered) {
            accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (accelSensor != null) {
                accelRegistered = sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI);
            }
        }
        startGps();
    }

    public void startGps() {
        if (locationManager == null || gpsRegistered) return;
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 450L, 0f, this, Looper.getMainLooper());
            if (gnssCallback == null) {
                gnssCallback = new GnssStatus.Callback() {
                    @Override
                    public void onSatelliteStatusChanged(GnssStatus status) {
                        int count = status.getSatelliteCount();
                        int used = 0;
                        for (int i = 0; i < count; i++) {
                            if (status.usedInFix(i)) used++;
                        }
                        satsVisible = count;
                        satsUsed = used;
                    }
                };
            }
            locationManager.registerGnssStatusCallback(gnssCallback, mainHandler);
            gpsRegistered = true;
            hasLocationPerm = true;
        } catch (SecurityException se) {
            hasLocationPerm = false;
        } catch (Throwable ignored) {}
    }

    public void stop() {
        if (sensorManager != null && accelRegistered) {
            sensorManager.unregisterListener(this);
            accelRegistered = false;
        }
        if (locationManager != null && gpsRegistered) {
            try { locationManager.removeUpdates(this); } catch (Throwable ignored) {}
            try {
                if (gnssCallback != null) locationManager.unregisterGnssStatusCallback(gnssCallback);
            } catch (Throwable ignored) {}
            gpsRegistered = false;
        }
        saveTripIfMeaningful(false);
    }

    public void calibrateFlat() {
        float x = slowGravity[0], y = slowGravity[1], z = slowGravity[2];
        float mag = (float) Math.sqrt(x * x + y * y + z * z);
        if (mag > 1.0f) {
            baseGx = x / mag;
            baseGy = y / mag;
            baseGz = z / mag;
            prefs.edit()
                    .putFloat(KEY_BASE_X, baseGx)
                    .putFloat(KEY_BASE_Y, baseGy)
                    .putFloat(KEY_BASE_Z, baseGz)
                    .apply();
            pitchDeg = 0f;
            rollDeg = 0f;
            gradePct = 0f;
        }
    }

    public void setSvcEnabled(boolean enabled) {
        if (!enabled && svcEnabled && lastSvcBoost != 0) {
            applyVolumeDelta(-lastSvcBoost);
            lastSvcBoost = 0;
        }
        svcEnabled = enabled;
        prefs.edit().putBoolean(KEY_SVC_ENABLED, enabled).apply();
    }

    public double getLifetimeOdoKm() {
        return storedTotalKm + tripDistKm;
    }

    public int getTripDurationSec() {
        return (int) Math.max(0L, (System.currentTimeMillis() - tripStartMs) / 1000L);
    }

    public float getTripAvgKmh() {
        int sec = getTripDurationSec();
        if (sec < 5 || tripDistKm <= 0.001) return 0f;
        return (float) (tripDistKm / (sec / 3600.0));
    }

    public boolean saveTripIfMeaningful(boolean forceReset) {
        if (tripDistKm >= 0.05 && !tripAutoSaved) {
            TripStore.TripRecord r = new TripStore.TripRecord();
            r.startMs = tripStartMs;
            r.endMs = System.currentTimeMillis();
            r.distanceKm = tripDistKm;
            r.durationSec = getTripDurationSec();
            r.maxSpeedKmh = maxSpeedKmh;
            r.avgSpeedKmh = getTripAvgKmh();
            r.maxClimbPct = maxClimbPct;
            r.maxBrakeG = maxBrakeG;
            r.smoothScore = smoothScore;
            tripStore.saveTrip(r);
            storedTotalKm += tripDistKm;
            tripAutoSaved = true;
            if (forceReset) resetTripCounters();
            return true;
        }
        if (forceReset) resetTripCounters();
        return false;
    }

    public void resetTripCounters() {
        tripDistKm = 0.0;
        tripStartMs = System.currentTimeMillis();
        maxSpeedKmh = 0f;
        maxClimbPct = 0f;
        maxBrakeG = 0f;
        smoothPenalty = 0.0;
        sampleCount = 0;
        smoothScore = 100;
        tripAutoSaved = false;
        prevFix = null;
    }

    public void resetAccelTimer() {
        accelState = AccelState.IDLE;
        last0To60Sec = -1f;
        last0To100Sec = -1f;
        accelStatusText = "Stop to arm";
    }

    @Override
    public void onLocationChanged(Location loc) {
        if (loc == null) return;
        hasGpsFix = true;
        lastLat = loc.getLatitude();
        lastLon = loc.getLongitude();
        long now = System.currentTimeMillis();
        gpsAccuracyM = loc.hasAccuracy() ? loc.getAccuracy() : -1f;
        if (loc.hasAltitude()) altitudeM = loc.getAltitude();
        if (loc.hasBearing() && loc.hasSpeed() && loc.getSpeed() > 1.2f) {
            bearingDeg = loc.getBearing();
        }

        float rawMs = 0f;
        if (loc.hasSpeed()) {
            rawMs = loc.getSpeed();
        } else if (prevFix != null) {
            long dt = now - lastFixMs;
            float distM = prevFix.distanceTo(loc);
            if (dt >= 400L && dt <= 8000L && distM >= 0.8f && distM <= 350f) {
                rawMs = distM / (dt / 1000f);
            }
        }
        float rawKmh = (rawMs < 0.8f) ? 0f : (rawMs * 3.6f);
        speedKmh = (rawKmh == 0f && speedKmh < 3.0f) ? 0f : (speedKmh * 0.45f + rawKmh * 0.55f);
        if (speedKmh > maxSpeedKmh) maxSpeedKmh = speedKmh;

        // Odometer distance accumulation (anti-drift gated)
        if (prevFix != null && (!loc.hasAccuracy() || loc.getAccuracy() <= 28f)) {
            float stepM = prevFix.distanceTo(loc);
            long dt = now - lastFixMs;
            if (dt > 0 && stepM >= 1.5f && stepM <= 350f && speedKmh >= 2.5f) {
                tripDistKm += stepM / 1000.0;
                tripAutoSaved = false;
            }
        }
        if (!loc.hasAccuracy() || loc.getAccuracy() <= 28f) {
            prevFix = loc;
            lastFixMs = now;
        }

        updateAccelTimer(now, speedKmh);
        updateSpeedCompensatedVolume(speedKmh);
    }

    /** Smoothly decays speed to 0 if GPS fixes pause (e.g., tunnel or parked). */
    public void decayStaleSpeed() {
        long now = System.currentTimeMillis();
        if (lastFixMs > 0L && (now - lastFixMs) > 6000L && speedKmh > 0f) {
            speedKmh = speedKmh < 1.5f ? 0f : (speedKmh * 0.5f);
            if (speedKmh == 0f) {
                hasGpsFix = false;
                updateSpeedCompensatedVolume(0f);
            }
        }
    }

    private void updateAccelTimer(long now, float kmh) {
        if (kmh <= 2.0f) {
            if (stationarySinceMs == 0L) stationarySinceMs = now;
            if (now - stationarySinceMs >= 1000L) {
                accelState = AccelState.ARMED;
                accelStatusText = "ARMED - Launch anytime";
            }
        } else {
            stationarySinceMs = 0L;
            if (accelState == AccelState.ARMED && kmh >= 3.5f) {
                accelState = AccelState.RUNNING;
                runStartMs = now;
                last0To60Sec = -1f;
                last0To100Sec = -1f;
                accelStatusText = "TIMING...";
            } else if (accelState == AccelState.RUNNING) {
                float sec = (now - runStartMs) / 1000f;
                if (last0To60Sec < 0f && kmh >= 60f) {
                    last0To60Sec = sec;
                    accelStatusText = String.format("0-60: %.1fs (push to 100)", sec);
                }
                if (last0To100Sec < 0f && kmh >= 100f) {
                    last0To100Sec = sec;
                    accelStatusText = String.format("60: %.1fs | 100: %.1fs", last0To60Sec, last0To100Sec);
                    accelState = AccelState.IDLE;
                } else if (sec > 35f) {
                    accelState = AccelState.IDLE;
                    accelStatusText = last0To60Sec > 0f
                            ? String.format("0-60: %.1fs", last0To60Sec)
                            : "Run finished";
                }
            }
        }
    }

    private void updateSpeedCompensatedVolume(float kmh) {
        if (!svcEnabled || audioManager == null) return;
        int desired = 0;
        if (kmh >= 85f) desired = 3;
        else if (kmh >= 60f) desired = 2;
        else if (kmh >= 35f) desired = 1;
        if (desired != lastSvcBoost) {
            applyVolumeDelta(desired - lastSvcBoost);
            lastSvcBoost = desired;
        }
    }

    private void applyVolumeDelta(int delta) {
        if (audioManager == null || delta == 0) return;
        int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int next = Math.max(0, Math.min(max, cur + delta));
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null) return;
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;

        System.arraycopy(event.values, 0, rawAccel, 0, 3);
        if (!gravityInit) {
            System.arraycopy(rawAccel, 0, slowGravity, 0, 3);
            gravityInit = true;
        } else {
            final float alpha = 0.08f;
            for (int i = 0; i < 3; i++) {
                slowGravity[i] = slowGravity[i] * (1f - alpha) + rawAccel[i] * alpha;
            }
        }

        // Dynamic linear acceleration in G
        float dx = (rawAccel[0] - slowGravity[0]) / 9.81f;
        float dy = (rawAccel[1] - slowGravity[1]) / 9.81f;
        float dz = (rawAccel[2] - slowGravity[2]) / 9.81f;

        // Project onto dash-landscape axes: X = lateral (right/left), Z/Y = longitudinal
        latG = clamp(dx, -1.5f, 1.5f);
        longG = clamp((dz * baseGy - dy * baseGz), -1.5f, 1.5f);
        totalDynG = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float absBrake = Math.abs(longG);
        if (absBrake > maxBrakeG) maxBrakeG = absBrake;

        sampleCount++;
        if (totalDynG > 0.28f) {
            smoothPenalty += (totalDynG - 0.28f) * 3.0;
        }
        if (sampleCount > 10) {
            double avgPen = (smoothPenalty / sampleCount) * 140.0;
            smoothScore = Math.max(35, Math.min(100, (int) Math.round(100.0 - avgPen)));
        }

        // Tilt angles relative to calibrated flat gravity vector
        float gx = slowGravity[0], gy = slowGravity[1], gz = slowGravity[2];
        float gMag = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (gMag > 1.0f) {
            float nx = gx / gMag, ny = gy / gMag, nz = gz / gMag;
            float basePitch = (float) Math.atan2(baseGy, baseGz);
            float currPitch = (float) Math.atan2(ny, nz);
            float baseRoll = (float) Math.asin(clamp(baseGx, -0.99f, 0.99f));
            float currRoll = (float) Math.asin(clamp(nx, -0.99f, 0.99f));

            pitchDeg = clamp((float) Math.toDegrees(currPitch - basePitch), -45f, 45f);
            rollDeg = clamp((float) Math.toDegrees(currRoll - baseRoll), -45f, 45f);
            gradePct = (float) (Math.tan(Math.toRadians(pitchDeg)) * 100.0);
            float absGrade = Math.abs(gradePct);
            if (absGrade > maxClimbPct && speedKmh > 3f) maxClimbPct = absGrade;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public String getCompassCardinal() {
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int idx = (int) Math.round((((bearingDeg % 360f) + 360f) % 360f) / 45f) % 8;
        return dirs[idx];
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {}
}
