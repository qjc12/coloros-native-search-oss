package io.jieh.searchactions;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class GuideActivity extends Activity {
    private SharedPreferences amap;
    private Button configure, eudicConfigure;
    private SharedPreferences eudic;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        amap = getSharedPreferences("amap_private", Context.MODE_PRIVATE);
        eudic = getSharedPreferences("eudic_book", Context.MODE_PRIVATE);
        ScrollView container = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int p = dp(24);
        page.setPadding(p, dp(34), p, p);
        TextView title = new TextView(this);
        title.setTextSize(25);
        title.setText("原生搜索动作 · 地图试用");
        page.addView(title);
        TextView instructions = new TextView(this);
        instructions.setPadding(0, dp(14), 0, dp(14));
        instructions.setTextSize(16);
        instructions.setText("0.7.27 · 可覆盖地图试用版 0.7.x，不覆盖 0.6.28。\n\n"
            + "1. 在 LSPosed 启用本测试版，只勾选「全局搜索」(com.heytap.quicksearchbox)。"
            + "先停用旧版在全局搜索上的模块作用域，测试时一次只启用一个版本。\n\n"
            + "2. 在此页填写自己的高德 Web 服务 Key，城市可留空。不读取定位。\n\n"
            + "3. 英文词卡右上角的星标可将单词收藏到欧路。先完成「欧路收藏授权」；欧路浮窗不需要授权。\n\n"
            + "4. 回到全局搜索的「⋯ → 高德地图卡片」，勾选「显示高德地图卡片」。"
            + "直接输入地名，点高德卡片正文打开第一项的路线，右侧箭头展开候选。"
            + "开关勾选即保存。\n\n"
            + "离线词典及系统结果仍独立工作。"
            + "如遇到冲突，关闭本测试版并强行停止「全局搜索」后重新下拉。");
        page.addView(instructions);
        configure = new Button(this);
        configure.setAllCaps(false);
        label();
        configure.setOnClickListener(v -> configureAmap());
        page.addView(configure);
        eudicConfigure = new Button(this);
        eudicConfigure.setAllCaps(false);
        labelEudic();
        eudicConfigure.setOnClickListener(v -> configureEudic());
        page.addView(eudicConfigure);
        Button authorize = new Button(this);
        authorize.setAllCaps(false);
        authorize.setText("打开欧路官方授权页");
        authorize.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://my.eudic.net/OpenAPI/Authorization")));
            } catch (RuntimeException ignored) {
                Toast.makeText(this, "请在浏览器打开欧路官方授权页", Toast.LENGTH_SHORT).show();
            }
        });
        page.addView(authorize);
        container.addView(page);
        setContentView(container);
    }

    private void label() {
        configure.setText(amap.contains("key") ? "高德 Web 服务 Key · 已设置" : "填写高德 Web 服务 Key");
    }

    private void configureAmap() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(22), dp(8), dp(22), dp(8));
        TextView help = new TextView(this);
        help.setText("Key 只存于模块的私有设置，不复制到系统搜索。已有 Key 时留空可保留。");
        fields.addView(help);
        EditText key = new EditText(this);
        key.setSingleLine();
        key.setHint("高德 Web 服务 Key");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            key.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        fields.addView(key);
        EditText region = new EditText(this);
        region.setSingleLine();
        region.setHint("优先城市，例如「重庆市」或「500100」");
        region.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        region.setText(amap.getString("region", ""));
        fields.addView(region);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("配置高德地点搜索")
                .setView(fields).setNegativeButton("取消", null)
                .setNeutralButton("清除 Key", (d, w) -> {
                    amap.edit().remove("key").remove("region").apply();
                    label();
                })
                .setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> {
            if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String entered = key.getText().toString().trim();
                String city = region.getText().toString().trim();
                if ((!entered.isEmpty() && !entered.matches("[A-Za-z0-9]{16,128}"))
                        || (entered.isEmpty() && !amap.contains("key"))) {
                    key.setError("请填写有效的 Web 服务 Key"); return;
                }
                if (!city.matches("[\\p{IsHan}0-9]{0,12}")) {
                    region.setError("请输入中文城市名或城市编码"); return;
                }
                SharedPreferences.Editor edit = amap.edit().putString("region", city);
                if (!entered.isEmpty()) edit.putString("key", entered);
                edit.apply();
                key.getText().clear();
                label();
                Toast.makeText(this, "已保存在本机", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void labelEudic() {
        eudicConfigure.setText(eudic.contains("token") ? "欧路收藏授权 · 已设置" : "配置欧路收藏授权");
    }

    private void configureEudic() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(22), dp(8), dp(22), dp(10));
        TextView help = new TextView(this);
        help.setText("粘贴包含 NIS 前缀的完整授权值。只在点星时向欧路发送该单词，收藏到你在欧路设定的默认分组。第一次可收藏一个词，再到欧路下拉同步查看。");
        fields.addView(help);
        EditText token = new EditText(this);
        token.setSingleLine();
        token.setHint("NIS …");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        token.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        token.setSaveEnabled(false);
        token.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        fields.addView(token);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("欧路收藏授权")
                .setView(fields).setNegativeButton("取消", null)
                .setNeutralButton("清除授权", (d, w) -> {
                    eudic.edit().remove("token").remove("book").apply();
                    labelEudic();
                })
                .setPositiveButton("保存", null).create();
        if (dialog.getWindow() != null)
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = token.getText().toString().trim();
                if (!value.startsWith("NIS ") || value.length() <= 8
                        || !value.substring(4).matches("[!-~]+")) {
                    token.setError("请粘贴欧路官方提供的完整 NIS 授权值"); return;
                }
                eudic.edit().putString("token", value).remove("book").apply();
                token.getText().clear();
                labelEudic();
                Toast.makeText(this, "已在本机保存授权", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
