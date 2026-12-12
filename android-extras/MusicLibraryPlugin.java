package io.github.bergie15.clickwheel;

import android.Manifest;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileInputStream;
import android.net.Uri;
import android.os.Build;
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
        @Permission(alias = "storage", strings = { Manifest.permission.READ_EXTERNAL_STORAGE }),
        @Permission(alias = "notifications", strings = { Manifest.permission.POST_NOTIFICATIONS })
    }
)
public class MusicLibraryPlugin extends Plugin {

    private String alias() {
        return Build.VERSION.SDK_INT >= 33 ? "audio" : "storage";
    }

    /** The phone's battery level (0-1) and whether it's charging. */
    @PluginMethod
    public void battery(PluginCall call) {
        android.content.Intent b = getContext().registerReceiver(null,
            new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        JSObject r = new JSObject();
        if (b != null) {
            int level = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
            if (level >= 0 && scale > 0) r.put("level", level / (double) scale);
            r.put("charging", status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                || status == android.os.BatteryManager.BATTERY_STATUS_FULL);
        }
        call.resolve(r);
    }

    /** Lets the player show its controls in the notification shade and on the lock screen (Android 13+). */
    @PluginMethod
    public void askNotifications(PluginCall call) {
        if (Build.VERSION.SDK_INT < 33 || getPermissionState("notifications") == PermissionState.GRANTED) {
            JSObject r = new JSObject();
            r.put("granted", true);
            call.resolve(r);
            return;
        }
        requestPermissionForAlias("notifications", call, "notificationsDone");
    }

    @PermissionCallback
    private void notificationsDone(PluginCall call) {
        JSObject r = new JSObject();
        r.put("granted", getPermissionState("notifications") == PermissionState.GRANTED);
        call.resolve(r);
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

    private void listSongs(PluginCall call) {
        new Thread(() -> {
            try {
                Library.Result r = Library.get(getContext(), true);
                JSArray songs = new JSArray();
                for (Library.Song x : r.songs) {
                    JSObject s = new JSObject();
                    s.put("uri", x.uri);
                    s.put("title", x.title);
                    s.put("artist", x.artist);
                    s.put("album", x.album);
                    s.put("genre", x.genre);
                    s.put("track", x.track);
                    s.put("duration", x.duration);
                    songs.put(s);
                }
                JSObject ret = new JSObject();
                ret.put("songs", songs);
                ret.put("total", r.total);
                ret.put("skipped", r.skipped);
                ret.put("folderFound", r.folderFound);
                ret.put("sdk", Build.VERSION.SDK_INT);
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("Could not read music: " + e.getMessage(), "ERROR");
            }
        }).start();
    }
}
