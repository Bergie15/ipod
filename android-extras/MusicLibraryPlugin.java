package io.github.bergie15.clickwheel;

import android.Manifest;
import android.content.ContentUris;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.os.Environment;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

/** Lists the songs in the phone's music library (the same list other music apps see). */
@CapacitorPlugin(
    name = "MusicLibrary",
    permissions = {
        @Permission(alias = "audio", strings = { Manifest.permission.READ_MEDIA_AUDIO }),
        @Permission(alias = "storage", strings = { Manifest.permission.READ_EXTERNAL_STORAGE })
    }
)
public class MusicLibraryPlugin extends Plugin {

    private String alias() {
        return Build.VERSION.SDK_INT >= 33 ? "audio" : "storage";
    }

    @PluginMethod
    public void scan(PluginCall call) {
        if (getPermissionState(alias()) != PermissionState.GRANTED) {
            requestPermissionForAlias(alias(), call, "permissionDone");
            return;
        }
        listSongs(call);
    }

    @PermissionCallback
    private void permissionDone(PluginCall call) {
        if (getPermissionState(alias()) == PermissionState.GRANTED) listSongs(call);
        else call.reject("Music access denied", "DENIED");
    }

    /** Copies a song into the app's cache so the player can always read it; returns the copy's path. */
    @PluginMethod
    public void prepare(PluginCall call) {
        String uri = call.getString("uri");
        if (uri == null) { call.reject("No uri"); return; }
        new Thread(() -> {
            try {
                File dir = new File(getContext().getCacheDir(), "play");
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null && old.length > 4) {
                    java.util.Arrays.sort(old, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                    for (int i = 0; i < old.length - 4; i++) old[i].delete();
                }
                String ext = "";
                int dot = uri.lastIndexOf('.');
                if (uri.startsWith("file://") && dot > uri.lastIndexOf('/')) ext = uri.substring(dot);
                File out = new File(dir, Integer.toHexString(uri.hashCode()) + ext);
                if (!out.exists() || out.length() == 0) {
                    try (InputStream in = uri.startsWith("file://")
                            ? new FileInputStream(uri.substring(7))
                            : getContext().getContentResolver().openInputStream(Uri.parse(uri));
                         OutputStream os = new FileOutputStream(out)) {
                        if (in == null) throw new Exception("could not open");
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    }
                }
                out.setLastModified(System.currentTimeMillis());
                JSObject ret = new JSObject();
                ret.put("path", out.getAbsolutePath());
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("Copy failed: " + e.getMessage());
            }
        }).start();
    }

    private static final String[] EXT = { ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".oga", ".opus", ".wav", ".wma", ".amr", ".3gp", ".mp4", ".webm", ".aif", ".aiff" };

    private static boolean isAudio(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : EXT) if (n.endsWith(e)) return true;
        return false;
    }

    private void walk(File dir, ArrayList<File> out, int depth) {
        if (depth > 6 || dir == null || !dir.isDirectory() || out.size() > 5000) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) walk(f, out, depth + 1);
            else if (isAudio(f.getName()) && f.length() > 100_000) out.add(f);
        }
    }

    /** Reads the song's tags straight from the file. */
    private JSObject describe(File file) {
        JSObject s = new JSObject();
        String name = file.getName().replaceFirst("\\.[^.]+$", "");
        String title = name, artist = null, album = null, genre = null;
        int track = 0;
        long dur = 0;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());
            String t = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            if (t != null && !t.trim().isEmpty()) title = t;
            artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            genre = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
            String tn = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
            if (tn != null) try { track = Integer.parseInt(tn.split("/")[0].trim()); } catch (Exception ignored) {}
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) try { dur = Long.parseLong(d); } catch (Exception ignored) {}
        } catch (Exception e) {
            // unreadable tags: fall back to the file name
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
        if (dur > 0 && dur < 45000) return null;
        if (album == null || album.trim().isEmpty()) {
            File parent = file.getParentFile();
            album = parent != null ? parent.getName() : null;
        }
        s.put("uri", "file://" + file.getAbsolutePath());
        s.put("title", title);
        s.put("artist", artist);
        s.put("album", album);
        s.put("genre", genre);
        s.put("track", track);
        s.put("duration", dur);
        return s;
    }

    private void listSongs(PluginCall call) {
        new Thread(() -> {
            try {
                Uri collection = Build.VERSION.SDK_INT >= 29
                    ? MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                    : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                boolean hasGenre = Build.VERSION.SDK_INT >= 30;
                String[] cols = hasGenre
                    ? new String[] { MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION,
                        MediaStore.Audio.Media.GENRE }
                    : new String[] { MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION };
                JSArray songs = new JSArray();
                int total = 0, skipped = 0;
                // All audio the phone knows about; skip short clips (ringtones, notification sounds, voice notes)
                // unless Android has flagged them as music.
                String[] all = new String[cols.length + 1];
                System.arraycopy(cols, 0, all, 0, cols.length);
                all[cols.length] = MediaStore.Audio.Media.IS_MUSIC;
                String[] withData = new String[all.length + 1];
                System.arraycopy(all, 0, withData, 0, all.length);
                withData[all.length] = MediaStore.Audio.Media.DATA;
                all = withData;
                Set<String> indexed = new HashSet<>();
                try (Cursor c = getContext().getContentResolver().query(
                        collection, all, null, null, MediaStore.Audio.Media.TITLE + " ASC")) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            total++;
                            String path = c.getString(cols.length + 1);
                            if (path != null) indexed.add(path);
                            boolean isMusic = c.getInt(cols.length) != 0;
                            long dur = c.getLong(5);
                            if (!isMusic && dur > 0 && dur < 45000) { skipped++; continue; }
                            long id = c.getLong(0);
                            JSObject s = new JSObject();
                            s.put("uri", ContentUris.withAppendedId(collection, id).toString());
                            s.put("title", c.getString(1));
                            s.put("artist", c.getString(2));
                            s.put("album", c.getString(3));
                            s.put("track", c.getInt(4));
                            s.put("duration", c.getLong(5));
                            if (hasGenre) s.put("genre", c.getString(6));
                            songs.put(s);
                        }
                    }
                }
                // Also look straight in the usual folders for audio files Android hasn't indexed.
                int found = 0;
                ArrayList<String> toIndex = new ArrayList<>();
                File root = Environment.getExternalStorageDirectory();
                String[] folders = { "Music", "Audio", "Audios", "Download", "Downloads", "Songs", "MP3", "Media" };
                for (String f : folders) {
                    ArrayList<File> files = new ArrayList<>();
                    walk(new File(root, f), files, 0);
                    for (File file : files) {
                        String p = file.getAbsolutePath();
                        if (indexed.contains(p)) continue;
                        indexed.add(p);
                        JSObject s = describe(file);
                        if (s == null) continue;
                        songs.put(s);
                        found++;
                        toIndex.add(p);
                    }
                }
                if (!toIndex.isEmpty()) {
                    try { MediaScannerConnection.scanFile(getContext(), toIndex.toArray(new String[0]), null, null); } catch (Exception ignored) {}
                }
                JSObject ret = new JSObject();
                ret.put("folderFound", found);
                ret.put("songs", songs);
                ret.put("total", total);
                ret.put("skipped", skipped);
                ret.put("sdk", Build.VERSION.SDK_INT);
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("Could not read music: " + e.getMessage(), "ERROR");
            }
        }).start();
    }
}
