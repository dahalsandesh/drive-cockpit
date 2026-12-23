package com.drivecockpit.system;

import com.drivecockpit.MainActivity;
import com.drivecockpit.config.VariantConfig;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dynamically discovers installed launchable car & Android apps with their real
 * colorful system app icons and clean priority sorting across pages.
 */
public final class AppsLauncherHelper {
    public static class AppEntry {
        public final String label;
        public final String pkg;
        public final String activity;
        public final Drawable icon;
        public final int priority;

        public AppEntry(String label, String pkg, String activity, Drawable icon, int priority) {
            this.label = label;
            this.pkg = pkg;
            this.activity = activity;
            this.icon = icon;
            this.priority = priority;
        }
    }

    private static final Map<String, Integer> PRIORITY_ORDER = new HashMap<>();
    private static final Map<String, String> FRIENDLY_NAMES = new HashMap<>();

    static {
        // Page 1 (10 everyday offline / local car & media apps)
        PRIORITY_ORDER.put("com.google.android.apps.maps", 1);
        PRIORITY_ORDER.put("com.flyaudio.media.radio", 2);
        PRIORITY_ORDER.put("com.flyaudio.phone", 3);
        PRIORITY_ORDER.put("com.flyaudio.media.music", 4);
        PRIORITY_ORDER.put("com.flyaudio.btmusic", 5);
        PRIORITY_ORDER.put("com.flyaudio.media.videoplayer", 6);
        PRIORITY_ORDER.put("com.flyaudio.gallery", 7);
        PRIORITY_ORDER.put("com.carletter.car", 8);
        PRIORITY_ORDER.put("com.flyaudio.soundeffect", 9);
        PRIORITY_ORDER.put("com.flyaudio.flyfilemanager", 10);

        // Page 2 (Internet apps, vehicle setup & new Play Store installs)
        PRIORITY_ORDER.put("com.google.android.youtube", 11);
        PRIORITY_ORDER.put("com.android.chrome", 12);
        PRIORITY_ORDER.put("com.android.vending", 13);
        PRIORITY_ORDER.put("com.flyaudio.settings", 14);
        PRIORITY_ORDER.put("com.flyaudio.car", 15);
        PRIORITY_ORDER.put("com.flyaudio.aux", 16);

        FRIENDLY_NAMES.put("com.google.android.apps.maps", "Maps");
        FRIENDLY_NAMES.put("com.flyaudio.media.radio", "Radio");
        FRIENDLY_NAMES.put("com.flyaudio.phone", "Phone");
        FRIENDLY_NAMES.put("com.carletter.car", "CarPlay");
        FRIENDLY_NAMES.put("com.google.android.youtube", "YouTube");
        FRIENDLY_NAMES.put("com.flyaudio.btmusic", "BT Music");
        FRIENDLY_NAMES.put("com.flyaudio.media.music", "Music");
        FRIENDLY_NAMES.put("com.android.chrome", "Browser");
        FRIENDLY_NAMES.put("com.android.vending", "Play Store");
        FRIENDLY_NAMES.put("com.android.settings", "Settings");
        FRIENDLY_NAMES.put("com.flyaudio.soundeffect", "Sound EQ");
        FRIENDLY_NAMES.put("com.flyaudio.media.videoplayer", "Video");
        FRIENDLY_NAMES.put("com.flyaudio.gallery", "Gallery");
        FRIENDLY_NAMES.put("com.flyaudio.flyfilemanager", "Files");
        FRIENDLY_NAMES.put("com.flyaudio.settings", "Car Setup");
        FRIENDLY_NAMES.put("com.flyaudio.car", "Vehicle");
        FRIENDLY_NAMES.put("com.flyaudio.aux", "AUX");
    }

    private AppsLauncherHelper() {}

    public static List<AppEntry> loadInstalledApps(Context context) {
        PackageManager pm = context.getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);

        List<AppEntry> list = new ArrayList<>();
        Map<String, Boolean> seen = new HashMap<>();
        String selfPkg = context.getPackageName();

        for (ResolveInfo ri : resolved) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(selfPkg) || seen.containsKey(pkg)) continue;
            if ("cn.flyaudio.launcher".equals(pkg) || "com.flyaudio.launcher".equals(pkg)
                    || "com.flyaudio.carvideo".equals(pkg)) continue;
            seen.put(pkg, Boolean.TRUE);

            CharSequence rawLabel = ri.loadLabel(pm);
            String label = FRIENDLY_NAMES.containsKey(pkg)
                    ? FRIENDLY_NAMES.get(pkg)
                    : (rawLabel != null ? rawLabel.toString() : pkg);
            Drawable icon = null;
            try { icon = ri.loadIcon(pm); } catch (Throwable ignored) {}
            int prio = PRIORITY_ORDER.containsKey(pkg) ? PRIORITY_ORDER.get(pkg) : 50;
            list.add(new AppEntry(label, pkg, ri.activityInfo.name, icon, prio));
        }

        ensureIfEnabled(pm, seen, list, "com.flyaudio.media.radio", "Radio", "com.flyaudio.media.radio.activity.RadioActivity", 2);
        ensureIfEnabled(pm, seen, list, "com.flyaudio.phone", "Phone", "com.flyaudio.phone.main.activity.ActivityMain", 3);
        ensureIfEnabled(pm, seen, list, "com.flyaudio.media.music", "Music", "com.flyaudio.media.music.ui.main.activity.MainActivity", 4);
        ensureIfEnabled(pm, seen, list, "com.flyaudio.btmusic", "BT Music", "com.flyaudio.btmusic.activity.ActivityBtMusic", 5);
        ensureIfEnabled(pm, seen, list, "com.carletter.car", "CarPlay", "com.carletter.car.ui.CarletterActivity", 8);
        ensureIfEnabled(pm, seen, list, "com.flyaudio.soundeffect", "Sound EQ", "com.flyaudio.soundeffect.activity.MainActivity", 9);

        final Map<String, Integer> customPos = getCustomOrderMap(context);
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                Integer ca = customPos.get(a.pkg);
                Integer cb = customPos.get(b.pkg);
                if (ca != null && cb != null) return Integer.compare(ca, cb);
                if (ca != null) return -1;
                if (cb != null) return 1;
                if (a.priority != b.priority) return Integer.compare(a.priority, b.priority);
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }

    private static final String PREF_ORDER = VariantConfig.PREFS_APP_ORDER;
    private static final String KEY_ORDER_LIST = "ordered_pkgs";
    private static final String KEY_HOME_SLOTS = "home_slots_json";

    private static Map<String, Integer> getCustomOrderMap(Context context) {
        Map<String, Integer> map = new HashMap<>();
        if (context == null) return map;
        SharedPreferences sp = context.getSharedPreferences(PREF_ORDER, Context.MODE_PRIVATE);
        String saved = sp.getString(KEY_ORDER_LIST, "");
        if (saved == null || saved.isEmpty()) return map;
        String[] parts = saved.split(",");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            if (!p.isEmpty()) map.put(p, i);
        }
        return map;
    }

    public static void moveAppRelative(Context context, String pkg, int delta) {
        if (context == null || pkg == null || delta == 0) return;
        List<AppEntry> current = loadInstalledApps(context);
        List<String> pkgs = new ArrayList<>();
        int idx = -1;
        for (int i = 0; i < current.size(); i++) {
            String p = current.get(i).pkg;
            pkgs.add(p);
            if (p.equals(pkg)) idx = i;
        }
        if (idx < 0) return;
        int target = Math.max(0, Math.min(pkgs.size() - 1, idx + delta));
        if (target == idx) return;
        String moved = pkgs.remove(idx);
        pkgs.add(target, moved);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pkgs.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(pkgs.get(i));
        }
        context.getSharedPreferences(PREF_ORDER, Context.MODE_PRIVATE)
                .edit().putString(KEY_ORDER_LIST, sb.toString()).apply();
    }

    public static void resetCustomOrder(Context context) {
        if (context == null) return;
        context.getSharedPreferences(PREF_ORDER, Context.MODE_PRIVATE)
                .edit().remove(KEY_ORDER_LIST).remove(KEY_HOME_SLOTS).apply();
    }

    public static class HomeSlot {
        public final String label;
        public final String pkg;
        public final String cls;

        public HomeSlot(String label, String pkg, String cls) {
            this.label = label;
            this.pkg = pkg;
            this.cls = cls;
        }
    }

    public static List<HomeSlot> getHomeSlots(Context context) {
        List<HomeSlot> defaults = new ArrayList<>();
        if (VariantConfig.IS_FLYAUDIO_HARDWARE) {
            defaults.add(new HomeSlot("Maps", "com.google.android.apps.maps", "com.google.android.maps.MapsActivity"));
            defaults.add(new HomeSlot("Radio", "com.flyaudio.media.radio", "com.flyaudio.media.radio.activity.RadioActivity"));
            defaults.add(new HomeSlot("Phone", "com.flyaudio.phone", "com.flyaudio.phone.main.activity.ActivityMain"));
            defaults.add(new HomeSlot("Music", "com.flyaudio.media.music", "com.flyaudio.media.music.ui.main.activity.MainActivity"));
        } else {
            defaults.add(new HomeSlot("Maps", pickFirstInstalled(context,
                    "com.google.android.apps.maps", "com.waze", "net.osmand"), "com.google.android.maps.MapsActivity"));
            defaults.add(new HomeSlot("Music", pickFirstInstalled(context,
                    "com.spotify.music", "com.google.android.apps.youtube.music", "com.google.android.youtube"), ""));
            defaults.add(new HomeSlot("Phone", pickFirstInstalled(context,
                    "com.google.android.dialer", "com.android.dialer", "com.android.contacts"), ""));
            defaults.add(new HomeSlot("Browser", pickFirstInstalled(context,
                    "com.android.chrome", "com.brave.browser", "com.android.settings"), ""));
        }
        if (context == null) return defaults;
        try {
            String raw = context.getSharedPreferences(PREF_ORDER, Context.MODE_PRIVATE).getString(KEY_HOME_SLOTS, "");
            if (raw == null || raw.isEmpty()) return defaults;
            JSONArray arr = new JSONArray(raw);
            if (arr.length() != 4) return defaults;
            List<HomeSlot> out = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new HomeSlot(o.getString("label"), o.getString("pkg"), o.optString("cls", "")));
            }
            return out;
        } catch (Throwable ignored) {
            return defaults;
        }
    }

    public static void setHomeSlot(Context context, int slotIdx, String label, String pkg, String cls) {
        if (context == null || slotIdx < 0 || slotIdx >= 4) return;
        List<HomeSlot> slots = getHomeSlots(context);
        slots.set(slotIdx, new HomeSlot(label, pkg, cls != null ? cls : ""));
        try {
            JSONArray arr = new JSONArray();
            for (HomeSlot s : slots) {
                JSONObject o = new JSONObject();
                o.put("label", s.label);
                o.put("pkg", s.pkg);
                o.put("cls", s.cls);
                arr.put(o);
            }
            context.getSharedPreferences(PREF_ORDER, Context.MODE_PRIVATE)
                    .edit().putString(KEY_HOME_SLOTS, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private static void ensureIfEnabled(PackageManager pm, Map<String, Boolean> seen, List<AppEntry> out,
                                        String pkg, String label, String cls, int prio) {
        if (seen.containsKey(pkg)) return;
        try {
            if (!pm.getApplicationInfo(pkg, 0).enabled) return;
            Drawable icon = pm.getApplicationIcon(pkg);
            seen.put(pkg, Boolean.TRUE);
            out.add(new AppEntry(label, pkg, cls, icon, prio));
        } catch (Throwable ignored) {}
    }

    private static String pickFirstInstalled(Context context, String... pkgs) {
        if (context == null || pkgs == null || pkgs.length == 0) return pkgs != null && pkgs.length > 0 ? pkgs[0] : "";
        PackageManager pm = context.getPackageManager();
        for (String pkg : pkgs) {
            try {
                if (pm.getLaunchIntentForPackage(pkg) != null) return pkg;
            } catch (Throwable ignored) {}
        }
        return pkgs[0];
    }

    public static Drawable getAppIcon(Context context, String pkg) {
        try {
            return context.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Drawable getIconOrFallback(Context context, String label, String pkg, int accentColor) {
        Drawable real = getAppIcon(context, pkg);
        if (real != null) return real;
        return new com.drivecockpit.ui.FallbackAppIconDrawable(label, accentColor);
    }

    public static void launch(Context c, String pkg, String cls) {
        PackageManager pm = c.getPackageManager();
        try {
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(launch);
                return;
            }
        } catch (Throwable ignored) {}

        if (cls != null) {
            try {
                Intent explicit = new Intent(Intent.ACTION_MAIN);
                explicit.setComponent(new ComponentName(pkg, cls));
                explicit.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(explicit);
                return;
            } catch (Throwable ignored) {}
        }
        Toast.makeText(c, pkg + " is unavailable", Toast.LENGTH_SHORT).show();
    }

    /**
     * Universally detects & launches whichever CarPlay / Android Auto projection app
     * is installed on the head unit (CarLetter, ZLink, TLink, AutoKit, Headunit Reloaded, etc.).
     */
    public static boolean launchCarPlayOrAndroidAuto(Context c) {
        if (c == null) return false;
        String[][] known = {
                {"com.carletter.car", "com.carletter.car.ui.CarletterActivity"},
                {"com.zjinnova.zlink", ""},
                {"com.zjinnova.zlink5", ""},
                {"com.tlink", ""},
                {"com.tlink.app", ""},
                {"cn.manstep.phonemirrorBox", ""},
                {"gb.xxy.hr", ""},
                {"com.suding.speedplay", ""},
                {"com.carlink", ""}
        };
        PackageManager pm = c.getPackageManager();
        for (String[] pair : known) {
            try {
                Intent launch = pm.getLaunchIntentForPackage(pair[0]);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(launch);
                    return true;
                }
            } catch (Throwable ignored) {}
            if (!pair[1].isEmpty()) {
                try {
                    Intent explicit = new Intent(Intent.ACTION_MAIN);
                    explicit.setComponent(new ComponentName(pair[0], pair[1]));
                    explicit.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(explicit);
                    return true;
                } catch (Throwable ignored) {}
            }
        }
        Toast.makeText(c, "No CarPlay / Android Auto app installed", Toast.LENGTH_SHORT).show();
        return false;
    }

    public static String findInstalledProjectionApp(Context c) {
        if (c == null) return "";
        String[] pkgs = {
                "com.carletter.car", "com.zjinnova.zlink", "com.zjinnova.zlink5",
                "com.tlink", "com.tlink.app", "cn.manstep.phonemirrorBox",
                "gb.xxy.hr", "com.suding.speedplay", "com.carlink"
        };
        PackageManager pm = c.getPackageManager();
        for (String pkg : pkgs) {
            try {
                if (pm.getLaunchIntentForPackage(pkg) != null) return pkg;
            } catch (Throwable ignored) {}
        }
        return "";
    }
}
