package io.github.bergie15.clickwheel;

import android.Manifest;
import android.content.ContentUris;
import android.database.Cursor;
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
                try (Cursor c = getContext().getContentResolver().query(
                        collection, all, null, null, MediaStore.Audio.Media.TITLE + " ASC")) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            total++;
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
                JSObject ret = new JSObject();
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
