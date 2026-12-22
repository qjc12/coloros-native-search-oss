package io.jieh.searchactions;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Set;

/** Optional, reversible search-result tab presentation only. No component state changes. */
public final class TabFilter {
    private static final String PACKAGE = "com.heytap.quicksearchbox";
    private static final String FRAGMENT = PACKAGE + ".ui.fragment.SearchResultFragment";
    private static final String RESULT_FRAGMENT_PREFIX = PACKAGE + ".ui.fragment.resultFragment.";
    private static final String PREFS = "io.jieh.searchactions.tabs";
    private static final String KEY_ALL = "local_only";
    private static final String KEY_HIDDEN = "hidden_ids";
    private static volatile boolean installed;
    private static volatile boolean nativeApplied;
    private static final ThreadLocal<Boolean> IN_DIRECT = new ThreadLocal<>();
    private static volatile SharedPreferences prefs;
    private static volatile State state = new State(false, Collections.<String>emptySet());
    private static final String LABEL_KEY = "label:";
    private static final Set<String> KNOWN_LABELS = new LinkedHashSet<>(Arrays.asList(
            "本机", "本機", "综合", "綜合", "应用", "應用", "小红书", "小紅書", "百度", "bilibili"));
    private static final Map<Activity, LayoutTabFallback> LIVE = new WeakHashMap<>();
    private static final Set<String> LOGGED = new LinkedHashSet<>();
    private static volatile Map<String, String> observed = Collections.emptyMap();
    private static volatile Map<String, String> visibleTabs = Collections.emptyMap();

    private TabFilter() {}

    public static void bind(Activity activity) {
        if (!PACKAGE.equals(activity.getPackageName())) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> bind(activity));
            return;
        }
        if (prefs == null) {
            try {
                SharedPreferences loaded = activity.getApplicationContext()
                        .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                state = new State(loaded.getBoolean(KEY_ALL, false),
                        loaded.getStringSet(KEY_HIDDEN, Collections.<String>emptySet()));
                prefs = loaded;
            } catch (RuntimeException ignored) {
                logOnce("偏好未加载，保留原生标签");
            }
        }
        View root = activity.findViewById(android.R.id.content);
        if (root instanceof ViewGroup && !activity.isDestroyed() && !activity.isFinishing()) {
            LayoutTabFallback old = LIVE.get(activity);
            if (old == null || old.root != root) {
                if (old != null) old.close();
                old = new LayoutTabFallback((ViewGroup) root);
                LIVE.put(activity, old);
            }
            old.start();
        }
    }

    public static synchronized void install(ClassLoader host) {
        if (installed) return;
        XC_MethodHook.Unhook listHook = null;
        try {
            Class<?> collection = Class.forName("com.heytap.common.bean.TabItems", false, host);
            Class<?> item = Class.forName("com.heytap.common.bean.TabItem", false, host);
            Class<?> stockTab = Class.forName("com.heytap.common.constants.Tab", false, host);
            Field localMember = stockTab.getField("LOCAL");
            Object local = localMember.get(null);
            Object localValue = stockTab.getMethod("getTabId").invoke(local);
            if (!(localValue instanceof String) || ((String) localValue).isEmpty()) {
                logOnce("原生数据模型没有可识别的本机标签");
                return;
            }
            final String localId = (String) localValue;
            final Method getItems = collection.getMethod("getTabItems");
            final Method getId = item.getMethod("getTabId");
            if (!List.class.isAssignableFrom(getItems.getReturnType())
                    || !getItems.getReturnType().isAssignableFrom(ArrayList.class)
                    || getId.getReturnType() != String.class) {
                logOnce("原生数据模型的方法签名未匹配");
                return;
            }
            // An unverified/default getter must not prevent observation or the view fallback.
            final Method getDefault = optionalMethod(collection, "getDefaultTabId");
            final boolean pairedDefault = getDefault != null && getDefault.getReturnType() == String.class;
            final Method getLabel = findLabel(item);
            Method setItems = collection.getMethod("setTabItems", List.class);
            Method setDefault = collection.getMethod("setDefaultTabId", String.class);
            int directHooks = installNativeBinder(host, collection, item, getItems, getId, getLabel,
                    getDefault, setItems, setDefault, localId);
            logOnce("直接标签绑定候选数=" + directHooks);

            listHook = XposedBridge.hookMethod(getItems, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || Boolean.TRUE.equals(IN_DIRECT.get()) || !inResultTabBinder()) return;
                    try {
                        Filter result = filter(p.getResult(), item, getId, getLabel, localId);
                        if (result != null && result.changed && pairedDefault) {
                            p.setResult(result.kept);
                            nativeApplied = true;
                            logOnce("原生数据模型已过滤标签");
                        }
                    } catch (Throwable ignored) {
                        logOnce("原生数据模型数据不匹配，保留原列表");
                    }
                }
            });
            if (pairedDefault) XposedBridge.hookMethod(getDefault, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    State current = state;
                    if (p.hasThrowable() || Boolean.TRUE.equals(IN_DIRECT.get()) || (!current.onlyLocal && current.hidden.isEmpty())
                            || !inResultTabBinder()) return;
                    try {
                        Object raw = XposedBridge.invokeOriginalMethod(getItems, p.thisObject, new Object[0]);
                        Filter result = filter(raw, item, getId, getLabel, localId);
                        if (result != null && result.changed
                                && (p.getResult() instanceof String || current.onlyLocal)
                                && !result.keptIds.contains(p.getResult())) p.setResult(localId);
                    } catch (Throwable ignored) {
                        // Leave stock default unchanged.
                    }
                }
            });
            installed = true;
            logOnce(pairedDefault ? "已挂接原生标签模型，等待实际数据"
                    : "原生默认标签读取方法不同，仅尝试直接绑定");
        } catch (Throwable missing) {
            if (listHook != null) {
                try { listHook.unhook(); } catch (Throwable ignoredToo) {}
            }
            logOnce("原生标签模型未匹配：" + missing.getClass().getSimpleName());
        }
    }

    /** Match only real fragment instance methods accepting the documented native DTO
     * directly, or the host's two-argument resource form with a unique DTO getter. */
    private static int installNativeBinder(ClassLoader host, Class<?> dto, Class<?> item,
            Method getItems, Method getId, Method getLabel, Method getDefault,
            Method setItems, Method setDefault, String localId) {
        Class<?> fragment;
        try {
            fragment = Class.forName(FRAGMENT, false, host);
        } catch (Throwable ignored) {
            return 0;
        }
        int hooked = 0;
        for (Method method : fragment.getDeclaredMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())
                    || method.isBridge() || method.getReturnType() != void.class) continue;
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length < 1 || parameters.length > 2) continue;
            int shapeIndex = -1;
            Method shapeGetter = null;
            for (int i = 0; i < parameters.length; i++) {
                Class<?> type = parameters[i];
                Method possible = null;
                if (type != dto) {
                    if (parameters.length != 2 || !type.getName().startsWith("com.heytap.")) continue;
                    try {
                        for (Method m : type.getMethods()) {
                            if (m.getReturnType() != dto || m.getParameterCount() != 0
                                    || Modifier.isStatic(m.getModifiers())) continue;
                            if (possible != null) { possible = null; break; }
                            possible = m;
                        }
                    } catch (Throwable ignored) { possible = null; }
                    if (possible == null) continue;
                }
                if (shapeIndex != -1) { shapeIndex = -1; break; }
                shapeIndex = i;
                shapeGetter = possible;
            }
            if (shapeIndex == -1) continue;
            final int index = shapeIndex;
            final Method getter = shapeGetter;
            try {
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (Boolean.TRUE.equals(IN_DIRECT.get())) return;
                        State current = state;
                        Object instance = null;
                        Object original = null;
                        Object originalDefault = null;
                        boolean modified = false;
                        IN_DIRECT.set(true);
                        try {
                            Object value = p.args[index];
                            if (value == null) return;
                            instance = getter == null ? value : getter.invoke(value);
                            if (!dto.isInstance(instance)) return;
                            original = getItems.invoke(instance);
                            Filter result = filter(original, item, getId, getLabel, localId);
                            if (result == null || !result.changed
                                    || (!current.onlyLocal && current.hidden.isEmpty())) return;
                            if (getDefault != null) originalDefault = getDefault.invoke(instance);
                            setItems.invoke(instance, result.kept);
                            modified = true;
                            if (!result.keptIds.contains(originalDefault)) setDefault.invoke(instance, localId);
                            nativeApplied = true;
                            logOnce("已在原生绑定前过滤标签数据");
                        } catch (Throwable ignored) {
                            if (modified) try {
                                setItems.invoke(instance, original);
                                if (getDefault != null) setDefault.invoke(instance, originalDefault);
                            } catch (Throwable repairIgnored) {}
                            logOnce("原生绑定参数不匹配，保留原列表");
                        } finally { IN_DIRECT.remove(); }
                    }
                });
                hooked++;
            } catch (Throwable ignored) {}
        }
        return hooked;
    }

    private static Method optionalMethod(Class<?> type, String name) {
        try { return type.getMethod(name); }
        catch (NoSuchMethodException ignored) { return null; }
    }

    private static boolean inResultTabBinder() {
        for (StackTraceElement entry : Thread.currentThread().getStackTrace()) {
            String n = entry.getClassName();
            if (n.equals(FRAGMENT) || n.startsWith(FRAGMENT + "$")
                    || n.startsWith(RESULT_FRAGMENT_PREFIX)
                    || n.startsWith(PACKAGE + ".ui.fragment.") && n.contains("SearchResult")
                    || n.equals(PACKAGE + ".ui.activity.SearchHomeActivity")
                    || n.equals(PACKAGE + ".ui.activity.SearchResultActivity")) return true;
        }
        return false;
    }

    private static Method findLabel(Class<?> item) {
        for (String name : new String[]{"getTabName", "getTabTitle", "getTitle", "getName"}) {
            try {
                Method m = item.getMethod(name);
                if (CharSequence.class.isAssignableFrom(m.getReturnType())) return m;
            } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }

    private static Filter filter(Object value, Class<?> item, Method getId, Method getLabel,
                                 String localId) throws Exception {
        if (!(value instanceof List)) return null;
        List<?> originals = (List<?>) value;
        if (originals.isEmpty() || originals.size() > 40) return null;
        Set<String> allIds = new LinkedHashSet<>();
        Map<String, String> labels = new LinkedHashMap<>();
        List<Object> kept = new ArrayList<>();
        Set<String> keptIds = new LinkedHashSet<>();
        State current = state;
        for (Object stockItem : originals) {
            if (!item.isInstance(stockItem)) return null;
            Object rawId = getId.invoke(stockItem);
            if (!(rawId instanceof String) || ((String) rawId).isEmpty()) return null;
            String id = (String) rawId;
            if (!allIds.add(id)) return null;
            String label = id;
            if (!localId.equals(id)) {
                if (getLabel != null) {
                    Object rawLabel = getLabel.invoke(stockItem);
                    if (rawLabel instanceof CharSequence && rawLabel.toString().trim().length() > 0)
                        label = rawLabel.toString().trim();
                }
                labels.put(id, label);
            }
            if (keep(id, localId, current.onlyLocal, current.hidden)
                    && (localId.equals(id) || !current.hidden.contains(labelKey(label)))) {
                kept.add(stockItem);
                keptIds.add(id);
            }
        }
        if (!allIds.contains(localId) || !keptIds.contains(localId)) return null;
        if (!labels.isEmpty()) observed = Collections.unmodifiableMap(labels);
        return new Filter(kept, keptIds, kept.size() < originals.size());
    }

    static boolean keep(String id, String localId, boolean onlyLocal, Set<String> hidden) {
        return localId.equals(id) || (!onlyLocal && !hidden.contains(id));
    }

    public static void configure(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()
                || !PACKAGE.equals(activity.getPackageName())) return;
        bind(activity);
        final SharedPreferences store = prefs;
        if (store == null) return;
        final Map<String, String> model = observed;
        final Map<String, String> shown = new LinkedHashMap<>(visibleTabs);
        Set<String> names = new LinkedHashSet<>();
        for (String label : shown.values()) names.add(labelKey(label));
        for (Map.Entry<String, String> option : model.entrySet()) {
            if (names.add(labelKey(option.getValue()))) shown.put(option.getKey(), option.getValue());
        }
        final State before = state;
        final List<String> keys = new ArrayList<>(shown.keySet());
        final String[] labels = new String[keys.size() + 1];
        final boolean[] choices = new boolean[labels.length];
        labels[0] = "只保留「本机」";
        choices[0] = before.onlyLocal;
        for (int i = 0; i < keys.size(); i++) {
            labels[i + 1] = "隐藏：" + shown.get(keys.get(i));
            choices[i + 1] = before.hidden.contains(keys.get(i));
        }
        String title = shown.isEmpty()
                ? "标签设置（尚未识别到可过滤标签）" : "隐藏原生搜索标签";
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMultiChoiceItems(labels, choices, (dialog, which, checked) -> choices[which] = checked)
                .setPositiveButton("保存", (dialog, button) -> {
                    Set<String> chosen = new LinkedHashSet<>(before.hidden);
                    chosen.removeAll(keys);
                    for (int i = 0; i < keys.size(); i++) if (choices[i + 1]) chosen.add(keys.get(i));
                    save(store, choices[0], chosen);
                    toast(activity, "已保存，退出搜索后重新下拉");
                })
                .setNeutralButton("恢复全部", (dialog, which) -> {
                    save(store, false, Collections.<String>emptySet());
                    toast(activity, "已恢复，退出搜索后重新下拉");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void save(SharedPreferences p, boolean local, Set<String> hidden) {
        State next = new State(local, hidden);
        p.edit().putBoolean(KEY_ALL, local).putStringSet(KEY_HIDDEN, next.hidden).apply();
        state = next;
        for (LayoutTabFallback fallback : LIVE.values()) fallback.request();
    }

    static String labelKey(String label) {
        return LABEL_KEY + label.trim().toLowerCase(Locale.ROOT);
    }

    private static void logOnce(String tag) {
        synchronized (LOGGED) {
            if (LOGGED.add(tag)) {
                try { SearchHook.log("标签：" + tag); } catch (Throwable ignored) {}
            }
        }
    }

    private static void toast(Activity activity, String label) {
        Toast.makeText(activity, label, Toast.LENGTH_SHORT).show();
    }

    /** Visually hide only verified native sibling tab views; never remove pager pages. */
    private static final class LayoutTabFallback implements ViewTreeObserver.OnGlobalLayoutListener,
            View.OnAttachStateChangeListener {
        final ViewGroup root;
        private final Map<View, Integer> hidden = new WeakHashMap<>();
        private final Runnable scan = () -> {
            pending = false;
            try { update(); }
            catch (RuntimeException ignored) {
                restoreAll();
                logOnce("界面兼容检查失败，已恢复被隐藏的标签");
            }
        };
        private WeakReference<View> requestedLocal = new WeakReference<>(null);
        private State lastState;
        private ViewTreeObserver observer;
        private boolean pending;
        private boolean started;

        LayoutTabFallback(ViewGroup root) { this.root = root; }

        void start() {
            if (!started) {
                started = true;
                root.addOnAttachStateChangeListener(this);
                if (root.isAttachedToWindow()) watch();
            }
            request();
        }

        private void watch() {
            if (observer != null && observer.isAlive()) return;
            observer = root.getViewTreeObserver();
            observer.addOnGlobalLayoutListener(this);
        }

        @Override public void onViewAttachedToWindow(View v) { watch(); request(); }
        @Override public void onViewDetachedFromWindow(View v) {
            unwatch();
            restoreAll();
            requestedLocal.clear();
        }

        @Override public void onGlobalLayout() { request(); }

        void request() {
            if (!root.isAttachedToWindow() || pending) return;
            pending = true;
            root.postDelayed(scan, 110);
        }

        private void unwatch() {
            if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
            observer = null;
            root.removeCallbacks(scan);
            pending = false;
        }

        void close() {
            root.removeOnAttachStateChangeListener(this);
            unwatch();
            restoreAll();
            started = false;
        }

        private void restore(View view) {
            Integer visibility = hidden.remove(view);
            if (visibility != null && view.getVisibility() == View.GONE) view.setVisibility(visibility);
        }

        private void restoreAll() {
            for (View view : new ArrayList<>(hidden.keySet())) if (view != null) restore(view);
        }

        private void update() {
            State current = state;
            if (current != lastState) {
                restoreAll();
                lastState = current;
                requestedLocal.clear();
            }
            Strip strip = findStrip(root, hidden.keySet());
            if (strip == null) {
                if (!hidden.isEmpty()) restoreAll();
                return;
            }
            Map<String, String> list = new LinkedHashMap<>();
            TabView local = null;
            for (TabView tab : strip.tabs) {
                if (isLocal(tab.label)) local = tab;
                else list.put(labelKey(tab.label), tab.label);
            }
            if (local == null) return;
            if (!list.isEmpty()) visibleTabs = Collections.unmodifiableMap(list);
            logOnce("已识别原生可见标签栏");
            // The strip is only a source for the settings list. Never hide child views:
            // the stock pager and indicator would retain the associated pages.
            if ((current.onlyLocal || !current.hidden.isEmpty()) && !nativeApplied)
                logOnce("已检测到原生标签栏，等待系统标签列表可过滤");

        }
    }

    private static boolean shouldHide(TabView tab, State current) {
        if (isLocal(tab.label)) return false;
        String key = labelKey(tab.label);
        if (current.onlyLocal || current.hidden.contains(key)) return true;
        for (Map.Entry<String,String> entry : observed.entrySet())
            if (key.equals(labelKey(entry.getValue())) && current.hidden.contains(entry.getKey())) return true;
        return false;
    }

    static boolean isLocal(String title) {
        return "本机".equals(title) || "本機".equals(title);
    }

    private static Strip findStrip(ViewGroup root, Set<View> hidden) {
        // Look only near the recognized search input in the top portion of the host page.
        ArrayDeque<View> queue = new ArrayDeque<>();
        List<ViewGroup> groups = new ArrayList<>();
        List<Rect> search = new ArrayList<>();
        queue.add(root);
        Rect rootBounds = new Rect();
        if (!root.getGlobalVisibleRect(rootBounds)) return null;
        int visited = 0;
        while (!queue.isEmpty() && visited++ < 210) {
            View v = queue.remove();
            if (!v.isAttachedToWindow() || !v.isShown() || v.getVisibility() != View.VISIBLE) continue;
            Rect bounds = new Rect();
            if (!v.getGlobalVisibleRect(bounds) || bounds.top > rootBounds.top + dp(root, 230)) continue;
            if (v instanceof EditText && isSearchField((EditText) v)) search.add(bounds);
            if (v instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) v;
                if (group.getChildCount() >= 3 && group.getChildCount() <= 12) groups.add(group);
                for (int i = 0; i < group.getChildCount() && i < 40; i++) queue.add(group.getChildAt(i));
            }
        }
        Strip candidate = null;
        for (ViewGroup group : groups) {
            Rect line = new Rect();
            boolean hasOwnHidden = false;
            for (int j = 0; j < group.getChildCount(); j++) {
                if (hidden.contains(group.getChildAt(j))) { hasOwnHidden = true; break; }
            }
            if (!group.getGlobalVisibleRect(line)
                    || (!hasOwnHidden && line.width() < rootBounds.width() * 0.55f)
                    || line.height() < dp(root, 18) || line.height() > dp(root, 75)) continue;
            boolean underField = false;
            for (Rect field : search) {
                int gap = line.top - field.bottom;
                if (gap >= -dp(root, 6) && gap <= dp(root, 44)) { underField = true; break; }
            }
            if (!underField) continue;
            Strip possible = readStrip(group, hidden, line);
            if (possible == null) continue;
            if (candidate != null) return null; // Ambiguous, no modifications.
            candidate = possible;
        }
        return candidate;
    }

    private static boolean isSearchField(EditText v) {
        if ((v.getInputType() & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        if ((v.getImeOptions() & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH) return true;
        if (v.getId() != View.NO_ID) {
            try {
                String id = v.getResources().getResourceEntryName(v.getId()).toLowerCase(Locale.ROOT);
                if (id.contains("search") || id.contains("query")) return true;
            } catch (RuntimeException ignored) {}
        }
        CharSequence hint = v.getHint();
        return hint != null && (hint.toString().contains("搜索") || hint.toString().contains("搜尋"));
    }

    private static Strip readStrip(ViewGroup group, Set<View> hidden, Rect stripBounds) {
        List<TabView> list = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        int lastX = Integer.MIN_VALUE, visibleCount = 0;
        boolean local = false, aggregate = false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            boolean wasHidden = hidden.contains(child);
            if (child.getVisibility() != View.VISIBLE && !wasHidden) continue;
            TextView label = singleKnownLabel(child);
            if (label == null) return null;
            String title = label.getText().toString().trim();
            if (!names.add(labelKey(title))) return null;
            if (isLocal(title)) local = true;
            if ("综合".equals(title) || "綜合".equals(title)) aggregate = true;
            if (!wasHidden) {
                Rect area = new Rect();
                if (child.getGlobalVisibleRect(area)) {
                    if (area.centerX() <= lastX || Math.abs(area.centerY() - stripBounds.centerY())
                            > dp(group, 22)) return null;
                    lastX = area.centerX();
                    visibleCount++;
                }
            }
            list.add(new TabView(child, label, title, i));
        }
        if (!local || !aggregate || list.size() < 3 || visibleCount < 1) return null;
        return new Strip(group, list);
    }

    private static TextView singleKnownLabel(View child) {
        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(child);
        TextView found = null;
        int scanned = 0;
        while (!pending.isEmpty() && scanned++ < 14) {
            View v = pending.remove();
            if (v != child && v.getVisibility() != View.VISIBLE) continue;
            if (v instanceof TextView) {
                if (v instanceof EditText) return null;
                TextView text = (TextView) v;
                if (text.getText().length() > 0) {
                    String value = text.getText().toString().trim();
                    boolean known = false;
                    for (String next : KNOWN_LABELS)
                        if (next.equalsIgnoreCase(value)) { known = true; break; }
                    if (!known || found != null) return null;
                    found = text;
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                if (g.getChildCount() > 7) return null;
                for (int i = 0; i < g.getChildCount(); i++) pending.add(g.getChildAt(i));
            }
        }
        return pending.isEmpty() ? found : null;
    }

    private static int dp(View view, int value) {
        return Math.round(view.getResources().getDisplayMetrics().density * value);
    }

    private static final class Strip {
        final ViewGroup container;
        final List<TabView> tabs;
        Strip(ViewGroup container, List<TabView> tabs) { this.container = container; this.tabs = tabs; }

        TabView selected() {
            TabView selected = null;
            for (TabView tab : tabs) if (tab.selected()) {
                if (selected != null) { selected = null; break; }
                selected = tab;
            }
            if (selected != null) return selected;
            // Material-style tab strips often expose this read-only selection method.
            View at = container;
            for (int i = 0; i < 3 && at != null; i++) {
                if (at.getClass().getSimpleName().toLowerCase(Locale.ROOT).contains("tab")) {
                    Method m = optionalMethod(at.getClass(), "getSelectedTabPosition");
                    if (m != null && m.getReturnType() == Integer.TYPE) {
                        try {
                            int index = (Integer) m.invoke(at);
                            for (TabView tab : tabs) if (tab.index == index) return tab;
                        } catch (ReflectiveOperationException | RuntimeException ignored) {}
                    }
                }
                at = at.getParent() instanceof View ? (View) at.getParent() : null;
            }
            return null;
        }
    }

    private static final class TabView {
        final View child;
        final TextView text;
        final String label;
        final int index;
        TabView(View child, TextView text, String label, int index) {
            this.child = child; this.text = text; this.label = label; this.index = index;
        }
        View clickableView() {
            View v = text;
            while (v != null) {
                if (v.getVisibility() == View.VISIBLE && v.isEnabled() && v.isClickable()) return v;
                if (v == child) break;
                v = v.getParent() instanceof View ? (View) v.getParent() : null;
            }
            return null;
        }
        boolean selected() {
            if (child.isSelected() || text.isSelected()) return true;
            View click = clickableView();
            if (click == null) return false;
            if (click.isSelected()) return true;
            AccessibilityNodeInfo node = null;
            try {
                node = click.createAccessibilityNodeInfo();
                return node != null && (node.isSelected() || node.isCheckable() && node.isChecked());
            } catch (RuntimeException ignored) {
                return false;
            } finally {
                if (node != null) node.recycle();
            }
        }
    }

    private static final class State {
        final boolean onlyLocal;
        final Set<String> hidden;
        State(boolean local, Set<String> hidden) {
            onlyLocal = local;
            this.hidden = hidden == null ? Collections.<String>emptySet()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(hidden));
        }
    }

    private static final class Filter {
        final List<Object> kept;
        final Set<String> keptIds;
        final boolean changed;
        Filter(List<Object> kept, Set<String> keptIds, boolean changed) {
            this.kept = kept;
            this.keptIds = keptIds;
            this.changed = changed;
        }
    }
}
