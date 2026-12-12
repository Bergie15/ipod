package io.github.bergie15.clickwheel;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import androidx.core.content.ContextCompat;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The phone's music: Android's media library plus audio files found directly in the usual folders. */
public class Library {

    public static class Song {
        public String uri, title, artist, album, genre;
        public int track;
        public long duration;
    }

    public static class Result {
        public final List<Song> songs = new ArrayList<>();
        public int total, skipped, folderFound;
    }

    private static Result cache;

    public static boolean hasPermission(Context ctx) {
        String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        return ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED;
    }

    /** Cached library; scans the first time (or when fresh is true). */
    public static synchronized Result get(Context ctx, boolean fresh) {
        if (cache == null || fresh) cache = scan(ctx);
        return cache;
    }

    private static final String[] EXT = { ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".oga", ".opus", ".wav", ".wma", ".amr", ".3gp", ".mp4", ".webm", ".aif", ".aiff" };
    private static final long SHORT_MS = 45000;

    private static Result scan(Context ctx) {
        Result res = new Result();
        if (!hasPermission(ctx)) return res;
        Set<String> seen = new HashSet<>();

        Uri collection = Build.VERSION.SDK_INT >= 29
            ? MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        boolean hasGenre = Build.VERSION.SDK_INT >= 30;
        String[] cols = {
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.IS_MUSIC, MediaStore.Audio.Media.DATA,
            hasGenre ? MediaStore.Audio.Media.GENRE : MediaStore.Audio.Media.TITLE
        };
        try (Cursor c = ctx.getContentResolver().query(collection, cols, null, null, MediaStore.Audio.Media.TITLE + " ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    res.total++;
                    String path = c.getString(7);
                    if (path != null) seen.add(path);
                    boolean isMusic = c.getInt(6) != 0;
                    long dur = c.getLong(5);
                    if (!isMusic && dur > 0 && dur < SHORT_MS) { res.skipped++; continue; }
                    Song s = new Song();
                    s.uri = ContentUris.withAppendedId(collection, c.getLong(0)).toString();
                    s.title = c.getString(1);
                    s.artist = c.getString(2);
                    s.album = c.getString(3);
                    s.track = c.getInt(4);
                    s.duration = dur;
                    s.genre = hasGenre ? c.getString(8) : null;
                    res.songs.add(s);
                }
            }
        } catch (Exception ignored) {
        }

        // Audio files in the usual folders that Android hasn't indexed.
        ArrayList<String> toIndex = new ArrayList<>();
        File root = Environment.getExternalStorageDirectory();
        String[] folders = { "Music", "Audio", "Audios", "Download", "Downloads", "Songs", "MP3", "Media" };
        for (String f : folders) {
            ArrayList<File> files = new ArrayList<>();
            walk(new File(root, f), files, 0);
            for (File file : files) {
                String p = file.getAbsolutePath();
                if (!seen.add(p)) continue;
                Song s = describe(file);
                if (s == null) { res.skipped++; continue; }
                res.songs.add(s);
                res.folderFound++;
                toIndex.add(p);
            }
        }
        if (!toIndex.isEmpty()) {
            try { MediaScannerConnection.scanFile(ctx, toIndex.toArray(new String[0]), null, null); } catch (Exception ignored) {}
        }
        for (Song s : res.songs) {
            if (s.title == null || s.title.trim().isEmpty()) s.title = "Unknown";
            if (s.artist == null || s.artist.trim().isEmpty() || "<unknown>".equals(s.artist)) s.artist = "Unknown Artist";
            if (s.album == null || s.album.trim().isEmpty()) s.album = "Unknown Album";
        }
        return res;
    }

    private static boolean isAudio(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : EXT) if (n.endsWith(e)) return true;
        return false;
    }

    private static void walk(File dir, ArrayList<File> out, int depth) {
        if (depth > 6 || dir == null || !dir.isDirectory() || out.size() > 5000) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) walk(f, out, depth + 1);
            else if (isAudio(f.getName()) && f.length() > 100_000) out.add(f);
        }
    }

    /** Reads a song's tags straight from the file; null for short clips. */
    private static Song describe(File file) {
        Song s = new Song();
        s.title = file.getName().replaceFirst("\\.[^.]+$", "");
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());
            String t = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            if (t != null && !t.trim().isEmpty()) s.title = t;
            s.artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            s.album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            s.genre = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
            String tn = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
            if (tn != null) try { s.track = Integer.parseInt(tn.split("/")[0].trim()); } catch (Exception ignored) {}
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) try { s.duration = Long.parseLong(d); } catch (Exception ignored) {}
        } catch (Exception ignored) {
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
        if (s.duration > 0 && s.duration < SHORT_MS) return null;
        if (s.album == null || s.album.trim().isEmpty()) {
            File parent = file.getParentFile();
            s.album = parent != null ? parent.getName() : null;
        }
        s.uri = "file://" + file.getAbsolutePath();
        return s;
    }
}
