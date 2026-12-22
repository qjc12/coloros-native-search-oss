package io.jieh.searchactions;

import android.app.Activity;
import android.app.ComponentCaller;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A visible compatibility route when ColorOS restricts service visibility from its search app.
 * It accepts only a framework-authenticated startActivityForResult from the system search UID.
 */
public final class OfflineSpeechActivity extends Activity {
    private TextView status;
    private SpeechClient speech;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String word = verifiedWord();
        if (word == null) {
            finish();
            return;
        }

        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int primary = dark ? 0xfff1f4f7 : 0xff1f2b36;
        int secondary = dark ? 0xffc3cdd7 : 0xff4d5c6a;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(18), dp(22), dp(13));
        GradientDrawable background = new GradientDrawable();
        background.setColor(dark ? 0xff313944 : 0xfff9fafb);
        background.setCornerRadius(dp(14));
        panel.setBackground(background);

        TextView heading = new TextView(this);
        heading.setText("离线发音 · " + word);
        heading.setTextSize(19);
        heading.setTextColor(primary);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        panel.addView(heading);

        status = new TextView(this);
        status.setText(saved == null ? "正在检查本机离线英语语音…" : "点下方按钮重新朗读");
        status.setTextColor(secondary);
        status.setPadding(0, dp(11), 0, dp(9));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        Button repeat = makeButton("朗读", primary);
        repeat.setOnClickListener(view -> {
            status.setText("正在检查本机离线英语语音…");
            if (speech == null) speech = new SpeechClient(this, this::showStatus);
            speech.speak(word);
        });
        Button done = makeButton("关闭", primary);
        done.setOnClickListener(view -> finish());
        footer.addView(repeat);
        footer.addView(done);
        panel.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(panel);
        if (getWindow() != null) {
            int width = Math.min(dp(372), Math.max(dp(245),
                    getResources().getDisplayMetrics().widthPixels - dp(32)));
            getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        speech = new SpeechClient(this, this::showStatus);
        // The verified caller only opens this sheet after an explicit pronunciation tap.
        // Do not automatically repeat after rotation or task recreation.
        if (saved == null) panel.post(() -> { if (!isFinishing() && speech != null) speech.speak(word); });
    }

    @SuppressWarnings("deprecation")
    private String verifiedWord() {
        try {
            Intent launch = getIntent();
            if (!SpeechWire.HOST.equals(getCallingPackage()) || launch == null
                    || !SpeechWire.FALLBACK_ACTION.equals(launch.getAction())) return null;
            PackageInfo caller = getPackageManager().getPackageInfo(SpeechWire.HOST, 0);
            ApplicationInfo app = caller.applicationInfo;
            if (app == null || caller.sharedUserId != null
                    || (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0)
                return null;
            if (Build.VERSION.SDK_INT >= 35) {
                ComponentCaller identity = getInitialCaller();
                if (identity == null || identity.getUid() != app.uid
                        || !SpeechWire.HOST.equals(identity.getPackage())) return null;
            }
            return SpeechRules.word(launch.getStringExtra(SpeechWire.HEADWORD));
        } catch (Exception unknown) {
            return null;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Button makeButton(String label, int text) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextColor(text);
        button.setTextSize(15);
        button.setMinimumHeight(dp(44));
        button.setAllCaps(false);
        return button;
    }

    private void showStatus(int stage) {
        if (status == null || isFinishing()) return;
        switch (stage) {
            case SpeechWire.STARTED: status.setText("正在离线朗读"); break;
            case SpeechWire.DONE: status.setText("已完成离线朗读"); break;
            case SpeechWire.UNAVAILABLE: status.setText("未找到已安装的离线英语语音。请在系统语音设置中检查。"); break;
            case SpeechWire.TIMEOUT: status.setText("离线语音启动超时"); break;
            default: status.setText("离线朗读暂不可用"); break;
        }
    }

    @Override protected void onStop() {
        if (speech != null) {
            speech.close();
            speech = null;
            // If the sheet returns without recreation, a later manual tap may make a fresh client.
        }
        super.onStop();
    }
}
