package com.drivecockpit.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Offline navigation place store & gazetteer so "Navigate from Home to New Road"
 * resolves directly to lat/lon coordinates and launches Google Maps offline turn-by-turn
 * driving navigation without needing mobile hotspot.
 */
public class OfflineNavStore {
    public static class Place {
        public final String label;
        public final double lat;
        public final double lon;

        public Place(String label, double lat, double lon) {
            this.label = label;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private static final String PREF = "ecosport_saved_places";
    private static final String KEY_JSON = "places_json";

    private static final Map<String, Place> BUILTIN_LANDMARKS = new LinkedHashMap<>();
    static {
        BUILTIN_LANDMARKS.put("new road", new Place("New Road, Kathmandu", 27.7033, 85.3116));
        BUILTIN_LANDMARKS.put("newroad", new Place("New Road, Kathmandu", 27.7033, 85.3116));
        BUILTIN_LANDMARKS.put("thamel", new Place("Thamel, Kathmandu", 27.7154, 85.3123));
        BUILTIN_LANDMARKS.put("durbar marg", new Place("Durbar Marg", 27.7107, 85.3177));
        BUILTIN_LANDMARKS.put("durbarmarg", new Place("Durbar Marg", 27.7107, 85.3177));
        BUILTIN_LANDMARKS.put("ratna park", new Place("Ratna Park", 27.7055, 85.3147));
        BUILTIN_LANDMARKS.put("airport", new Place("Tribhuvan International Airport", 27.6966, 85.3591));
        BUILTIN_LANDMARKS.put("tribhuvan airport", new Place("Tribhuvan International Airport", 27.6966, 85.3591));
        BUILTIN_LANDMARKS.put("patan", new Place("Patan Durbar Square", 27.6727, 85.3253));
        BUILTIN_LANDMARKS.put("lalitpur", new Place("Patan / Lalitpur", 27.6727, 85.3253));
        BUILTIN_LANDMARKS.put("jawalakhel", new Place("Jawalakhel", 27.6736, 85.3137));
        BUILTIN_LANDMARKS.put("bhaktapur", new Place("Bhaktapur Durbar Square", 27.6710, 85.4298));
        BUILTIN_LANDMARKS.put("kalanki", new Place("Kalanki Chowk", 27.6934, 85.2817));
        BUILTIN_LANDMARKS.put("koteshwor", new Place("Koteshwor Chowk", 27.6776, 85.3490));
        BUILTIN_LANDMARKS.put("baneshwor", new Place("New Baneshwor", 27.6889, 85.3357));
        BUILTIN_LANDMARKS.put("kalimati", new Place("Kalimati", 27.6989, 85.2995));
        BUILTIN_LANDMARKS.put("maharajgunj", new Place("Maharajgunj", 27.7366, 85.3304));
        BUILTIN_LANDMARKS.put("bouddha", new Place("Boudhanath", 27.7215, 85.3620));
        BUILTIN_LANDMARKS.put("boudha", new Place("Boudhanath", 27.7215, 85.3620));
        BUILTIN_LANDMARKS.put("swayambhu", new Place("Swayambhunath", 27.7149, 85.2903));
        BUILTIN_LANDMARKS.put("pokhara", new Place("Pokhara Lakeside", 28.2096, 83.9592));
        BUILTIN_LANDMARKS.put("lakeside", new Place("Pokhara Lakeside", 28.2096, 83.9592));
        BUILTIN_LANDMARKS.put("chitwan", new Place("Bharatpur / Chitwan", 27.6780, 84.4357));
    }

    private final SharedPreferences prefs;

    public OfflineNavStore(Context context) {
        this.prefs = context != null ? context.getSharedPreferences(PREF, Context.MODE_PRIVATE) : null;
    }

    public void savePlace(String name, double lat, double lon) {
        if (prefs == null || name == null || name.trim().isEmpty()) return;
        String key = normalizePlace(name);
        try {
            JSONObject root = new JSONObject(prefs.getString(KEY_JSON, "{}"));
            JSONObject obj = new JSONObject();
            obj.put("label", name.trim());
            obj.put("lat", lat);
            obj.put("lon", lon);
            root.put(key, obj);
            prefs.edit().putString(KEY_JSON, root.toString()).apply();
        } catch (Throwable ignored) {}
    }

    public Map<String, Place> getSavedPlaces() {
        Map<String, Place> out = new LinkedHashMap<>();
        if (prefs == null) return out;
        try {
            JSONObject root = new JSONObject(prefs.getString(KEY_JSON, "{}"));
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                JSONObject o = root.optJSONObject(k);
                if (o != null) {
                    out.put(k, new Place(o.optString("label", k), o.optDouble("lat"), o.optDouble("lon")));
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public Place resolve(String rawQuery) {
        String q = extractDestination(rawQuery);
        if (q.isEmpty()) return null;

        Map<String, Place> userPlaces = getSavedPlaces();
        if (userPlaces.containsKey(q)) return userPlaces.get(q);
        for (Map.Entry<String, Place> e : userPlaces.entrySet()) {
            if (e.getKey().contains(q) || q.contains(e.getKey())) return e.getValue();
        }
        return resolveBuiltin(q);
    }

    public static Place resolveBuiltin(String qNorm) {
        if (BUILTIN_LANDMARKS.containsKey(qNorm)) return BUILTIN_LANDMARKS.get(qNorm);
        for (Map.Entry<String, Place> e : BUILTIN_LANDMARKS.entrySet()) {
            if (e.getKey().contains(qNorm) || qNorm.contains(e.getKey())) return e.getValue();
        }
        return null;
    }

    public static String extractDestination(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.ROOT).trim()
                .replaceAll("\\s+", " ");
        // Handle "navigate from home to new road" -> keep only destination after " to "
        int fromIdx = s.indexOf("from ");
        int toIdx = s.indexOf(" to ", fromIdx >= 0 ? fromIdx : 0);
        if (toIdx >= 0) {
            s = s.substring(toIdx + 4).trim();
        }
        s = s.replaceFirst("^(my |the |to )", "").trim();
        if ("my home".equals(s) || "house".equals(s)) s = "home";
        if ("work".equals(s)) s = "office";
        return normalizePlace(s);
    }

    private static String normalizePlace(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]+", " ").replaceAll("\\s+", " ").trim();
    }
}
