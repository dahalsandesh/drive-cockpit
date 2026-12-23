package com.drivecockpit.data;

import com.drivecockpit.config.VariantConfig;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Persistent SQLite store for EcoSport trips and cumulative lifetime odometer.
 */
public class TripStore extends SQLiteOpenHelper {
    private static final String DB_NAME = VariantConfig.TRIPS_DB_NAME;
    private static final int DB_VERSION = 1;

    public static class TripRecord {
        public long id;
        public long startMs;
        public long endMs;
        public double distanceKm;
        public int durationSec;
        public float maxSpeedKmh;
        public float avgSpeedKmh;
        public float maxClimbPct;
        public float maxBrakeG;
        public int smoothScore;
    }

    public TripStore(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE trips (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "start_ms INTEGER NOT NULL," +
                "end_ms INTEGER NOT NULL," +
                "distance_km REAL NOT NULL," +
                "duration_sec INTEGER NOT NULL," +
                "max_speed_kmh REAL NOT NULL," +
                "avg_speed_kmh REAL NOT NULL," +
                "max_climb_pct REAL NOT NULL," +
                "max_brake_g REAL NOT NULL," +
                "smooth_score INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS trips");
        onCreate(db);
    }

    public long saveTrip(TripRecord r) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("start_ms", r.startMs);
        cv.put("end_ms", r.endMs);
        cv.put("distance_km", r.distanceKm);
        cv.put("duration_sec", r.durationSec);
        cv.put("max_speed_kmh", r.maxSpeedKmh);
        cv.put("avg_speed_kmh", r.avgSpeedKmh);
        cv.put("max_climb_pct", r.maxClimbPct);
        cv.put("max_brake_g", r.maxBrakeG);
        cv.put("smooth_score", r.smoothScore);
        return db.insert("trips", null, cv);
    }

    public List<TripRecord> getRecentTrips(int limit) {
        List<TripRecord> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT id,start_ms,end_ms,distance_km,duration_sec,max_speed_kmh,avg_speed_kmh,max_climb_pct,max_brake_g,smooth_score " +
                    "FROM trips ORDER BY id DESC LIMIT " + Math.max(1, limit), null);
            while (c.moveToNext()) {
                TripRecord r = new TripRecord();
                r.id = c.getLong(0);
                r.startMs = c.getLong(1);
                r.endMs = c.getLong(2);
                r.distanceKm = c.getDouble(3);
                r.durationSec = c.getInt(4);
                r.maxSpeedKmh = c.getFloat(5);
                r.avgSpeedKmh = c.getFloat(6);
                r.maxClimbPct = c.getFloat(7);
                r.maxBrakeG = c.getFloat(8);
                r.smoothScore = c.getInt(9);
                out.add(r);
            }
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public double getTotalDistanceKm() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT COALESCE(SUM(distance_km), 0) FROM trips", null);
            if (c.moveToFirst()) return c.getDouble(0);
            return 0.0;
        } finally {
            if (c != null) c.close();
        }
    }

    public void clearAll() {
        getWritableDatabase().delete("trips", null, null);
    }
}
