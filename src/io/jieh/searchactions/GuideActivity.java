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

    private Button eudicConfigure;
    private SharedPreferences eudic;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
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
        instructions.setText("0.7.28 · 可覆盖地图试用版 0.7.x，不覆盖 0.6.28。\n\n"
            + "1. 在 LSPosed 启用本测试版，只勾选「全局搜索」(com.heytap.quicksearchbox)。"
            + "先停用旧版在全局搜索上的模块作用域，测试时一次只启用一个版本。\n\n"
            + "2. 高德地图卡片无需 Key，不读取定位。\n\n"
            + "3. 英文词卡右上角的星标可将单词收藏到欧路。先完成「欧路收藏授权」；欧路浮窗不需要授权。\n\n"
            + "4. 回到全局搜索的「⋯ → 高德地图卡片」，勾选「显示高德地图卡片」。"
            + "输入地名，卡片随输入更新。点卡片打开高德搜索结果，不进入导航。"
            + "开关勾选即保存。\n\n"
            + "离线词典及系统结果仍独立工作。"
            + "如遇到冲突，关闭本测试版并强行停止「全局搜索」后重新下拉。");
        page.addView(instructions);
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
