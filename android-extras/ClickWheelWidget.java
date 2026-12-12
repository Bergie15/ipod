package io.github.bergie15.clickwheel;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.widget.RemoteViews;

/** Home-screen click wheel: shows the current song and controls the native player. */
public class ClickWheelWidget extends AppWidgetProvider {

    static final String ACTION_PLAY_PAUSE = "io.github.bergie15.clickwheel.PLAY_PAUSE";
    static final String ACTION_NEXT = "io.github.bergie15.clickwheel.NEXT";
    static final String ACTION_PREV = "io.github.bergie15.clickwheel.PREV";

    private static Bitmap art;

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        push(context);
    }

    /** Called by the player whenever the song or play state changes. */
    static void update(Context context, String title, String artist, String album, boolean playing, boolean hasSong, Bitmap cover) {
        art = cover;
        prefs(context).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("album", album)
            .putBoolean("playing", playing)
            .putBoolean("hasSong", hasSong)
            .apply();
        push(context);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("widget", Context.MODE_PRIVATE);
    }

    private static void push(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ClickWheelWidget.class));
        if (ids == null || ids.length == 0) return;
        SharedPreferences p = prefs(context);
        boolean hasSong = p.getBoolean("hasSong", false);
        boolean playing = p.getBoolean("playing", false);

        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_click_wheel);
        v.setTextViewText(R.id.w_header, !hasSong ? "Click Wheel" : playing ? "▶  Now Playing" : "❚❚  Paused");
        v.setTextViewText(R.id.w_title, hasSong ? p.getString("title", "") : "Not playing");
        v.setTextViewText(R.id.w_artist, hasSong ? p.getString("artist", "") : "Press ⏯ to play your music");
        v.setTextViewText(R.id.w_album, hasSong ? p.getString("album", "") : "");
        if (hasSong && art != null) v.setImageViewBitmap(R.id.w_art, art);
        else v.setImageViewResource(R.id.w_art, R.drawable.widget_art);

        PendingIntent open = PendingIntent.getActivity(context, 0,
            new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(R.id.w_screen, open);
        v.setOnClickPendingIntent(R.id.w_menu, open);
        v.setOnClickPendingIntent(R.id.w_center, open);
        v.setOnClickPendingIntent(R.id.w_play, control(context, ACTION_PLAY_PAUSE, 1));
        v.setOnClickPendingIntent(R.id.w_next, control(context, ACTION_NEXT, 2));
        v.setOnClickPendingIntent(R.id.w_prev, control(context, ACTION_PREV, 3));
        manager.updateAppWidget(ids, v);
    }

    private static PendingIntent control(Context context, String action, int code) {
        Intent i = new Intent(context, PlaybackService.class).setAction(action);
        return PendingIntent.getService(context, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
