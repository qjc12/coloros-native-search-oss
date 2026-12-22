package io.jieh.searchactions;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.NinePatchDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Find a reusable surface on an already visible native result row.
 * Never modifies the donor or reads result text. Unknown/dynamic materials fall back.
 */
final class NativeCardAppearance {
    final View donor;
    final Drawable source;
    final Drawable.ConstantState constant;
    final ColorStateList tint;
    final int foreground;
    final int rank;

    private NativeCardAppearance(View donor, Drawable source, Drawable.ConstantState constant,
                                 ColorStateList tint, int foreground, int rank) {
        this.donor = donor; this.source = source; this.constant = constant;
        this.tint = tint; this.foreground = foreground; this.rank = rank;
    }

    static NativeCardAppearance find(View viewport, View excluded, int fallbackForeground) {
        if (!(viewport instanceof ViewGroup) || viewport.getWidth() < 1 || !viewport.isShown()) return null;
        float d = viewport.getResources().getDisplayMetrics().density;
        ArrayDeque<View> queue = new ArrayDeque<>();
        ViewGroup list = (ViewGroup) viewport;
        for (int i = 0; i < Math.min(list.getChildCount(), 8); i++) queue.add(list.getChildAt(i));
        NativeCardAppearance best = null;
        int remaining = 80;
        while (!queue.isEmpty() && remaining-- > 0) {
            View view = queue.removeFirst();
            if (view == excluded || !view.isShown() || view instanceof EditText) continue;
            if (!(view instanceof ViewGroup)) continue;
            ViewGroup group = (ViewGroup) view;
            if (view.getWidth() < viewport.getWidth() * .68f) continue;
            for (int i = 0; i < Math.min(10, group.getChildCount()) && queue.size() < 80; i++)
                queue.add(group.getChildAt(i));
            if (view.getHeight() < d * 44f || view.getHeight() > d * 320f) continue;
            Drawable bg = view.getBackground();
            if (bg == null || bg.getAlpha() == 0 || bg.getConstantState() == null) continue;
            String name = resourceName(view);
            if (name.contains("divider") || name.contains("footer") || name.contains("feedback")
                    || name.contains("tab") || name.contains("suggestion")
                    || name.contains("search_bar") || name.contains("toolbar")) continue;
            boolean namedCard = name.contains("card") || name.contains("glass")
                    || name.contains("rounded") || name.contains("material") || name.contains("radius");
            int shapeScore = surfaceQuality(bg, namedCard, d, 0);
            if (shapeScore <= 0) continue;
            int fg = sampleInk(group, fallbackForeground);
            int score = (namedCard ? 35 : 0) + shapeScore
                    + (int)(view.getWidth() * 10f / viewport.getWidth())
                    + (fg != fallbackForeground ? 2 : 0);
            if (best == null || score > best.rank) best = new NativeCardAppearance(
                    view, bg, bg.getConstantState(), view.getBackgroundTintList(), fg, score);
        }
        return best;
    }

    Drawable fresh(View recipient) {
        try {
            Drawable copy = constant.newDrawable(recipient.getResources(), recipient.getContext().getTheme());
            if (copy == null || copy == source) return null;
            copy = copy.mutate();
            if (copy == null || copy == source) return null;
            copy.setAlpha(source.getAlpha());
            return copy;
        } catch (RuntimeException ignored) { return null; }
    }

    static boolean same(NativeCardAppearance a, NativeCardAppearance b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.donor == b.donor && a.source == b.source && a.constant == b.constant
                && a.foreground == b.foreground && java.util.Objects.equals(a.tint, b.tint);
    }

    static boolean lightInk(int argb) {
        return 0.2126 * ((argb >>> 16) & 255)
                + 0.7152 * ((argb >>> 8) & 255)
                + 0.0722 * (argb & 255) >= 181.05;
    }

    static int muted(int ink, float fraction) {
        return Color.argb(Math.round(Color.alpha(ink) * fraction),
                Color.red(ink), Color.green(ink), Color.blue(ink));
    }

    private static String resourceName(View view) {
        try {
            if (view.getId() != View.NO_ID)
                return view.getResources().getResourceEntryName(view.getId()).toLowerCase(Locale.ROOT);
        } catch (RuntimeException ignored) {}
        return "";
    }

    private static int sampleInk(ViewGroup root, int fallback) {
        ArrayDeque<View> children = new ArrayDeque<>();
        children.add(root);
        int budget = 30;
        while (!children.isEmpty() && budget-- > 0) {
            View v = children.removeFirst();
            if (!v.isShown()) continue;
            if (v instanceof TextView && !(v instanceof EditText)) {
                TextView text = (TextView) v;
                float size = text.getTextSize() / text.getResources().getDisplayMetrics().scaledDensity;
                int fg = text.getCurrentTextColor();
                if (size >= 13 && size <= 26 && Color.alpha(fg) >= 184) return fg;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < Math.min(g.getChildCount(), 8) && children.size() < 30; i++)
                    children.add(g.getChildAt(i));
            }
        }
        return fallback;
    }

    private static int surfaceQuality(Drawable bg, boolean namedCard, float density, int depth) {
        if (bg == null || depth > 5) return -1;
        Class<?> kind = bg.getClass();
        if (kind == GradientDrawable.class) {
            GradientDrawable gradient = (GradientDrawable) bg;
            if (gradient.getShape() != GradientDrawable.RECTANGLE) return -1;
            if (gradient.getColor() != null && Color.alpha(gradient.getColor().getDefaultColor()) < 14)
                return 0; // a transparent overlay, not a card surface by itself
            float radius = gradient.getCornerRadius();
            float[] corners = gradient.getCornerRadii();
            if (corners != null) for (float corner : corners) radius = Math.max(radius, corner);
            return radius >= density * 8f ? 25 : 0;
        }
        if (kind == ColorDrawable.class) return 0;
        if (kind == NinePatchDrawable.class) return namedCard ? 21 : 0;
        if (kind == InsetDrawable.class)
            return surfaceQuality(((InsetDrawable) bg).getDrawable(), namedCard, density, depth + 1);
        if (kind == LayerDrawable.class || kind == RippleDrawable.class) {
            LayerDrawable group = (LayerDrawable) bg;
            if (group.getNumberOfLayers() > 8) return -1;
            int best = 0;
            for (int i = 0; i < group.getNumberOfLayers(); i++) {
                if (group.getId(i) == android.R.id.mask) continue;
                int quality = surfaceQuality(group.getDrawable(i), namedCard, density, depth + 1);
                if (quality < 0) return -1;
                best = Math.max(best, quality);
            }
            return best;
        }
        return -1;
    }

    private NativeCardAppearance() { throw new UnsupportedOperationException(); }
}
