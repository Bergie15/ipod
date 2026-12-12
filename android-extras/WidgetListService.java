package io.github.bergie15.clickwheel;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import java.util.ArrayList;
import java.util.List;

/** Supplies the rows of the widget's menu list. */
public class WidgetListService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }

    static class Factory implements RemoteViewsFactory {
        private final Context ctx;
        private List<ClickWheelWidget.Row> rows = new ArrayList<>();

        Factory(Context ctx) { this.ctx = ctx; }

        @Override public void onCreate() {}
        @Override public void onDataSetChanged() { rows = ClickWheelWidget.rows(ctx); }
        @Override public void onDestroy() {}
        @Override public int getCount() { return rows.size(); }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_row);
            if (position >= rows.size()) return v;
            ClickWheelWidget.Row r = rows.get(position);
            v.setTextViewText(R.id.w_row_label, r.label);
            v.setViewVisibility(R.id.w_row_more, r.more ? View.VISIBLE : View.GONE);
            Intent fill = new Intent();
            fill.putExtra("kind", r.kind);
            if (r.target != null) fill.putExtra("target", r.target);
            if (r.uri != null) fill.putExtra("uri", r.uri);
            v.setOnClickFillInIntent(R.id.w_row, fill);
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
    }
}
