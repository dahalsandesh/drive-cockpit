package com.drivecockpit.media;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Offline indexer and fuzzy/phonetic matcher for local & USB music and video files.
 * Combines Android MediaStore queries with direct /storage filesystem scanning
 * so freshly plugged USB drives work immediately without waiting for MediaScanner.
 */
public class LocalMediaIndex {
    private static final String TAG = "DriveMediaIdx";

    public static class MediaItem {
        public final String title;
        public final String artist;
        public final String folderNorm;
        public final String normalized;
        public final String phonetic;
        public final Uri uri;
        public final String filePath;
        public final boolean isVideo;

        public MediaItem(String title, String artist, Uri uri, String filePath, boolean isVideo) {
            this.title = title != null ? title : "";
            this.artist = artist != null ? artist : "";
            this.folderNorm = normalizeTitle(parentDirOf(filePath));
            String combined = (this.title + " " + this.artist).trim();
            this.normalized = normalizeTitle(combined.isEmpty() ? fileNameOf(filePath) : combined);
            this.phonetic = phoneticSkeleton(this.normalized);
            this.uri = uri;
            this.filePath = filePath;
            this.isVideo = isVideo;
        }
    }

    public static class MatchResult {
        public final MediaItem item;
        public final double score;

        public MatchResult(MediaItem item, double score) {
            this.item = item;
            this.score = score;
        }
    }

    private static final String[] AUDIO_EXTS = {".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".wma"};
    private static final String[] VIDEO_EXTS = {".mp4", ".mkv", ".avi", ".mov", ".3gp", ".webm", ".m4v", ".ts"};

    private final Context appContext;
    private volatile List<MediaItem> audioItems = Collections.emptyList();
    private volatile List<MediaItem> videoItems = Collections.emptyList();
    private volatile boolean scanning = false;

    public LocalMediaIndex(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public void rescanAsync() {
        if (scanning) return;
        scanning = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rescanSync();
                } finally {
                    scanning = false;
                }
            }
        }, "MediaIdx-Scan").start();
    }

    public void rescanSync() {
        List<MediaItem> audios = new ArrayList<>();
        List<MediaItem> videos = new ArrayList<>();
        Set<String> seenAudioPaths = new HashSet<>();
        Set<String> seenVideoPaths = new HashSet<>();

        queryMediaStoreAudio(audios, seenAudioPaths);
        queryMediaStoreVideo(videos, seenVideoPaths);
        scanStorageRoots(audios, videos, seenAudioPaths, seenVideoPaths);

        this.audioItems = Collections.unmodifiableList(audios);
        this.videoItems = Collections.unmodifiableList(videos);
        Log.i(TAG, "Indexed " + audios.size() + " audio files, " + videos.size() + " video files");
    }

    public List<MediaItem> getAllAudio() { return audioItems; }
    public List<MediaItem> getAllVideos() { return videoItems; }
    public int getAudioCount() { return audioItems.size(); }
    public int getVideoCount() { return videoItems.size(); }

    public List<String> extractVoicePhraseHints(int maxPhrases) {
        List<String> hints = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (MediaItem item : audioItems) {
            if (hints.size() >= maxPhrases) break;
            if (!item.normalized.isEmpty()) {
                String[] toks = item.normalized.split(" ");
                if (toks.length >= 1 && toks.length <= 4 && seen.add(item.normalized)) {
                    hints.add("play " + item.normalized);
                } else if (toks.length > 0 && toks[0].length() >= 3 && seen.add(toks[0])) {
                    hints.add("play " + toks[0]);
                }
            }
        }
        return hints;
    }

    public MatchResult findBestAudio(String query) {
        return findBest(audioItems, query);
    }

    public MatchResult findBestVideo(String query) {
        return findBest(videoItems, query);
    }

    /** Exposed package-private for host unit testing against synthetic track lists. */
    public static MatchResult findBest(List<MediaItem> items, String rawQuery) {
        if (items == null || items.isEmpty() || rawQuery == null) return null;
        String qNorm = normalizeTitle(rawQuery)
                .replaceAll("\\b(nepali|hindi|english|songs|song|music|geet|track|tracks|hits|videos|video|some|any|local)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        String fullQueryNorm = normalizeTitle(rawQuery);
        if (fullQueryNorm.isEmpty()) return null;

        // 1. Check if query targets a USB category folder (e.g. "nepali", "bhajan", "dohori", "hindi", "90s", "ghazal")
        List<MediaItem> categoryPool = findCategoryPool(items, fullQueryNorm);
        if (!categoryPool.isEmpty() && qNorm.isEmpty()) {
            int pick = (int) (Math.abs(System.nanoTime()) % categoryPool.size());
            return new MatchResult(categoryPool.get(pick), 0.92);
        }

        String effectiveNorm = qNorm.isEmpty() ? fullQueryNorm : qNorm;
        String qPhon = phoneticSkeleton(effectiveNorm);

        MediaItem bestItem = null;
        double bestScore = 0.0;
        List<MediaItem> searchSpace = !categoryPool.isEmpty() ? categoryPool : items;
        for (MediaItem item : searchSpace) {
            double sc = scoreMatch(effectiveNorm, qPhon, item.normalized, item.phonetic);
            if (!item.folderNorm.isEmpty() && item.folderNorm.contains(effectiveNorm)) {
                sc = Math.max(sc, 0.78);
            }
            if (sc > bestScore) {
                bestScore = sc;
                bestItem = item;
            }
        }
        return (bestItem != null && bestScore >= 0.42) ? new MatchResult(bestItem, bestScore) : null;
    }

    private static List<MediaItem> findCategoryPool(List<MediaItem> items, String qNorm) {
        List<String> tags = new ArrayList<>();
        if (qNorm.contains("nepali") || qNorm.contains("nepalese")) tags.add("nepali");
        if (qNorm.contains("hindi") || qNorm.contains("bollywood")) tags.add("hindi");
        if (qNorm.contains("english")) tags.add("english");
        if (qNorm.contains("bhajan") || qNorm.contains("devotional") || qNorm.contains("peaceful")) tags.add("bhajan");
        if (qNorm.contains("dohori") || qNorm.contains("folk") || qNorm.contains("lok")) tags.add("dohori");
        if (qNorm.contains("90s") || qNorm.contains("nineties") || qNorm.contains("evergreen") || qNorm.contains("old")) tags.add("evergreen");
        if (qNorm.contains("ghazal") || qNorm.contains("rock") || qNorm.contains("band")) tags.add("ghazal");
        if (qNorm.contains("comedy") || qNorm.contains("standup")) tags.add("comedy");
        if (qNorm.contains("podcast") || qNorm.contains("story") || qNorm.contains("stories")) tags.add("podcast");
        if (qNorm.contains("kids") || qNorm.contains("cartoon")) tags.add("kids");
        if (tags.isEmpty()) return Collections.emptyList();

        List<MediaItem> matches = new ArrayList<>();
        for (MediaItem item : items) {
            String hay = (item.folderNorm + " " + item.normalized).trim();
            for (String tag : tags) {
                if (hay.contains(tag)) {
                    matches.add(item);
                    break;
                }
            }
        }
        return matches;
    }

    private void queryMediaStoreAudio(List<MediaItem> out, Set<String> seen) {
        ContentResolver cr = appContext.getContentResolver();
        Cursor c = null;
        try {
            Uri col = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            c = cr.query(col, new String[]{
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.DISPLAY_NAME
            }, MediaStore.Audio.Media.IS_MUSIC + "!=0 OR " + MediaStore.Audio.Media.DURATION + ">15000", null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String title = c.getString(1);
                String artist = c.getString(2);
                String path = c.getString(3);
                String disp = c.getString(4);
                if (title == null || title.trim().isEmpty()) title = stripExt(disp);
                if (path != null) seen.add(path);
                Uri uri = ContentUris.withAppendedId(col, id);
                out.add(new MediaItem(title, "<unknown>".equalsIgnoreCase(artist) ? "" : artist, uri, path, false));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Audio MediaStore query err: " + t.getMessage());
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
    }

    private void queryMediaStoreVideo(List<MediaItem> out, Set<String> seen) {
        ContentResolver cr = appContext.getContentResolver();
        Cursor c = null;
        try {
            Uri col = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            c = cr.query(col, new String[]{
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.TITLE,
                    MediaStore.Video.Media.DATA,
                    MediaStore.Video.Media.DISPLAY_NAME
            }, null, null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String title = c.getString(1);
                String path = c.getString(2);
                String disp = c.getString(3);
                if (title == null || title.trim().isEmpty()) title = stripExt(disp);
                if (path != null) seen.add(path);
                Uri uri = ContentUris.withAppendedId(col, id);
                out.add(new MediaItem(title, "", uri, path, true));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Video MediaStore query err: " + t.getMessage());
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
    }

    private void scanStorageRoots(List<MediaItem> audios, List<MediaItem> videos,
                                  Set<String> seenA, Set<String> seenV) {
        File storage = new File("/storage");
        File[] children = storage.listFiles();
        if (children == null) return;
        for (File root : children) {
            String name = root.getName();
            if ("self".equals(name)) continue;
            File scanDir = "emulated".equals(name) ? new File(root, "0") : root;
            if (scanDir.isDirectory() && scanDir.canRead()) {
                walkDir(scanDir, 0, audios, videos, seenA, seenV);
            }
        }
    }

    private void walkDir(File dir, int depth, List<MediaItem> audios, List<MediaItem> videos,
                         Set<String> seenA, Set<String> seenV) {
        if (depth > 4 || audios.size() + videos.size() > 4000) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            String fn = f.getName();
            if (fn.startsWith(".")) continue;
            if (f.isDirectory()) {
                if ("Android".equals(fn) || "System Volume Information".equalsIgnoreCase(fn)) continue;
                walkDir(f, depth + 1, audios, videos, seenA, seenV);
            } else if (f.isFile() && f.length() > 8192L) {
                String low = fn.toLowerCase(Locale.ROOT);
                String path = f.getAbsolutePath();
                if (hasAnyExt(low, AUDIO_EXTS)) {
                    if (seenA.add(path)) {
                        audios.add(new MediaItem(stripExt(fn), "", Uri.fromFile(f), path, false));
                    }
                } else if (hasAnyExt(low, VIDEO_EXTS)) {
                    if (seenV.add(path)) {
                        videos.add(new MediaItem(stripExt(fn), "", Uri.fromFile(f), path, true));
                    }
                }
            }
        }
    }

    private static boolean hasAnyExt(String low, String[] exts) {
        for (String e : exts) if (low.endsWith(e)) return true;
        return false;
    }

    private static String parentDirOf(String path) {
        if (path == null) return "";
        int last = path.lastIndexOf('/');
        if (last <= 0) return "";
        int prev = path.lastIndexOf('/', last - 1);
        return prev >= 0 ? path.substring(prev + 1, last) : "";
    }

    private static String fileNameOf(String path) {
        if (path == null) return "";
        int slash = path.lastIndexOf('/');
        return stripExt(slash >= 0 ? path.substring(slash + 1) : path);
    }

    private static String stripExt(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    static String normalizeTitle(String s) {
        if (s == null) return "";
        String cleaned = s.toLowerCase(Locale.ROOT)
                .replaceAll("\\.[a-z0-9]{2,4}$", " ")
                .replaceAll("\\([^)]*\\)|\\[[^]]*\\]", " ")
                .replaceAll("\\b(official|video|audio|lyrics|hd|4k|kbps|128|320|mp3|mp4|full|song)\\b", " ")
                .replaceAll("^\\d{1,3}[\\s._-]+", " ")
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
        return cleaned;
    }

    static String phoneticSkeleton(String s) {
        if (s == null || s.isEmpty()) return "";
        String p = s.toLowerCase(Locale.ROOT)
                .replace("ph", "f")
                .replace("kn", "n")
                .replace("wr", "r")
                .replace("ck", "k")
                .replace("qu", "k")
                .replace("sh", "s")
                .replace("ch", "c")
                .replace("th", "t")
                .replace('z', 's')
                .replace('v', 'f')
                .replace('w', 'u')
                .replace('c', 'k')
                .replace('q', 'k');
        StringBuilder sb = new StringBuilder();
        char prev = 0;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if (ch == ' ') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                prev = 0;
                continue;
            }
            if ((ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u' || ch == 'h' || ch == 'y')
                    && sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
                continue;
            }
            if (ch != prev) {
                sb.append(ch);
                prev = ch;
            }
        }
        return sb.toString().trim();
    }

    static double scoreMatch(String qNorm, String qPhon, String tNorm, String tPhon) {
        if (qNorm.isEmpty() || tNorm.isEmpty()) return 0.0;
        if (tNorm.equals(qNorm)) return 1.0;
        if (tNorm.contains(qNorm)) {
            return 0.88 + 0.10 * ((double) qNorm.length() / Math.max(qNorm.length(), tNorm.length()));
        }
        String[] qToks = qNorm.split(" ");
        String[] tToks = tNorm.split(" ");
        int tokenHits = 0;
        for (String qt : qToks) {
            if (qt.isEmpty()) continue;
            double bestTok = 0.0;
            String qtp = phoneticSkeleton(qt);
            for (String tt : tToks) {
                if (tt.isEmpty()) continue;
                if (qt.equals(tt)) { bestTok = 1.0; break; }
                double sim = Math.max(simLevenshtein(qt, tt), simLevenshtein(qtp, phoneticSkeleton(tt)));
                if (sim > bestTok) bestTok = sim;
            }
            if (bestTok >= 0.72) tokenHits++;
        }
        double tokFrac = qToks.length > 0 ? (double) tokenHits / qToks.length : 0.0;
        double wholeSim = Math.max(simLevenshtein(qNorm, tNorm), simLevenshtein(qPhon, tPhon));
        return Math.max(wholeSim, tokFrac * 0.85 + wholeSim * 0.15);
    }

    private static double simLevenshtein(String a, String b) {
        int n = a.length();
        int m = b.length();
        if (n == 0 || m == 0) return 0.0;
        int[] dp = new int[m + 1];
        for (int j = 0; j <= m; j++) dp[j] = j;
        for (int i = 1; i <= n; i++) {
            int prev = dp[0];
            dp[0] = i;
            for (int j = 1; j <= m; j++) {
                int tmp = dp[j];
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                dp[j] = Math.min(Math.min(dp[j] + 1, dp[j - 1] + 1), prev + cost);
                prev = tmp;
            }
        }
        return 1.0 - ((double) dp[m] / Math.max(n, m));
    }
}
