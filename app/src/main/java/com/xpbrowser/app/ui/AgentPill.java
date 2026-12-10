package com.xpbrowser.app.ui;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 浏览器底部的 AI 状态条：显示 AI 正在做什么，可随时停止；任务结束后短暂显示结果。
 * 固定使用深色胶囊样式，浅色/深色主题下都清晰。
 */
public class AgentPill extends LinearLayout {
    public interface Listener {
        void onStop();
        void onOpen();
        void onDismiss();
    }

    private static final int PURPLE = 0xFF8B5CF6;

    private final View dot;
    private final TextView phaseView;
    private final TextView detailView;
    private final TextView actionView;
    private final TextView closeView;
    private ObjectAnimator pulse;
    private boolean running;

    public AgentPill(Context context, Listener listener) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(14), dp(10), dp(8), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2111827);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), 0x668B5CF6);
        setBackground(bg);
        setElevation(dp(8));
        setVisibility(GONE);

        dot = new View(context);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(PURPLE);
        dot.setBackground(dotBg);
        LayoutParams dotParams = new LayoutParams(dp(10), dp(10));
        dotParams.setMargins(0, 0, dp(12), 0);
        addView(dot, dotParams);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        phaseView = new TextView(context);
        phaseView.setTextColor(0xFFFFFFFF);
        phaseView.setTextSize(13);
        phaseView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        phaseView.setSingleLine(true);
        phaseView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(phaseView);
        detailView = new TextView(context);
        detailView.setTextColor(0xFFB6BDCC);
        detailView.setTextSize(11);
        detailView.setMaxLines(3);
        detailView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(detailView);
        addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        actionView = new TextView(context);
        actionView.setTextSize(13);
        actionView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        actionView.setGravity(Gravity.CENTER);
        actionView.setPadding(dp(12), dp(8), dp(12), dp(8));
        actionView.setOnClickListener(v -> {
            if (running) listener.onStop(); else listener.onOpen();
        });
        addView(actionView);

        closeView = new TextView(context);
        closeView.setText("×");
        closeView.setTextColor(0xFFB6BDCC);
        closeView.setTextSize(20);
        closeView.setGravity(Gravity.CENTER);
        closeView.setPadding(dp(8), dp(2), dp(8), dp(2));
        closeView.setOnClickListener(v -> {
            hide();
            listener.onDismiss();
        });
        addView(closeView);

        setOnClickListener(v -> {
            if (!running) listener.onOpen();
        });
    }

    /** running=true 显示“停止”；running=false 且 phase 非空时显示结果；phase 为空则隐藏。 */
    public void setState(boolean running, String phase, String detail, int step, int max) {
        this.running = running;
        if (!running && (phase == null || phase.isEmpty())) {
            hide();
            return;
        }
        setVisibility(VISIBLE);
        String title = phase == null ? "" : phase;
        if (running && step > 0) title += "  ·  " + step + "/" + max;
        phaseView.setText(title);
        detailView.setText(detail == null ? "" : detail);
        detailView.setVisibility(detail == null || detail.isEmpty() ? GONE : VISIBLE);
        if (running) {
            actionView.setText("停止");
            actionView.setTextColor(0xFFF87171);
            closeView.setVisibility(GONE);
            startPulse();
        } else {
            actionView.setText("查看");
            actionView.setTextColor(PURPLE);
            closeView.setVisibility(VISIBLE);
            stopPulse();
        }
    }

    public void hide() {
        stopPulse();
        setVisibility(GONE);
    }

    private void startPulse() {
        if (pulse != null) return;
        pulse = ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.25f);
        pulse.setDuration(700);
        pulse.setRepeatCount(ObjectAnimator.INFINITE);
        pulse.setRepeatMode(ObjectAnimator.REVERSE);
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) {
            pulse.cancel();
            pulse = null;
        }
        dot.setAlpha(1f);
    }

    @Override
    protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
