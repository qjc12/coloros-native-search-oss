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

import java.util.Objects;
import java.util.function.Supplier;

/** A live keyword shortcut. Only a deliberate tap hands a keyword to Amap. */
final class AmapCard {
    final LinearLayout view;
    private final Activity activity;
    private final View scheduler;
    private final Runnable reflow;
    private final Supplier<CharSequence> currentInput;
    private final TextView title, chevron, keyword;
    private String text;
    private boolean closed, dark, painted;
    private NativeCardAppearance appearance;

    AmapCard(Activity activity, View scheduler, Runnable reflow,
             Supplier<CharSequence> currentInput) {
        this.activity = activity;
        this.scheduler = scheduler;
        this.reflow = reflow;
        this.currentInput = currentInput;
        view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        if (android.os.Build.VERSION.SDK_INT >= 29) view.setForceDarkAllowed(false);
        LinearLayout heading = new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setMinimumHeight(dp(30));
        title = line(14);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setText("高德地图");
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        chevron = line(19);
        chevron.setText("›");
        chevron.setGravity(Gravity.CENTER);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        heading.addView(chevron, new LinearLayout.LayoutParams(dp(30), dp(30)));
        keyword = line(13);
        view.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        view.addView(keyword, new LinearLayout.LayoutParams(-1, -2));
        view.setOnClickListener(v -> openLatest());
        view.setFocusable(true);
        setDark(false);
        view.setVisibility(View.GONE);
    }

    void setDark(boolean dark) { setAppearance(appearance, dark); }

    void setAppearance(NativeCardAppearance next, boolean dark) {
        if (painted && this.dark == dark && NativeCardAppearance.same(appearance, next)) return;
        painted = true;
        this.dark = dark;
        appearance = next;
        Drawable copy = next == null ? null : next.fresh(view);
        int primary = copy == null ? (dark ? 0xfff4f4f5 : 0xff202e3a) : next.foreground;
        int secondary = NativeCardAppearance.muted(primary, dark ? .78f : .73f);
        if (copy == null) {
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
        view.setPaddingRelative(dp(15), dp(7), dp(15), dp(8));
        title.setTextColor(primary);
        chevron.setTextColor(secondary);
        keyword.setTextColor(secondary);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(19));
        view.setForeground(new RippleDrawable(ColorStateList.valueOf(
                Color.red(primary) > 140 ? 0x26ffffff : 0x16000000), null, mask));
    }

    void update(String raw) {
        if (closed) return;
        String next = ActionSettings.mapTapEnabled(activity) ? AmapQuery.placeText(raw) : null;
        if (Objects.equals(text, next)) return;
        boolean changesPlacement = (text == null) != (next == null);
        text = next;
        keyword.setText(next);
        view.setContentDescription(next == null ? null : "高德地图搜索，" + next);
        view.setVisibility(next == null ? View.GONE : View.VISIBLE);
        if (changesPlacement) reflow.run();
    }

    private void openLatest() {
        if (closed || !scheduler.isAttachedToWindow() || !view.isAttachedToWindow()
                || !view.isShown() || activity.isFinishing() || activity.isDestroyed()
                || !ActionSettings.mapTapEnabled(activity)) return;
        CharSequence live = currentInput.get();
        String query = AmapQuery.placeText(live == null ? null : live.toString());
        if (query == null) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(AmapQuery.nativeSearch(query)))
                    .addCategory(Intent.CATEGORY_DEFAULT).setPackage("com.autonavi.minimap"));
            return;
        } catch (RuntimeException unavailable) {
            // Only the official HTTPS keyword search is used as a fallback.
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(AmapQuery.webSearch(query))));
        } catch (RuntimeException unavailable) {
            Toast.makeText(activity, "未找到可打开高德搜索的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private TextView line(int sp) {
        TextView result = new TextView(activity);
        result.setTextSize(sp);
        result.setMaxLines(1);
        result.setEllipsize(TextUtils.TruncateAt.END);
        result.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return result;
    }

    private int dp(int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    void close() {
        closed = true;
        text = null;
        keyword.setText(null);
        view.setOnClickListener(null);
        view.setVisibility(View.GONE);
    }
}
