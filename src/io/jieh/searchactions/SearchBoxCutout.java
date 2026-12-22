package io.jieh.searchactions;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Clips only result children out of the existing search capsule. No tint or fade. */
final class SearchBoxCutout {
    private static final String SAVE_KEY = "io.jieh.searchactions.search_box_clip_save";
    private static final Set<Method> INSTALLED = new HashSet<>();
    private static final WeakHashMap<View, WeakReference<SearchBoxCutout>> ACTIVE = new WeakHashMap<>();
    private final int[] boxXY = new int[2], viewXY = new int[2];
    private final Rect bounds = new Rect();
    private final Path capsule = new Path(), keyboardBody = new Path();
    private int previousKeyboardLeft, previousKeyboardTop = Integer.MIN_VALUE, previousKeyboardRight;
    private int previousKeyboardBottom, previousRadius;
    private boolean hasKeyboardBody, cornersReported;
    private ViewGroup viewport;
    private boolean reported;

    boolean bind(ViewGroup view) {
        if (view == viewport) return true;
        clear();
        try {
            Method draw = null;
            for (Class<?> c = view.getClass(); c != null && ViewGroup.class.isAssignableFrom(c);
                    c = c.getSuperclass()) {
                try { draw = c.getDeclaredMethod("dispatchDraw", Canvas.class); break; }
                catch (NoSuchMethodException inherited) { /* keep walking */ }
            }
            if (draw == null) return false;
            if (!INSTALLED.contains(draw)) {
                XposedBridge.hookMethod(draw, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        WeakReference<SearchBoxCutout> entry = ACTIVE.get(param.thisObject);
                        SearchBoxCutout active = entry == null ? null : entry.get();
                        if (active == null || active.bounds.isEmpty()) return;
                        Canvas canvas = (Canvas) param.args[0];
                        if (canvas == null) return;
                        int restore = canvas.save();
                        param.setObjectExtra(SAVE_KEY, restore);
                        // The scroll container may use translated content coordinates.
                        int sx = active.viewport.getScrollX(), sy = active.viewport.getScrollY();
                        canvas.translate(sx, sy);
                        canvas.clipOutPath(active.capsule);
                        if (active.hasKeyboardBody) {
                            canvas.clipOutPath(active.keyboardBody);
                            if (!active.cornersReported) {
                                active.cornersReported = true;
                                SearchHook.log("搜索结果：只延伸到键盘顶部圆角外侧");
                            }
                        }
                        canvas.translate(-sx, -sy);
                        if (!active.reported) {
                            active.reported = true;
                            SearchHook.log("搜索框：圆角范围内的结果已排除绘制");
                        }
                    }

                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Object restore = param.getObjectExtra(SAVE_KEY);
                        if (restore instanceof Integer && param.args[0] instanceof Canvas)
                            ((Canvas) param.args[0]).restoreToCount((Integer) restore);
                    }
                });
                INSTALLED.add(draw);
            }
            viewport = view;
            ACTIVE.put(view, new WeakReference<>(this));
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            clear();
            return false;
        }
    }

    void update(View shape, int keyboardScreenTop, int keyboardScreenLeft, int keyboardScreenRight, int radiusPx) {
        if (viewport == null || shape == null || !shape.isShown()) return;
        shape.getLocationOnScreen(boxXY);
        viewport.getLocationOnScreen(viewXY);
        int keyboardX = keyboardScreenLeft - viewXY[0], keyboardR = keyboardScreenRight - viewXY[0];
        int keyboardY = keyboardScreenTop == Integer.MIN_VALUE
                ? Integer.MIN_VALUE : keyboardScreenTop - viewXY[1];
        int keyboardB = viewport.getHeight() + 2 * radiusPx;
        if (keyboardX != previousKeyboardLeft || keyboardY != previousKeyboardTop
                || keyboardR != previousKeyboardRight || keyboardB != previousKeyboardBottom
                || radiusPx != previousRadius) {
            previousKeyboardLeft = keyboardX;
            previousKeyboardTop = keyboardY;
            previousKeyboardRight = keyboardR;
            previousKeyboardBottom = keyboardB;
            previousRadius = radiusPx;
            keyboardBody.reset();
            hasKeyboardBody = keyboardY >= 0 && keyboardY < viewport.getHeight() && keyboardR > keyboardX;
            if (hasKeyboardBody) {
                float r = Math.min(radiusPx, (keyboardR - keyboardX) * .5f);
                keyboardBody.addRoundRect(keyboardX, keyboardY, keyboardR, keyboardB, r, r, Path.Direction.CW);
            }
            viewport.invalidate();
        }
        int x = boxXY[0] - viewXY[0], y = boxXY[1] - viewXY[1];
        int width = shape.getWidth(), height = shape.getHeight();
        int right = x + width, bottom = y + height;
        if (!RailSpace.overlapsViewport(x, y, right, bottom, viewport.getWidth(), viewport.getHeight())) {
            if (!bounds.isEmpty()) { bounds.setEmpty(); capsule.reset(); viewport.invalidate(); }
            return;
        }
        if (bounds.left == x && bounds.top == y && bounds.right == right && bounds.bottom == bottom) return;
        bounds.set(x, y, right, bottom);
        capsule.reset();
        float radius = Math.min(width, height) * .5f;
        capsule.addRoundRect(x, y, right, bottom, radius, radius, Path.Direction.CW);
        viewport.invalidate();
    }

    void clear() {
        ViewGroup old = viewport;
        viewport = null;
        bounds.setEmpty();
        capsule.reset();
        keyboardBody.reset();
        hasKeyboardBody = cornersReported = false;
        previousKeyboardTop = Integer.MIN_VALUE;
        previousKeyboardBottom = 0;
        reported = false;
        if (old != null) {
            WeakReference<SearchBoxCutout> entry = ACTIVE.get(old);
            if (entry != null && entry.get() == this) ACTIVE.remove(old);
            old.invalidate();
        }
    }
}
