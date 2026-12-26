package com.drivecockpit.data;

import java.util.Calendar;
import java.util.Locale;

/**
 * Ultra-lightweight offline Bikram Sambat (Nepali BS) calendar converter.
 * Covers 2075–2090 BS (2018-04-14 AD through 2034-04-13 AD) using verified
 * month-length data with 0% CPU overhead and zero external dependencies.
 */
public final class NepaliDate {
    public static final int MODE_GREGORIAN = 0;
    public static final int MODE_BS = 1;
    public static final int MODE_BOTH = 2;

    private static final int BASE_BS_YEAR = 2075;
    // Anchor: 2075-01-01 BS == 2018-04-14 AD
    private static final int ANCHOR_AD_YEAR = 2018;
    private static final int ANCHOR_AD_MONTH = 4; // 1-indexed
    private static final int ANCHOR_AD_DAY = 14;

    private static final String[] BS_MONTHS = {
            "BAISAKH", "JESTHA", "ASAR", "SHRAWAN", "BHADRA", "ASWIN",
            "KARTIK", "MANGSIR", "POUSH", "MAGH", "FALGUN", "CHAITRA"
    };

    private static final int[][] BS_DAYS = {
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2075 (365)
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30}, // 2076 (365)
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31}, // 2077 (366)
            {31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30}, // 2078 (365)
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2079 (365)
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30}, // 2080 (365)
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31}, // 2081 (366)
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2082 (365)
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2083 (365)
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31}, // 2084 (366)
            {30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31}, // 2085 (365)
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2086 (365)
            {31, 31, 32, 31, 31, 31, 30, 30, 29, 30, 30, 30}, // 2087 (366)
            {30, 31, 32, 32, 30, 31, 30, 30, 29, 30, 30, 30}, // 2088 (365)
            {30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30}, // 2089 (365)
            {30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30}  // 2090 (365)
    };

    public static final class BsDate {
        public final int year;
        public final int month; // 1..12
        public final int day;

        public BsDate(int year, int month, int day) {
            this.year = year;
            this.month = month;
            this.day = day;
        }

        public String formatUpper() {
            return String.format(Locale.ROOT, "%d %s %d", day, BS_MONTHS[month - 1], year);
        }

        public String formatShort() {
            return String.format(Locale.ROOT, "%d %s %d", day, BS_MONTHS[month - 1], year);
        }
    }

    private NepaliDate() {}

    public static String modeLabel(int mode) {
        if (mode == MODE_BS) return "Nepali (BS)";
        if (mode == MODE_BOTH) return "Both (AD + BS)";
        return "Gregorian (AD)";
    }

    public static BsDate fromAd(int adYear, int adMonth1, int adDay) {
        long diff = daysFromCivil(adYear, adMonth1, adDay)
                - daysFromCivil(ANCHOR_AD_YEAR, ANCHOR_AD_MONTH, ANCHOR_AD_DAY);
        if (diff < 0) return null;
        int yi = 0;
        int m = 0;
        int d = 1;
        while (diff > 0) {
            if (yi >= BS_DAYS.length) return null;
            int mlen = BS_DAYS[yi][m];
            if (diff >= mlen) {
                diff -= mlen;
                m++;
                if (m == 12) {
                    m = 0;
                    yi++;
                }
            } else {
                d += (int) diff;
                diff = 0;
            }
        }
        if (yi >= BS_DAYS.length) return null;
        return new BsDate(BASE_BS_YEAR + yi, m + 1, d);
    }

    public static BsDate fromCalendar(Calendar cal) {
        if (cal == null) return null;
        return fromAd(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
    }

    // Howard Hinnant's exact civil-date-to-epoch-day algorithm (zero TimeZone/DST bugs)
    private static long daysFromCivil(int y, int m, int d) {
        int yr = y - (m <= 2 ? 1 : 0);
        int era = (yr >= 0 ? yr : yr - 399) / 400;
        int yoe = yr - era * 400;
        int mp = m + (m > 2 ? -3 : 9);
        int doy = (153 * mp + 2) / 5 + d - 1;
        int doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097L + doe - 719468L;
    }
}
