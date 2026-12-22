package io.jieh.searchactions;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;

/** Optional upper-result card. Only an actual tap may submit a query. */
final class AmapCard {
    final LinearLayout view;
    private final Activity activity;
    private final View scheduler;
    private final Runnable reflow;
    private final TextView header, chevron, message;
    private final LinearLayout rows;
    private AmapClient client;
    private String text;
    private boolean closed, dark, painted;
    private NativeCardAppearance appearance;
    private long generation;
    private boolean expanded;
    private List<AmapClient.Place> cached = Collections.emptyList();
    private int primary, secondary;

    AmapCard(Activity activity, View scheduler, Runnable reflow) {
        this.activity = activity;
        this.scheduler = scheduler;
        this.reflow = reflow;
        view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPaddingRelative(dp(14), dp(8), dp(14), dp(8));
        if (android.os.Build.VERSION.SDK_INT >= 29) view.setForceDarkAllowed(false);
        header = line(14, 1);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.setText("高德地图");
        message = line(12, 2);
        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        LinearLayout heading = new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setMinimumHeight(dp(34));
        heading.addView(header, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        chevron = line(19, 1);
        chevron.setText("›");
        chevron.setGravity(Gravity.CENTER);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        chevron.setVisibility(View.GONE);
        heading.addView(chevron, new LinearLayout.LayoutParams(dp(42), dp(34)));
        view.addView(heading, rowParams());
        view.addView(message, rowParams());
        view.addView(rows, rowParams());
        setDark(false);
        view.setVisibility(View.GONE);
    }

    void setDark(boolean dark) {
        setAppearance(appearance, dark);
    }

    void setAppearance(NativeCardAppearance next, boolean dark) {
        if (painted && this.dark == dark && NativeCardAppearance.same(appearance, next)) return;
        painted = true;
        this.dark = dark;
        appearance = next;
        Drawable copy = next == null ? null : next.fresh(view);
        primary = copy == null ? (dark ? 0xfff4f4f5 : 0xff202e3a) : next.foreground;
        secondary = NativeCardAppearance.muted(primary, dark ? .78f : .73f);
        if (copy == null) {
            // Leave the wallpaper beneath the native search surface visible in both modes.
            GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    dark ? new int[]{0x37ffffff, 0x24ffffff, 0x2effffff}
                         : new int[]{0xb5ffffff, 0x91ffffff, 0xa5ffffff});
            glass.setCornerRadius(dp(19));
            glass.setStroke(dp(1), dark ? 0x32ffffff : 0x1a273340);
            copy = glass;
            view.setBackgroundTintList(null);
        } else {
            copy.setState(new int[]{android.R.attr.state_enabled});
            view.setBackgroundTintList(next.tint);
        }
        view.setBackground(copy);
        view.setPaddingRelative(dp(15), dp(7), dp(15), dp(7));
        header.setTextColor(primary);
        chevron.setTextColor(secondary);
        chevron.setBackground(chevron.isClickable() ? ripple() : null);
        message.setTextColor(secondary);
        view.setForeground(view.isClickable() ? ripple() : null);
        for (int i = 0; i < rows.getChildCount(); i++) {
            LinearLayout row = (LinearLayout) rows.getChildAt(i);
            row.setBackground(ripple());
            ((TextView) row.getChildAt(0)).setTextColor(primary);
            if (row.getChildCount() > 1) ((TextView) row.getChildAt(1)).setTextColor(secondary);
        }
    }

    void update(String raw) {
        if (closed) return;
        String next = ActionSettings.mapTapEnabled(activity) ? AmapQuery.placeText(raw) : null;
        if (java.util.Objects.equals(text, next)) return;
        reset();
        text = next;
        view.setVisibility(text == null ? View.GONE : View.VISIBLE);
        if (text != null) offer(next, generation, "");
        reflow.run();
    }

    private boolean current(String query, long ticket) {
        return !closed && generation == ticket && query.equals(text)
                && scheduler.isAttachedToWindow() && !activity.isFinishing() && !activity.isDestroyed()
                && ActionSettings.mapTapEnabled(activity);
    }

    private void offer(String query, long ticket, String hint) {
        state(hint, v -> activate(query, ticket, true));
        chevron.setVisibility(View.VISIBLE);
        chevron.setRotation(expanded ? 90f : 0f);
        chevron.setContentDescription(expanded ? "收起地点候选" : "展开地点候选");
        chevron.setOnClickListener(v -> activate(query, ticket, false));
        chevron.setFocusable(true);
        chevron.setBackground(ripple());
    }

    private void activate(String query, long ticket, boolean direct) {
        if (!current(query, ticket) || !view.isAttachedToWindow() || !view.isShown()) return;
        if (!cached.isEmpty()) {
            if (direct || expanded) {
                expanded = false;
                offer(query, ticket, "");
                reflow.run();
                if (direct) openRoute(cached.get(0));
            } else {
                showCandidates(query, ticket);
            }
            return;
        }
        state("正在查询…", null);
        reflow.run();
        if (client == null) client = new AmapClient(activity);
        client.search(query, result -> scheduler.post(() -> {
            if (!current(query, ticket)) return;
            accept(result, query, ticket, direct);
        }));
    }

    private void accept(AmapClient.Result result, String query, long ticket, boolean direct) {
        String status = result == null ? "error" : result.status;
        if ("ok".equals(status) && result.places != null) {
            java.util.ArrayList<AmapClient.Place> valid = new java.util.ArrayList<>();
            for (AmapClient.Place place : result.places) {
                if (valid.size() >= 3) break;
                if (validPlace(place)) valid.add(place);
            }
            if (!valid.isEmpty()) {
                cached = valid;
                if (!direct) {
                    showCandidates(query, ticket);
                    return;
                }
                offer(query, ticket, "");
                reflow.run();
                // Don't open a route later if the user left search while the POI resolved.
                if (activity.hasWindowFocus() && view.isAttachedToWindow() && view.isShown())
                    openRoute(cached.get(0));
                return;
            }
        }
        offer(query, ticket, "missing_key".equals(status) ? "请先设置高德 Key"
                : "empty".equals(status) || "ok".equals(status) ? "未找到地点" : "查询失败 · 重试");
        reflow.run();
    }

    private void showCandidates(String query, long ticket) {
        expanded = true;
        offer(query, ticket, "");
        for (AmapClient.Place place : cached) addPlace(place, query, ticket);
        reflow.run();
    }

    private static boolean validPlace(AmapClient.Place place) {
        return place != null && AmapRoute.validDestination(place.longitude, place.latitude, place.name);
    }

    private void addPlace(AmapClient.Place place, String query, long ticket) {

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(43));
        row.setPaddingRelative(dp(7), dp(3), dp(7), dp(3));
        row.setFocusable(true);
        row.setBackground(ripple());
        TextView name = line(14, 1);
        name.setTextColor(primary);
        name.setText(place.name);
        row.addView(name, rowParams());
        if (place.address != null && !place.address.trim().isEmpty()) {
            TextView address = line(12, 1);
            address.setTextColor(secondary);
            address.setText(place.address);
            row.addView(address, rowParams());
        }
        row.setContentDescription(place.name
                + (place.address == null || place.address.isEmpty() ? "" : "，" + place.address)
                + "，在高德地图查看");
        row.setOnClickListener(v -> {
            if (current(query, ticket)) openPlace(place);
        });
        rows.addView(row, rowParams());
    }

    // Official single-marker interfaces; the source POI coordinates are already GCJ-02.
    // https://lbs.amap.com/api/amap-mobile/guide/android/marker
    // https://lbs.amap.com/api/uri-api/guide/mobile-web/point
    private void openPlace(AmapClient.Place p) {
        final String app = "原生搜索动作";
        Uri nativeUri = new Uri.Builder().scheme("androidamap").authority("viewMap")
                .appendQueryParameter("sourceApplication", app)
                .appendQueryParameter("poiname", p.name)
                .appendQueryParameter("lat", p.latitude)
                .appendQueryParameter("lon", p.longitude)
                .appendQueryParameter("dev", "0").build();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, nativeUri)
                    .setPackage("com.autonavi.minimap"));
            return;
        } catch (RuntimeException unavailable) {
            // If the official app is unavailable, use the official HTTPS marker.
        }
        Uri web = new Uri.Builder().scheme("https").authority("uri.amap.com").appendPath("marker")
                .appendQueryParameter("position", p.longitude + "," + p.latitude)
                .appendQueryParameter("name", p.name)
                .appendQueryParameter("src", "SearchActions")
                .appendQueryParameter("coordinate", "gaode")
                .appendQueryParameter("callnative", "0").build();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, web));
        } catch (RuntimeException unavailable) {
            Toast.makeText(activity, "未找到可打开高德地图的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private void openRoute(AmapClient.Place destination) {
        Uri route = AmapRoute.nativeUri(destination.longitude, destination.latitude, destination.name);
        if (route == null) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, route)
                    .setPackage("com.autonavi.minimap"));
            return;
        } catch (RuntimeException unavailable) {
            // Fall back to the official web route preview, not turn-by-turn navigation.
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW,
                    AmapRoute.webUri(destination.longitude, destination.latitude, destination.name)));
        } catch (RuntimeException unavailable) {
            Toast.makeText(activity, "未找到可打开高德路线的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private void state(String label, View.OnClickListener action) {
        rows.removeAllViews();
        message.setText(label);
        message.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
        view.setOnClickListener(action);
        view.setClickable(action != null);
        view.setFocusable(action != null);
        view.setContentDescription(action == null ? null
                : (label.isEmpty() ? "高德地图，打开路线规划" : "高德地图，" + label));
        view.setForeground(action == null ? null : ripple());
        chevron.setOnClickListener(null);
        chevron.setClickable(false);
        chevron.setFocusable(false);
        chevron.setBackground(null);
        chevron.setVisibility(View.INVISIBLE);
        message.setTextColor(secondary);
    }

    private RippleDrawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(
                Color.red(primary) > 140 ? 0x26ffffff : 0x16000000), null, solidMask());
    }

    private GradientDrawable solidMask() {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(9));
        return mask;
    }

    private TextView line(int sp, int lines) {
        TextView line = new TextView(activity);
        line.setTextSize(sp);
        line.setMaxLines(lines);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return line;
    }

    private static LinearLayout.LayoutParams rowParams() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) { return Math.round(value * view.getResources().getDisplayMetrics().density); }

    private void reset() {
        generation++;
        expanded = false;
        cached = Collections.emptyList();
        if (client != null) client.cancel();
        state("", null);
    }

    void close() {
        if (closed) return;
        closed = true;
        reset();
        text = null;
        if (client != null) client.close();
        client = null;
    }
}
