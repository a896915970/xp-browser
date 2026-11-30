package com.xpbrowser.app.ui;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.xpbrowser.app.core.ThemeManager;

public class ChromeView extends FrameLayout {
    public interface Listener {
        void onBack();
        void onForward();
        void onReload();
        void onAi();
        void onPageMenu();
        void onHome();
        void onTabs();
        void onToggleDesktop();
        void onToggleBackSwitch();
        void onSetBackBoundary();
        void onExitIncognito();
        void onShare();
        void onMore();
        void onLoadUrl(String url);
    }

    private final Listener listener;
    private final LinearLayout topBar;
    private final LinearLayout bottomBar;
    private EditText addressBar;
    private final ProgressView progressView;
    private TextView siteModeLabel;
    private TextView backSwitchLabel;
    private TextView aiButton;
    private ObjectAnimator aiAnimator;
    private boolean incognito;

    public ChromeView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setClickable(false);
        setFocusable(false);

        topBar = buildTopBar(context);
        bottomBar = buildBottomBar(context);
        progressView = new ProgressView(context);
        progressView.setVisibility(GONE);
        LayoutParams progressParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 3), Gravity.TOP);
        progressParams.topMargin = dp(context, 66);
        addView(progressView, progressParams);
        addView(topBar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        addView(bottomBar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    public View progressAnchor() {
        return progressView;
    }

    public void setProgress(int progress) {
        progressView.setProgress(progress);
        progressView.setVisibility(progress >= 100 ? GONE : VISIBLE);
        if (addressBar != null) {
            if (progress < 100) addressBar.setHint("加载中 " + progress + "%");
            else addressBar.setHint(incognito ? "无痕模式 · 搜索或输入网址" : "搜索或输入网址");
        }
    }

    public void setUrl(String url) {
        if (url == null) return;
        if (addressBar.hasFocus()) return;
        addressBar.setText(url);
    }

    public void show(boolean visible) {
        if (!visible) hideKeyboard();
        topBar.setVisibility(visible ? VISIBLE : GONE);
        bottomBar.setVisibility(visible ? VISIBLE : GONE);
        if (!visible) progressView.setVisibility(GONE);
    }

    private LinearLayout buildTopBar(Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(context, 8), dp(context, 14), dp(context, 8), dp(context, 10));
        GradientDrawable topBg = new GradientDrawable();
        topBg.setColor(ThemeManager.bar(context));
        topBg.setCornerRadii(new float[]{0,0,0,0,dp(context,18),dp(context,18),dp(context,18),dp(context,18)});
        bar.setBackground(topBg);

        TextView forward = chromeButton(context, "›", v -> listener.onForward());
        forward.setOnLongClickListener(v -> {
            listener.onPageMenu();
            return true;
        });
        bar.addView(forward, chromeParams(context, 42));

        addressBar = new EditText(context);
        addressBar.setSingleLine(true);
        addressBar.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressBar.setTextColor(ThemeManager.text(context));
        addressBar.setHintTextColor(ThemeManager.subtext(context));
        addressBar.setHint("搜索或输入网址");
        addressBar.setTextSize(14);
        addressBar.setPadding(dp(context, 14), 0, dp(context, 14), 0);
        addressBar.setBackground(roundRect(dp(context, 20), ThemeManager.field(context), ThemeManager.barStroke(context)));
        addressBar.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && addressBar.length() > 0) addressBar.selectAll();
        });
        addressBar.setOnClickListener(v -> {
            if (addressBar.length() > 0) addressBar.selectAll();
        });
        addressBar.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                listener.onLoadUrl(addressBar.getText().toString());
                addressBar.clearFocus();
                hideKeyboard();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams addressParams = new LinearLayout.LayoutParams(0, dp(context, 42), 1f);
        addressParams.setMargins(dp(context, 4), 0, dp(context, 4), 0);
        bar.addView(addressBar, addressParams);

        bar.addView(chromeButton(context, "⟳", v -> listener.onReload()), chromeParams(context, 42));
        aiButton = chromeButton(context, "AI", v -> listener.onAi());
        bar.addView(aiButton, chromeParams(context, 42));
        return bar;
    }

    private LinearLayout buildBottomBar(Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(dp(context, 6), dp(context, 8), dp(context, 6), dp(context, 12));
        GradientDrawable bottomBg = new GradientDrawable();
        bottomBg.setColor(ThemeManager.bar(context));
        bottomBg.setCornerRadii(new float[]{dp(context,18),dp(context,18),dp(context,18),dp(context,18),0,0,0,0});
        bar.setBackground(bottomBg);
        LinearLayout backSwitch = bottomButton(context, "↩", "返回关", v -> listener.onToggleBackSwitch());
        backSwitch.setOnLongClickListener(v -> {
            listener.onSetBackBoundary();
            return true;
        });
        bar.addView(backSwitch);
        bar.addView(bottomButton(context, "▢", "标签", v -> listener.onTabs()));
        bar.addView(bottomButton(context, "⌂", "主页", v -> listener.onHome()));
        bar.addView(bottomButton(context, "▣", "手机版", v -> listener.onToggleDesktop()));
        bar.addView(bottomButton(context, "⋮", "更多", v -> listener.onMore()));
        return bar;
    }

    private TextView chromeButton(Context context, String text, OnClickListener click) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(ThemeManager.text(context));
        view.setTextSize(20);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setBackground(roundRect(dp(context, 14), ThemeManager.barButton(context), 0));
        view.setOnClickListener(click);
        return view;
    }

    private LinearLayout.LayoutParams chromeParams(Context context, int size) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(context, size), dp(context, size));
        params.setMargins(dp(context, 2), 0, dp(context, 2), 0);
        return params;
    }

    private LinearLayout bottomButton(Context context, String icon, String label, OnClickListener click) {
        LinearLayout item = new LinearLayout(context);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(context, 6), dp(context, 4), dp(context, 6), dp(context, 4));
        item.setOnClickListener(click);
        TextView iconView = new TextView(context);
        iconView.setText(icon);
        iconView.setTextColor(ThemeManager.text(context));
        iconView.setTextSize(19);
        iconView.setGravity(Gravity.CENTER);
        item.addView(iconView);
        TextView labelView = new TextView(context);
        labelView.setText(label);
        labelView.setTextColor(ThemeManager.subtext(context));
        labelView.setTextSize(10);
        labelView.setGravity(Gravity.CENTER);
        item.addView(labelView);
        item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if ("手机版".equals(label) || "桌面版".equals(label)) siteModeLabel = labelView;
        if ("返回关".equals(label) || "返回开".equals(label)) backSwitchLabel = labelView;
        return item;
    }

    public void setAiRunning(boolean running) {
        if (aiButton == null) return;
        if (running) {
            aiButton.setText("AI");
            aiButton.setTextColor(0xFFFFFFFF);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF7C62FF);
            bg.setCornerRadius(dp(getContext(), 14));
            aiButton.setBackground(bg);
            if (aiAnimator == null) {
                aiAnimator = ObjectAnimator.ofFloat(aiButton, "alpha", 0.35f, 1f);
                aiAnimator.setDuration(700);
                aiAnimator.setRepeatMode(ObjectAnimator.REVERSE);
                aiAnimator.setRepeatCount(ObjectAnimator.INFINITE);
                aiAnimator.start();
            }
        } else {
            if (aiAnimator != null) {
                aiAnimator.cancel();
                aiAnimator = null;
            }
            aiButton.setAlpha(1f);
            aiButton.setText("AI");
            aiButton.setTextColor(ThemeManager.text(getContext()));
            aiButton.setBackground(roundRect(dp(getContext(), 14), ThemeManager.barButton(getContext()), 0));
        }
    }

    public void setBackSwitch(boolean enabled) {
        if (backSwitchLabel != null) backSwitchLabel.setText(enabled ? "返回开" : "返回关");
    }

    public void setIncognito(boolean incognito) {
        this.incognito = incognito;
        if (addressBar != null) {
            addressBar.setBackground(roundRect(dp(getContext(), 20),
                    incognito ? 0x337C62FF : ThemeManager.field(getContext()),
                    incognito ? 0x887C62FF : ThemeManager.barStroke(getContext())));
            addressBar.setTextColor(incognito ? 0xFF7C62FF : ThemeManager.text(getContext()));
            if (!addressBar.hasFocus()) {
                addressBar.setHint(incognito ? "无痕模式 · 搜索或输入网址" : "搜索或输入网址");
            }
        }
    }

    public void setDesktopMode(boolean desktop) {
        if (siteModeLabel != null) siteModeLabel.setText(desktop ? "桌面版" : "手机版");
    }

    private GradientDrawable roundRect(int radius, int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (stroke != 0) d.setStroke(dp(getContext(), 1), stroke);
        return d;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(addressBar.getWindowToken(), 0);
    }

    private int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
