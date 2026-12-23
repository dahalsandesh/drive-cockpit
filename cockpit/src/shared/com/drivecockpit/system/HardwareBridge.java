package com.drivecockpit.system;

import com.drivecockpit.config.VariantConfig;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Direct hardware interface to the FlyAudio/RK3326 BSP services, camera MUX control,
 * SoC thermal sensors, and head-unit automation (cooling fan & auto-night dimmer).
 */
public class HardwareBridge {
    private static final String HW_SERVICE = "flyaudio_hardware_service";
    private static final String HW_TOKEN = "flyaudio.hardware.IHardwareService";
    private static final String MCU_SERVICE = "flyaudio_mcu_service";
    private static final String MCU_TOKEN = "flyaudio.mcu.IMcuService";

    private static final int TX_HEADLAMP = 1;
    private static final int TX_BACKCAR = 4;
    private static final int TX_ACC = 7;
    private static final int TX_HANDBRAKE = 10;
    private static final int TX_SET_BACKCAR_CAM_POWER = 18;
    private static final int TX_SET_FANS = 22;
    private static final int TX_IS_FANS = 23;
    private static final int TX_IS_SUPPORT_FANS = 30;
    private static final int TX_MCU_VERSION = 1;

    private final Context appContext;
    private Method getServiceMethod;
    private Method sysPropGetMethod;
    private Method sysPropSetMethod;

    public static class Snapshot {
        public boolean headLamp;
        public boolean backCar;
        public boolean accOn = true;
        public boolean handBrake;
        public boolean fanOn;
        public boolean fanSupported;
        public float socTempC = -1f;
        public float gpuTempC = -1f;
        public int availRamMb;
        public int totalRamMb;
        public String cameraChannel = "3";
        public String cameraStatus = "-1";
        public String activeMedia = "";
        public String mcuVersion = "--";
    }

    public HardwareBridge(Context context) {
        this.appContext = context.getApplicationContext();
        initReflection();
    }

    private void initReflection() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            getServiceMethod = sm.getMethod("getService", String.class);
        } catch (Throwable ignored) {}
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            sysPropGetMethod = sp.getMethod("get", String.class, String.class);
            sysPropSetMethod = sp.getMethod("set", String.class, String.class);
        } catch (Throwable ignored) {}
    }

    private IBinder getBinder(String name) {
        if (getServiceMethod == null) return null;
        try {
            if (!VariantConfig.IS_FLYAUDIO_HARDWARE) return null;
            return (IBinder) getServiceMethod.invoke(null, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean queryHwBool(int tx, boolean fallback) {
        IBinder b = getBinder(HW_SERVICE);
        if (b == null) return fallback;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(HW_TOKEN);
            b.transact(tx, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } catch (Throwable ignored) {
            return fallback;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private boolean setHwBool(int tx, boolean enable) {
        IBinder b = getBinder(HW_SERVICE);
        if (b == null) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(HW_TOKEN);
            data.writeInt(enable ? 1 : 0);
            b.transact(tx, data, reply, 0);
            reply.readException();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public String getMcuVersion() {
        IBinder b = getBinder(MCU_SERVICE);
        if (b == null) return "--";
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(MCU_TOKEN);
            b.transact(TX_MCU_VERSION, data, reply, 0);
            reply.readException();
            String v = reply.readString();
            return v != null ? v.trim() : "--";
        } catch (Throwable ignored) {
            return "--";
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public String getSysProp(String key, String def) {
        if (sysPropGetMethod == null) return def;
        try {
            Object v = sysPropGetMethod.invoke(null, key, def);
            return v != null ? String.valueOf(v) : def;
        } catch (Throwable ignored) {
            return def;
        }
    }

    public boolean setSysProp(String key, String val) {
        if (sysPropSetMethod == null) return false;
        try {
            sysPropSetMethod.invoke(null, key, val);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean getHeadLampStatus() { return queryHwBool(TX_HEADLAMP, false); }
    public boolean getBackCarStatus() { return queryHwBool(TX_BACKCAR, false); }
    public boolean getAccStatus() { return queryHwBool(TX_ACC, true); }
    public boolean getHandBrakeStatus() { return queryHwBool(TX_HANDBRAKE, false); }
    public boolean isFansEnable() { return queryHwBool(TX_IS_FANS, false); }
    public boolean isSupportFans() { return VariantConfig.IS_FLYAUDIO_HARDWARE && queryHwBool(TX_IS_SUPPORT_FANS, true); }

    public boolean setFansEnable(boolean enable) {
        return setHwBool(TX_SET_FANS, enable);
    }

    public boolean setBackCarCameraEnable(boolean enable) {
        return setHwBool(TX_SET_BACKCAR_CAM_POWER, enable);
    }

    public void setCameraChannel(int channel) {
        setSysProp("sys.camera.channel", String.valueOf(channel));
    }

    public static float readThermalC(int zoneIndex) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/sys/class/thermal/thermal_zone" + zoneIndex + "/temp"));
            String line = br.readLine();
            if (line == null) return -1f;
            float raw = Float.parseFloat(line.trim());
            return raw > 200f ? (raw / 1000f) : raw;
        } catch (Throwable ignored) {
            return -1f;
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public Snapshot poll(String cachedMcuVersion) {
        Snapshot s = new Snapshot();
        s.headLamp = getHeadLampStatus();
        s.backCar = getBackCarStatus();
        s.accOn = getAccStatus();
        s.handBrake = getHandBrakeStatus();
        s.fanSupported = isSupportFans();
        s.fanOn = isFansEnable();
        s.socTempC = readThermalC(0);
        s.gpuTempC = readThermalC(1);
        s.cameraChannel = getSysProp("sys.camera.channel", "3");
        s.cameraStatus = getSysProp("sys.camera.status", "-1");
        s.activeMedia = getSysProp("fly.active.media", "");
        s.mcuVersion = cachedMcuVersion;

        ActivityManager am = (ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.availRamMb = (int) (mi.availMem / (1024L * 1024L));
            s.totalRamMb = (int) (mi.totalMem / (1024L * 1024L));
        }
        return s;
    }

    public int getScreenBrightness() {
        try {
            return Settings.System.getInt(appContext.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
        } catch (Throwable ignored) {
            return 180;
        }
    }

    public boolean setScreenBrightness(int value) {
        int clamped = Math.max(20, Math.min(255, value));
        try {
            ContentResolver cr = appContext.getContentResolver();
            if (!Settings.System.canWrite(appContext)) return false;
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, clamped);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static class TrimResult {
        public int trimmedPackages;
        public int beforeFreeMb;
        public int afterFreeMb;
    }

    /**
     * Safely asks Android to purge cached/background user apps so zRAM swap thrashing stops
     * on low-RAM head units without touching EcoSportCockpit, FlyAudio MCU/radio, or active audio.
     */
    public TrimResult trimBackgroundMemory(String keepForegroundPkg) {
        TrimResult res = new TrimResult();
        ActivityManager am = (ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return res;

        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        res.beforeFreeMb = (int) (mi.availMem / (1024L * 1024L));

        Set<String> protectedPkgs = new HashSet<>();
        protectedPkgs.add(appContext.getPackageName());
        protectedPkgs.add("android");
        protectedPkgs.add("com.android.systemui");
        protectedPkgs.add("com.android.bluetooth");
        protectedPkgs.add("com.reecedunn.espeak");
        protectedPkgs.add("com.flyaudio.mcu");
        protectedPkgs.add("com.flyaudio.hardware");
        protectedPkgs.add("com.flyaudio.radio");
        protectedPkgs.add("com.flyaudio.media.radio");
        protectedPkgs.add("com.flyaudio.phone");
        if (keepForegroundPkg != null && !keepForegroundPkg.isEmpty()) {
            protectedPkgs.add(keepForegroundPkg);
        }

        Set<String> candidates = new HashSet<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs != null) {
                for (ActivityManager.RunningAppProcessInfo p : procs) {
                    if (p.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND
                            && p.pkgList != null) {
                        for (String pkg : p.pkgList) {
                            if (pkg != null && !protectedPkgs.contains(pkg)) candidates.add(pkg);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            PackageManager pm = appContext.getPackageManager();
            List<PackageInfo> installed = pm.getInstalledPackages(0);
            for (PackageInfo pi : installed) {
                if (pi.applicationInfo == null) continue;
                boolean isThirdParty = (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
                if (isThirdParty && !protectedPkgs.contains(pi.packageName)) {
                    candidates.add(pi.packageName);
                }
            }
        } catch (Throwable ignored) {}

        // Also clear well-known memory-heavy apps on head units if backgrounded
        candidates.add("com.android.chrome");
        candidates.add("com.google.android.youtube");
        candidates.add("com.spotify.music");
        candidates.add("com.google.android.apps.maps");
        candidates.add("com.flyaudio.gallery");
        candidates.add("com.flyaudio.media.videoplayer");
        for (String prot : protectedPkgs) candidates.remove(prot);

        for (String pkg : candidates) {
            try {
                am.killBackgroundProcesses(pkg);
                res.trimmedPackages++;
            } catch (Throwable ignored) {}
        }

        am.getMemoryInfo(mi);
        res.afterFreeMb = (int) (mi.availMem / (1024L * 1024L));
        return res;
    }
}
