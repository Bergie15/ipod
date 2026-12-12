package io.github.bergie15.clickwheel;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.RemoteViews;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;

/**
 * A working click-wheel iPod on the home screen: browse the library on its screen,
 * MENU goes back, the center button switches to Now Playing, and the ring controls playback.
 */
public class ClickWheelWidget extends AppWidgetProvider {

    static final String ACTION_PLAY_PAUSE = "io.github.bergie15.clickwheel.W_PLAY_PAUSE";
    static final String ACTION_NEXT = "io.github.bergie15.clickwheel.W_NEXT";
    static final String ACTION_PREV = "io.github.bergie15.clickwheel.W_PREV";
    static final String ACTION_MENU = "io.github.bergie15.clickwheel.W_MENU";
    static final String ACTION_CENTER = "io.github.bergie15.clickwheel.W_CENTER";
    static final String ACTION_ROW = "io.github.bergie15.clickwheel.W_ROW";

    private static Bitmap art;

    // ---------- state ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("widget", Context.MODE_PRIVATE);
    }

    /** Menu path, e.g. ["root", "albums", "album:Dawn"]. */
    private static List<String> path(Context c) {
        String p = prefs(c).getString("path", "root");
        return new ArrayList<>(Arrays.asList(p.split("\n")));
    }

    private static void setPath(Context c, List<String> path) {
        prefs(c).edit().putString("path", String.join("\n", path)).apply();
    }

    private static void setNowPlaying(Context c, boolean np) {
        prefs(c).edit().putBoolean("np", np).apply();
    }

    /** Called by the player whenever the song or play state changes. */
    static void update(Context context, String title, String artist, String album, boolean playing, boolean hasSong, Bitmap cover) {
        art = cover;
        SharedPreferences p = prefs(context);
        boolean had = p.getBoolean("hasSong", false);
        SharedPreferences.Editor e = p.edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("album", album)
            .putBoolean("playing", playing)
            .putBoolean("hasSong", hasSong);
        if (!hasSong) e.putBoolean("np", false);
        e.apply();
        push(context, had != hasSong);
    }

    // ---------- menus ----------

    static class Row {
        String label, kind, target, uri;
        boolean more;
        Row(String label, String kind, String target, String uri, boolean more) {
            this.label = label; this.kind = kind; this.target = target; this.uri = uri; this.more = more;
        }
    }

    static String titleFor(String node) {
        switch (node) {
            case "root": return "Click Wheel";
            case "music": return "Music";
            case "songs": return "Songs";
            case "albums": return "Albums";
            case "artists": return "Artists";
            default: return node.contains(":") ? node.substring(node.indexOf(':') + 1) : node;
        }
    }

    /** Rows for the menu currently shown on the widget. */
    static List<Row> rows(Context c) {
        List<String> path = path(c);
        String node = path.get(path.size() - 1);
        List<Row> out = new ArrayList<>();
        if (!Library.hasPermission(c)) {
            out.add(new Row("Open app to allow music", "open", null, null, true));
            return out;
        }
        switch (node) {
            case "root":
                if (prefs(c).getBoolean("hasSong", false)) out.add(new Row("Now Playing", "np", null, null, true));
                out.add(new Row("Music", "nav", "music", null, true));
                out.add(new Row("Shuffle Songs", "shuffle", null, null, false));
                out.add(new Row("Open Click Wheel", "open", null, null, true));
                break;
            case "music":
                out.add(new Row("Artists", "nav", "artists", null, true));
                out.add(new Row("Albums", "nav", "albums", null, true));
                out.add(new Row("Songs", "nav", "songs", null, true));
                break;
            case "albums":
            case "artists": {
                boolean albums = node.equals("albums");
                TreeMap<String, Boolean> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for (Library.Song s : Library.get(c, false).songs) names.put(albums ? s.album : s.artist, true);
                for (String n : names.keySet()) out.add(new Row(n, "nav", (albums ? "album:" : "artist:") + n, null, true));
                break;
            }
            default:
                for (Library.Song s : PlaybackService.songsFor(c, node)) out.add(new Row(s.title, "play", node, s.uri, false));
        }
        if (out.isEmpty()) out.add(new Row("No songs found", "none", null, null, false));
        return out;
    }

    // ---------- drawing ----------

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        push(context, true);
    }

    private static void push(Context context, boolean listChanged) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ClickWheelWidget.class));
        if (ids == null || ids.length == 0) return;
        SharedPreferences p = prefs(context);
        boolean hasSong = p.getBoolean("hasSong", false);
        boolean playing = p.getBoolean("playing", false);
        boolean np = p.getBoolean("np", false) && hasSong;
        List<String> path = path(context);

        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_click_wheel);
        String glyph = !hasSong ? "" : playing ? "▶  " : "❚❚  ";
        v.setTextViewText(R.id.w_header, glyph + (np ? "Now Playing" : titleFor(path.get(path.size() - 1))));
        v.setViewVisibility(R.id.w_np, np ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.w_list, np ? View.GONE : View.VISIBLE);

        v.setTextViewText(R.id.w_title, hasSong ? p.getString("title", "") : "Not playing");
        v.setTextViewText(R.id.w_artist, hasSong ? p.getString("artist", "") : "");
        v.setTextViewText(R.id.w_album, hasSong ? p.getString("album", "") : "");
        if (hasSong && art != null) v.setImageViewBitmap(R.id.w_art, art);
        else v.setImageViewResource(R.id.w_art, R.drawable.widget_art);

        // The menu list
        Intent svc = new Intent(context, WidgetListService.class);
        svc.setData(Uri.parse("clickwheel://list"));
        v.setRemoteAdapter(R.id.w_list, svc);
        Intent rowTemplate = new Intent(context, ClickWheelWidget.class).setAction(ACTION_ROW);
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getBroadcast(context, 10, rowTemplate,
            PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        // The wheel
        v.setOnClickPendingIntent(R.id.w_menu, action(context, ACTION_MENU, 1));
        v.setOnClickPendingIntent(R.id.w_center, action(context, ACTION_CENTER, 2));
        v.setOnClickPendingIntent(R.id.w_play, action(context, ACTION_PLAY_PAUSE, 3));
        v.setOnClickPendingIntent(R.id.w_next, action(context, ACTION_NEXT, 4));
        v.setOnClickPendingIntent(R.id.w_prev, action(context, ACTION_PREV, 5));
        v.setOnClickPendingIntent(R.id.w_np, action(context, ACTION_CENTER, 6));
        v.setOnClickPendingIntent(R.id.w_header, PendingIntent.getActivity(context, 7,
            new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        manager.updateAppWidget(ids, v);
        if (listChanged) manager.notifyAppWidgetViewDataChanged(ids, R.id.w_list);
    }

    private static PendingIntent action(Context context, String action, int code) {
        Intent i = new Intent(context, ClickWheelWidget.class).setAction(action);
        return PendingIntent.getBroadcast(context, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ---------- taps ----------

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        String a = intent.getAction();
        if (a == null) return;
        switch (a) {
            case ACTION_MENU: {
                if (prefs(context).getBoolean("np", false)) setNowPlaying(context, false);
                else {
                    List<String> path = path(context);
                    if (path.size() > 1) path.remove(path.size() - 1);
                    setPath(context, path);
                }
                push(context, true);
                break;
            }
            case ACTION_CENTER: {
                SharedPreferences p = prefs(context);
                if (p.getBoolean("hasSong", false)) setNowPlaying(context, !p.getBoolean("np", false));
                push(context, false);
                break;
            }
            case ACTION_ROW:
                onRow(context, intent);
                break;
            case ACTION_PLAY_PAUSE:
                control(context, c -> {
                    if (c.getMediaItemCount() == 0) {
                        c.setMediaItem(new MediaItem.Builder().setMediaId("songs" + PlaybackService.SEP).build());
                        c.prepare();
                        c.play();
                    } else if (c.getPlayWhenReady() && c.getPlaybackState() != Player.STATE_ENDED) {
                        c.pause();
                    } else {
                        if (c.getPlaybackState() == Player.STATE_ENDED) c.seekTo(0, 0);
                        c.prepare();
                        c.play();
                    }
                });
                break;
            case ACTION_NEXT:
                control(context, c -> {
                    if (c.hasNextMediaItem()) c.seekToNextMediaItem();
                    else if (c.getMediaItemCount() > 0) c.seekTo(0, 0);
                });
                break;
            case ACTION_PREV:
                control(context, Player::seekToPrevious);
                break;
            default:
                break;
        }
    }

    private void onRow(Context context, Intent intent) {
        String kind = intent.getStringExtra("kind");
        if (kind == null) return;
        switch (kind) {
            case "nav": {
                List<String> path = path(context);
                path.add(intent.getStringExtra("target"));
                setPath(context, path);
                push(context, true);
                break;
            }
            case "np":
                setNowPlaying(context, true);
                push(context, false);
                break;
            case "open":
                context.startActivity(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                break;
            case "shuffle":
            case "play": {
                String id = kind.equals("shuffle") ? "shuffle" + PlaybackService.SEP
                    : intent.getStringExtra("target") + PlaybackService.SEP + intent.getStringExtra("uri");
                control(context, c -> {
                    c.setMediaItem(new MediaItem.Builder().setMediaId(id).build());
                    c.prepare();
                    c.play();
                });
                setNowPlaying(context, true);
                prefs(context).edit().putBoolean("hasSong", true).apply();
                push(context, true);
                break;
            }
            default:
                break;
        }
    }

    private interface Op { void run(MediaController c); }

    /** Sends a command to the player service (binding to it, which starts it if needed). */
    private void control(Context context, Op op) {
        final PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        SessionToken token = new SessionToken(app, new ComponentName(app, PlaybackService.class));
        ListenableFuture<MediaController> f = new MediaController.Builder(app, token).buildAsync();
        f.addListener(() -> {
            try {
                MediaController c = f.get();
                op.run(c);
                new Handler(Looper.getMainLooper()).postDelayed(c::release, 4000);
            } catch (Exception ignored) {
            } finally {
                pending.finish();
            }
        }, ContextCompat.getMainExecutor(app));
    }
}
