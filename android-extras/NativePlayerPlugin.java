package io.github.bergie15.clickwheel;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import androidx.core.app.NotificationManagerCompat;
import android.os.Handler;
import android.os.Looper;
import androidx.core.content.ContextCompat;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Lets the click-wheel screen drive the native player in PlaybackService. */
@CapacitorPlugin(name = "NativePlayer")
public class NativePlayerPlugin extends Plugin {

    private interface Op { void run(MediaController c) throws Exception; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaController controller;
    private ListenableFuture<MediaController> pending;
    private String lastQueueKey = "";

    private void with(PluginCall call, Op op) {
        connect(call, () -> run(call, op));
    }

    /** Connects to the player service (starting it if needed), then runs `then` on the main thread. */
    private void connect(PluginCall call, Runnable then) {
        main.post(() -> {
            if (controller != null) { then.run(); return; }
            if (pending == null) {
                SessionToken token = new SessionToken(getContext(), new ComponentName(getContext(), PlaybackService.class));
                pending = new MediaController.Builder(getContext(), token).buildAsync();
            }
            ListenableFuture<MediaController> f = pending;
            f.addListener(() -> {
                try {
                    if (controller == null) {
                        controller = f.get();
                        controller.addListener(new Player.Listener() {
                            @Override
                            public void onEvents(Player player, Player.Events events) {
                                notifyListeners("state", state());
                                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                                    JSObject q = queue();
                                    String key = q.optString("key");
                                    if (!key.equals(lastQueueKey)) { lastQueueKey = key; notifyListeners("queue", q); }
                                }
                            }
                        });
                    }
                    then.run();
                } catch (Exception e) {
                    pending = null;
                    call.reject("Player unavailable: " + e.getMessage());
                }
            }, ContextCompat.getMainExecutor(getContext()));
        });
    }

    private void run(PluginCall call, Op op) {
        try {
            op.run(controller);
            call.resolve(state());
        } catch (Exception e) {
            call.reject(String.valueOf(e.getMessage()));
        }
    }

    private JSObject state() {
        JSObject o = new JSObject();
        MediaController c = controller;
        if (c == null) return o;
        long dur = c.getDuration();
        o.put("playWhenReady", c.getPlayWhenReady());
        o.put("playing", c.isPlaying());
        o.put("ended", c.getPlaybackState() == Player.STATE_ENDED);
        o.put("index", c.getCurrentMediaItemIndex());
        o.put("count", c.getMediaItemCount());
        o.put("positionMs", Math.max(0, c.getCurrentPosition()));
        o.put("durationMs", dur == C.TIME_UNSET ? 0 : dur);
        MediaItem m = c.getCurrentMediaItem();
        o.put("uri", m == null ? "" : uriOf(m.mediaId));
        if (c.getPlayerError() != null) o.put("error", c.getPlayerError().getMessage());
        return o;
    }

    private static String uriOf(String mediaId) {
        int i = mediaId.indexOf(PlaybackService.SEP);
        return i < 0 ? "" : mediaId.substring(i + PlaybackService.SEP.length());
    }

    private JSObject queue() {
        JSObject o = new JSObject();
        JSArray uris = new JSArray();
        StringBuilder key = new StringBuilder();
        MediaController c = controller;
        if (c != null) {
            for (int i = 0; i < c.getMediaItemCount(); i++) {
                String u = uriOf(c.getMediaItemAt(i).mediaId);
                uris.put(u);
                key.append(u).append('\n');
            }
            o.put("index", c.getCurrentMediaItemIndex());
        }
        o.put("uris", uris);
        o.put("key", Integer.toHexString(key.toString().hashCode()) + ":" + uris.length());
        return o;
    }

    @PluginMethod
    public void setQueue(PluginCall call) {
        JSArray items = call.getArray("items", new JSArray());
        int index = call.getInt("index", 0);
        long pos = call.getLong("positionMs", 0L);
        boolean play = call.getBoolean("play", true);
        List<MediaItem> list = new ArrayList<>();
        try {
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                Library.Song s = new Library.Song();
                s.uri = it.optString("uri");
                s.title = it.optString("title");
                s.artist = it.optString("artist");
                s.album = it.optString("album");
                list.add(PlaybackService.songItem(s, "app"));
            }
        } catch (Exception e) {
            call.reject("Bad queue: " + e.getMessage());
            return;
        }
        with(call, c -> {
            c.setMediaItems(list, Math.max(0, Math.min(index, list.size() - 1)), pos);
            c.prepare();
            if (play) c.play();
        });
    }

    @PluginMethod public void play(PluginCall call) { with(call, c -> { if (c.getPlaybackState() == Player.STATE_ENDED) c.seekTo(0); c.prepare(); c.play(); }); }
    @PluginMethod public void pause(PluginCall call) { with(call, Player::pause); }
    @PluginMethod public void seek(PluginCall call) { long ms = call.getLong("ms", 0L); with(call, c -> c.seekTo(ms)); }
    @PluginMethod public void next(PluginCall call) { with(call, Player::seekToNextMediaItem); }
    @PluginMethod public void prev(PluginCall call) { with(call, Player::seekToPrevious); }
    @PluginMethod public void getState(PluginCall call) { with(call, c -> {}); }
    @PluginMethod public void getQueue(PluginCall call) {
        connect(call, () -> call.resolve(queue()));
    }

    @PluginMethod
    public void skipTo(PluginCall call) {
        int index = call.getInt("index", 0);
        boolean play = call.getBoolean("play", true);
        with(call, c -> {
            if (index >= 0 && index < c.getMediaItemCount()) c.seekTo(index, 0);
            c.prepare();
            if (play) c.play();
        });
    }

    /** What the lock-screen controls depend on. */
    @PluginMethod
    public void status(PluginCall call) {
        // The player may only be touched on the main thread.
        main.post(() -> {
            try {
                JSObject o = new JSObject();
                o.put("notificationsEnabled", NotificationManagerCompat.from(getContext()).areNotificationsEnabled());
                o.put("serviceRunning", PlaybackService.running);
                o.put("connected", controller != null);
                o.put("playing", controller != null && controller.isPlaying());
                o.put("sdk", Build.VERSION.SDK_INT);
                call.resolve(o);
            } catch (Exception e) {
                call.reject("Status failed: " + e.getMessage());
            }
        });
    }

    /** Opens this app's notification settings page. */
    @PluginMethod
    public void openNotificationSettings(PluginCall call) {
        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getContext().getPackageName())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { getContext().startActivity(i); } catch (Exception e) {
            getContext().startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + getContext().getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        call.resolve();
    }

    @PluginMethod
    public void setRepeat(PluginCall call) {
        String mode = call.getString("mode", "Off");
        with(call, c -> c.setRepeatMode("One".equals(mode) ? Player.REPEAT_MODE_ONE : "All".equals(mode) ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_OFF));
    }

    @PluginMethod
    public void setVolume(PluginCall call) {
        float v = call.getFloat("volume", 1f);
        with(call, c -> c.setVolume(Math.max(0f, Math.min(1f, v))));
    }

    @Override
    protected void handleOnDestroy() {
        if (controller != null) { controller.release(); controller = null; }
        pending = null;
    }
}
