package io.jieh.searchactions;

import android.app.Activity;
import android.app.Instrumentation;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class SearchHook implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private static final String HOST = "com.heytap.quicksearchbox";
    private static final AtomicBoolean ONCE = new AtomicBoolean();
    private static final Set<String> REPORTED = new HashSet<>();

    @Override public void initZygote(StartupParam startup) {
        if (startup != null) OfflineDictionary.setApkPath(startup.modulePath);
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!HOST.equals(p.packageName) || !ONCE.compareAndSet(false, true)) return;
        log("已进入全局搜索进程：" + p.processName);
        try {
            if (HOST.equals(p.processName)) TabFilter.install(p.classLoader);
        } catch (Throwable failure) {
            log("标签过滤未启用：" + failure.getClass().getSimpleName());
        }
        try {
            if (HOST.equals(p.processName)) SearchNavigation.install(p.classLoader);
        } catch (Throwable failure) {
            log("搜索进出快捷操作未启用：" + failure.getClass().getSimpleName());
        }
        try {
            XposedHelpers.findAndHookMethod(Instrumentation.class, "callActivityOnCreate",
                    Activity.class, android.os.Bundle.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Activity a = (Activity) param.args[0];
                    if (a != null && (HOST + ".ui.activity.SearchHomeActivity").equals(a.getClass().getName())) {
                        try { ActionUi.attach(a); } catch (Throwable failure) {
                            log("首绘定位未挂载：" + failure.getClass().getSimpleName());
                        }
                    }
                }
            });
            XposedHelpers.findAndHookMethod(Instrumentation.class, "callActivityOnResume", Activity.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Activity a = (Activity) param.args[0];
                    if (a == null || !HOST.equals(a.getPackageName())) return;
                    String activityName = a.getClass().getName();
                    boolean known = isKnownSearchActivity(a);
                    if (REPORTED.add(activityName)) log("页面：" + activityName + "；搜索页匹配=" + known);
                    if (!known) return;
                    try { TabFilter.bind(a); ActionUi.attach(a); }
                    catch (Throwable failure) { log("动作栏未挂载：" + failure.getClass().getSimpleName()); }
                }
            });
            XposedHelpers.findAndHookMethod(Activity.class, "onDestroy", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    Activity a = (Activity) param.thisObject;
                    if (!isKnownSearchActivity(a)) return;
                    try { SearchNavigation.detach(a); } catch (Throwable ignored) {}
                    try { ActionUi.detach(a); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable failure) {
            log("动作入口未启用：" + failure.getClass().getSimpleName());
        }
    }

    private static boolean isKnownSearchActivity(Activity a) {
        if (!HOST.equals(a.getPackageName())) return false;
        String n = a.getClass().getName();
        return n.startsWith(HOST + ".ui.activity.") &&
                (n.endsWith(".SearchHomeActivity") || n.endsWith(".SearchResultActivity")
                 || n.endsWith(".SearchActivity"));
    }

    static void log(String line) {
        XposedBridge.log("[原生搜索动作] " + line);
    }
}
