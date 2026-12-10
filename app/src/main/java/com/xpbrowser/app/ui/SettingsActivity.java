package com.xpbrowser.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.xpbrowser.app.ai.AiClient;
import com.xpbrowser.app.ai.AiConfig;
import com.xpbrowser.app.core.ThemeManager;
import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.data.BrowserDatabase;
import com.xpbrowser.app.identity.IdentityProfile;
import com.xpbrowser.app.identity.IdentitySyncManager;
import com.xpbrowser.app.identity.IpGeoLookup;
import com.xpbrowser.app.proxy.ProxyManager;
import com.xpbrowser.app.privacy.PrivacySettings;
import com.xpbrowser.app.proxy.ProxyProfile;

import java.util.List;
import java.util.Locale;

public class SettingsActivity extends Activity {
    private SharedPreferences prefs;
    private TextView orientationValue;
    private TextView themeValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(com.xpbrowser.app.core.ThemeManager.isLight(this)
                ? com.xpbrowser.app.R.style.Theme_XPBrowser_Light
                : com.xpbrowser.app.R.style.Theme_XPBrowser);
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("xp_settings", MODE_PRIVATE);
        XpLog.i("Settings", "SettingsActivity onCreate");
        try {
            setContentView(buildUi());
        } catch (Throwable t) {
            XpLog.e("Settings", "buildUi failed", t);
            TextView fallback = new TextView(this);
            fallback.setText("设置页加载失败\n" + t);
            fallback.setTextColor(0xFFFFFFFF);
            fallback.setPadding(40, 80, 40, 40);
            setContentView(fallback);
        }
        enterImmersive();
        getWindow().getDecorView().post(this::enterImmersive);
    }

    private void enterImmersive() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        android.view.WindowInsetsController controller = getWindow().getDecorView().getWindowInsetsController();
        if (controller != null) {
            controller.hide(android.view.WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ThemeManager.bg(this));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(40));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(ThemeManager.text(this));
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        addSection(root, "外观");
        themeValue = addRow(root, "主题", themeLabel(ThemeManager.mode(this)), v -> {
            String next = nextTheme(ThemeManager.mode(this));
            ThemeManager.setMode(this, next);
            themeValue.setText(themeLabel(next));
            setResult(RESULT_OK);
            recreate();
        });

        addSection(root, "浏览");

        orientationValue = addRow(root, "屏幕方向", currentOrientationLabel(), v -> {
            String next = nextOrientation(prefs.getString("orientation", "auto"));
            prefs.edit().putString("orientation", next).apply();
            orientationValue.setText(orientationLabel(next));
            setResult(RESULT_OK);
            XpLog.i("Settings", "orientation=" + next);
        });

        TextView modeNote = new TextView(this);
        modeNote.setText("手机版 / 桌面版按标签页独立切换，新标签默认手机版。");
        modeNote.setTextColor(ThemeManager.subtext(this));
        modeNote.setTextSize(12);
        modeNote.setPadding(0, dp(4), 0, dp(8));
        root.addView(modeNote);

        addRow(root, "桌面模式缩放", desktopScaleLabel(), v -> showDesktopScaleDialog());

        CheckBox autoRelock = new CheckBox(this);
        autoRelock.setText("页面加载完成后自动重新锁定");
        autoRelock.setTextColor(ThemeManager.text(this));
        autoRelock.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF4DA3FF));
        autoRelock.setChecked(prefs.getBoolean("auto_relock", false));
        autoRelock.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean("auto_relock", isChecked).apply());
        root.addView(autoRelock);

        addSection(root, "隐私");
        addRow(root, "隐私与防泄露", "WebRTC / DNS / 下载", v -> showPrivacyDialog());
        addRow(root, "隐私诊断", "查看当前代理与伪装状态", v -> showPrivacyDiagnostics());

        addSection(root, "数据");
        addRow(root, "清除 Cookie", "点击清除", v -> {
            android.webkit.CookieManager.getInstance().removeAllCookies(null);
            android.webkit.CookieManager.getInstance().flush();
            Toast.makeText(this, "Cookie 已清除", Toast.LENGTH_SHORT).show();
            XpLog.i("Settings", "cookies cleared");
        });
        addRow(root, "清除历史记录", "点击清除", v -> {
            BrowserDatabase.get(this).clearHistory();
            Toast.makeText(this, "历史记录已清除", Toast.LENGTH_SHORT).show();
        });

        addSection(root, "身份");
        addRow(root, "身份配置", "时区 / 语言 / 地理位置", v -> showIdentityDialog());

        addSection(root, "AI");
        AiConfig aiConfig = AiConfig.load(this);
        addRow(root, "AI 接口（待开发）", aiConfig.isConfigured() ? "接口已保存，功能待完善" : "未配置", v -> showAiConfigDialog());

        addSection(root, "日志");
        addRow(root, "导出运行日志", "分享文本日志", v -> exportLog());
        addRow(root, "日志级别", "统一由 XpLog 接口管理", null);

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));

        TextView advanced = new TextView(this);
        advanced.setText("高级 · 代理设置");
        advanced.setTextColor(ThemeManager.subtext(this));
        advanced.setTextSize(11);
        advanced.setGravity(Gravity.CENTER);
        advanced.setPadding(dp(8), dp(12), dp(8), dp(12));
        advanced.setOnClickListener(v -> showProxyDialog());
        root.addView(advanced, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView note = new TextView(this);
        note.setText("XP浏览器 0.9.15 · 隐私防护");
        note.setTextColor(ThemeManager.subtext(this));
        note.setTextSize(10);
        note.setGravity(Gravity.CENTER);
        root.addView(note);
        return scroll;
    }

    private void showPrivacyDiagnostics() {
        ProxyProfile proxy = ProxyProfile.load(this);
        IdentityProfile identity = IdentityProfile.load(this);
        String text = "代理配置：" + (proxy.enabled ? (proxy.type + " " + proxy.host + ":" + proxy.port) : "关闭")
                + "\n代理桥：" + (ProxyManager.isReady() ? "运行中" : (proxy.enabled ? "未就绪（严格模式会阻止直连）" : "未启用"))
                + "\nWebRTC：" + (PrivacySettings.blockWebrtc(this) ? "已禁用" : "允许")
                + "\nQUIC/HTTP3：" + (PrivacySettings.blockQuic(this) ? "已请求禁用（WebView 无公开硬关闭 API）" : "允许")
                + "\nDNS 预取：" + (PrivacySettings.blockDnsPrefetch(this) ? "已禁用" : "允许")
                + "\n第三方 Cookie：" + (PrivacySettings.blockThirdPartyCookies(this) ? "已阻止" : "允许")
                + "\n代理下载：" + (PrivacySettings.blockSystemDownloader(this) ? "走代理" : "允许系统下载器")
                + "\n\n身份伪装：" + (identity.enabled ? "开启" : "关闭")
                + "\n时区：" + (identity.timezone == null || identity.timezone.isEmpty() ? "未设置" : identity.timezone)
                + "\n语言：" + identity.language
                + "\n位置：" + (identity.hasGeo() ? identity.latitude + ", " + identity.longitude : "未设置");
        new AlertDialog.Builder(this)
                .setTitle("隐私诊断")
                .setMessage(text)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void showPrivacyDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));

        CheckBox strict = privacyBox("严格代理模式（代理失败时阻止直连）", "strict_proxy", true);
        CheckBox webrtc = privacyBox("禁用 WebRTC（防止真实 IP 泄露）", "block_webrtc", true);
        CheckBox quic = privacyBox("禁用 QUIC / HTTP3（尽力而为）", "block_quic", true);
        CheckBox third = privacyBox("阻止第三方 Cookie", "block_third_party_cookies", true);
        CheckBox dns = privacyBox("禁用 DNS 预取 / 预连接", "block_dns_prefetch", true);
        CheckBox download = privacyBox("代理时使用内置代理下载（关闭则用系统下载器，会绕过代理）", "block_system_downloader", true);
        root.addView(strict); root.addView(webrtc); root.addView(quic);
        root.addView(third); root.addView(dns); root.addView(download);

        TextView note = new TextView(this);
        note.setText("说明：WebView 没有公开 API 可绝对关闭 QUIC；代理开启时 Chromium 通常回退 TCP。关闭“内置代理下载”后，系统下载器可能绕过代理并暴露真实 IP。");
        note.setTextColor(ThemeManager.subtext(this));
        note.setTextSize(11);
        note.setPadding(0, dp(8), 0, dp(4));
        root.addView(note);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("隐私与防泄露")
                .setView(root)
                .setPositiveButton("保存", (d, w) -> {
                    PrivacySettings.set(this, "strict_proxy", strict.isChecked());
                    PrivacySettings.set(this, "block_webrtc", webrtc.isChecked());
                    PrivacySettings.set(this, "block_quic", quic.isChecked());
                    PrivacySettings.set(this, "block_third_party_cookies", third.isChecked());
                    PrivacySettings.set(this, "block_dns_prefetch", dns.isChecked());
                    PrivacySettings.set(this, "block_system_downloader", download.isChecked());
                    setResult(RESULT_OK);
                    Toast.makeText(this, "隐私设置已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
    }

    private CheckBox privacyBox(String label, String key, boolean defaultValue) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setTextColor(ThemeManager.text(this));
        box.setTextSize(14);
        box.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF4DA3FF));
        box.setChecked(PrivacySettings.prefs(this).getBoolean(key, defaultValue));
        return box;
    }

    private void addSection(LinearLayout root, String text) {
        TextView section = new TextView(this);
        section.setText(text);
        section.setTextColor(ThemeManager.subtext(this));
        section.setTextSize(12);
        section.setPadding(0, dp(24), 0, dp(8));
        root.addView(section);
    }

    private TextView addRow(LinearLayout root, String title, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        row.setOnClickListener(click);
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(ThemeManager.text(this));
        titleView.setTextSize(16);
        row.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView valueView = new TextView(this);
        valueView.setText(value);
        valueView.setTextColor(ThemeManager.subtext(this));
        valueView.setTextSize(13);
        row.addView(valueView);
        root.addView(row);
        return valueView;
    }

    private String nextTheme(String current) {
        if (ThemeManager.DARK.equals(current)) return ThemeManager.LIGHT;
        if (ThemeManager.LIGHT.equals(current)) return ThemeManager.SYSTEM;
        return ThemeManager.DARK;
    }

    private String themeLabel(String value) {
        if (ThemeManager.LIGHT.equals(value)) return "浅色";
        if (ThemeManager.SYSTEM.equals(value)) return "跟随系统";
        return "深色";
    }

    private String currentOrientationLabel() {
        return orientationLabel(prefs.getString("orientation", "auto"));
    }

    private String nextOrientation(String current) {
        if ("portrait".equals(current)) return "auto";
        if ("auto".equals(current)) return "landscape";
        return "portrait";
    }

    private String orientationLabel(String value) {
        if ("auto".equals(value)) return "跟随系统";
        if ("landscape".equals(value)) return "锁定横屏";
        return "锁定竖屏";
    }

    private void showProxyDialog() {
        ProxyProfile profile = ProxyProfile.load(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));

        Spinner type = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"HTTPS 代理", "SOCKS5 代理"});
        type.setAdapter(adapter);
        type.setSelection(ProxyProfile.TYPE_SOCKS5.equals(profile.type) ? 1 : 0);
        root.addView(label("类型"));
        root.addView(type);

        EditText host = edit("主机", profile.host, InputType.TYPE_CLASS_TEXT);
        EditText port = edit("端口", profile.port == 0 ? "" : String.valueOf(profile.port), InputType.TYPE_CLASS_NUMBER);
        EditText username = edit("用户名（可选）", profile.username, InputType.TYPE_CLASS_TEXT);
        final String passwordPlaceholder = "••••••••••";
        EditText password = edit("密码（可选）", profile.password == null || profile.password.isEmpty() ? "" : passwordPlaceholder,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(label("服务器")); root.addView(host);
        root.addView(label("端口")); root.addView(port);
        root.addView(label("用户名")); root.addView(username);
        root.addView(label("密码")); root.addView(password);
        password.setHint(profile.password == null || profile.password.isEmpty()
                ? "未设置" : "占位符表示已保存；全部删空可清除密码");

        CheckBox enabled = new CheckBox(this);
        enabled.setText("启用代理");
        enabled.setTextColor(ThemeManager.text(this));
        enabled.setChecked(profile.enabled);
        root.addView(enabled);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("代理设置")
                .setView(root)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            profile.enabled = enabled.isChecked();
            profile.type = type.getSelectedItemPosition() == 1 ? ProxyProfile.TYPE_SOCKS5 : ProxyProfile.TYPE_HTTPS;
            profile.host = host.getText().toString().trim();
            try { profile.port = Integer.parseInt(port.getText().toString().trim()); }
            catch (Exception e) { profile.port = 0; }
            profile.username = username.getText().toString().trim();
            String pass = password.getText().toString();
            if (!passwordPlaceholder.equals(pass)) {
                profile.password = pass; // 空字符串代表主动清空
            }
            if (profile.enabled && !profile.isConfigured()) {
                Toast.makeText(this, "请填写有效的主机和端口", Toast.LENGTH_SHORT).show();
                return;
            }
            profile.save(this);
            ProxyManager.apply(this, profile, (success, message) -> {
                if (!success) {
                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                    return;
                }
                IdentitySyncManager.syncFromProxy(this, profile, (identity, syncMessage) -> {
                    Toast.makeText(this, message + " · " + syncMessage, Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    dialog.dismiss();
                });
            });
        }));
        dialog.show();
    }

    private float getDesktopScale() {
        float scale = prefs.getFloat("desktop_scale", 0.45f);
        if (scale < 0.2f) scale = 0.2f;
        if (scale > 1.0f) scale = 1.0f;
        return scale;
    }

    private String desktopScaleLabel() {
        return Math.round(getDesktopScale() * 100) + "%";
    }

    private void showDesktopScaleDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));

        TextView value = new TextView(this);
        value.setText("当前：" + desktopScaleLabel());
        value.setTextColor(ThemeManager.text(this));
        value.setTextSize(16);
        root.addView(value);

        SeekBar seekBar = new SeekBar(this);
        seekBar.setMax(80);
        seekBar.setProgress(Math.round((getDesktopScale() - 0.2f) * 100f));
        root.addView(seekBar);

        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(Math.round(getDesktopScale() * 100)));
        input.setHint("输入 20 - 100");
        input.setTextColor(ThemeManager.text(this));
        input.setHintTextColor(ThemeManager.subtext(this));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.field(this));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), ThemeManager.barStroke(this));
        input.setBackground(bg);
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.addView(input);

        TextView note = new TextView(this);
        note.setText("数值越小桌面页面显示越完整，数值越大文字越清晰。\n建议 35% - 55% 之间调整。");
        note.setTextColor(ThemeManager.subtext(this));
        note.setTextSize(11);
        note.setPadding(0, dp(8), 0, 0);
        root.addView(note);

        Runnable syncFromInput = () -> {
            try {
                int percent = Integer.parseInt(input.getText().toString().trim());
                percent = Math.max(20, Math.min(100, percent));
                seekBar.setProgress(percent - 20);
                value.setText("当前：" + percent + "%");
            } catch (Exception ignored) {}
        };
        input.setOnFocusChangeListener((v, hasFocus) -> { if (!hasFocus) syncFromInput.run(); });

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = progress + 20;
                value.setText("当前：" + percent + "%");
                if (fromUser) input.setText(String.valueOf(percent));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("桌面模式缩放")
                .setView(root)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int percent;
            try {
                percent = Integer.parseInt(input.getText().toString().trim());
            } catch (Exception e) {
                percent = seekBar.getProgress() + 20;
            }
            percent = Math.max(20, Math.min(100, percent));
            prefs.edit().putFloat("desktop_scale", percent / 100f).apply();
            XpLog.i("Settings", "desktop_scale=" + percent + "%");
            setResult(RESULT_OK);
            Toast.makeText(this, "桌面缩放已设为 " + percent + "%", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void showAiConfigDialog() {
        AiConfig config = AiConfig.load(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));
        EditText endpoint = edit("接口地址，例如 https://api.openai.com/v1", config.endpoint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText model = edit("模型名，例如 gpt-4o-mini", config.model, InputType.TYPE_CLASS_TEXT);
        EditText key = edit("API Key（加密保存）", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setHint(config.apiKey == null || config.apiKey.isEmpty() ? "未设置" : "已加密保存，留空则不修改");
        root.addView(label("接口地址")); root.addView(endpoint);
        root.addView(label("模型")); root.addView(model);
        root.addView(label("API Key")); root.addView(key);

        Button test = new Button(this);
        test.setText("测试接口并获取模型");
        test.setOnClickListener(v -> {
            AiConfig testConfig = new AiConfig();
            testConfig.endpoint = endpoint.getText().toString().trim();
            testConfig.model = model.getText().toString().trim();
            String enteredKey = key.getText().toString().trim();
            testConfig.apiKey = enteredKey.isEmpty() ? config.apiKey : enteredKey;
            if (testConfig.endpoint.isEmpty() || testConfig.apiKey.isEmpty()) {
                Toast.makeText(this, "请先填写接口地址和 API Key", Toast.LENGTH_SHORT).show();
                return;
            }
            test.setEnabled(false);
            test.setText("正在测试…");
            AiClient.listModels(this, testConfig, new AiClient.ModelsCallback() {
                @Override public void onResult(List<String> models) {
                    test.setEnabled(true);
                    test.setText("测试接口并获取模型");
                    if (models == null || models.isEmpty()) {
                        Toast.makeText(SettingsActivity.this, "接口连接成功，但没有返回模型列表", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new AlertDialog.Builder(SettingsActivity.this)
                            .setTitle("选择模型（" + models.size() + " 个可用）")
                            .setItems(models.toArray(new String[0]), (d, which) -> model.setText(models.get(which)))
                            .setNegativeButton("取消", null)
                            .show();
                }
                @Override public void onError(String message) {
                    test.setEnabled(true);
                    test.setText("测试接口并获取模型");
                    Toast.makeText(SettingsActivity.this, "测试失败: " + message, Toast.LENGTH_LONG).show();
                }
            });
        });
        root.addView(test);

        TextView note = new TextView(this);
        note.setText("实验性功能，当前仍不稳定。支持 OpenAI 兼容接口，保存后 AI 助手会尝试读取页面并调用该接口。");
        note.setTextColor(ThemeManager.subtext(this));
        note.setTextSize(11);
        note.setPadding(0, dp(12), 0, 0);
        root.addView(note);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("AI 接口设置（待开发）")
                .setView(root)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            config.endpoint = endpoint.getText().toString().trim();
            config.model = model.getText().toString().trim();
            String newKey = key.getText().toString().trim();
            if (!newKey.isEmpty()) config.apiKey = newKey;
            if (config.endpoint.isEmpty() || config.model.isEmpty()) {
                Toast.makeText(this, "请填写接口地址和模型名", Toast.LENGTH_SHORT).show();
                return;
            }
            config.save(this);
            setResult(RESULT_OK);
            XpLog.i("Settings", "AI config saved endpoint=" + config.endpoint + " model=" + config.model);
            Toast.makeText(this, "AI 接口已保存", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void showIdentityDialog() {
        IdentityProfile profile = IdentityProfile.load(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(8), dp(20), dp(8));

        CheckBox enabled = new CheckBox(this);
        enabled.setText("启用身份注入");
        enabled.setTextColor(ThemeManager.text(this));
        enabled.setChecked(profile.enabled);
        root.addView(enabled);

        CheckBox languageLock = new CheckBox(this);
        languageLock.setText("锁定语言（不跟随代理自动变化）");
        languageLock.setTextColor(ThemeManager.text(this));
        languageLock.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF4DA3FF));
        languageLock.setChecked(profile.languageLocked);
        root.addView(languageLock);

        CheckBox authCompat = new CheckBox(this);
        authCompat.setText("登录/验证码站点兼容模式（跳过身份伪装，避免 Claude/Google 风控）");
        authCompat.setTextColor(ThemeManager.text(this));
        authCompat.setTextSize(13);
        authCompat.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF4DA3FF));
        authCompat.setChecked(profile.authCompat);
        root.addView(authCompat);

        CheckBox skipGoogle = new CheckBox(this);
        skipGoogle.setText("Google 系站点跳过伪装（兼容 Gemini / 登录，可能暴露真实时区）");
        skipGoogle.setTextColor(ThemeManager.text(this));
        skipGoogle.setTextSize(13);
        skipGoogle.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF4DA3FF));
        skipGoogle.setChecked(profile.skipGoogleInjection);
        root.addView(skipGoogle);

        EditText timezone = edit("时区，例如 Asia/Tokyo", profile.timezone, InputType.TYPE_CLASS_TEXT);
        EditText language = edit("语言，例如 ja-JP", profile.language, InputType.TYPE_CLASS_TEXT);
        EditText lat = edit("纬度", profile.hasGeo() ? String.valueOf(profile.latitude) : "", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        EditText lng = edit("经度", profile.hasGeo() ? String.valueOf(profile.longitude) : "", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        root.addView(label("时区")); root.addView(timezone);
        root.addView(label("语言")); root.addView(language);
        root.addView(label("纬度")); root.addView(lat);
        root.addView(label("经度")); root.addView(lng);

        Button detect = new Button(this);
        detect.setText("根据当前代理自动填充");
        detect.setOnClickListener(v -> {
            ProxyProfile proxy = ProxyProfile.load(this);
            Toast.makeText(this, "正在查询出口 IP...", Toast.LENGTH_SHORT).show();
            IpGeoLookup.lookup(proxy, (result, error) -> {
                if (result == null) {
                    Toast.makeText(this, "查询失败: " + error, Toast.LENGTH_SHORT).show();
                    return;
                }
                runOnUiThread(() -> {
                    if (result.timezone != null) timezone.setText(result.timezone);
                    if (!languageLock.isChecked() && result.language != null) {
                        language.setText(result.language.split(",")[0]);
                    }
                    if (!Double.isNaN(result.latitude)) lat.setText(String.valueOf(result.latitude));
                    if (!Double.isNaN(result.longitude)) lng.setText(String.valueOf(result.longitude));
                    Toast.makeText(this, "已填充: " + result.ip, Toast.LENGTH_SHORT).show();
                });
            });
        });
        root.addView(detect);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("身份配置")
                .setView(root)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            profile.enabled = enabled.isChecked();
            profile.timezone = timezone.getText().toString().trim();
            profile.languageLocked = languageLock.isChecked();
            profile.authCompat = authCompat.isChecked();
            profile.skipGoogleInjection = skipGoogle.isChecked();
            profile.language = language.getText().toString().trim();
            if (profile.languageLocked && profile.language.isEmpty()) profile.language = "zh-CN";
            try { profile.latitude = Double.parseDouble(lat.getText().toString().trim()); }
            catch (Exception e) { profile.latitude = Double.NaN; }
            try { profile.longitude = Double.parseDouble(lng.getText().toString().trim()); }
            catch (Exception e) { profile.longitude = Double.NaN; }
            profile.save(this);
            setResult(RESULT_OK);
            XpLog.i("Settings", "identity saved tz=" + profile.timezone + " lang=" + profile.language);
            Toast.makeText(this, "身份配置已保存", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void exportLog() {
        String log = XpLog.dump();
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "XP浏览器运行日志");
        intent.putExtra(Intent.EXTRA_TEXT, log.isEmpty() ? "暂无日志" : log);
        startActivity(Intent.createChooser(intent, "导出日志"));
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(ThemeManager.subtext(this));
        view.setTextSize(12);
        view.setPadding(0, dp(10), 0, dp(2));
        return view;
    }

    private EditText edit(String hint, String value, int inputType) {
        EditText editText = new EditText(this);
        editText.setHint(hint);
        editText.setText(value);
        editText.setSingleLine(true);
        editText.setInputType(inputType);
        editText.setTextColor(ThemeManager.text(this));
        editText.setHintTextColor(ThemeManager.subtext(this));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.field(this));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), ThemeManager.barStroke(this));
        editText.setBackground(bg);
        editText.setPadding(dp(12), dp(8), dp(12), dp(8));
        return editText;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
