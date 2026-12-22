package io.jieh.searchactions;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.view.animation.Animation;
import android.view.animation.AlphaAnimation;
import android.view.animation.LinearInterpolator;
import android.view.animation.Transformation;
import android.content.Context;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.Layout;
import android.text.method.PasswordTransformationMethod;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.ArrayDeque;
import java.util.WeakHashMap;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Host-local, reversible conveniences for the verified native search home. */
public final class SearchNavigation {
    private static final String PACKAGE = "com.heytap.quicksearchbox";
    private static final String HOME_CLASS = PACKAGE + ".ui.activity.SearchHomeActivity";
    private static final int MAX_SAVED_QUERY = 1024;
    private static final int MAX_VIEW_NODES = 300;
    private static final WeakHashMap<Activity, Session> SESSIONS = new WeakHashMap<>();
    private static boolean installed;
    private static boolean loggedFirstDispatch;
    private static boolean loggedMissingSession;
    // Main-thread only. Neither of these values is written to disk or logged.
    private static String pendingQuery;
    private static WeakReference<Activity> previousOwner = new WeakReference<>(null);

    private SearchNavigation() {}

    public static synchronized void install(ClassLoader loader) throws ReflectiveOperationException {
        if (installed) return;
        Class<?> home = Class.forName(HOME_CLASS, false, loader);
        if (!Activity.class.isAssignableFrom(home)) return;
        Method dispatch = home.getMethod("dispatchTouchEvent", MotionEvent.class);
        // If inherited, Xposed hooks that declaration in this host process;
        // the exact class and verified bound search field are gated on every call.
        XposedBridge.hookMethod(dispatch, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof Activity) || Looper.myLooper() != Looper.getMainLooper()) return;
                Activity activity = (Activity) param.thisObject;
                if (!correct(activity)) return;
                if (!(param.args[0] instanceof MotionEvent)) return;
                MotionEvent event = (MotionEvent) param.args[0];
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !loggedFirstDispatch) {
                    loggedFirstDispatch = true;
                    SearchHook.log("[空白退出] 已收到原生触摸");
                }
                Session session = SESSIONS.get(activity);
                if (session == null) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !loggedMissingSession) {
                        loggedMissingSession = true;
                        SearchHook.log("[空白退出] 尚未绑定搜索输入框");
                    }
                    return;
                }
                try {
                    // Test the original window geometry before the native dispatch can move the IME.
                    if (session.touch(activity, (MotionEvent) param.args[0]))
                        param.setObjectExtra("searchActionsConfirmedBlank", Boolean.TRUE);
                } catch (RuntimeException ignored) { session.gesture.reset(); }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !Boolean.TRUE.equals(param.getObjectExtra("searchActionsConfirmedBlank"))) return;
                Activity activity = (Activity) param.thisObject;
                Session session = SESSIONS.get(activity);
                if (session != null) session.finishAfterNativeDispatch(activity);
            }
        });
        installed = true;
        SearchHook.log("[空白退出] 触摸入口已挂接：" + dispatch.getDeclaringClass().getSimpleName());
    }

    public static void bind(Activity activity, ViewGroup root, EditText field) {
        if (!correct(activity) || root == null || field == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> bind(activity, root, field));
            return;
        }
        if (!usable(activity, root, field)) return;
        Session session = SESSIONS.get(activity);
        if (session == null) {
            session = new Session(activity);
            SESSIONS.put(activity, session);
        }
        session.bind(root, field);
    }

    public static void detach(Activity activity) {
        if (!correct(activity)) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> detach(activity));
            return;
        }
        Session session = SESSIONS.remove(activity);
        if (session != null) {
            if (session.ownFinish && activity.isFinishing())
                SearchHook.log("[空白退出] 搜索页面已结束");
            session.close();
        }
    }

    private static boolean correct(Activity a) {
        return a != null && HOME_CLASS.equals(a.getClass().getName()) && PACKAGE.equals(a.getPackageName());
    }

    private static boolean usable(Activity a, ViewGroup root, EditText field) {
        if (a.isFinishing() || a.isDestroyed() || !root.isShown() || !root.isAttachedToWindow()
                || !field.isShown() || !field.isEnabled() || !field.isAttachedToWindow()
                || field.getTransformationMethod() instanceof PasswordTransformationMethod
                || (field.getInputType() & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        int variation = field.getInputType() & InputType.TYPE_MASK_VARIATION;
        return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }

    private static final class Session {
        final WeakReference<Activity> owner;
        final Tap gesture = new Tap();
        private WeakReference<ViewGroup> rootRef = new WeakReference<>(null);
        private WeakReference<EditText> fieldRef = new WeakReference<>(null);
        private ViewTreeObserver observer;
        private final ViewTreeObserver.OnWindowFocusChangeListener windowFocus = focused -> {
            if (focused) scheduleFocus();
            else gesture.reset();
        };
        private final Runnable focusWork = this::focusOnce;
        private final Runnable confirmFinishWork = this::confirmFinish;
        private final Runnable spotlightFinishWork = this::finishSpotlight;
        private ViewGroup spotlightRoot;
        private Animation spotlightMotion;
        private boolean spotlightClosing;
        private long keyboardHideDeadline;
        private boolean openingDone;
        private boolean ownFinish;
        private boolean currentTapStarted;
        private String lastTapOutcome = "";

        private void reportTap(String outcome) {
            if (outcome.equals(lastTapOutcome)) return;
            lastTapOutcome = outcome;
            SearchHook.log("[空白退出] " + outcome);
        }

        Session(Activity owner) { this.owner = new WeakReference<>(owner); }

        void bind(ViewGroup root, EditText field) {
            if (rootRef.get() != root || fieldRef.get() != field) {
                ViewGroup old = rootRef.get();
                if (old != null) old.removeCallbacks(focusWork);
                focusQueued = false;
                gesture.reset();
                if (old != root && observer != null) {
                    if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(windowFocus);
                    observer = null;
                }
                rootRef = new WeakReference<>(root);
                fieldRef = new WeakReference<>(field);
            }
            if (!openingDone && (observer == null || !observer.isAlive())) {
                observer = root.getViewTreeObserver();
                if (observer.isAlive()) observer.addOnWindowFocusChangeListener(windowFocus);
            }
            if (root.hasWindowFocus()) scheduleFocus();
        }

        private void scheduleFocus() {
            if (openingDone || ownFinish) return;
            ViewGroup root = rootRef.get();
            if (root == null) return;
            // A bind may be called on each layout. Do not postpone an already queued focus.
            if (focusQueued) return;
            focusQueued = root.postDelayed(focusWork, 42);
        }
        private boolean focusQueued;
        private int focusAttempts;

        private void markOpeningDone() {
            openingDone = true;
            unwatch();
        }

        private void focusOnce() {
            focusQueued = false;
            Activity a = owner.get();
            ViewGroup root = rootRef.get();
            EditText field = fieldRef.get();
            if (openingDone || ownFinish || a == null || root == null || field == null
                    || !root.hasWindowFocus() || !usable(a, root, field)) return;
            try {
                if (!ActionSettings.reopenFocusEnabled(a)) {
                    markOpeningDone();
                    if (previousOwner.get() != a) forgetPending();
                    return;
                }
                View current = root.findFocus();
                if (current instanceof EditText && current != field) {
                    markOpeningDone();
                    if (previousOwner.get() != a) forgetPending();
                    return;
                }
                if (!field.hasFocus() && (!field.isFocusable() || !field.requestFocus())) {
                    if (++focusAttempts < 3) {
                        focusQueued = root.postDelayed(focusWork, 90L * focusAttempts);
                    }
                    if (!focusQueued) {
                        markOpeningDone();
                        if (previousOwner.get() != a) forgetPending();
                    }
                    return;
                }
                markOpeningDone();
                boolean fromOther = previousOwner.get() != a;
                String toRestore = fromOther ? pendingQuery : null;
                if (fromOther) forgetPending();
                if (toRestore != null && !toRestore.isEmpty() && field.length() == 0) {
                    field.setText(toRestore);
                }
                // Select the native contents once, even if the host restored its own query.
                if (field.length() > 0) field.selectAll();
                if (Build.VERSION.SDK_INT >= 30) {
                    WindowInsetsController insets = field.getWindowInsetsController();
                    if (insets != null) insets.show(WindowInsets.Type.ime());
                }
                InputMethodManager ime = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (ime != null) ime.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            } catch (RuntimeException ignored) {
                // Do not retry after a dialog or browser returns to the same Activity.
                markOpeningDone();
                if (previousOwner.get() != a) forgetPending();
            }
        }

        private void unwatch() {
            if (observer != null && observer.isAlive()) observer.removeOnWindowFocusChangeListener(windowFocus);
            observer = null;
        }

        void close() {
            clearSpotlight();
            ViewGroup root = rootRef.get();
            if (root != null) {
                root.removeCallbacks(focusWork);
                root.removeCallbacks(confirmFinishWork);
            }
            focusQueued = false;
            unwatch();
            gesture.reset();
            rootRef.clear();
            fieldRef.clear();
        }

        boolean touch(Activity a, MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN
                    || action == MotionEvent.ACTION_POINTER_UP || event.getPointerCount() != 1) {
                gesture.reset();
                currentTapStarted = false;
                return false;
            }
            if (ownFinish || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER
                    || !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) {
                gesture.reset();
                if (action == MotionEvent.ACTION_DOWN && !ownFinish) reportTap("系统未标记为手指触摸");
                return false;
            }
            ViewGroup root = rootRef.get();
            EditText field = fieldRef.get();
            if (root == null || field == null || !usable(a, root, field) || !root.hasWindowFocus()) {
                gesture.reset();
                if (action == MotionEvent.ACTION_DOWN) reportTap("搜索输入框不可用或窗口未获焦点");
                currentTapStarted = false;
                return false;
            }
            float x = event.getRawX(), y = event.getRawY();
            long time = event.getEventTime();
            int pointer = event.getPointerId(0);
            int slop = ViewConfiguration.get(a).getScaledTouchSlop();
            if (action == MotionEvent.ACTION_DOWN) {
                gesture.reset();
                currentTapStarted = false;
                if (event.getEdgeFlags() != 0) { reportTap("触摸系统边缘，保留原操作"); return false; }
                if (!ActionSettings.blankExitEnabled(a)) { reportTap("功能开关已关闭"); return false; }
                if (touchExploration(a)) { reportTap("触摸探索模式，保留辅助功能"); return false; }
                String reason = blankRejection(a, root, field, x, y);
                if (reason != null) { reportTap(reason); return false; }
                gesture.down(x, y, time, pointer);
                currentTapStarted = true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dx = x - event.getX(), dy = y - event.getY();
                for (int i = 0; i < event.getHistorySize(); i++) {
                    gesture.move(event.getHistoricalX(i) + dx, event.getHistoricalY(i) + dy, slop, pointer);
                }
                gesture.move(x, y, slop, pointer);
            } else if (action == MotionEvent.ACTION_UP) {
                int maxTime = Math.min(360, ViewConfiguration.getLongPressTimeout());
                boolean shortTap = gesture.up(x, y, time, slop, maxTime, pointer);
                boolean started = currentTapStarted;
                currentTapStarted = false;
                if (!shortTap) { if (started) reportTap("已识别为滑动或长按"); return false; }
                if (!ActionSettings.blankExitEnabled(a)) { reportTap("功能开关已关闭"); return false; }
                String reason = blankRejection(a, root, field, x, y);
                if (reason != null) { reportTap("抬手时：" + reason); return false; }
                reportTap("已确认搜索页空白");
                return true;
            }
            return false;
        }

        void finishAfterNativeDispatch(Activity a) {
            EditText field = fieldRef.get();
            ViewGroup root = rootRef.get();
            if (field == null || root == null || !root.hasWindowFocus()
                    || !ActionSettings.blankExitEnabled(a)) {
                reportTap("系统处理触摸后，搜索窗口已变更");
                return;
            }
            finish(a, field);
        }

        private void finish(Activity a, EditText field) {
            if (a.isFinishing() || a.isDestroyed() || ownFinish) return;
            ownFinish = true;
            forgetPending();
            if (ActionSettings.reopenFocusEnabled(a)) {
                int length = field.length();
                if (length > 0 && length <= MAX_SAVED_QUERY) {
                    pendingQuery = field.getText().toString();
                    previousOwner = new WeakReference<>(a);
                }
            }
            if (playSpotlight(a)) return;
            finishNative(a);
        }

        private boolean playSpotlight(Activity a) {
            ViewGroup root = rootRef.get();
            if (!ActionSettings.spotlightExitEnabled(a) || !ValueAnimator.areAnimatorsEnabled()
                    || root == null || !root.isAttachedToWindow() || !root.isShown()
                    || !root.hasWindowFocus() || root.getWidth() == 0 || root.getHeight() == 0) return false;
            Animation previous = root.getAnimation();
            if (previous != null && !previous.hasEnded()) return false;
            try {
                // Animate only the already-verified search content, not the
                // launcher, window, system bars, or hit geometry. The IME's
                // surface is animated separately by the system.
                final boolean imeOpen = exitKeyboardVisible(root);
                final int duration = SpotlightCurve.exitDuration(ActionSettings.spotlightDuration(a), imeOpen);
                Animation motion = new SpotlightExitAnimation(dp(root, 8));
                motion.setDuration(duration);
                motion.setInterpolator(new LinearInterpolator());
                motion.setFillAfter(true);
                motion.setAnimationListener(new Animation.AnimationListener() {
                    @Override public void onAnimationStart(Animation ignored) {}
                    @Override public void onAnimationRepeat(Animation ignored) {}
                    @Override public void onAnimationEnd(Animation ended) {
                        if (spotlightMotion == ended) root.post(spotlightFinishWork);
                    }
                });
                spotlightRoot = root;
                spotlightMotion = motion;
                spotlightClosing = false;
                if (!root.postDelayed(spotlightFinishWork, duration + 100)) {
                    clearSpotlight();
                    return false;
                }
                root.startAnimation(motion);
                if (imeOpen && requestAnimatedKeyboardHide(a, root))
                    keyboardHideDeadline = SystemClock.uptimeMillis() + Math.max(430, duration + 60);
                reportTap("播放 Spotlight 退出动画：" + duration + " ms");
                return true;
            } catch (RuntimeException ignored) {
                clearSpotlight();
                return false;
            }
        }

        private void finishSpotlight() {
            final ViewGroup root = spotlightRoot;
            final Activity a = owner.get();
            if (root == null || spotlightMotion == null || spotlightClosing) return;
            root.removeCallbacks(spotlightFinishWork);
            if (a == null || a.isFinishing() || a.isDestroyed()) {
                clearSpotlight();
                return;
            }
            if (!ownFinish || !correct(a) || rootRef.get() != root || !root.isAttachedToWindow()
                    || !root.hasWindowFocus() || !ActionSettings.blankExitEnabled(a)) {
                abandonFinish(a);
                return;
            }
            if (SpotlightCurve.waitForIme(keyboardHideDeadline, SystemClock.uptimeMillis(),
                    keyboardHideDeadline != 0 && exitKeyboardVisible(root))
                    && root.postDelayed(spotlightFinishWork, 16)) return;
            spotlightClosing = true;
            finishWithoutSecondTransition(a);
        }

        private static boolean exitKeyboardVisible(ViewGroup root) {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsets insets = root.getRootWindowInsets();
                return insets != null && insets.isVisible(WindowInsets.Type.ime());
            }
            View decor = root.getRootView();
            Rect frame = new Rect();
            int[] decorXY = new int[2];
            decor.getWindowVisibleDisplayFrame(frame);
            decor.getLocationOnScreen(decorXY);
            return frame.bottom > decorXY[1] && decorXY[1] + decor.getHeight()
                    - frame.bottom > dp(root, 90);
        }

        private static boolean requestAnimatedKeyboardHide(Activity a, ViewGroup root) {
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    WindowInsetsController controller = root.getWindowInsetsController();
                    if (controller != null) {
                        controller.hide(WindowInsets.Type.ime());
                        return true;
                    }
                } catch (RuntimeException ignored) { /* Fall back to the standard IME manager. */ }
            }
            try {
                InputMethodManager ime = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
                return ime != null && root.getWindowToken() != null
                        && ime.hideSoftInputFromWindow(root.getWindowToken(), 0);
            } catch (RuntimeException ignored) { return false; }
        }

        @SuppressWarnings("deprecation")
        private void finishWithoutSecondTransition(Activity a) {
            boolean configured = false;
            try {
                // Suppress only this closing handoff after the custom motion.
                // The stock path stays untouched if Spotlight is off or skipped.
                if (Build.VERSION.SDK_INT >= 34) {
                    a.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0);
                    configured = true;
                }
                a.finish();
                if (a.isFinishing()) {
                    if (!configured) a.overridePendingTransition(0, 0);
                    reportTap("Spotlight 收起结束，已请求无二次动画的退出");
                    return;
                }
            } catch (RuntimeException ignored) {
                if (a.isFinishing() || a.isDestroyed()) return;
            }
            if (configured) {
                try { a.clearOverrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE); }
                catch (RuntimeException ignored) {}
            }
            clearSpotlight();
            finishNative(a);
        }

        private void clearSpotlight() {
            final ViewGroup root = spotlightRoot;
            final Animation motion = spotlightMotion;
            spotlightRoot = null;
            spotlightMotion = null;
            keyboardHideDeadline = 0;
            if (root != null) {
                root.removeCallbacks(spotlightFinishWork);
                if (root.getAnimation() == motion) root.clearAnimation();
            }
        }

        private void finishNative(Activity a) {
            try {
                // The ColorOS Cancel control can reset the query rather than
                // finishing this Activity. Use the native window finish path.
                a.finishAfterTransition();
                reportTap("已请求搜索页面退出过渡");
                ViewGroup root = rootRef.get();
                if (root != null && !a.isFinishing()) root.postDelayed(confirmFinishWork, 650);
            } catch (RuntimeException ignored) {
                confirmFinish();
            }
        }

        private void confirmFinish() {
            Activity a = owner.get();
            ViewGroup root = rootRef.get();
            if (!ownFinish || !correct(a) || a.isFinishing() || a.isDestroyed()) return;
            if (root == null || !root.isAttachedToWindow() || !root.hasWindowFocus()
                    || !ActionSettings.blankExitEnabled(a)) {
                abandonFinish(a);
                return;
            }
            try {
                // If a transition was requested but did not finish, close only
                // this still-visible verified search Activity. Do not launch Home.
                a.finish();
                if (a.isFinishing()) reportTap("搜索页面正在结束");
                else abandonFinish(a);
            } catch (RuntimeException ignored) {
                abandonFinish(a);
            }
        }

        private void abandonFinish(Activity a) {
            clearSpotlight();
            if (previousOwner.get() == a) forgetPending();
            ownFinish = false;
        }
    }

    private static final class SpotlightExitAnimation extends AlphaAnimation {
        private final float lift;

        SpotlightExitAnimation(float lift) {
            super(1f, .16f);
            this.lift = lift;
        }

        @Override protected void applyTransformation(float time, Transformation out) {
            // A fixed-scale page avoids the false zoom against the still blurred
            // launcher. The system continues to animate its own keyboard surface.
            float elapsed = SpotlightCurve.unit(time);
            out.getMatrix().setTranslate(0f, -lift * SpotlightCurve.travel(elapsed));
            out.setAlpha(SpotlightCurve.opacity(elapsed));
        }

        @Override public boolean willChangeTransformationMatrix() { return true; }
        @Override public boolean willChangeBounds() { return true; }
    }

    static int durationForPreset(int preset) {
        return preset == 0 ? 170 : preset == 2 ? 380 : 280;
    }

    private static void forgetPending() {
        pendingQuery = null;
        previousOwner.clear();
    }

    private static boolean touchExploration(Activity a) {
        AccessibilityManager accessibility =
                (AccessibilityManager) a.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return accessibility != null && accessibility.isTouchExplorationEnabled();
    }

    private static String blankRejection(Activity a, ViewGroup root, EditText field, float x, float y) {
        Rect area = new Rect(), editor = new Rect(), window = new Rect();
        if (!visibleOnScreen(root, area) || !visibleOnScreen(field, editor)) return "窗口或输入框不可见";
        root.getWindowVisibleDisplayFrame(window);
        if (!area.intersect(window)) return "未识别到窗口可见区域";
        int edge = dp(root, 15);
        int footer = dp(root, 16);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = root.getRootWindowInsets();
            if (insets != null) {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                        | WindowInsets.Type.systemGestures() | WindowInsets.Type.displayCutout());
                Rect bounds = a.getWindowManager().getCurrentWindowMetrics().getBounds();
                area.left = Math.max(area.left + edge, bounds.left + safe.left);
                area.right = Math.min(area.right - edge, bounds.right - safe.right);
                area.top = Math.max(area.top + dp(root, 4), bounds.top + safe.top);
                area.bottom = Math.min(area.bottom - footer, bounds.bottom - safe.bottom);
            } else {
                area.left += edge;
                area.right -= edge;
                area.top += dp(root, 4);
                area.bottom -= footer;
            }
        } else {
            area.left += edge;
            area.right -= edge;
            area.top += dp(root, 4);
            area.bottom -= footer;
        }
        if (!inside(x, y, area.left, area.top, area.right, area.bottom))
            return "触点落在键盘、手势边缘或窗口之外";
        if (inEditorBand(y, editor.top, editor.bottom, dp(root, 5))) return "触点在原生搜索栏内";
        if (ActionUi.isModuleControlAt(a, x, y)) return "触点落在词卡或动作条上";

        View viewport = ActionUi.currentResultsViewport(a, field);
        if (!(viewport instanceof ViewGroup)) viewport = locateResultList(root, editor, area);
        if (viewport instanceof ViewGroup && viewport.isShown()) {
            Rect content = new Rect();
            // For points actually over the list, protect its real rows, cards,
            // and blank-looking regions inside clickable content. Do not require
            // the list to be at its end: a static gap can exist at any scroll position.
            if (visibleOnScreen(viewport, content)
                    && inside(x, y, content.left, content.top, content.right, content.bottom)) {
                if (!listIdle(viewport)) return "列表正在滚动或布局";
                ViewGroup results = (ViewGroup) viewport;
                if (results.getChildCount() > 150) return "结果层级过多，保留触摸";
                int[] remaining = {MAX_VIEW_NODES};
                for (int i = 0; i < results.getChildCount(); i++) {
                    String blocker = resultBlocker(results.getChildAt(i), content, x, y, remaining, 0);
                    if (blocker != null) return "触点在原生结果卡片或操作控件内：" + blocker;
                }
            }
        }
        // Also examine page areas above / beside / below the result viewport.
        // Without a verified viewport all native view groups remain protected
        // by the ordinary visual/interactive control check.
        return overlayBlocks(root, viewport, x, y, area.width(), area.height(), 0)
                ? "触点在原生内容或操作控件内" : null;
    }

    static boolean inEditorBand(float y, int top, int bottom, int gap) {
        return gap >= 0 && bottom > top && y >= top - gap && y < bottom + gap;
    }

    /**
     * A recycler row can be a transparent layout wrapper even when it is
     * small. Protect real cards and actionable targets at their full bounds,
     * but descend through plain wrappers to find the actual content.
     */
    private static String resultBlocker(View view, Rect viewport, float x, float y,
                                        int[] left, int depth) {
        if (view == null || !view.isShown() || view.getAlpha() <= .03f) return null;
        if (--left[0] < 0 || depth > 16) return "布局层级过深";
        Rect r = new Rect();
        if (!visibleOnScreen(view, r) || !r.intersect(viewport)) return null;
        boolean hit = inside(x, y, r.left, r.top, r.right, r.bottom);
        boolean container = view instanceof ViewGroup;
        boolean hasAction = view.isClickable() || view.hasOnClickListeners() || view.isLongClickable()
                || view.isContextClickable() || view.getTouchDelegate() != null
                || view.getContentDescription() != null || view instanceof AdapterView
                || view instanceof WebView || view instanceof SurfaceView || view instanceof TextureView;
        String id = viewName(view);
        String kind = view.getClass().getSimpleName();
        String cls = kind.toLowerCase(Locale.ROOT);
        boolean recognizedGroup = view instanceof android.widget.FrameLayout
                || view instanceof android.widget.LinearLayout
                || view instanceof android.widget.RelativeLayout || cls.contains("constraintlayout")
                || id.contains("result_container") || id.contains("result_content");
        boolean protectedTab = cls.contains("tab") || id.contains("tab");
        boolean protectedContent = protectedTab || cls.contains("card") || cls.contains("resultitem")
                || id.contains("card") || id.equals("result_item") || id.contains("search_bar");
        boolean transparent = hasNoPaint(view.getBackground()) && hasNoPaint(view.getForeground());
        if (container && canInspectChildren(recognizedGroup, hasAction || view.isFocusable(),
                transparent, protectedContent)) {
            ViewGroup group = (ViewGroup) view;
            if (!hit && group.getClipChildren()) return null;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                String blocker = resultBlocker(group.getChildAt(i), viewport, x, y, left, depth + 1);
                if (blocker != null) return blocker;
            }
            return null;
        }
        if (!hit) return null;
        // A passive title can have a match-parent layout width. In that
        // case its unpainted insets are not part of the displayed result.
        if (view instanceof TextView && !(view instanceof EditText)
                && canCheckTextInk(hasAction || view.isFocusable() || ((TextView) view).isTextSelectable(),
                    transparent, protectedTab || id.equals("result_item") || id.equals("result_card")
                    || id.contains("search_bar"), hasCompoundArt((TextView) view))
                && !textLineBlocks((TextView) view, x, y)) return null;
        if ((view.getClass() == View.class || view.getClass() == android.widget.Space.class)
                && transparent && !hasAction && !view.isFocusable() && !protectedContent) return null;
        return kind + (hasAction ? "（可操作）" : protectedContent ? "（卡片或标签）"
                : !transparent ? "（有背景）" : "（保留原触摸）");
    }

    static boolean canInspectChildren(boolean knownLayout, boolean actionable, boolean transparent,
                                      boolean protectedContent) {
        return knownLayout && !actionable && transparent && !protectedContent;
    }

    static boolean canCheckTextInk(boolean actionable, boolean transparent,
                                   boolean protectedTarget, boolean hasArt) {
        return !actionable && transparent && !protectedTarget && !hasArt;
    }

    private static boolean hasCompoundArt(TextView view) {
        for (Drawable d : view.getCompoundDrawables()) if (!hasNoPaint(d)) return true;
        for (Drawable d : view.getCompoundDrawablesRelative()) if (!hasNoPaint(d)) return true;
        return false;
    }

    private static boolean textLineBlocks(TextView view, float x, float y) {
        try {
            // This layout describes text lines including aligned/RTL text.
            // If it is unstable or we cannot map it, keep the native hit area.
            Layout layout = view.getLayout();
            if (layout == null || view.isLayoutRequested() || layout.getLineCount() > 128
                    || !view.getMatrix().isIdentity() || view.getScrollX() != 0 || view.getScrollY() != 0)
                return true;
            if (view.length() == 0) return !android.text.TextUtils.isEmpty(view.getHint());
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            float localX = x - location[0] - view.getCompoundPaddingLeft();
            float localY = y - location[1] - view.getTotalPaddingTop();
            int guard = dp(view, 6);
            for (int i = 0; i < layout.getLineCount(); i++) {
                if (layout.getLineEnd(i) == layout.getLineStart(i)) continue;
                if (inTextLine(localX, localY, layout.getLineLeft(i), layout.getLineTop(i),
                        layout.getLineRight(i), layout.getLineBottom(i), guard)) return true;
            }
            return false;
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    static boolean inTextLine(float x, float y, float left, int top, float right, int bottom, int guard) {
        return !Float.isFinite(left) || !Float.isFinite(right) || right < left || bottom < top
                || inside(x, y, (int) Math.floor(left) - guard, top - guard, (int) Math.ceil(right) + guard, bottom + guard);
    }

    private static boolean hasNoPaint(Drawable d) {
        return d == null || d.getAlpha() == 0
                || d.getClass() == ColorDrawable.class && Color.alpha(((ColorDrawable) d).getColor()) == 0;
    }

    static boolean trailingSpace(float y, int top, int lastBottom, int pageBottom, int gap, boolean occupied) {
        if (pageBottom <= top || gap < 0) return false;
        return y >= Math.max(top + gap, occupied ? lastBottom + gap : top + gap * 2)
                && y < pageBottom;
    }

    private static View locateResultList(ViewGroup root, Rect editor, Rect page) {
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        Rect hit = new Rect();
        View found = null;
        int budget = 170;
        while (!queue.isEmpty() && --budget >= 0) {
            View v = queue.removeFirst();
            if (!v.isShown()) continue;
            if (isVerticalResults(v)) {
                if (visibleOnScreen(v, hit) && hit.width() >= page.width() * .69f
                        && hit.height() >= dp(root, 70) && hit.top > editor.bottom) {
                    if (found != null && found != v) return null;
                    found = v;
                }
                continue;
            }
            if (v instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) v;
                for (int i = 0; i < parent.getChildCount() && queue.size() < 170; i++)
                    queue.add(parent.getChildAt(i));
            }
        }
        return budget < 0 ? null : found;
    }

    private static boolean isVerticalResults(View v) {
        if (!(v instanceof ViewGroup)) return false;
        if (v instanceof AdapterView) return v.getClass().getSimpleName().contains("List");
        for (Class<?> c = v.getClass(); c != null && c != View.class; c = c.getSuperclass()) {
            if (!c.getName().endsWith(".RecyclerView")) continue;
            try {
                Object manager = c.getMethod("getLayoutManager").invoke(v);
                return manager != null
                        && Boolean.TRUE.equals(manager.getClass().getMethod("canScrollVertically").invoke(manager))
                        && Boolean.FALSE.equals(manager.getClass().getMethod("canScrollHorizontally").invoke(manager));
            } catch (ReflectiveOperationException | RuntimeException ignored) { return false; }
        }
        String id = viewName(v);
        return v instanceof android.widget.ScrollView && id.contains("result");
    }

    private static boolean listIdle(View v) {
        try {
            Object state = v.getClass().getMethod("getScrollState").invoke(v);
            return !(state instanceof Integer) || ((Integer) state) == 0;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return !v.isInLayout() && !v.isLayoutRequested();
        }
    }

    private static boolean overlayBlocks(ViewGroup parent, View viewport, float x, float y,
                                         int pageWidth, int pageHeight, int depth) {
        if (depth > 20 || parent.getChildCount() > 150) return true;
        Rect hit = new Rect();
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View v = parent.getChildAt(i);
            if (v == null || v == viewport || !v.isShown() || v.getAlpha() <= .03f
                    || !visibleOnScreen(v, hit) || !inside(x, y, hit.left, hit.top, hit.right, hit.bottom)) continue;
            if (viewport != null && v instanceof ViewGroup && ancestorOf(v, viewport)) {
                if (overlayBlocks((ViewGroup) v, viewport, x, y, pageWidth, pageHeight, depth + 1)) return true;
                continue;
            }
            boolean pageSized = hit.width() >= pageWidth * .88f && hit.height() >= pageHeight * .88f;
            if (v instanceof ViewGroup && pageSized && !v.isLongClickable()) {
                if (overlayBlocks((ViewGroup) v, viewport, x, y, pageWidth, pageHeight, depth + 1)) return true;
                continue;
            }
            String id = viewName(v);
            if (pageSized && !v.isClickable() && !v.isFocusable()
                    && (v.getClass() == View.class || v instanceof ImageView
                         || id.contains("wallpaper") || id.contains("background"))) continue;
            if (blocks(v, null, x, y, new int[]{MAX_VIEW_NODES}, 0)) return true;
        }
        return false;
    }

    private static boolean ancestorOf(View test, View child) {
        for (android.view.ViewParent p = child.getParent(); p != null; p = p.getParent())
            if (p == test) return true;
        return false;
    }

    private static boolean blocks(View view, EditText search, float x, float y, int[] budget, int depth) {
        if (view == null || !view.isShown() || view.getAlpha() <= .03f) return false;
        if (--budget[0] < 0 || depth > 18) return true;
        Rect rect = new Rect();
        if (!visibleOnScreen(view, rect)) return false;
        if (!inside(x, y, rect.left, rect.top, rect.right, rect.bottom)) {
            if (view instanceof ViewGroup && !((ViewGroup) view).getClipChildren()) {
                ViewGroup group = (ViewGroup) view;
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    if (blocks(group.getChildAt(i), search, x, y, budget, depth + 1)) return true;
                }
            }
            return false;
        }
        if (view == search || view instanceof EditText || view instanceof TextView
                || view instanceof ImageView || view instanceof ProgressBar
                || view instanceof WebView || view instanceof SurfaceView || view instanceof TextureView) return true;

        String type = view.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        String id = viewName(view);
        if (type.contains("compose") || type.contains("tablayout") || type.contains("tabstrip")
                || type.contains("tabview") || type.contains("searchbar")
                || id.contains("tab_layout") || id.contains("tablayout") || id.contains("tab_strip")
                || id.contains("search_bar") || id.contains("searchbar")
                || type.contains("cardview") || type.contains("resultitem")
                || id.equals("result_card") || id.equals("result_item")) return true;

        boolean collection = view instanceof AdapterView || type.contains("recyclerview");
        if ((view.isClickable() || view.isLongClickable() || view.isFocusable()) && !collection) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            if (collection) {
                // Leave padding within a populated result card alone even if text isn't under the tap.
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    View item = group.getChildAt(i);
                    if (item != null && item.isShown() && visibleOnScreen(item, rect)
                            && inside(x, y, rect.left, rect.top, rect.right, rect.bottom)) return true;
                }
                return false;
            }
            // Descend only through visible, noninteractive containers under this point.
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                if (blocks(group.getChildAt(i), search, x, y, budget, depth + 1)) return true;
            }
        } else if (view.getClass() != View.class) {
            // Unknown custom-painted leaves may be chips, results or native controls.
            return true;
        }
        return false;
    }

    private static String viewName(View view) {
        if (view.getId() == View.NO_ID) return "";
        try { return view.getResources().getResourceEntryName(view.getId()).toLowerCase(Locale.ROOT); }
        catch (RuntimeException ignored) { return ""; }
    }

    private static boolean visibleOnScreen(View v, Rect r) {
        if (!v.getLocalVisibleRect(r)) return false;
        int[] position = new int[2];
        v.getLocationOnScreen(position);
        r.offset(position[0], position[1]);
        return !r.isEmpty();
    }

    private static int dp(View view, int n) {
        return Math.round(view.getResources().getDisplayMetrics().density * n);
    }

    static boolean inside(float x, float y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    static final class Tap {
        private boolean armed;
        private float x0, y0;
        private long downAt;
        private int pointerId;

        void down(float x, float y, long now, int pointer) {
            x0 = x; y0 = y; downAt = now; pointerId = pointer; armed = true;
        }

        void move(float x, float y, int slop, int pointer) {
            float dx = x - x0, dy = y - y0;
            if (pointer != pointerId || dx * dx + dy * dy > (float) slop * slop) reset();
        }

        boolean up(float x, float y, long now, int slop, int maxTime, int pointer) {
            move(x, y, slop, pointer);
            long duration = now - downAt;
            boolean close = armed && duration >= 0 && duration < maxTime;
            reset();
            return close;
        }

        void reset() { armed = false; }
    }
}
