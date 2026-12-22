package io.jieh.searchactions;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

final class ActionSettings {
    private static final String HOST = "com.heytap.quicksearchbox";
    private static final String PREFS = "io.jieh.searchactions.actionsettings";
    static final String DEFAULT_SEARCH = "https://www.bing.com/search?q={query}";
    static final String DEFAULT_TRANSLATE =
            "https://translate.google.com/?sl=auto&tl=zh-CN&text={query}&op=translate";

    private ActionSettings() {}

    static void show(Activity activity) {
        if (!ready(activity)) return;
        new AlertDialog.Builder(activity)
            .setTitle("原生搜索动作")
            .setItems(new String[]{"动作按钮显示", "搜索与翻译接口", "隐藏原生标签", "离线词典",
                    "进入与退出", "退出动画速度", "高德地图卡片"}, (dialog, which) -> {
                if (which == 0) buttonDialog(activity);
                else if (which == 1) editor(activity);
                else if (which == 2) TabFilter.configure(activity);
                else if (which == 3) dictionaryDialog(activity);
                else if (which == 4) navigationDialog(activity);
                else if (which == 5) spotlightSpeedDialog(activity);
                else if (which == 6) amapDialog(activity);
            })
            .setNegativeButton("取消", null)
            .show();
    }

    static boolean mapTapEnabled(Context context) { return mapEnabled(context); }

    private static boolean mapEnabled(Context context) {
        try {
            return context != null && HOST.equals(context.getPackageName())
                    && context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .getBoolean("amap_tap", false);
        } catch (RuntimeException ignored) { return false; }
    }

    private static void amapDialog(Activity activity) {
        if (!ready(activity)) return;
        final boolean[] selected = {mapTapEnabled(activity)};
        AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("高德地图卡片")
            .setMultiChoiceItems(new String[]{"显示高德地图卡片"}, selected,
                    (box, which, checked) -> preferences(activity).edit()
                            .putBoolean("amap_tap", checked).remove("amap_prefix").apply())
            .setPositiveButton("完成", null)
            .create();
        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xff0857b5));
        dialog.show();
    }

    static boolean blankExitEnabled(Activity activity) {
        return option(activity, "blank_exit");
    }

    static boolean reopenFocusEnabled(Activity activity) {
        return option(activity, "reopen_focus");
    }

    static boolean spotlightExitEnabled(Activity activity) {
        return option(activity, "spotlight_exit_style");
    }

    private static int spotlightSpeed(Activity activity) {
        try {
            int preset = preferences(activity).getInt("spotlight_exit_speed", 1);
            return preset >= 0 && preset <= 2 ? preset : 1;
        } catch (RuntimeException ignored) {
            return 1;
        }
    }

    static int spotlightDuration(Activity activity) {
        return SearchNavigation.durationForPreset(spotlightSpeed(activity));
    }

    private static void spotlightSpeedDialog(Activity activity) {
        if (!ready(activity)) return;
        final int[] selected = {spotlightSpeed(activity)};
        new AlertDialog.Builder(activity)
            .setTitle("Spotlight 退出动画速度")
            .setSingleChoiceItems(new String[]{"快（170 毫秒）", "适中（280 毫秒）", "慢（380 毫秒）"},
                selected[0], (dialog, which) -> selected[0] = which)
            .setPositiveButton("保存", (dialog, which) -> {
                preferences(activity).edit().putInt("spotlight_exit_speed", selected[0]).apply();
                if (!spotlightExitEnabled(activity)) {
                    Toast.makeText(activity, "请先在「进入与退出」开启 Spotlight 风格退出动画",
                            Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private static void navigationDialog(Activity activity) {
        if (!ready(activity)) return;
        final boolean[] selected = {blankExitEnabled(activity), reopenFocusEnabled(activity),
            spotlightExitEnabled(activity)};
        new AlertDialog.Builder(activity)
            .setTitle("原生搜索进入与退出")
            .setMultiChoiceItems(new String[]{"点空白回桌面", "重新下拉弹键盘并全选", "Spotlight 风格退出动画"}, selected,
                (dialog, which, checked) -> selected[which] = checked)
            .setPositiveButton("保存", (dialog, which) -> {
                preferences(activity).edit().putBoolean("blank_exit", selected[0])
                    .putBoolean("reopen_focus", selected[1])
                    .putBoolean("spotlight_exit_style", selected[2]).apply();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    static boolean browserEnabled(Activity activity) {
        return option(activity, "browser_visible");
    }

    static boolean translationEnabled(Activity activity) {
        return option(activity, "translate_visible");
    }

    private static boolean option(Activity activity, String key) {
        try { return ready(activity) && preferences(activity).getBoolean(key, true); }
        catch (RuntimeException ignored) { return true; }
    }

    static boolean viaIconEnabled(Activity activity) {
        return option(activity, "via_browser_icon");
    }

    static boolean redNoteEnabled(Activity activity) {
        return option(activity, "rednote_visible");
    }

    private static void buttonDialog(Activity activity) {
        if (!ready(activity)) return;
        final boolean[] selected = {browserEnabled(activity), translationEnabled(activity), viaIconEnabled(activity), redNoteEnabled(activity)};
        new AlertDialog.Builder(activity)
            .setTitle("动作按钮显示")
            .setMultiChoiceItems(new String[]{"浏览器（含打开网址）", "翻译", "浏览器按钮显示 Via 图标", "小红书"}, selected,
                (dialog, which, checked) -> selected[which] = checked)
            .setPositiveButton("保存", (dialog, which) -> {
                preferences(activity).edit().putBoolean("browser_visible", selected[0])
                    .putBoolean("translate_visible", selected[1])
                    .putBoolean("via_browser_icon", selected[2])
                    .putBoolean("rednote_visible", selected[3]).apply();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    static boolean dictionaryEnabled(Activity activity) {
        if (!ready(activity)) return false;
        try { return preferences(activity).getBoolean("offline_dictionary", true); }
        catch (RuntimeException ignored) { return true; }
    }

    private static void dictionaryDialog(Activity activity) {
        if (!ready(activity)) return;
        final boolean[] enabled = {dictionaryEnabled(activity)};
        new AlertDialog.Builder(activity)
            .setTitle("离线双向词典")
            .setMultiChoiceItems(new String[]{"输入中英文词语时直接查词"}, enabled,
              (dialog, which, checked) -> enabled[0] = checked)
            .setPositiveButton("保存", (dialog, which) -> {
                preferences(activity).edit().putBoolean("offline_dictionary", enabled[0]).apply();
                Toast.makeText(activity, "已保存", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    static String label(Activity activity, boolean translate) {
        String fallback = translate ? "翻译" : "浏览器";
        try {
            String value = preferences(activity).getString(translate ? "translate_name" : "search_name", fallback);
            if (value != null && !value.trim().isEmpty()) return value.trim();
        } catch (RuntimeException ignored) {}
        return fallback;
    }

    static String searchUrl(Activity a, String q) { return browserUrl(a, q, false); }
    static String translateUrl(Activity a, String q) { return browserUrl(a, q, true); }

    static String translationHome(Activity a) {
        try {
            return RailHome.translation(preferences(a).getString("translate_url", DEFAULT_TRANSLATE),
                    DEFAULT_TRANSLATE);
        } catch (RuntimeException ignored) { return RailHome.translation(DEFAULT_TRANSLATE, DEFAULT_TRANSLATE); }
    }


    private static String browserUrl(Activity a, String query, boolean translate) {
        String fallback = translate ? DEFAULT_TRANSLATE : DEFAULT_SEARCH;
        try {
            String url = Actions.templateUrl(preferences(a).getString(translate ? "translate_url" : "search_url", fallback), query);
            if (url != null) return url;
        } catch (RuntimeException ignored) {}
        return translate ? Actions.translateUrl(query) : Actions.searchUrl(query);
    }

    private static SharedPreferences preferences(Activity a) {
        return a.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean ready(Activity a) {
        return a != null && HOST.equals(a.getPackageName()) && !a.isFinishing() && !a.isDestroyed();
    }

    private static void editor(Activity a) {
        if (!ready(a)) return;
        final SharedPreferences prefs = preferences(a);
        final LinearLayout fields = new LinearLayout(a);
        fields.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 22);
        fields.setPadding(p, dp(a, 12), p, dp(a, 12));
        TextView help = new TextView(a);
        help.setText("在网页链接中用 {query} 表示输入内容。仅点击动作时才打开浏览器，不支持需要请求头或 API 密钥的接口。请只使用你信任的网站。");
        fields.addView(help);
        EditText searchName = field(a, fields, "搜索按钮名称", label(a, false), false);
        EditText searchUrl = field(a, fields, "搜索网页模板", prefs.getString("search_url", DEFAULT_SEARCH), true);
        EditText translateName = field(a, fields, "翻译按钮名称", label(a, true), false);
        EditText translateUrl = field(a, fields, "翻译网页模板", prefs.getString("translate_url", DEFAULT_TRANSLATE), true);
        ScrollView scroller = new ScrollView(a);
        scroller.setFillViewport(true);
        scroller.addView(fields, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dlg = new AlertDialog.Builder(a)
            .setTitle("搜索与翻译接口")
            .setView(scroller)
            .setPositiveButton("保存", null)
            .setNeutralButton("恢复默认", null)
            .setNegativeButton("取消", null)
            .create();
        dlg.setOnShowListener(ignored -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String search = txt(searchUrl), translate = txt(translateUrl);
                if (Actions.templateUrl(search, "钼 合金") == null) {
                    searchUrl.setError("填写 http(s) 网页，且包含一个 {query}"); return;
                }
                if (Actions.templateUrl(translate, "Test text") == null) {
                    translateUrl.setError("填写 http(s) 网页，且包含一个 {query}"); return;
                }
                String sn = txt(searchName), tn = txt(translateName);
                if (sn.length() > 12) { searchName.setError("最多 12 个字符"); return; }
                if (tn.length() > 12) { translateName.setError("最多 12 个字符"); return; }
                prefs.edit().putString("search_name", sn).putString("translate_name", tn)
                    .putString("search_url", search).putString("translate_url", translate).apply();
                Toast.makeText(a, "已保存，下次输入时显示新名称", Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            });
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                searchName.setText("浏览器"); translateName.setText("翻译");
                searchUrl.setText(DEFAULT_SEARCH); translateUrl.setText(DEFAULT_TRANSLATE);
            });
        });
        if (dlg.getWindow() != null) dlg.getWindow().setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dlg.show();
    }

    private static EditText field(Activity a, LinearLayout group, String title, String value, boolean url) {
        TextView key = new TextView(a);
        key.setText(title);
        key.setPadding(0, dp(a, 10), 0, 0);
        group.addView(key);
        EditText edit = new EditText(a);
        edit.setTextSize(14);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | (url
                ? InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS : 0));
        edit.setSingleLine(!url);
        if (url) edit.setMaxLines(3);
        edit.setText(value);
        group.addView(edit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
        return edit;
    }

    private static String txt(EditText edit) { return edit.getText().toString().trim(); }
    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
}
