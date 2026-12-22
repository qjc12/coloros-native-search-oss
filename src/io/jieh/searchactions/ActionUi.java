package io.jieh.searchactions;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.WeakHashMap;

/** An optional inline row. It never replaces a native search control or intercepts its input. */
public final class ActionUi {
    private static final WeakHashMap<Activity, WeakReference<Binding>> LIVE = new WeakHashMap<>();
    private static final int ACTION_OPEN = 0, ACTION_SEARCH = 1, ACTION_TRANSLATE = 2, ACTION_SETTINGS = 3, ACTION_RED_NOTE = 4;

    private ActionUi() {}

    public static void attach(Activity activity) {
        if (!ready(activity)) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> attach(activity));
            return;
        }
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            SearchHook.log("搜索页无可用内容容器");
            return;
        }
        Binding active = current(activity);
        if (active != null && active.root == content && !active.closed) {
            active.scheduleScan();
            return;
        }
        if (active != null) active.close();
        Binding binding = new Binding(activity, (ViewGroup) content);
        LIVE.put(activity, new WeakReference<>(binding));
        binding.start();
    }

    static View currentResultsViewport(Activity activity, EditText editor) {
        Binding active = current(activity);
        if (active == null || active.closed || active.field != editor || !active.root.isAttachedToWindow()) return null;
        Binding.ResultSlot slot = active.resultSlot != null ? active.resultSlot : active.railSlot;
        return slot != null && slot.viewport.isShown() ? slot.viewport : null;
    }

    static boolean isModuleControlAt(Activity activity, float x, float y) {
        Binding active = current(activity);
        return active != null && (visibleControlAt(active.bar, x, y)
                || visibleControlAt(active.dictionaryCard, x, y)
                || (active.amapCard != null && visibleControlAt(active.amapCard.view, x, y)));
    }

    private static boolean visibleControlAt(View view, float x, float y) {
        if (view == null || !view.isShown() || view.getVisibility() != View.VISIBLE) return false;
        Rect rect = new Rect();
        if (!view.getLocalVisibleRect(rect)) return false;
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        rect.offset(loc[0], loc[1]);
        return x >= rect.left && x < rect.right && y >= rect.top && y < rect.bottom;
    }

    public static void detach(Activity activity) {
        if (activity == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> detach(activity));
            return;
        }
        Binding binding = current(activity);
        LIVE.remove(activity);
        if (binding != null) binding.close();
    }

    private static Binding current(Activity activity) {
        WeakReference<Binding> ref = LIVE.get(activity);
        return ref == null ? null : ref.get();
    }

    private static boolean ready(Activity a) {
        return a != null && !a.isDestroyed() && !a.isFinishing();
    }

    private static int dp(View v, int value) {
        return Math.round(value * v.getResources().getDisplayMetrics().density);
    }

    private static boolean validField(EditText field) {
        if (!field.isShown() || !field.isEnabled()) return false;
        int input = field.getInputType();
        int type = input & InputType.TYPE_MASK_CLASS;
        if (type != InputType.TYPE_CLASS_TEXT || field.getTransformationMethod() instanceof PasswordTransformationMethod) {
            return false;
        }
        if ((input & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 && field.getMaxLines() != 1) return false;
        int variation = input & InputType.TYPE_MASK_VARIATION;
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) return false;

        String name = "";
        if (field.getId() != View.NO_ID) {
            try {
                name = field.getResources().getResourceEntryName(field.getId()).toLowerCase(Locale.ROOT);
            } catch (RuntimeException ignored) {
                // Dynamic IDs have no resource name.
            }
        }
        // Some search bars have a changing suggestion as their hint or use IME_ACTION_GO.
        if (name.contains("search") || name.contains("query")) return true;
        int action = field.getImeOptions() & EditorInfo.IME_MASK_ACTION;
        if (action == EditorInfo.IME_ACTION_SEARCH) return true;
        CharSequence hint = field.getHint();
        if (hint == null) return false;
        String label = hint.toString().toLowerCase(Locale.ROOT);
        return label.contains("搜索") || label.contains("搜尋") || label.contains("search");
    }

    private static final class Placement {
        final LinearLayout host;
        final View searchBranch;
        Placement(LinearLayout host, View searchBranch) {
            this.host = host;
            this.searchBranch = searchBranch;
        }
    }

    private static Placement placement(ViewGroup root, EditText field, View existing) {
        View child = field;
        for (int depth = 0; depth < 7 && child != root; depth++) {
            if (!(child.getParent() instanceof ViewGroup)) return null;
            ViewGroup parent = (ViewGroup) child.getParent();
            if (parent instanceof LinearLayout) {
                LinearLayout group = (LinearLayout) parent;
                ViewGroup.LayoutParams params = group.getLayoutParams();
                int index = group.indexOfChild(child);
                boolean flexibleHeight = group == root || params == null || params.height < 0;
                boolean hasBelow = false;
                for (int j = index + 1; j < group.getChildCount(); j++) {
                    View sibling = group.getChildAt(j);
                    if (sibling != existing && sibling.getVisibility() != View.GONE) {
                        hasBelow = true;
                        break;
                    }
                }
                // Do not add to a fixed-height toolbar, a horizontal search bar, or a lone container.
                if (group.getOrientation() == LinearLayout.VERTICAL && flexibleHeight && hasBelow
                        && group.getWidth() >= dp(group, 205)
                        && child.getHeight() >= dp(child, 24)
                        && child.getHeight() <= dp(child, 144)) {
                    return new Placement(group, child);
                }
            }
            child = parent;
        }
        return null;
    }

    /**
     * A small translucent surface drawn over the host's existing backdrop. It does not
     * capture the screen, use background blur APIs, or depend on OEM drawable classes.
     */
    /** Draw the Via mark into an ordinary bitmap; a native Button displays it. */
    private static Drawable viaMark(View view) {
        int side = Math.max(1, dp(view, 20));
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                side, side, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.translate(side * .5f, side * .5f);
        canvas.scale(side / 89f, side / 89f);
        canvas.translate(-64.5f, -64f);
        fillVia(canvas, paint, 0xff05a6ef, 28, 47, 42, 42, 43, 44, 43, 61, 24, 80);
        fillVia(canvas, paint, 0xffff3c10, 24, 80, 68, 31, 73, 49, 42, 86);
        fillVia(canvas, paint, 0xffffb900, 68, 30, 86, 32, 105, 92, 81, 98);
        Drawable image = new android.graphics.drawable.BitmapDrawable(view.getResources(), bitmap);
        image.setBounds(0, 0, side, side);
        return image;
    }

    private static void fillVia(Canvas canvas, Paint paint, int color, float... points) {
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) p.lineTo(points[i], points[i + 1]);
        p.close();
        paint.setColor(color);
        canvas.drawPath(p, paint);
    }

    /** Expand-arrow icon for the external dictionary's floating window. */
    private static final class PopupIcon extends Drawable {
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);

        PopupIcon(int size, int color, int badge) {
            this.size = size;
            paint.setColor(color);
            wash.setColor(badge);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.7f);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            int saved = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
            canvas.drawRoundRect(0f, 0f, 24f, 24f, 8f, 8f, wash);
            canvas.translate(3.1f, 3.1f);
            canvas.scale(.74f, .74f);
            android.graphics.Path frame = new android.graphics.Path();
            frame.moveTo(10.5f, 5f);
            frame.lineTo(6.4f, 5f);
            frame.quadTo(4f, 5f, 4f, 7.4f);
            frame.lineTo(4f, 17.6f);
            frame.quadTo(4f, 20f, 6.4f, 20f);
            frame.lineTo(16.6f, 20f);
            frame.quadTo(19f, 20f, 19f, 17.6f);
            frame.lineTo(19f, 13.5f);
            canvas.drawPath(frame, paint);
            canvas.drawLine(11f, 13f, 20f, 4f, paint);
            canvas.drawLine(14.5f, 4f, 20f, 4f, paint);
            canvas.drawLine(20f, 4f, 20f, 9.5f, paint);
            canvas.restoreToCount(saved);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class SoftDictionaryDrawable extends Drawable {
        private final float density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF shape = new RectF();
        private boolean dark = true, nativeSlot;
        private int overallAlpha = 255;
        private Shader sheen, broadEdge, edge;
        private ColorFilter filter;

        SoftDictionaryDrawable(float density) { this.density = density; }

        void setStyle(boolean dark, boolean nativeSlot) {
            if (this.dark == dark && this.nativeSlot == nativeSlot) return;
            this.dark = dark;
            this.nativeSlot = nativeSlot;
            preparePaints();
            invalidateSelf();
        }

        @Override protected void onBoundsChange(Rect bounds) { preparePaints(); }

        private void preparePaints() {
            Rect r = getBounds();
            if (r.width() <= 0 || r.height() <= 0) return;
            int[] colors = dark
                    ? new int[]{0x2cffffff, 0x26ffffff, 0x29ffffff}
                    : new int[]{0x69ffffff, 0x4bffffff, 0x55ffffff};
            sheen = new LinearGradient(0, r.top, 0, r.bottom, colors,
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP);
            broadEdge = new LinearGradient(0, r.top, 0, r.bottom,
                    dark ? 0x10ffffff : 0x1effffff,
                    dark ? 0x16ffffff : 0x14000000, Shader.TileMode.CLAMP);
            edge = new LinearGradient(0, r.top, 0, r.bottom,
                    dark ? 0x21ffffff : 0x33ffffff,
                    dark ? 0x1dffffff : 0x11000000, Shader.TileMode.CLAMP);
        }

        @Override public void draw(Canvas canvas) {
            Rect r = getBounds();
            if (r.isEmpty()) return;
            float radius = density * (nativeSlot ? 19f : 16f);
            shape.set(r);
            shape.inset(density * 0.48f, density * 0.48f);
            paint.setColorFilter(filter);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(dark ? (nativeSlot ? 0x08393c40 : 0xc8323436)
                    : (nativeSlot ? 0x17ffffff : 0xc8f8f9f9));
            paint.setAlpha(paint.getAlpha() * overallAlpha / 255);
            canvas.drawRoundRect(shape, radius, radius, paint);
            if (nativeSlot && sheen != null) {
                paint.setShader(sheen);
                paint.setAlpha(overallAlpha);
                canvas.drawRoundRect(shape, radius, radius, paint);
            }
            if (broadEdge != null) {
                stroke(canvas, r, radius, 2.25f, broadEdge);
                stroke(canvas, r, radius, 0.65f, edge);
            }
            paint.setShader(null);
        }

        private void stroke(Canvas canvas, Rect r, float radius, float widthDp, Shader shader) {
            float w = density * widthDp;
            float inset = w / 2f + density * 0.42f;
            shape.set(r);
            shape.inset(inset, inset);
            if (shape.isEmpty()) return;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(w);
            paint.setShader(shader);
            paint.setAlpha(overallAlpha);
            float curve = Math.max(0f, radius - inset);
            canvas.drawRoundRect(shape, curve, curve, paint);
        }

        @Override public void setAlpha(int alpha) { overallAlpha = alpha; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter value) { filter = value; invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class Binding implements TextWatcher {
        final WeakReference<Activity> owner;
        final ViewGroup root;
        EditText field;
        LinearLayout stack, dictionaryCard, bar, upperCards;
        AmapCard amapCard;
        View upperCardGap;
        TextView dictionaryWord, dictionaryGlyph, dictionaryGloss, dictionaryInline;
        ImageButton dictionaryEudic;
        Button dictionaryStar, dictionaryListen, dictionaryCopy;
        DetailScrollView dictionaryScroll;
        SpeechClient dictionarySpeech;
        EudicSaveClient dictionarySave;
        String saveStatus;
        boolean dictionaryExpanded, dictionaryDetailBuilt, dictionaryDetailPending;
        Runnable dictionaryPending;
        String dictionaryInput;
        long dictionaryGeneration;
        Button open, search, redNote, translate, settings;
        LinearLayout inlineActions;
        ImageButton inlineVia, inlineRedNote;
        final TextView[] paddedInlineText = new TextView[2];
        final int[] originalInlineEnd = new int[2], appliedInlineEnd = {-1, -1};
        View redNoteDivider, textDivider, settingsDivider;
        GradientDrawable railSurface, dictionaryMask;
        SoftDictionaryDrawable dictionarySurface;
        RippleDrawable dictionaryRipple;
        NativeCardAppearance copiedCard;
        boolean nativeAppearanceLogged;
        long lastNativeAppearanceCheck;
        OfflineDictionary.Entry dictionaryEntry;
        ResultSlot resultSlot;
        ResultSlot railSlot;
        View dockHeader, dockResults;
        int dockHeaderY, dockResultsY, dockInputBottom;
        int dockAppliedTop = Integer.MIN_VALUE, dockStockTop;
        float dockHeaderZ;
        View openingHeader;
        float openingAlpha;
        int openingBottom = Integer.MIN_VALUE, openingStableFrames;
        long openingUntil, openingBindUntil;
        final int[] dockPosition = new int[2];
        ViewGroup.MarginLayoutParams railParams;
        int railOriginalBottom, railAppliedBottom = -1;
        boolean railSeparated, railGeometryLogged, surroundLogged;
        ViewGroup surroundViewport;
        final SearchBoxCutout searchBoxCutout = new SearchBoxCutout();
        int surroundOriginalPadding, surroundAppliedPadding;
        boolean surroundOriginalClip;
        final int[] viewportOnScreen = new int[2];
        WeakReference<View> rejectedBranch = new WeakReference<>(null);
        int fallbackCardWidth;
        String dictionaryTitle, dictionaryPronunciation, dictionaryMeaning, lastPlacement = "";
        boolean nativePlacementQueued;
        final Runnable retryPlacement = this::retryResultPlacement;
        boolean darkRail;
        boolean closed, pendingScan, anchoredFallback;
        final Rect visibleWindow = new Rect();
        final int[] rootOnScreen = new int[2], inlineEditorOnScreen = new int[2], compatDecorOnScreen = new int[2];
        private int lastImeBottom = Integer.MIN_VALUE;
        private boolean lastImeVisible;
        private int dockedKeyboardTop = Integer.MIN_VALUE;
        final Runnable scan = this::scanNow;
        final ViewTreeObserver.OnGlobalLayoutListener layout = this::scheduleScan;
        // IME insets can change without a global layout on edge-to-edge hosts.
        // Observe rendered frames rather than replacing the host's insets listener.
        final ViewTreeObserver.OnPreDrawListener railFrame = this::onRailFrame;
        private boolean onRailFrame() {
            if (closed) return true;
            holdOpeningHeader();
            if (bar == null && homeDock()) {
                // A new Activity may render before its deferred module controls bind.
                // Independently dock the verified native toolbar on that first draw.
                root.getWindowVisibleDisplayFrame(visibleWindow);
                root.getLocationOnScreen(rootOnScreen);
                int previewBottom = Math.min(rootOnScreen[1] + root.getHeight() - root.getPaddingBottom(),
                        visibleWindow.bottom) - dp(root, 3);
                updateDock(previewBottom);
            }
            if (bar != null) {
                if (android.os.Build.VERSION.SDK_INT < 30 || openingUntil != 0 || dockTranslationChanged()) {
                    updateFallbackPosition();
                } else {
                    android.view.WindowInsets insets = root.getRootWindowInsets();
                    if (insets != null) {
                        int type = android.view.WindowInsets.Type.ime();
                        int bottom = insets.getInsets(type | android.view.WindowInsets.Type.navigationBars()).bottom;
                        if (bottom != lastImeBottom || lastImeVisible != insets.isVisible(type)) {
                            updateFallbackPosition();
                            scheduleScan();
                        }
                    }
                }
            }
            if (openingUntil != 0) {
                if (bar != null && bar.getAlpha() != 0f) bar.setAlpha(0f);
                long now = android.os.SystemClock.uptimeMillis();
                boolean visuallyDocked = openingGeometryReady();
                int measuredBottom = visuallyDocked ? dockInputBottom : Integer.MIN_VALUE;
                if (measuredBottom != Integer.MIN_VALUE && Math.abs(measuredBottom - openingBottom) <= dp(root, 1)
                        && (lastImeVisible || !autoKeyboard())) openingStableFrames++;
                else openingStableFrames = 0;
                openingBottom = measuredBottom;
                if (openingStableFrames >= 3 || (openingHeader != null && now >= openingUntil)
                        || (openingHeader == null && now >= openingBindUntil)) {
                    if (visuallyDocked) SearchHook.log("底部搜索：输入框按实测位置显示");
                    endOpeningHold();
                } else root.postInvalidateOnAnimation();
            }
            return true;
        }

        private boolean openingGeometryReady() {
            if (openingHeader == null || openingHeader != dockHeader
                    || !dockActive() || stack == null || stack.isLayoutRequested()) return false;
            android.graphics.Rect r = new android.graphics.Rect();
            if (!openingHeader.getGlobalVisibleRect(r)) return false;
            // getGlobalVisibleRect uses root-view coordinates; compare in the same space.
            View decor = openingHeader.getRootView();
            decor.getLocationOnScreen(compatDecorOnScreen);
            int actualBottom = r.bottom + compatDecorOnScreen[1];
            if (Math.abs(actualBottom - dockInputBottom) > dp(root, 5)
                    || r.height() < openingHeader.getHeight() - dp(root, 6)) return false;
            if (lastImeVisible && bar != null && bar.getVisibility() == View.VISIBLE) {
                bar.getLocationOnScreen(dockPosition);
                int actualRailBottom = dockPosition[1] + bar.getHeight();
                int actualTop = r.top + compatDecorOnScreen[1];
                return Math.abs(actualTop - actualRailBottom - dp(root, 5)) <= dp(root, 5);
            }
            return true;
        }

        // The native Activity can draw before its keyboard insets arrive. Hide
        // only this exact toolbar during the bounded opening negotiation.
        private void holdOpeningHeader() {
            if (openingUntil == 0) return;
            if (openingHeader != null) {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    if (openingHeader.getTransitionAlpha() != 0f) openingHeader.setTransitionAlpha(0f);
                } else if (openingHeader.getAlpha() > .01f) {
                    openingAlpha = openingHeader.getAlpha();
                    openingHeader.setAlpha(0f);
                }
                return;
            }
            View view = findHomeView("view_search_bar");
            if (view == null || !(view.getParent() instanceof View)
                    || !hasName((View) view.getParent(), "main_container")) return;
            openingHeader = view;
            // The frame budget starts when the real toolbar exists, not when the process starts.
            openingUntil = android.os.SystemClock.uptimeMillis() + 1250;
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                openingAlpha = view.getTransitionAlpha();
                if (openingAlpha < .01f) openingAlpha = 1f;
                view.setTransitionAlpha(0f);
            } else {
                openingAlpha = view.getAlpha() > .01f ? view.getAlpha() : 1f;
                view.setAlpha(0f);
            }
        }

        private void endOpeningHold() {
            if (openingHeader != null) {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    if (openingHeader.getTransitionAlpha() == 0f) openingHeader.setTransitionAlpha(openingAlpha);
                } else if (openingHeader.getAlpha() == 0f) openingHeader.setAlpha(openingAlpha);
            }
            openingHeader = null;
            if (bar != null && bar.getAlpha() == 0f) bar.setAlpha(1f);
            openingUntil = openingBindUntil = 0;
        }

        private View findHomeView(String name) {
            int id = root.getResources().getIdentifier(name, "id", "com.heytap.quicksearchbox");
            return id == 0 ? null : root.findViewById(id);
        }

        private boolean homeDock() {
            Activity a = ownerActivity();
            return a != null && root instanceof FrameLayout
                    && "com.heytap.quicksearchbox.ui.activity.SearchHomeActivity".equals(a.getClass().getName());
        }

        private boolean autoKeyboard() {
            Activity a = ownerActivity();
            return a != null && ActionSettings.reopenFocusEnabled(a);
        }

        final ViewTreeObserver.OnGlobalFocusChangeListener focus = (oldView, newView) -> this.scheduleScan();
        final ViewTreeObserver.OnWindowFocusChangeListener windowFocus = focused -> {
            if (focused && !closed && field != null && stack != null) {
                updateTheme();
                refresh(field.getText());
                scheduleScan();
            }
        };
        final View.OnAttachStateChangeListener attached = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { scheduleScan(); }
            @Override public void onViewDetachedFromWindow(View v) { close(); }
        };
        ViewTreeObserver observer;

        Binding(Activity activity, ViewGroup root) {
            owner = new WeakReference<>(activity);
            this.root = root;
        }

        Activity ownerActivity() { return owner.get(); }

        void scanNow() {
            pendingScan = false;
            if (!closed && ready(ownerActivity()) && root.isAttachedToWindow()) findInlineAnchor();
        }

        void start() {
            if (homeDock()) {
                openingUntil = Long.MAX_VALUE;
                openingBindUntil = android.os.SystemClock.uptimeMillis() + 1800;
                holdOpeningHeader();
            }
            observer = root.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.addOnGlobalFocusChangeListener(focus);
                observer.addOnGlobalLayoutListener(layout);
                observer.addOnPreDrawListener(railFrame);
                observer.addOnWindowFocusChangeListener(windowFocus);
            }
            root.addOnAttachStateChangeListener(attached);
            scheduleScan();
        }

        void scheduleScan() {
            if (!closed && !pendingScan) {
                pendingScan = true;
                root.post(scan);
            }
        }

        void close() {
            if (closed) return;
            closed = true;
            endOpeningHold();
            restoreDock();
            root.removeCallbacks(scan);
            root.removeOnAttachStateChangeListener(attached);
            if (observer != null && observer.isAlive()) {
                observer.removeOnGlobalLayoutListener(layout);
                observer.removeOnPreDrawListener(railFrame);
                observer.removeOnGlobalFocusChangeListener(focus);
                observer.removeOnWindowFocusChangeListener(windowFocus);
            } else {
                ViewTreeObserver current = root.getViewTreeObserver();
                if (current.isAlive()) {
                    current.removeOnGlobalLayoutListener(layout);
                    current.removeOnPreDrawListener(railFrame);
                    current.removeOnGlobalFocusChangeListener(focus);
                    current.removeOnWindowFocusChangeListener(windowFocus);
                }
            }
            unbind();
        }

        void unbind() {
            removeInlineActions();
            if (!homeDock()) restoreDock();
            restoreRailViewport();
            lastImeBottom = Integer.MIN_VALUE;
            if (amapCard != null) {
                amapCard.close();
                amapCard.view.setVisibility(View.GONE);
                amapCard = null;
            }
            cancelDictionary();
            upperCards = null;
            upperCardGap = null;
            if (field != null) field.removeTextChangedListener(this);
            if (stack != null && stack.getParent() instanceof ViewGroup) {
                ((ViewGroup) stack.getParent()).removeView(stack);
            }
            field = null;
            anchoredFallback = false;
            stack = null;
            dictionaryCard = null;
            dictionaryWord = null;
            dictionaryGlyph = null;
            dictionaryGloss = null;
            dictionaryInline = null;
            dictionaryScroll = null;
            dictionaryEudic = null;
            dictionaryStar = dictionaryListen = dictionaryCopy = null;
            bar = null;
            open = null;
            search = null;
            translate = null;
            redNote = null;
            settings = null;
            redNoteDivider = null;
            textDivider = null;
            settingsDivider = null;
            railSurface = null;
            dictionarySurface = null;
            dictionaryMask = null;
            dictionaryRipple = null;
            copiedCard = null;
            nativeAppearanceLogged = false;
            lastNativeAppearanceCheck = 0;
        }

        private String lastDiagnosis = "";
        void findInlineAnchor() {
            if (field != null && stack != null && stack.isAttachedToWindow() && field.isAttachedToWindow()
                    && validField(field)) {
                View focusView = root.findFocus();
                if (focusView == field || !(focusView instanceof EditText)
                        || !validField((EditText) focusView)) {
                    try { SearchNavigation.bind(ownerActivity(), root, field); } catch (RuntimeException ignored) {}
                    updateTheme();
                    updateFallbackPosition();
                    updateResultPlacement();
                    refreshRailViewport();
                    return;
                }
            }
            unbind();
            if (!root.isShown() || root.getWidth() < dp(root, 205)) return;
            ArrayDeque<View> next = new ArrayDeque<>();
            next.add(root);
            EditText selected = null;
            Placement chosen = null;
            boolean ambiguous = false;
            int scanned = 0, editable = 0, searchFields = 0, slots = 0;
            while (!next.isEmpty() && scanned++ < 220) {
                View view = next.removeFirst();
                if (!view.isShown()) continue;
                if (view instanceof EditText) {
                    EditText candidate = (EditText) view;
                    editable++;
                    if (validField(candidate)) {
                        searchFields++;
                        Placement maybe = placement(root, candidate, null);
                        if (maybe != null) slots++;
                        if (maybe != null || root instanceof FrameLayout) {
                            if (candidate.hasFocus()) {
                                selected = candidate;
                                chosen = maybe;
                                ambiguous = false;
                                break;
                            }
                            if (selected == null) {
                                selected = candidate;
                                chosen = maybe;
                            } else {
                                ambiguous = true;
                            }
                        }
                    }
                } else if (view instanceof ViewGroup) {
                    ViewGroup parent = (ViewGroup) view;
                    for (int i = 0; i < parent.getChildCount(); i++) {
                        View child = parent.getChildAt(i);
                        if (child != null) next.addLast(child);
                    }
                }
            }
            boolean canBind = selected != null && !ambiguous && next.size() <= 220;
            String diagnosis = "输入框=" + editable + "；搜索框候选=" + searchFields
                + "；插入位=" + slots + "；底部模式=" + (canBind && chosen == null) + "；可挂载=" + canBind;
            if (!diagnosis.equals(lastDiagnosis)) {
                lastDiagnosis = diagnosis;
                SearchHook.log(diagnosis);
            }
            if (canBind) bind(selected, chosen);
        }

        void bind(EditText editText, Placement placement) {
            Activity activity = ownerActivity();
            if (!ready(activity)) return;
            field = editText;
            try { SearchNavigation.bind(activity, root, editText); } catch (RuntimeException ignored) {}
            darkRail = useDarkRail(editText);
            int availableWidth = placement == null ? root.getWidth() : placement.host.getWidth();
            stack = new LinearLayout(activity);
            stack.setOrientation(LinearLayout.VERTICAL);
            stack.setGravity(Gravity.CENTER_HORIZONTAL);
            stack.setClipChildren(false);
            stack.setClipToPadding(false);
            stack.setFocusable(false);
            stack.setClickable(false);
            stack.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            stack.setVisibility(View.GONE);
            addDictionaryCard(activity, availableWidth);
            upperCards = new LinearLayout(activity);
            upperCards.setOrientation(LinearLayout.VERTICAL);
            upperCards.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            upperCardGap = new View(activity);
            upperCardGap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            upperCardGap.setVisibility(View.GONE);
            upperCards.addView(upperCardGap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(root, 9)));
            amapCard = new AmapCard(activity, root, this::updateResultPlacement,
                    () -> field == null ? null : field.getText());
            upperCards.addView(amapCard.view, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            bar = new LinearLayout(activity);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setVisibility(View.GONE);
            if (android.os.Build.VERSION.SDK_INT >= 29) bar.setForceDarkAllowed(false);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setFocusable(false);
            bar.setClickable(false);
            bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            railSurface = new GradientDrawable();
            railSurface.setCornerRadius(dp(root, 22));
            bar.setBackground(railSurface);
            bar.setClipToOutline(true);
            bar.setPaddingRelative(dp(root, 4), 0, dp(root, 3), 0);
            open = addButton(activity, "打开网址", ACTION_OPEN);
            search = addButton(activity, "浏览器", ACTION_SEARCH);
            redNoteDivider = addDivider(activity);
            redNote = addButton(activity, "小红书", ACTION_RED_NOTE);
            redNote.setTooltipText("在小红书里打开");
            redNote.setContentDescription("在小红书里打开");
            textDivider = addDivider(activity);
            translate = addButton(activity, "翻译", ACTION_TRANSLATE);
            settingsDivider = addDivider(activity);
            settings = addButton(activity, "⋯", ACTION_SETTINGS);
            settings.setContentDescription("搜索动作与标签设置");
            settings.setTooltipText("搜索动作与标签设置");
            themeViews();
            stack.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            try {
                if (root instanceof FrameLayout) {
                    anchoredFallback = true;
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                    bar.setElevation(dp(root, 2));
                    stack.setTranslationZ(dp(root, 2));
                    root.addView(stack, lp);
                    updateFallbackPosition();
                } else if (placement != null) {
                    int index = placement.host.indexOfChild(placement.searchBranch);
                    if (index < 0) { unbind(); return; }
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.gravity = Gravity.CENTER_HORIZONTAL;
                    lp.topMargin = dp(root, 3);
                    lp.bottomMargin = dp(root, 3);
                    placement.host.addView(stack, index + 1, lp);
                } else { unbind(); return; }
                field.addTextChangedListener(this);
                refresh(field.getText());
            } catch (RuntimeException incompatibleLayout) {
                unbind();
            }
        }

        private void updateFallbackPosition() {
            if (stack == null || bar == null) return;
            root.getWindowVisibleDisplayFrame(visibleWindow);
            root.getLocationOnScreen(rootOnScreen);
            int rootBottom = rootOnScreen[1] + root.getHeight();
            int visibleBottom = visibleWindow.bottom;
            boolean imeVisible = false;
            dockedKeyboardTop = Integer.MIN_VALUE;
            android.view.WindowInsets insets = root.getRootWindowInsets();
            Activity a = ownerActivity();
            if (android.os.Build.VERSION.SDK_INT >= 30 && insets != null && a != null) {
                imeVisible = insets.isVisible(android.view.WindowInsets.Type.ime());
                int windowBottom = a.getWindowManager().getCurrentWindowMetrics().getBounds().bottom;
                int systemBottom = insets.getInsets(android.view.WindowInsets.Type.ime()
                        | android.view.WindowInsets.Type.navigationBars()).bottom;
                lastImeBottom = systemBottom;
                lastImeVisible = imeVisible;
                int insetBottom = windowBottom - systemBottom;
                int keyboard = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                int nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                if (imeVisible && keyboard - nav >= dp(root, 120)
                        && visibleBottom >= insetBottom - dp(root, 22)
                        && insetBottom > rootOnScreen[1] + dp(root, 180)
                        && a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT)
                    dockedKeyboardTop = insetBottom;
                if (insetBottom > rootOnScreen[1]) visibleBottom = Math.min(visibleBottom, insetBottom);
            } else if (android.os.Build.VERSION.SDK_INT < 30) {
                // Older Android has no IME visibility bit. Use the full decor extent (not
                // the potentially resized content root); ignore ordinary system-bar heights.
                View decor = root.getRootView();
                decor.getLocationOnScreen(compatDecorOnScreen);
                int decorBottom = compatDecorOnScreen[1] + decor.getHeight();
                int nav = insets == null ? 0 : insets.getStableInsetBottom();
                imeVisible = visibleBottom > rootOnScreen[1]
                        && decorBottom - visibleBottom - nav > dp(root, 72);
            }
            // An unfocused host can still own the keyboard while a native popup is open.
            // Tie this rail to the actual keyboard, not to EditText or window focus.
            boolean inlineReady = refreshInlineActions();
            int railVisibility = imeVisible && !inlineReady ? View.VISIBLE : View.GONE;
            if (bar.getVisibility() != railVisibility) bar.setVisibility(railVisibility);
            if (!anchoredFallback || !(stack.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
                restoreDock();
                restoreRailViewport();
                return;
            }
            int clipped = visibleBottom <= rootOnScreen[1] ? 0 : Math.max(0, rootBottom - visibleBottom);
            // Keep the fallback word card above the host's bottom controls even
            // after the rail is gone; cards already in results need no such reserve.
            boolean fallbackWord = !imeVisible && dictionaryCard != null
                    && dictionaryCard.getParent() == stack && dictionaryCard.getVisibility() == View.VISIBLE;
            int baseMargin = Math.min(root.getHeight() / 2, clipped) + dp(root, 8);
            int margin = baseMargin + (fallbackWord ? dp(root, 44) : 0);
            if (imeVisible || homeDock()) {
                int inputBottom = rootBottom - root.getPaddingBottom() - baseMargin + dp(root, 5);
                if (updateDock(inputBottom))
                    margin = RailSpace.railMarginAboveHeader(baseMargin, dockHeader.getHeight(), dp(root, 5), dp(root, 5));
            } else restoreDock();
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stack.getLayoutParams();
            if (lp.bottomMargin != margin) {
                lp.bottomMargin = margin;
                stack.setLayoutParams(lp);
            }
            updateRailReservation();
        }

        private boolean refreshInlineActions() {
            Activity activity = ownerActivity();
            if (!homeDock() || !ready(activity) || field == null
                    || !(field.getParent() instanceof FrameLayout)
                    || !hasName((View) field.getParent(), "search_box_layout")) {
                removeInlineActions();
                return false;
            }
            FrameLayout group = (FrameLayout) field.getParent();
            boolean showVia = ActionSettings.browserEnabled(activity);
            boolean showRedNote = ActionSettings.redNoteEnabled(activity);
            int count = (showVia ? 1 : 0) + (showRedNote ? 1 : 0);
            int cell = dp(root, 36);
            if (count == 0 || group.getWidth() < count * cell + dp(root, 96)
                    || group.getHeight() < dp(root, 38)) {
                removeInlineActions();
                return false;
            }
            if (inlineActions != null && inlineActions.getParent() != group) removeInlineActions();
            if (inlineActions == null) {
                try {
                    inlineActions = new LinearLayout(activity);
                    inlineActions.setOrientation(LinearLayout.HORIZONTAL);
                    inlineActions.setGravity(Gravity.CENTER_VERTICAL);
                    inlineActions.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    inlineActions.setTranslationZ(dp(root, 2));
                    inlineVia = newInlineButton(activity, "Via 浏览器", viaMark(field), () -> {
                        String q = field == null ? "" : field.getText().toString().trim();
                        activate(Actions.webUrl(q) == null ? ACTION_SEARCH : ACTION_OPEN);
                    });
                    inlineRedNote = newInlineButton(activity, "小红书", redNoteMark(field),
                            () -> activate(ACTION_RED_NOTE));
                    inlineActions.addView(inlineVia, new LinearLayout.LayoutParams(cell, dp(root, 44)));
                    inlineActions.addView(inlineRedNote, new LinearLayout.LayoutParams(cell, dp(root, 44)));
                    FrameLayout.LayoutParams box = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, dp(root, 44), Gravity.END | Gravity.CENTER_VERTICAL);
                    box.setMarginEnd(dp(root, 3));
                    group.addView(inlineActions, box);
                    paddedInlineText[0] = field;
                    View hint = findHomeView("tv_search_box");
                    if (hint instanceof TextView && hint.getParent() == group) paddedInlineText[1] = (TextView) hint;
                    SearchHook.log("搜索框：已装入同排快捷图标");
                } catch (RuntimeException incompatible) {
                    removeInlineActions();
                    return false;
                }
            }
            int browserVisibility = showVia ? View.VISIBLE : View.GONE;
            int redNoteVisibility = showRedNote ? View.VISIBLE : View.GONE;
            if (inlineVia.getVisibility() != browserVisibility) inlineVia.setVisibility(browserVisibility);
            if (inlineRedNote.getVisibility() != redNoteVisibility) inlineRedNote.setVisibility(redNoteVisibility);
            String q = field.getText().toString().trim();
            inlineRedNote.setEnabled(q.isEmpty() || RedNoteAction.target(q) != null);
            inlineRedNote.setAlpha(inlineRedNote.isEnabled() ? 1f : .48f);
            for (int i = 0; i < paddedInlineText.length; i++) {
                TextView text = paddedInlineText[i];
                if (text == null) continue;
                if (text.getPaddingEnd() != appliedInlineEnd[i]) originalInlineEnd[i] = text.getPaddingEnd();
                appliedInlineEnd[i] = originalInlineEnd[i] + count * cell + dp(root, 4);
                setInlineEnd(text, appliedInlineEnd[i]);
            }
            return true;
        }

        private static void setInlineEnd(TextView text, int end) {
            if (text.getPaddingEnd() != end)
                text.setPaddingRelative(text.getPaddingStart(), text.getPaddingTop(), end, text.getPaddingBottom());
        }

        private void removeInlineActions() {
            if (inlineActions != null && inlineActions.getParent() instanceof ViewGroup)
                ((ViewGroup) inlineActions.getParent()).removeView(inlineActions);
            inlineActions = null;
            inlineVia = inlineRedNote = null;
            for (int i = 0; i < paddedInlineText.length; i++) {
                TextView text = paddedInlineText[i];
                if (text != null && text.getPaddingEnd() == appliedInlineEnd[i])
                    setInlineEnd(text, originalInlineEnd[i]);
                paddedInlineText[i] = null;
                appliedInlineEnd[i] = -1;
            }
        }

        private ImageButton newInlineButton(Activity activity, String name, Drawable icon, Runnable action) {
            ImageButton button = new ImageButton(activity);
            button.setImageDrawable(icon);
            button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            button.setPadding(0, 0, 0, 0);
            button.setStateListAnimator(null);
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(root, 16));
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x247a8393), null, mask));
            button.setTooltipText(name);
            button.setContentDescription(name);
            button.setFocusable(false);
            button.setOnClickListener(v -> action.run());
            button.setOnLongClickListener(v -> {
                android.widget.PopupMenu menu = new android.widget.PopupMenu(activity, v);
                if (ActionSettings.translationEnabled(activity))
                    menu.getMenu().add(0, ACTION_TRANSLATE, 0, "翻译");
                menu.getMenu().add(0, ACTION_SETTINGS, 1, "搜索动作设置");
                menu.setOnMenuItemClickListener(item -> { activate(item.getItemId()); return true; });
                menu.show();
                return true;
            });
            return button;
        }

        private Drawable redNoteMark(View v) {
            int side = dp(v, 22);
            android.graphics.Bitmap img = android.graphics.Bitmap.createBitmap(side, side,
                    android.graphics.Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(img);
            canvas.scale(side / 24f, side / 24f);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(0xfff23456);
            canvas.drawRoundRect(0f, 0f, 24f, 24f, 6.5f, 6.5f, paint);
            paint.setColor(Color.WHITE);
            paint.setTextSize(6.1f);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("小红书", 12f, 12f - (paint.ascent() + paint.descent()) * .5f, paint);
            return new android.graphics.drawable.BitmapDrawable(v.getResources(), img);
        }

        // This is the same native editor and toolbar, not a cloned EditText. Keeping
        // the search bar attached preserves native listeners, IME and input selection.
        private boolean updateDock(int inputBottom) {
            if (!homeDock()) return false;
            if (dockHeader == null) {
                View barHost = findHomeView("view_search_bar");
                if (barHost == null || !(barHost.getParent() instanceof ViewGroup)) return false;
                View nativeEditor = field != null ? field : findHomeView("search_box");
                if (!(nativeEditor instanceof EditText) || !validField((EditText) nativeEditor)) return false;
                View ancestor = nativeEditor;
                while (ancestor != barHost && ancestor != root && ancestor.getParent() instanceof View)
                    ancestor = (View) ancestor.getParent();
                if (ancestor != barHost) return false;
                ViewGroup main = (ViewGroup) barHost.getParent();
                if (!hasName(main, "main_container")) return false;
                View results = null;
                for (int i = 0; i < main.getChildCount(); i++) {
                    View candidate = main.getChildAt(i);
                    if (hasName(candidate, "container")) {
                        if (results != null) return false;
                        results = candidate;
                    }
                }
                if (results == null || !results.isShown()
                        || barHost.getWidth() < root.getWidth() * 3 / 4
                        || barHost.getHeight() < dp(root, 36) || barHost.getHeight() > dp(root, 96)) return false;
                dockHeader = barHost;
                dockResults = results;
                dockHeaderZ = barHost.getTranslationZ();
            }
            if (!dockHeader.isAttachedToWindow() || !dockResults.isAttachedToWindow()
                    || dockHeader.getParent() != dockResults.getParent()) {
                restoreDock();
                return false;
            }
            // ColorOS may write its opening translation again. Rebase from the
            // native layout top and place once before drawing, without an undocked frame.
            View main = (View) dockHeader.getParent();
            main.getLocationOnScreen(dockPosition);
            final int parentY = dockPosition[1] - main.getScrollY();
            int currentTop = dockHeader.getTop();
            if (currentTop != dockAppliedTop) dockStockTop = currentTop;
            int move = RailSpace.headerShift(parentY + dockStockTop, dockHeader.getHeight(), inputBottom,
                    0, dp(root, 112));
            if (move <= 0) {
                restoreDock();
                return false;
            }
            boolean first = dockHeaderY == 0;
            dockHeaderY = move;
            dockInputBottom = inputBottom;
            dockResultsY = -dockHeader.getHeight();
            // Write the actual view bounds, not the Y translation used by the
            // OEM entrance animator. Keep the original editor attached and focused.
            dockAppliedTop = dockStockTop + move;
            if (dockHeader.getAnimation() != null) dockHeader.clearAnimation();
            if (Math.abs(dockHeader.getTranslationY()) > .5f) dockHeader.setTranslationY(0f);
            if (currentTop != dockAppliedTop) dockHeader.offsetTopAndBottom(dockAppliedTop - currentTop);
            if (Math.abs(dockResults.getTranslationY() - dockResultsY) > .5f)
                dockResults.setTranslationY(dockResultsY);
            if (first) {
                dockHeader.setTranslationZ(dockHeaderZ + dp(root, 4));
                SearchHook.log("底部搜索：已移动原生搜索框");
            }
            return true;
        }

        private boolean dockTranslationChanged() {
            return dockHeader != null && dockResults != null
                    && (dockHeader.getTop() != dockAppliedTop || dockHeader.getAnimation() != null
                    || Math.abs(dockHeader.getTranslationY()) > .5f
                    || Math.abs(dockResults.getTranslationY() - dockResultsY) > .5f);
        }

        private void restoreDock() {
            if (dockHeader != null) {
                if (dockHeader.getTop() == dockAppliedTop)
                    dockHeader.offsetTopAndBottom(dockStockTop - dockAppliedTop);
                if (Math.abs(dockHeader.getTranslationZ() - dockHeaderZ - dp(root, 4)) <= .5f)
                    dockHeader.setTranslationZ(dockHeaderZ);
            }
            if (dockResults != null && Math.abs(dockResults.getTranslationY() - dockResultsY) <= .5f)
                dockResults.setTranslationY(0);
            dockHeader = dockResults = null;
            dockHeaderY = dockResultsY = dockInputBottom = 0;
            dockAppliedTop = Integer.MIN_VALUE;
        }

        private static boolean hasName(View view, String exact) {
            if (view.getId() == View.NO_ID) return false;
            try {
                return "com.heytap.quicksearchbox".equals(view.getResources().getResourcePackageName(view.getId()))
                        && exact.equals(view.getResources().getResourceEntryName(view.getId()));
            } catch (RuntimeException unknown) {
                return false;
            }
        }

        private boolean dockActive() { return dockHeader != null && dockHeaderY > 0; }

        private int railTopOnScreen() {
            return rootOnScreen[1] + root.getHeight() - root.getPaddingBottom()
                    - ((FrameLayout.LayoutParams) stack.getLayoutParams()).bottomMargin
                    - Math.max(dp(root, 44), stack.getHeight());
        }

        // Reserve a real bottom row in the layout: change the measured result
        // branch, not its padding, scrolling, contents, or drawing clip.
        private void refreshRailViewport() {
            if (!anchoredFallback || bar == null || (!dockActive() && bar.getVisibility() != View.VISIBLE)
                    || field == null) {
                restoreRailViewport();
                return;
            }
            ResultSlot candidate = resultSlot != null && resultSlot.viewport.isShown()
                    ? resultSlot : findResultSlot();
            if (candidate == null && railSlot != null
                    && railSlot.branch.getParent() == railSlot.host
                    && railSlot.viewport.isShown()) candidate = railSlot;
            if (candidate == null || (railSlot != null && candidate.branch != railSlot.branch))
                restoreRailViewport();
            if (candidate != null) railSlot = candidate;
            updateRailReservation();
        }

        private void updateRailReservation() {
            ResultSlot slot = railSlot;
            if (bar == null || (!dockActive() && bar.getVisibility() != View.VISIBLE) || !anchoredFallback
                    || slot == null || slot.branch.getParent() != slot.host
                    || !slot.viewport.isShown()) {
                restoreRailViewport();
                return;
            }
            if (slot.branch.isLayoutRequested() || stack.isLayoutRequested()) return;
            ViewGroup.LayoutParams raw = slot.branch.getLayoutParams();
            if (!(raw instanceof ViewGroup.MarginLayoutParams)) {
                restoreRailViewport();
                return;
            }
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) raw;
            if (params != railParams || params.bottomMargin != railAppliedBottom) {
                railParams = params;
                railOriginalBottom = params.bottomMargin;
                railAppliedBottom = params.bottomMargin;
            }
            slot.branch.getLocationOnScreen(viewportOnScreen);
            int top = viewportOnScreen[1];
            int height = slot.branch.getHeight();
            boolean surround = dockActive() && lastImeVisible && inlineActions != null
                    && bar.getVisibility() != View.VISIBLE && slot.viewport instanceof ViewGroup
                    && (dictionaryCard == null || !dictionaryCard.isShown() || dictionaryCard.getParent() != stack);
            View capsule = surround ? findHomeView("search_box_wrapper") : null;
            surround = surround && capsule != null && capsule.getParent() == dockHeader
                    && searchBoxCutout.bind((ViewGroup) slot.viewport);
            int clearBottom = bar.getVisibility() == View.VISIBLE ? railTopOnScreen() - dp(root, 6)
                    : dockInputBottom - dockHeader.getHeight() - dp(root, 6);
            boolean corners = surround && dockedKeyboardTop != Integer.MIN_VALUE
                    && Math.abs(dockedKeyboardTop - dockInputBottom) <= dp(root, 12);
            int safeBottom = surround ? dockInputBottom + dp(root, 2) : clearBottom;
            if (corners) safeBottom = RailSpace.cornerBottom(safeBottom, dockedKeyboardTop,
                    rootOnScreen[1] + root.getHeight() - root.getPaddingBottom(), dp(root, 18));
            if (!surround) restoreSurround();
            int target = RailSpace.bottomMargin(top, height, railOriginalBottom,
                    railAppliedBottom, safeBottom, dp(root, 72));
            if (target < 0) {
                restoreRailViewport();
                return;
            }
            if (target != railAppliedBottom) {
                params.bottomMargin = target;
                railAppliedBottom = target;
                slot.branch.requestLayout();
                return;
            }
            boolean measuredSeparate = top + height <= safeBottom + dp(root, 1);
            if (surround && measuredSeparate) {
                updateSurround((ViewGroup) slot.viewport, clearBottom);
                if (surroundViewport == slot.viewport && searchBoxCutout.bind(surroundViewport))
                    searchBoxCutout.update(capsule, corners ? dockedKeyboardTop : Integer.MIN_VALUE,
                            rootOnScreen[0], rootOnScreen[0] + root.getWidth(), dp(root, 24));
            } else if (surround) restoreSurround();
            setRailSeparated(measuredSeparate);
            if (measuredSeparate && !railGeometryLogged && !surround) {
                railGeometryLogged = true;
                SearchHook.log("独立底栏：结果容器已实测让位");
            }
        }

        private void updateSurround(ViewGroup view, int clearBottom) {
            view.getLocationOnScreen(viewportOnScreen);
            int overlap = view.getHeight() + viewportOnScreen[1] - clearBottom;
            if (overlap <= 0 || overlap > dp(root, 112)) {
                restoreSurround();
                return;
            }
            if (view != surroundViewport) {
                restoreSurround();
                surroundViewport = view;
                surroundOriginalPadding = view.getPaddingBottom();
                surroundAppliedPadding = surroundOriginalPadding;
                surroundOriginalClip = view.getClipToPadding();
            } else if (view.getPaddingBottom() != surroundAppliedPadding) {
                surroundOriginalPadding = view.getPaddingBottom();
            }
            int target = RailSpace.scrollTail(surroundOriginalPadding, overlap);
            if (view.getPaddingBottom() != target) setScrollTail(view, target);
            surroundAppliedPadding = target;
            // Leave the list unmasked; padding increases scroll range without
            // hiding the content behind the existing translucent toolbar.
            if (view.getClipToPadding()) view.setClipToPadding(false);
            if (!surroundLogged) {
                surroundLogged = true;
                SearchHook.log("搜索结果：实测延伸至输入框周围，末尾留滚动余量");
            }
        }

        private static void setScrollTail(ViewGroup view, int bottom) {
            view.setPaddingRelative(view.getPaddingStart(), view.getPaddingTop(), view.getPaddingEnd(), bottom);
        }

        private void restoreSurround() {
            searchBoxCutout.clear();
            ViewGroup old = surroundViewport;
            surroundViewport = null;
            surroundLogged = false;
            if (old == null) return;
            if (old.getPaddingBottom() == surroundAppliedPadding && surroundOriginalPadding != surroundAppliedPadding)
                setScrollTail(old, surroundOriginalPadding);
            if (!old.getClipToPadding() && surroundOriginalClip) old.setClipToPadding(true);
        }

        private void restoreRailViewport() {
            restoreSurround();
            ResultSlot previous = railSlot;
            if (previous != null && railParams != null && previous.branch.getLayoutParams() == railParams
                    && railParams.bottomMargin == railAppliedBottom
                    && railAppliedBottom != railOriginalBottom) {
                railParams.bottomMargin = railOriginalBottom;
                previous.branch.requestLayout();
            }
            railSlot = null;
            railParams = null;
            railAppliedBottom = -1;
            railGeometryLogged = false;
            setRailSeparated(false);
        }

        private void setRailSeparated(boolean separated) {
            if (railSeparated != separated) {
                railSeparated = separated;
                themeRail();
            }
        }

        private void addDictionaryCard(Activity activity, int availableWidth) {
            dictionaryCard = new LinearLayout(activity);
            // Give folded and expanded content the same explicit host-aware palette.
            if (android.os.Build.VERSION.SDK_INT >= 29) dictionaryCard.setForceDarkAllowed(false);
            dictionaryCard.setOrientation(LinearLayout.VERTICAL);
            dictionaryCard.setGravity(Gravity.START);
            dictionaryCard.setPaddingRelative(dp(root, 15), dp(root, 9), dp(root, 15), dp(root, 9));
            dictionaryCard.setFocusable(true);
            dictionaryCard.setFocusableInTouchMode(false);
            dictionaryCard.setOnClickListener(view -> toggleDictionaryInline());
            dictionaryCard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            dictionaryCard.setVisibility(View.GONE);
            dictionarySurface = new SoftDictionaryDrawable(root.getResources().getDisplayMetrics().density);
            dictionaryMask = new GradientDrawable();
            dictionaryMask.setColor(Color.WHITE);
            dictionaryRipple = new RippleDrawable(ColorStateList.valueOf(0x20ffffff),
                    dictionarySurface, dictionaryMask);
            dictionaryCard.setBackground(dictionaryRipple);

            LinearLayout heading = new LinearLayout(activity);
            heading.setOrientation(LinearLayout.HORIZONTAL);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            dictionaryWord = dictionaryLine(activity, 14f, 1, 0xff202e3a);
            dictionaryWord.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams word = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            heading.addView(dictionaryWord, word);

            dictionaryEudic = new ImageButton(activity);
            dictionaryEudic.setPadding(0, 0, 0, 0);
            dictionaryEudic.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            dictionaryEudic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            dictionaryEudic.setContentDescription("打开欧路词典浮窗");
            dictionaryEudic.setTooltipText("欧路词典浮窗");
            dictionaryEudic.setOnClickListener(view -> openDictionaryEudic());
            heading.addView(dictionaryEudic, new LinearLayout.LayoutParams(dp(root, 38), dp(root, 34)));

            dictionaryStar = dictionaryInlineButton(activity, "☆");
            dictionaryStar.setTextSize(21);
            dictionaryStar.setOnClickListener(view -> saveDictionaryEudic());
            heading.addView(dictionaryStar, new LinearLayout.LayoutParams(dp(root, 36), dp(root, 34)));

            dictionaryGlyph = dictionaryLine(activity, 19f, 1, 0x90434b53);
            dictionaryGlyph.setText("›");
            dictionaryGlyph.setGravity(Gravity.CENTER);
            dictionaryGlyph.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
            dictionaryGlyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            heading.addView(dictionaryGlyph, new LinearLayout.LayoutParams(dp(root, 16), dp(root, 34)));
            updateDictionarySaveControl();

            dictionaryCard.addView(heading, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            dictionaryGloss = dictionaryLine(activity, 13f, 2, 0xff465666);
            LinearLayout.LayoutParams gloss = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gloss.topMargin = dp(root, 3);
            dictionaryCard.addView(dictionaryGloss, gloss);
            dictionaryScroll = new DetailScrollView(activity, dp(root, 160));
            dictionaryScroll.setVisibility(View.GONE);
            dictionaryScroll.setNestedScrollingEnabled(false);
            dictionaryScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            dictionaryScroll.setScrollbarFadingEnabled(false);
            dictionaryScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPaddingRelative(0, dp(root, 4), dp(root, 5), dp(root, 4));
            LinearLayout tools = new LinearLayout(activity);
            tools.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            dictionaryListen = dictionaryInlineButton(activity, "发音");
            dictionaryListen.setOnClickListener(view -> pronounceDictionaryWord());
            tools.addView(dictionaryListen, new LinearLayout.LayoutParams(dp(root, 52), dp(root, 34)));
            dictionaryCopy = dictionaryInlineButton(activity, "复制单词");
            dictionaryCopy.setOnClickListener(view -> {
                if (dictionaryActionReady()) copyDictionaryWord(ownerActivity(), dictionaryEntry.word, dictionaryCopy);
            });
            tools.addView(dictionaryCopy, new LinearLayout.LayoutParams(dp(root, 74), dp(root, 34)));
            dictionaryInline = new TextView(activity);
            dictionaryInline.setTextSize(13);
            dictionaryInline.setLineSpacing(dp(root, 2), 1f);
            dictionaryInline.setIncludeFontPadding(false);
            dictionaryInline.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            content.addView(dictionaryInline, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams toolsRow = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            toolsRow.topMargin = dp(root, 3);
            content.addView(tools, toolsRow);
            dictionaryScroll.addView(content, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams inline = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            inline.topMargin = dp(root, 5);
            dictionaryCard.addView(dictionaryScroll, inline);
            tintDictionaryControls();
            fallbackCardWidth = Math.min(dp(root, 286), Math.max(dp(root, 160), availableWidth - dp(root, 24)));
            stack.addView(dictionaryCard, fallbackCardParams());
        }

        private TextView dictionaryLine(Activity activity, float size, int lines, int color) {
            TextView line = new TextView(activity);
            line.setTextSize(size);
            line.setTextColor(color);
            line.setSingleLine(lines == 1);
            line.setMaxLines(lines);
            line.setEllipsize(TextUtils.TruncateAt.END);
            line.setIncludeFontPadding(false);
            line.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return line;
        }

        private void cancelDictionary() {
            dictionaryGeneration++;
            if (dictionaryPending != null) root.removeCallbacks(dictionaryPending);
            dictionaryPending = null;
            dictionaryInput = null;
            dictionaryTitle = null;
            dictionaryPronunciation = null;
            dictionaryMeaning = null;
            dictionaryEntry = null;
            if (dictionarySave != null) dictionarySave.close();
            dictionarySave = null;
            saveStatus = null;
            updateDictionarySaveControl();
            collapseDictionaryInline();
            dictionaryDetailBuilt = false;
            dictionaryDetailPending = false;
            if (dictionaryInline != null) dictionaryInline.setText("");
            if (dictionaryScroll != null) dictionaryScroll.scrollTo(0, 0);
            if (dictionaryCopy != null) dictionaryCopy.setText("复制单词");
            root.removeCallbacks(retryPlacement);
            nativePlacementQueued = false;
            if (dictionaryCard != null) {
                dictionaryCard.setVisibility(View.GONE);
                dictionaryCard.setContentDescription(null);
                if (!mapVisible()) releaseResultSlot();
            }
        }

        private void queueDictionary(String input, boolean ineligible) {
            Activity activity = ownerActivity();
            String key = ineligible || !ready(activity) || dictionaryCard == null
                    || !ActionSettings.dictionaryEnabled(activity) ? null : OfflineDictionary.normalize(input);
            if (key == null) {
                if (dictionaryInput != null || dictionaryPending != null
                        || (dictionaryCard != null && dictionaryCard.getVisibility() == View.VISIBLE)) cancelDictionary();
                return;
            }
            if (input.equals(dictionaryInput)) return;
            cancelDictionary();
            dictionaryInput = input;
            long generation = dictionaryGeneration;
            dictionaryPending = () -> {
                dictionaryPending = null;
                Activity a = ownerActivity();
                if (!dictionaryMatches(a, key, generation)) return;
                OfflineDictionary.lookup(a, key, result -> acceptDictionary(key, generation, result));
            };
            root.postDelayed(dictionaryPending, 200);
        }

        private boolean dictionaryMatches(Activity activity, String key, long generation) {
            if (closed || generation != dictionaryGeneration || !ready(activity)
                    || dictionaryCard == null || stack == null || stack.getVisibility() != View.VISIBLE
                    || field == null || !field.isAttachedToWindow() || !validField(field)
                    || !ActionSettings.dictionaryEnabled(activity)) return false;
            CharSequence live = field.getText();
            return live != null && live.toString().equals(dictionaryInput)
                    && key.equals(OfflineDictionary.normalize(dictionaryInput));
        }

        private void acceptDictionary(String key, long generation, OfflineDictionary.Entry result) {
            Activity activity = ownerActivity();
            if (result == null || result.gloss == null || result.gloss.trim().isEmpty()
                    || !dictionaryMatches(activity, key, generation)) return;
            if (result.match == OfflineDictionary.Entry.SUGGESTION) {
                // Wait for a brief typing pause; still validate the original query just before display.
                dictionaryPending = () -> {
                    dictionaryPending = null;
                    showDictionaryResult(key, generation, result);
                };
                root.postDelayed(dictionaryPending, 220);
            } else {
                showDictionaryResult(key, generation, result);
            }
        }

        private void showDictionaryResult(String key, long generation, OfflineDictionary.Entry result) {
            if (!dictionaryMatches(ownerActivity(), key, generation)) return;
            dictionaryEntry = result;
            dictionaryTitle = clean(result.word).isEmpty() ? key : clean(result.word);
            dictionaryPronunciation = result.match == OfflineDictionary.Entry.SUGGESTION
                    ? "" : clean(result.phonetic);
            String gloss = result.match == OfflineDictionary.Entry.SUGGESTION
                    ? "点此查看释义"
                    : clean(result.gloss).replace('\n', ' ').replace('\r', ' ');
            dictionaryMeaning = gloss;
            dictionaryGloss.setText(gloss);
            if (dictionaryEudic != null)
                dictionaryEudic.setVisibility(WordLexicon.normalize(dictionaryTitle) == null
                        ? View.GONE : View.VISIBLE);
            updateDictionaryTitle();
            dictionaryCard.setVisibility(View.VISIBLE);
            updateResultPlacement();
            updateFallbackPosition();
            // Native sections may bind shortly after the local dictionary result.
            if (resultSlot == null && !nativePlacementQueued) {
                nativePlacementQueued = true;
                root.postDelayed(retryPlacement, 280);
            }
        }

        /**
         * Only a directly verified vertical list (or its geometrically aligned wrapper)
         * may contribute a result slot. No adapter, recycler, or pager child is rewritten.
         */
        private static final class ResultSlot {
            final ViewGroup host;
            final View branch, viewport;
            final boolean isFrame;
            FrameLayout.LayoutParams shifted;
            int savedTop, appliedTop, cardGap, reservedDetailHeight;

            ResultSlot(ViewGroup host, View branch, View viewport, boolean isFrame) {
                this.host = host;
                this.branch = branch;
                this.viewport = viewport;
                this.isFrame = isFrame;
            }
        }

        private LinearLayout.LayoutParams fallbackCardParams() {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    fallbackCardWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.bottomMargin = dp(root, 5);
            return p;
        }

        private void retryResultPlacement() {
            nativePlacementQueued = false;
            if (!closed && ready(ownerActivity())) updateResultPlacement();
        }

        private boolean mapVisible() {
            return amapCard != null && amapCard.view.getVisibility() == View.VISIBLE;
        }

        private void updateResultPlacement() {
            if (dictionaryCard == null || upperCards == null || field == null
                    || !root.isAttachedToWindow()) return;
            if (upperCardGap != null) {
                int desired = dictionaryCard.getVisibility() == View.VISIBLE && mapVisible()
                        ? View.VISIBLE : View.GONE;
                if (upperCardGap.getVisibility() != desired) upperCardGap.setVisibility(desired);
            }
            if (dictionaryCard.getVisibility() != View.VISIBLE && !mapVisible()) {
                releaseResultSlot();
                return;
            }
            updateDictionaryHeightBudget();
            if (resultSlot != null) {
                refreshNativeAppearance(false);
                ResultSlot active = resultSlot;
                if (active.branch.getParent() != active.host || !active.branch.isShown()
                        || !active.viewport.isShown()
                        || (active.shifted != null && (active.branch.getLayoutParams() != active.shifted
                                || active.shifted.topMargin != active.appliedTop))) {
                    rejectedBranch = new WeakReference<>(active.branch);
                    releaseResultSlot();
                } else if (active.shifted != null && !upperCards.isLayoutRequested()
                        && !active.branch.isLayoutRequested()
                        && active.branch.getHeight() - (active.savedTop + active.cardGap
                                + upperCards.getHeight() - active.appliedTop) < dp(root, 85)) {
                    // A larger card may outgrow an otherwise valid slot after the IME opens.
                    releaseResultSlot();
                    return;
                } else if (updateFrameReservation(active)) {
                    return;
                } else if (!upperCards.isLayoutRequested() && !active.branch.isLayoutRequested()
                        && upperCards.getHeight() > 0
                        && active.branch.getTop() + dp(root, 1) < upperCards.getBottom()) {
                    // If the owner ignores the reservation, do not obscure its first row.
                    rejectedBranch = new WeakReference<>(active.branch);
                    releaseResultSlot();
                } else {
                    return;
                }
            }
            ResultSlot next = findResultSlot();
            if (next != null && attachResultCard(next)) {
                notePlacement("扩展卡：已请求结果区插入位");
            } else {
                notePlacement("扩展卡：未验证到结果列表插入位");
            }
        }

        private boolean updateFrameReservation(ResultSlot active) {
            if (active.shifted == null || upperCards.isLayoutRequested()
                    || active.branch.isLayoutRequested() || upperCards.getHeight() <= 0) return false;
            int wanted = active.savedTop + active.cardGap + upperCards.getHeight();
            int change = wanted - active.appliedTop;
            if (change == 0 || active.branch.getHeight() - change < dp(root, 85)) return false;
            active.shifted.topMargin = wanted;
            active.branch.requestLayout();
            active.appliedTop = wanted;
            active.reservedDetailHeight = dictionaryExpanded && dictionaryScroll != null
                    ? dictionaryScroll.getHeight() : 0;
            return true;
        }

        private void notePlacement(String next) {
            if (!next.equals(lastPlacement)) {
                lastPlacement = next;
                SearchHook.log(next);
            }
        }

        private ResultSlot findResultSlot() {
            Rect rootRect = new Rect(), fieldRect = new Rect(), listRect = new Rect(), branchRect = new Rect();
            if (!root.getGlobalVisibleRect(rootRect) || !field.getGlobalVisibleRect(fieldRect)) return null;
            int minWidth = rootRect.width() * 3 / 4;
            int stockFieldBottom = fieldRect.bottom - dockHeaderY;
            ArrayDeque<View> queue = new ArrayDeque<>();
            queue.add(root);
            ResultSlot unique = null;
            int scanned = 0;
            while (!queue.isEmpty() && scanned++ < 220) {
                View v = queue.removeFirst();
                if (v == stack || v == upperCards || !v.isShown()) continue;
                if (verticalViewport(v)) {
                    if (v.getGlobalVisibleRect(listRect) && listRect.width() >= minWidth
                            && listRect.height() >= dp(root, 112)
                            && listRect.top - dockResultsY > stockFieldBottom + dp(root, 3)) {
                        ResultSlot hit = slotFor(v, minWidth, listRect, branchRect);
                        if (hit != null) {
                            // Distinct result panes or a page in transition: do not guess.
                            if (unique != null && (hit.host != unique.host || hit.branch != unique.branch)) return null;
                            unique = hit;
                        }
                    }
                    // Never inspect rows in the adapter.
                    continue;
                }
                if (v instanceof ViewGroup) {
                    ViewGroup g = (ViewGroup) v;
                    for (int i = 0; i < g.getChildCount() && queue.size() < 221; i++) {
                        View child = g.getChildAt(i);
                        if (child != null) queue.addLast(child);
                    }
                }
            }
            return queue.isEmpty() ? unique : null;
        }

        private ResultSlot slotFor(View viewport, int minWidth, Rect listRect, Rect branchRect) {
            View branch = viewport;
            for (int depth = 0; depth < 4 && branch != root; depth++) {
                if (!(branch.getParent() instanceof ViewGroup) || branch == rejectedBranch.get()) return null;
                ViewGroup host = (ViewGroup) branch.getParent();
                if (!branch.getGlobalVisibleRect(branchRect) || branchRect.width() < minWidth
                        || Math.abs(listRect.top - branchRect.top) > dp(root, 10)) return null;
                ViewGroup.LayoutParams lp = branch.getLayoutParams();
                if (host instanceof LinearLayout && ((LinearLayout) host).getOrientation() == LinearLayout.VERTICAL
                        && lp instanceof LinearLayout.LayoutParams && lp.height == 0
                        && ((LinearLayout.LayoutParams) lp).weight > 0) {
                    // Android gives the result pane the viewport left after measuring the new sibling.
                    return new ResultSlot(host, branch, viewport, false);
                }
                if (host.getClass() == FrameLayout.class && lp instanceof FrameLayout.LayoutParams
                        && lp.height == ViewGroup.LayoutParams.MATCH_PARENT
                        && lp.width == ViewGroup.LayoutParams.MATCH_PARENT
                        && viewport.getPaddingTop() <= dp(root, 16)
                        && frameFits((FrameLayout) host, branch, (FrameLayout.LayoutParams) lp)) {
                    return new ResultSlot(host, branch, viewport, true);
                }
                branch = host;
            }
            return null;
        }

        private boolean frameFits(FrameLayout host, View branch, FrameLayout.LayoutParams p) {
            int gravity = p.gravity < 0 ? Gravity.TOP : p.gravity;
            int vert = gravity & Gravity.VERTICAL_GRAVITY_MASK;
            if ((vert != 0 && vert != Gravity.TOP) || p.topMargin < 0) return false;
            // Do not add a sibling above a frame that also directly contains a pinned header.
            for (int i = 0; i < host.getChildCount(); i++) {
                View other = host.getChildAt(i);
                if (other == branch || other == stack || other == upperCards || !other.isShown()) continue;
                if (other.getWidth() > dp(root, 120) && other.getHeight() > dp(root, 16)
                        && other.getTop() <= branch.getTop() + dp(root, 60)) return false;
            }
            return true;
        }

        private boolean verticalViewport(View v) {
            if (v instanceof AbsListView) return true;
            if (v instanceof ScrollView) {
                if (v.getId() == View.NO_ID) return false;
                try {
                    return v.getResources().getResourceEntryName(v.getId()).toLowerCase(Locale.ROOT)
                            .contains("result");
                } catch (RuntimeException unknown) { return false; }
            }
            for (Class<?> type = v.getClass(); type != null && type != View.class; type = type.getSuperclass()) {
                String name = type.getName();
                if ("androidx.recyclerview.widget.RecyclerView".equals(name)
                        || "android.support.v7.widget.RecyclerView".equals(name)) {
                    try {
                        Object layout = type.getMethod("getLayoutManager").invoke(v);
                        if (layout == null) return false;
                        return Boolean.TRUE.equals(layout.getClass().getMethod("canScrollVertically").invoke(layout))
                                && Boolean.FALSE.equals(layout.getClass().getMethod("canScrollHorizontally").invoke(layout));
                    } catch (Exception unknown) {
                        return false;
                    }
                }
            }
            return false;
        }

        private int resultInset(View branch, View viewport, boolean left) {
            Rect overall = new Rect(), part = new Rect();
            int outside = 0;
            if (root.getGlobalVisibleRect(overall) && branch.getGlobalVisibleRect(part))
                outside = Math.max(0, left ? part.left - overall.left : overall.right - part.right);
            int padding = left ? viewport.getPaddingLeft() : viewport.getPaddingRight();
            return Math.max(0, Math.max(dp(root, 10) - outside, Math.min(dp(root, 22), padding)));
        }

        private boolean attachResultCard(ResultSlot slot) {
            int index = slot.host.indexOfChild(slot.branch);
            if (index < 0 || dictionaryCard.getParent() != stack) return false;
            int left = resultInset(slot.branch, slot.viewport, true);
            int right = resultInset(slot.branch, slot.viewport, false);
            int above = dp(root, 3), below = dp(root, 7);
            ViewGroup.LayoutParams viewport = slot.branch.getLayoutParams();
            int height = 0;
            if (slot.isFrame) {
                FrameLayout.LayoutParams stock = (FrameLayout.LayoutParams) viewport;
                int width = slot.host.getWidth() - slot.host.getPaddingLeft() - slot.host.getPaddingRight()
                        - stock.leftMargin - stock.rightMargin - left - right;
                if (width < dp(root, 155)) return false;
                int exactWidth = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
                int anyHeight = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
                // Measure without moving a view. With insufficient room, reparenting in a
                // global-layout callback would trigger endless detach/reinsert cycles.
                if (dictionaryCard.getVisibility() == View.VISIBLE) {
                    dictionaryCard.measure(exactWidth, anyHeight);
                    height += dictionaryCard.getMeasuredHeight();
                }
                if (mapVisible()) {
                    amapCard.view.measure(exactWidth, anyHeight);
                    height += amapCard.view.getMeasuredHeight();
                }
                if (upperCardGap != null && upperCardGap.getVisibility() == View.VISIBLE)
                    height += upperCardGap.getLayoutParams().height;
                if (height <= 0 || slot.branch.getHeight() - height - above - below < dp(root, 85)) return false;
            }
            try {
                // The map is never a child of the keyboard rail, even when no safe slot exists.
                // Reserve both cards as one sibling so the native list only moves once.
                stack.removeView(dictionaryCard);
                resultSlot = slot;
                LinearLayout.LayoutParams dictionaryParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                upperCards.addView(dictionaryCard, 0, dictionaryParams);
                if (slot.isFrame) {
                    FrameLayout.LayoutParams stock = (FrameLayout.LayoutParams) viewport;
                    FrameLayout.LayoutParams card = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP | Gravity.LEFT);
                    card.topMargin = stock.topMargin + above;
                    card.leftMargin = stock.leftMargin + left;
                    card.rightMargin = stock.rightMargin + right;
                    if (railSlot != null && railSlot.branch == slot.branch) restoreRailViewport();
                    FrameLayout.LayoutParams shifted = new FrameLayout.LayoutParams(stock);
                    slot.savedTop = stock.topMargin;
                    slot.cardGap = above + below;
                    slot.appliedTop = stock.topMargin + height + slot.cardGap;
                    slot.reservedDetailHeight = dictionaryExpanded && dictionaryScroll != null
                            ? dictionaryScroll.getMeasuredHeight() : 0;
                    shifted.topMargin = slot.appliedTop;
                    slot.shifted = shifted;
                    slot.branch.setLayoutParams(shifted);
                    slot.host.addView(upperCards, card);
                } else {
                    LinearLayout.LayoutParams stock = (LinearLayout.LayoutParams) viewport;
                    LinearLayout.LayoutParams card = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    card.setMargins(stock.leftMargin + left, above, stock.rightMargin + right, below);
                    slot.host.addView(upperCards, index, card);
                }
                updateDictionarySurface();
                refreshNativeAppearance(true);
                updateDictionaryTitle();
                return true;
            } catch (RuntimeException incompatibleHost) {
                rejectedBranch = new WeakReference<>(slot.branch);
                releaseResultSlot();
                return false;
            }
        }

        private void releaseResultSlot() {
            ResultSlot old = resultSlot;
            if (old == null || dictionaryCard == null) return;
            resultSlot = null;
            if (upperCards != null && upperCards.getParent() instanceof ViewGroup)
                ((ViewGroup) upperCards.getParent()).removeView(upperCards);
            if (dictionaryCard.getParent() == upperCards && upperCards != null)
                upperCards.removeView(dictionaryCard);
            if (old.shifted != null && old.branch.getParent() == old.host
                    && old.branch.getLayoutParams() == old.shifted
                    && old.shifted.topMargin == old.appliedTop) {
                // Restore only our top-margin edit; do not overwrite changes owned by the host.
                old.shifted.topMargin = old.savedTop;
                old.branch.requestLayout();
            }
            if (stack != null && dictionaryCard.getParent() == null) stack.addView(dictionaryCard, 0, fallbackCardParams());
            updateDictionarySurface();
            if (amapCard != null) amapCard.setAppearance(null, darkRail);
            updateDictionaryTitle();
        }

        private static String clean(String text) {
            return text == null ? "" : text.trim();
        }

        private void updateDictionaryTitle() {
            if (dictionaryTitle == null || dictionaryWord == null || dictionaryCard == null) return;
            boolean compatibility = resultSlot == null;
            int match = dictionaryEntry == null ? OfflineDictionary.Entry.EXACT : dictionaryEntry.match;
            String prefix = match == OfflineDictionary.Entry.SUGGESTION ? "你要找："
                    : match == OfflineDictionary.Entry.INFLECTION ? "原形 · "
                    : compatibility ? "离线 · " : "";
            String primary = prefix + dictionaryTitle;
            String ipa = clean(dictionaryPronunciation);
            String visible = primary + (ipa.isEmpty() ? "" : "   " + ipa);
            SpannableString display = new SpannableString(visible);
            if (!prefix.isEmpty()) {
                display.setSpan(new RelativeSizeSpan(0.86f), 0, prefix.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (!ipa.isEmpty()) {
                int start = primary.length() + 3;
                display.setSpan(new RelativeSizeSpan(0.86f), start, display.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                int ipaColor = copiedCard == null ? (darkRail ? 0xffd9dce0 : 0xdd535965)
                        : NativeCardAppearance.muted(copiedCard.foreground, .77f);
                display.setSpan(new ForegroundColorSpan(ipaColor),
                        start, display.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            dictionaryWord.setText(display);
            String spoken = (match == OfflineDictionary.Entry.SUGGESTION ? "离线拼写建议，"
                    : match == OfflineDictionary.Entry.INFLECTION ? "离线词形还原，"
                    : compatibility ? "离线词典，兼容位置，" : "离线词典，") + dictionaryTitle
                    + (ipa.isEmpty() ? "" : "，" + ipa) + "，" + dictionaryMeaning
                    + (dictionaryExpanded ? "。点按正文收起详情。" : "。点按正文展开完整详情。");
            if (!TextUtils.equals(dictionaryCard.getContentDescription(), spoken))
                dictionaryCard.setContentDescription(spoken);
        }

        private void tintDictionaryControls() {
            if (dictionaryEudic != null) {
                dictionaryEudic.setImageDrawable(new PopupIcon(dp(root, 23),
                        darkRail ? 0xff87c2ff : 0xff1769d8, darkRail ? 0x1d78b7ff : 0x152167db));
                dictionaryEudic.setBackground(dictionaryControlRipple());
            }
            int ink = darkRail ? 0xffeaf2fb : 0xff304861;
            for (Button button : new Button[]{dictionaryStar, dictionaryListen, dictionaryCopy}) {
                if (button != null) {
                    button.setTextColor(ink);
                    button.setBackground(dictionaryControlRipple());
                }
            }
            updateDictionarySaveControl();
        }

        private Drawable dictionaryControlRipple() {
            return new RippleDrawable(ColorStateList.valueOf(darkRail ? 0x22ffffff : 0x16000000),
                    null, roundedDetailSurface(Color.WHITE, 12));
        }

        private boolean dictionaryActionReady() {
            return dictionaryInput != null && dictionaryEntry != null && dictionaryTitle != null
                    && dictionaryCard != null && dictionaryCard.isShown() && ready(ownerActivity())
                    && dictionaryMatches(ownerActivity(), OfflineDictionary.normalize(dictionaryInput),
                            dictionaryGeneration);
        }

        private void openDictionaryEudic() {
            if (!dictionaryActionReady()) return;
            Activity activity = ownerActivity();
            if (!EudicPeek.open(activity, dictionaryTitle))
                Toast.makeText(activity, "未找到可用的欧路词典浮窗", Toast.LENGTH_SHORT).show();
        }

        private void collapseDictionaryInline() {
            dictionaryExpanded = false;
            if (dictionarySpeech != null) dictionarySpeech.close();
            dictionarySpeech = null;
            if (dictionaryScroll != null) dictionaryScroll.setVisibility(View.GONE);
            if (dictionaryGlyph != null) {
                dictionaryGlyph.setRotation(0f);
            }
        }

        private void toggleDictionaryInline() {
            if (!dictionaryActionReady() || dictionaryScroll == null) return;
            if (dictionaryExpanded) {
                collapseDictionaryInline();
            } else {
                if (!dictionaryDetailBuilt && !dictionaryDetailPending) {
                    Activity activity = ownerActivity();
                    OfflineDictionary.Entry overview = dictionaryEntry;
                    long generation = dictionaryGeneration;
                    String key = OfflineDictionary.normalize(dictionaryInput);
                    dictionaryDetailPending = true;
                    renderDictionaryDetail(overview, true);
                    OfflineDictionary.lookupDetails(activity, key, overview, entry -> {
                        if (generation != dictionaryGeneration || dictionaryEntry != overview
                                || !dictionaryMatches(ownerActivity(), key, generation)) return;
                        dictionaryDetailPending = false;
                        dictionaryDetailBuilt = true;
                        renderDictionaryDetail(entry, false);
                        if (dictionaryExpanded) {
                            updateResultPlacement();
                            updateFallbackPosition();
                        }
                    });
                }
                dictionaryExpanded = true;
                dictionaryScroll.setVisibility(View.VISIBLE);
                dictionaryGlyph.setRotation(90f);
            }
            updateDictionaryTitle();
            updateResultPlacement();
            updateFallbackPosition();
        }

        private void renderDictionaryDetail(OfflineDictionary.Entry entry, boolean loading) {
            SpannableStringBuilder full = new SpannableStringBuilder();
            String overview = clean(entry.gloss);
            String detail = clean(entry.detail);
            String alternatives = clean(entry.alternatives);
            // The heading and short gloss are already visible on the card.
            if (entry.match == OfflineDictionary.Entry.SUGGESTION
                    || overview.codePointCount(0, overview.length()) > 30 || overview.contains("\n"))
                appendDictionarySection(full, "主要释义", overview);
            for (DetailSections.Section part : DetailSections.split(detail, overview))
                appendDictionarySection(full, part.label, part.value);
            if (!alternatives.equals(detail) && !alternatives.equals(overview))
                appendDictionarySection(full, "其他候选", alternatives);
            if (loading) {
                if (full.length() > 0) full.append('\n');
                full.append("正在加载详细释义…");
            } else if (full.length() == 0) {
                full.append("暂无更多释义");
            }
            dictionaryInline.setText(full);
            dictionaryListen.setVisibility(SpeechRules.word(entry.word) != null ? View.VISIBLE : View.GONE);
            dictionaryListen.setContentDescription("播放 " + entry.word + " 的离线英文发音");
        }

        private static void appendDictionarySection(SpannableStringBuilder out, String label, String value) {
            if (value.isEmpty()) return;
            if (out.length() > 0) out.append('\n');
            int begin = out.length();
            out.append(label);
            out.setSpan(new StyleSpan(Typeface.BOLD), begin, out.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.append("  ").append(value);
        }

        private void updateDictionaryHeightBudget() {
            if (!dictionaryExpanded || dictionaryScroll == null) return;
            int maximum = dp(root, 215);
            int occupied = dictionaryScroll.isLaidOut() ? dictionaryScroll.getHeight() : 0;
            if (resultSlot != null) {
                // Keep the stock list usable. Credit the scroll height already reserved so
                // a second layout does not repeatedly subtract our own viewport.
                if (resultSlot.shifted != null) occupied = resultSlot.reservedDetailHeight;
                int nativeFree = resultSlot.branch.getHeight() + occupied - dp(root, 96);
                maximum = Math.max(dp(root, 20), Math.min(maximum, nativeFree));
            } else {
                Rect visible = new Rect(), editor = new Rect();
                if (root.getGlobalVisibleRect(visible) && field.getGlobalVisibleRect(editor)) {
                    int available = visible.bottom - editor.bottom;
                    int chrome = dp(root, 120);
                    if (anchoredFallback && stack != null) {
                        root.getWindowVisibleDisplayFrame(visibleWindow);
                        root.getLocationOnScreen(rootOnScreen);
                        field.getLocationOnScreen(inlineEditorOnScreen);
                        int bottom = Math.min(rootOnScreen[1] + root.getHeight(), visibleWindow.bottom);
                        available = bottom - inlineEditorOnScreen[1] - field.getHeight();
                    }
                    maximum = Math.max(dp(root, 38), Math.min(maximum, available - chrome));
                }
            }
            dictionaryScroll.setHeightCap(maximum);
        }

        private void pronounceDictionaryWord() {
            if (!dictionaryActionReady() || !dictionaryExpanded) return;
            String word = SpeechRules.word(dictionaryEntry.word);
            if (word == null) return;
            if (dictionarySpeech == null) dictionarySpeech = new SpeechClient(ownerActivity());
            dictionarySpeech.speak(word);
        }

        private void saveDictionaryEudic() {
            if (!dictionaryActionReady() || "sending".equals(saveStatus) || "ok".equals(saveStatus)) return;
            Activity activity = ownerActivity();
            long ticket = dictionaryGeneration;
            String word = clean(dictionaryEntry.word);
            if (word.isEmpty()) return;
            if (dictionarySave == null) dictionarySave = new EudicSaveClient(activity);
            saveStatus = "sending";
            updateDictionarySaveControl();
            dictionarySave.save(word, status -> root.post(() -> {
                if (closed || ticket != dictionaryGeneration || dictionaryEntry == null || !ready(activity)) return;
                saveStatus = status;
                updateDictionarySaveControl();
                String message;
                switch (status == null ? "" : status) {
                    case "ok": message = "已加入欧路生词本"; break;
                    case "unconfigured":
                    case "missing_token": message = "先在原生搜索动作中配置欧路令牌"; break;
                    case "invalid_config": message = "请检查模块中的欧路配置"; break;
                    case "unauthorized": message = "欧路未授权，请在模块中检查令牌"; break;
                    case "rate_limited": message = "欧路请求过于频繁，请稍后再试"; break;
                    case "busy": message = "欧路正在处理收藏，请稍后再试"; break;
                    case "unknown": message = "未收到欧路确认，请先查看生词本"; break;
                    case "invalid_word": message = "欧路收藏目前只支持单个英文词"; break;
                    default: message = "加入欧路生词本失败"; break;
                }
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
            }));
        }

        private void updateDictionarySaveControl() {
            if (dictionaryStar == null) return;
            boolean sent = "ok".equals(saveStatus);
            boolean sending = "sending".equals(saveStatus);
            String label = sent ? "已加入欧路生词本" : sending ? "正在加入欧路生词本" : "加入欧路生词本";
            dictionaryStar.setText(sent ? "★" : sending ? "…" : "☆");
            dictionaryStar.setSelected(sent);
            dictionaryStar.setEnabled(!sent && !sending);
            dictionaryStar.setContentDescription(label);
            dictionaryStar.setTooltipText(label);
            dictionaryStar.setTextColor(sent ? (darkRail ? 0xffffd67c : 0xff8c5700)
                    : (darkRail ? 0xffeaf2fb : 0xff304861));
        }

        private static final class DetailScrollView extends ScrollView {
            private int maxHeight;

            DetailScrollView(Context context, int maxHeight) {
                super(context);
                this.maxHeight = maxHeight;
            }

            void setHeightCap(int value) {
                if (maxHeight == value) return;
                maxHeight = value;
                requestLayout();
            }

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int mode = View.MeasureSpec.getMode(heightSpec);
                int available = View.MeasureSpec.getSize(heightSpec);
                if (mode != View.MeasureSpec.EXACTLY) {
                    heightSpec = View.MeasureSpec.makeMeasureSpec(
                            mode == View.MeasureSpec.UNSPECIFIED ? maxHeight : Math.min(available, maxHeight),
                            View.MeasureSpec.AT_MOST);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        }

        private GradientDrawable roundedDetailSurface(int color, int radiusDp) {
            GradientDrawable surface = new GradientDrawable();
            surface.setColor(color);
            surface.setCornerRadius(dp(root, radiusDp));
            return surface;
        }

        private Button dictionaryInlineButton(Activity activity, String label) {
            Button button = new Button(activity);
            button.setText(label);
            button.setTextSize(13);
            button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            button.setAllCaps(false);
            button.setSingleLine(true);
            button.setIncludeFontPadding(false);
            button.setGravity(Gravity.CENTER);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setPadding(0, 0, 0, 0);
            button.setBackgroundTintList(null);
            button.setStateListAnimator(null);
            button.setElevation(0f);
            return button;
        }

        private void copyDictionaryWord(Activity activity, String word, Button status) {
            if (!ready(activity) || word.isEmpty()) return;
            try {
                ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(
                        Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("离线词典", word));
                    status.setText("已复制");
                }
            } catch (RuntimeException ignored) { /* Clipboard policy may restrict the host. */ }
        }

        private void updateTheme() {
            if (field == null || bar == null) return;
            boolean updated = useDarkRail(field);
            if (updated == darkRail) return;
            darkRail = updated;
            themeViews();
        }

        private void themeRail() {
            if (railSurface == null) return;
            railSurface.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            railSurface.setColors(darkRail
                    ? (railSeparated ? new int[]{0x46ffffff, 0x2bffffff}
                            : new int[]{0xfb696b70, 0xfb56595f})
                    : new int[]{0xf8fefeff, 0xf3f5f6f8});
            railSurface.setStroke(dp(root, 1), darkRail ? 0x36ffffff : 0x16212630);
        }

        private void themeViews() {
            themeRail();
            updateDictionarySurface();
            updateDictionaryTitle();
            if (amapCard != null) amapCard.setDark(darkRail);
            tintDictionaryControls();
            for (Button b : new Button[]{open, search, redNote, translate, settings}) {
                if (b == null) continue;
                b.setTextColor(b == redNote ? (darkRail ? 0xffffa7b2 : 0xffa91e3b)
                        : (darkRail ? Color.WHITE : 0xff303238));
                if (b.getBackground() instanceof RippleDrawable)
                    ((RippleDrawable) b.getBackground()).setColor(ColorStateList.valueOf(
                            darkRail ? 0x29ffffff : 0x17000000));
            }
            if (redNoteDivider != null) redNoteDivider.setBackgroundColor(darkRail ? 0x33ffffff : 0x23000000);
            if (textDivider != null) textDivider.setBackgroundColor(darkRail ? 0x33ffffff : 0x23000000);
            if (settingsDivider != null) settingsDivider.setBackgroundColor(darkRail ? 0x33ffffff : 0x23000000);
        }

        private void updateDictionarySurface() {
            if (dictionarySurface == null) return;
            boolean inResults = resultSlot != null;
            dictionarySurface.setStyle(darkRail, inResults);
            if (dictionaryMask != null) dictionaryMask.setCornerRadius(dp(root, inResults ? 19 : 16));
            if (dictionaryRipple != null)
                dictionaryRipple.setColor(ColorStateList.valueOf(darkRail ? 0x19ffffff : 0x16000000));
            refreshNativeAppearance(true);
        }

        private void refreshNativeAppearance(boolean force) {
            if (dictionaryCard == null || dictionaryRipple == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (!force && now - lastNativeAppearanceCheck < 400) return;
            lastNativeAppearanceCheck = now;
            int fallbackInk = field != null ? field.getCurrentTextColor() : Color.WHITE;
            NativeCardAppearance next = resultSlot == null ? null
                    : NativeCardAppearance.find(resultSlot.viewport, dictionaryCard, fallbackInk);
            // Do not copy a bright search decoration onto a dark result area.
            // The native text tone is the appearance signal even if Android's
            // global night-mode flag is different from this wallpaper surface.
            if (darkRail && next != null && !NativeCardAppearance.lightInk(next.foreground)) next = null;
            if (amapCard != null) amapCard.setAppearance(next, darkRail);
            if (!force && NativeCardAppearance.same(copiedCard, next)) return;
            if (!NativeCardAppearance.same(copiedCard, next) || copiedCard == null
                    && dictionaryCard.getBackground() != dictionaryRipple) {
                Drawable copy = next == null ? null : next.fresh(dictionaryCard);
                copiedCard = copy == null ? null : next;
                dictionaryCard.setBackground(copy == null ? dictionaryRipple : copy);
                dictionaryCard.setBackgroundTintList(copiedCard == null ? null : copiedCard.tint);
                dictionaryCard.setPaddingRelative(dp(root, 15), dp(root, 9), dp(root, 15), dp(root, 9));
            }
            int primary = copiedCard == null ? (darkRail ? 0xfff5f5f6 : 0xff202e3a) : copiedCard.foreground;
            int secondary = copiedCard == null ? (darkRail ? 0xffe0e2e4 : 0xff465666)
                    : NativeCardAppearance.muted(primary, darkRail ? .90f : .78f);
            int arrow = copiedCard == null ? (darkRail ? 0xffcdd0d3 : 0x90434b53)
                    : NativeCardAppearance.muted(primary, .60f);
            if (dictionaryWord != null) dictionaryWord.setTextColor(primary);
            if (dictionaryGloss != null) dictionaryGloss.setTextColor(secondary);
            if (dictionaryInline != null) dictionaryInline.setTextColor(secondary);
            if (dictionaryGlyph != null) dictionaryGlyph.setTextColor(arrow);
            if (copiedCard != null && !nativeAppearanceLogged) {
                nativeAppearanceLogged = true;
                SearchHook.log("词典卡：已复用同页原生卡片背景");
            }
            updateDictionaryTitle();
        }

        private boolean useDarkRail(EditText editText) {
            int foreground = editText.getCurrentTextColor();
            if (Color.alpha(foreground) >= 135) {
                double luma = (0.2126 * Color.red(foreground)
                        + 0.7152 * Color.green(foreground) + 0.0722 * Color.blue(foreground)) / 255.0;
                if (luma >= 0.71) return true;
                if (luma <= 0.30) return false;
            }
            return (root.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
        }

        private View addDivider(Activity activity) {
            View divider = new View(activity);
            divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            divider.setBackgroundColor(darkRail ? 0x36ffffff : 0x25202e3c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(root, 1), dp(root, 15));
            bar.addView(divider, lp);
            return divider;
        }

        Button addButton(Activity activity, String caption, int action) {
            boolean settings = action == ACTION_SETTINGS;
            Button button = new Button(activity);
            button.setText(caption);
            button.setTextSize(settings ? 20 : 13);
            button.setAllCaps(false);
            button.setSingleLine(true);
            button.setEllipsize(TextUtils.TruncateAt.END);
            button.setGravity(Gravity.CENTER);
            button.setIncludeFontPadding(false);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            int max = Math.max(dp(root, 65), Math.min(dp(root, 112),
                    (root.getWidth() - dp(root, 56)) / 2));
            if (!settings) button.setMaxWidth(max);
            button.setPaddingRelative(settings ? 0 : dp(root, 12), 0,
                    settings ? 0 : dp(root, 12), 0);
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(root, 16));
            button.setBackgroundTintList(null);
            button.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(darkRail ? 0x26ffffff : 0x160d263f), null, mask));
            button.setTextColor(darkRail ? Color.WHITE : 0xff253446);
            button.setStateListAnimator(null);
            button.setElevation(0);
            button.setFocusable(false);
            button.setFocusableInTouchMode(false);
            button.setOnClickListener(view -> activate(action));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    settings ? dp(root, 44) : ViewGroup.LayoutParams.WRAP_CONTENT, dp(root, 44));
            bar.addView(button, lp);
            return button;
        }

        private void refreshLabels() {
            Activity a = ownerActivity();
            if (!ready(a) || search == null || translate == null) return;
            boolean via = ActionSettings.viaIconEnabled(a);
            String configured = ActionSettings.label(a, false);
            String label = configured == null || configured.trim().isEmpty() ? "浏览器" : configured.trim();
            applyBrowserLabel(search, via, label);
            if (open != null) applyBrowserLabel(open, via, "打开网址");
            applyLabel(translate, ActionSettings.label(a, true), "翻译");
        }

        private void applyBrowserLabel(Button button, boolean withLogo, String label) {
            Drawable existing = button.getCompoundDrawablesRelative()[0];
            // Keep a real text label even in logo mode; no empty hit box if
            // a ColorOS theme or renderer suppresses the icon.
            if (withLogo) {
                applyLabel(button, "Via", label);
                if (existing == null) {
                    try {
                        button.setCompoundDrawablesRelative(viaMark(button), null, null, null);
                        button.setCompoundDrawablePadding(dp(root, 4));
                    } catch (RuntimeException ignored) { /* The native label remains. */ }
                }
                button.setContentDescription(label + "（Via 图标）");
            } else {
                if (existing != null) button.setCompoundDrawablesRelative(null, null, null, null);
                applyLabel(button, label, "浏览器");
                button.setContentDescription(null);
            }
            if (!TextUtils.equals(button.getTooltipText(), label)) button.setTooltipText(label);
        }

        private void applyLabel(Button button, String label, String fallback) {
            String actual = label == null || label.trim().isEmpty() ? fallback : label.trim();
            if (!TextUtils.equals(button.getText(), actual)) button.setText(actual);
        }

        private void activate(int action) {
            Activity activity = ownerActivity();
            if (!ready(activity) || field == null || !validField(field)) return;
            if (action == ACTION_SETTINGS) {
                try { ActionSettings.show(activity); } catch (RuntimeException failed) {
                    Toast.makeText(activity, "当前页面无法打开搜索设置", Toast.LENGTH_SHORT).show();
                }
                return;
            }
            String query = field.getText().toString().trim();
            if (query.isEmpty()) {
                launchWithoutSearch(activity, action);
                return;
            }
            if (action == ACTION_RED_NOTE) {
                if (!ActionSettings.redNoteEnabled(activity)) return;
                String destination = RedNoteAction.target(query);
                if (destination == null) return;
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(destination))
                            .setPackage(RedNoteAction.PACKAGE));
                } catch (RuntimeException ignored) {
                    Toast.makeText(activity, "小红书无法打开此内容，请检查是否已安装或更新",
                            Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if ((action == ACTION_OPEN || action == ACTION_SEARCH) && !ActionSettings.browserEnabled(activity)) return;
            if (action == ACTION_TRANSLATE && !ActionSettings.translationEnabled(activity)) return;
            String url;
            if (action == ACTION_OPEN) url = Actions.webUrl(query);
            else if (action == ACTION_SEARCH) url = ActionSettings.searchUrl(activity, query);
            else url = ActionSettings.translateUrl(activity, query);
            if (url == null) return;
            Uri selected = Uri.parse(url);
            String scheme = selected.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return;
            Intent launch = new Intent(Intent.ACTION_VIEW, selected)
                    .addCategory(Intent.CATEGORY_BROWSABLE);
            launchBrowser(activity, launch);
        }

        private void launchWithoutSearch(Activity a, int action) {
            if (action == ACTION_SEARCH || action == ACTION_OPEN) {
                if (!ActionSettings.browserEnabled(a)) return;
                String browser = browserPackage(a);
                if (browser != null && launchApplication(a, browser)) return;
                try {
                    a.startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER));
                    return;
                } catch (RuntimeException ignored) {}
                if (ActionSettings.viaIconEnabled(a)
                        && (launchApplication(a, "mark.via") || launchApplication(a, "mark.via.gp"))) return;
                Toast.makeText(a, "无法打开浏览器，请检查默认浏览器设置", Toast.LENGTH_SHORT).show();
            } else if (action == ACTION_RED_NOTE && ActionSettings.redNoteEnabled(a)) {
                try {
                    a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RailHome.RED_NOTE))
                            .setPackage(RedNoteAction.PACKAGE));
                    return;
                } catch (RuntimeException ignored) {}
                if (!launchApplication(a, RedNoteAction.PACKAGE))
                    Toast.makeText(a, "无法打开小红书，请检查是否已安装", Toast.LENGTH_SHORT).show();
            } else if (action == ACTION_TRANSLATE && ActionSettings.translationEnabled(a)) {
                String home = ActionSettings.translationHome(a);
                if (home != null) launchBrowser(a, new Intent(Intent.ACTION_VIEW, Uri.parse(home))
                        .addCategory(Intent.CATEGORY_BROWSABLE));
            }
        }

        private boolean launchApplication(Activity a, String packageName) {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                try {
                    IntentSender frontDoor = a.getPackageManager().getLaunchIntentSenderForPackage(packageName);
                    frontDoor.sendIntent(a, 0, null, null, null);
                    return true;
                } catch (IntentSender.SendIntentException | RuntimeException ignored) {}
            }
            try {
                Intent frontDoor = a.getPackageManager().getLaunchIntentForPackage(packageName);
                if (frontDoor == null) return false;
                a.startActivity(frontDoor);
                return true;
            } catch (RuntimeException ignored) { return false; }
        }

        private String browserPackage(Activity activity) {
            try {
                // Resolve a local handler only. This probe never goes to the network.
                Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"))
                        .addCategory(Intent.CATEGORY_BROWSABLE);
                ResolveInfo resolved = activity.getPackageManager().resolveActivity(
                        probe, PackageManager.MATCH_DEFAULT_ONLY);
                if (resolved != null && resolved.activityInfo != null) {
                    String pkg = resolved.activityInfo.packageName;
                    if (pkg != null && !"android".equals(pkg) && !pkg.endsWith(".intentresolver")
                            && !pkg.equals(activity.getPackageName())) return pkg;
                }
            } catch (RuntimeException ignored) {}
            return null;
        }

        private void launchBrowser(Activity activity, Intent launch) {
            String browser = browserPackage(activity);
            if (browser != null) launch.setPackage(browser);
            try {
                activity.startActivity(launch);
            } catch (RuntimeException firstFailure) {
                if (launch.getPackage() != null) {
                    try {
                        activity.startActivity(launch.setPackage(null));
                        return;
                    } catch (RuntimeException ignored) {
                        // Report a failure only after trying Android's ordinary URL dispatcher.
                    }
                }
                Toast.makeText(activity, "无法打开网页，请检查默认浏览器", Toast.LENGTH_SHORT).show();
            }
        }

        private void refresh(CharSequence input) {
            if (stack == null || bar == null || field == null) return;
            String raw = input == null ? "" : input.toString();
            String query = raw.trim();
            boolean blank = query.isEmpty();
            boolean isUrl = Actions.webUrl(query) != null;
            Activity activity = ownerActivity();
            boolean browserEnabled = ready(activity) && ActionSettings.browserEnabled(activity);
            boolean translateEnabled = ready(activity) && ActionSettings.translationEnabled(activity);
            boolean showOpen = browserEnabled && isUrl;
            boolean showSearch = browserEnabled && !isUrl;
            boolean showTranslate = translateEnabled && !isUrl;
            boolean showRedNote = ready(activity) && ActionSettings.redNoteEnabled(activity)
                    && (blank || RedNoteAction.target(query) != null);
            if (showOpen || showSearch || showTranslate) refreshLabels();
            open.setVisibility(showOpen ? View.VISIBLE : View.GONE);
            search.setVisibility(showSearch ? View.VISIBLE : View.GONE);
            redNote.setVisibility(showRedNote ? View.VISIBLE : View.GONE);
            translate.setVisibility(showTranslate ? View.VISIBLE : View.GONE);
            boolean showBrowser = showOpen || showSearch;
            redNoteDivider.setVisibility(showBrowser && showRedNote ? View.VISIBLE : View.GONE);
            textDivider.setVisibility((showBrowser || showRedNote) && showTranslate ? View.VISIBLE : View.GONE);
            settingsDivider.setVisibility(showBrowser || showRedNote || showTranslate ? View.VISIBLE : View.GONE);
            updateFallbackPosition();
            stack.setVisibility(View.VISIBLE);
            if (amapCard != null) amapCard.update(isUrl ? null : raw);
            queueDictionary(raw, blank || isUrl);
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh(s); }
        @Override public void afterTextChanged(Editable s) {}
    }
}
