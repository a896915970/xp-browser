package com.xpbrowser.app.ui;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.xpbrowser.app.ai.AiAgentSession;
import com.xpbrowser.app.ai.AiChatStore;
import com.xpbrowser.app.ai.AiConfig;
import com.xpbrowser.app.core.ThemeManager;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * AI 面板：对话、任务记录、导出。
 * 发出任务后会自动回到浏览器，让你直接看着 AI 在页面上操作（浏览器底部有状态条，可随时停止）。
 */
public class AiActivity extends Activity {
    private static final int PURPLE = 0xFF8B5CF6;
    private static final int RED = 0xFFEF4444;
    private static final int GREEN = 0xFF22C55E;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AiAgentSession session = AiAgentSession.get();
    private AiConfig aiConfig;

    private LinearLayout chat;
    private ScrollView scroll;
    private View emptyState;
    private EditText input;
    private TextView sendButton;
    private TextView subtitle;
    private LinearLayout workingRow;
    private TextView workingText;
    private View workingDot;
    private ObjectAnimator dotPulse;
    private int rendered;

    private final AiAgentSession.Listener sessionListener = new AiAgentSession.Listener() {
        @Override public void onMessage(String role, String text) {
            addMessage(role, text);
        }
        @Override public void onRunningChanged(boolean running) {
            setRunningUi(running);
        }
        @Override public void onProgress(String phase, String detail, int step, int max) {
            if (workingText != null) {
                workingText.setText(phase + (step > 0 ? "  ·  " + step + "/" + max : ""));
            }
        }
    };

    // ------------------------------------------------------------------ 生命周期

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(ThemeManager.isLight(this)
                ? com.xpbrowser.app.R.style.Theme_XPBrowser_Light
                : com.xpbrowser.app.R.style.Theme_XPBrowser);
        super.onCreate(savedInstanceState);
        aiConfig = AiConfig.load(this);
        setContentView(buildUi());
        setupWindow();
        reloadHistory();
    }

    /** 以存储为准重绘全部消息（后台期间 AI 可能已经写入了新的消息）。 */
    private void reloadHistory() {
        List<AiChatStore.Message> all = AiChatStore.load(this);
        chat.removeAllViews();
        rendered = 0;
        for (AiChatStore.Message m : all) addMessage(m.role, m.text);
        refreshEmpty();
    }

    @Override
    protected void onResume() {
        super.onResume();
        aiConfig = AiConfig.load(this);
        refreshSubtitle();
        if (AiChatStore.load(this).size() != rendered) reloadHistory();
        session.attach(sessionListener);
        setRunningUi(session.isRunning());
    }

    @Override
    protected void onPause() {
        super.onPause();
        session.detach(sessionListener);
    }

    @Override
    protected void onDestroy() {
        if (dotPulse != null) dotPulse.cancel();
        super.onDestroy();
    }

    private void setupWindow() {
        getWindow().setDecorFitsSystemWindows(false);
        View decor = getWindow().getDecorView();
        WindowInsetsController c = decor.getWindowInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) setupWindow();
    }

    // ------------------------------------------------------------------ 界面

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ThemeManager.bg(this));
        // 手动处理刘海、系统栏和输入法，保证键盘弹出时输入框不会被挡住
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return insets;
        });

        root.addView(buildHeader());

        FrameLayout content = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        chat = new LinearLayout(this);
        chat.setOrientation(LinearLayout.VERTICAL);
        chat.setPadding(dp(14), dp(6), dp(14), dp(16));
        scroll.addView(chat, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        emptyState = buildEmptyState();
        content.addView(emptyState, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildWorkingRow());
        root.addView(buildInputBar());
        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(6), dp(8), dp(8), dp(8));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(ThemeManager.text(this));
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("AI 助手");
        title.setTextColor(ThemeManager.text(this));
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBox.addView(title);
        subtitle = new TextView(this);
        subtitle.setTextSize(11);
        subtitle.setSingleLine(true);
        titleBox.addView(subtitle);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView more = new TextView(this);
        more.setText("⋯");
        more.setTextSize(24);
        more.setTextColor(ThemeManager.text(this));
        more.setGravity(Gravity.CENTER);
        more.setOnClickListener(this::showMenu);
        header.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return header;
    }

    private void refreshSubtitle() {
        if (subtitle == null) return;
        if (aiConfig != null && aiConfig.isConfigured()) {
            subtitle.setText("● " + aiConfig.model);
            subtitle.setTextColor(GREEN);
            subtitle.setOnClickListener(null);
        } else {
            subtitle.setText("未配置 AI 接口 · 点此设置");
            subtitle.setTextColor(0xFFF59E0B);
            subtitle.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        }
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "导出对话");
        menu.getMenu().add(0, 2, 1, "AI 接口设置");
        menu.getMenu().add(0, 3, 2, "清空对话");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: showExportDialog(); break;
                case 2: startActivity(new Intent(this, SettingsActivity.class)); break;
                case 3: confirmClearChat(); break;
            }
            return true;
        });
        menu.show();
    }

    private View buildEmptyState() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(48), dp(24), dp(24));

        TextView avatar = new TextView(this);
        avatar.setText("AI");
        avatar.setTextColor(Color.WHITE);
        avatar.setTextSize(20);
        avatar.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable av = new GradientDrawable();
        av.setShape(GradientDrawable.OVAL);
        av.setColor(PURPLE);
        avatar.setBackground(av);
        box.addView(avatar, new LinearLayout.LayoutParams(dp(60), dp(60)));

        TextView title = new TextView(this);
        title.setText("想让我帮你做什么？");
        title.setTextColor(ThemeManager.text(this));
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(16), 0, dp(6));
        box.addView(title);

        TextView hint = new TextView(this);
        hint.setText("我会直接在你正在看的页面上操作，\n每一步都会高亮显示，你可以随时停止。");
        hint.setTextColor(ThemeManager.subtext(this));
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(0, 1.2f);
        box.addView(hint);

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.VERTICAL);
        chips.setGravity(Gravity.CENTER_HORIZONTAL);
        chips.setPadding(0, dp(24), 0, 0);
        chips.addView(chip("总结这个页面", true));
        chips.addView(chip("这个页面有哪些重要链接？", true));
        chips.addView(chip("把这个页面加入书签", true));
        chips.addView(chip("帮我在页面里搜索 ", false));
        box.addView(chips);
        return box;
    }

    private TextView chip(String text, boolean sendNow) {
        TextView chip = new TextView(this);
        chip.setText(text.trim());
        chip.setTextColor(ThemeManager.text(this));
        chip.setTextSize(13);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.barButton(this));
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), ThemeManager.barStroke(this));
        chip.setBackground(bg);
        chip.setOnClickListener(v -> {
            if (sendNow) {
                input.setText(text);
                sendInput();
            } else {
                input.setText(text);
                input.setSelection(input.getText().length());
                input.requestFocus();
            }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(5), 0, dp(5));
        chip.setLayoutParams(p);
        return chip;
    }

    private View buildWorkingRow() {
        workingRow = new LinearLayout(this);
        workingRow.setGravity(Gravity.CENTER_VERTICAL);
        workingRow.setPadding(dp(18), dp(8), dp(12), dp(8));
        workingRow.setVisibility(View.GONE);
        workingDot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(PURPLE);
        workingDot.setBackground(d);
        LinearLayout.LayoutParams dp1 = new LinearLayout.LayoutParams(dp(9), dp(9));
        dp1.setMargins(0, 0, dp(10), 0);
        workingRow.addView(workingDot, dp1);
        workingText = new TextView(this);
        workingText.setText("AI 正在操作页面…");
        workingText.setTextColor(ThemeManager.subtext(this));
        workingText.setTextSize(12);
        workingRow.addView(workingText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView stop = new TextView(this);
        stop.setText("停止");
        stop.setTextColor(RED);
        stop.setTextSize(13);
        stop.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        stop.setPadding(dp(12), dp(6), dp(12), dp(6));
        stop.setOnClickListener(v -> session.stop("已手动停止 AI 任务。"));
        workingRow.addView(stop);
        return workingRow;
    }

    private View buildInputBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.BOTTOM);
        bar.setPadding(dp(12), dp(6), dp(12), dp(12));

        input = new EditText(this);
        input.setHint("告诉 AI 你想做什么…");
        input.setTextColor(ThemeManager.text(this));
        input.setHintTextColor(ThemeManager.subtext(this));
        input.setTextSize(15);
        input.setMaxLines(4);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        GradientDrawable field = new GradientDrawable();
        field.setColor(ThemeManager.field(this));
        field.setCornerRadius(dp(24));
        field.setStroke(dp(1), ThemeManager.barStroke(this));
        input.setBackground(field);
        input.setPadding(dp(18), dp(12), dp(18), dp(12));
        bar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendButton = new TextView(this);
        sendButton.setTextColor(Color.WHITE);
        sendButton.setTextSize(20);
        sendButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        sendButton.setGravity(Gravity.CENTER);
        sendButton.setOnClickListener(v -> {
            if (session.isRunning()) session.stop("已手动停止 AI 任务。");
            else sendInput();
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(46), dp(46));
        sp.setMargins(dp(8), 0, 0, 0);
        bar.addView(sendButton, sp);
        styleSendButton(false);
        return bar;
    }

    private void styleSendButton(boolean running) {
        sendButton.setText(running ? "■" : "↑");
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(running ? RED : PURPLE);
        sendButton.setBackground(bg);
    }

    private void setRunningUi(boolean running) {
        if (sendButton == null) return;
        styleSendButton(running);
        workingRow.setVisibility(running ? View.VISIBLE : View.GONE);
        if (running) {
            if (dotPulse == null) {
                dotPulse = ObjectAnimator.ofFloat(workingDot, "alpha", 1f, 0.25f);
                dotPulse.setDuration(700);
                dotPulse.setRepeatCount(ObjectAnimator.INFINITE);
                dotPulse.setRepeatMode(ObjectAnimator.REVERSE);
                dotPulse.start();
            }
        } else if (dotPulse != null) {
            dotPulse.cancel();
            dotPulse = null;
            workingDot.setAlpha(1f);
        }
    }

    // ------------------------------------------------------------------ 发送

    private void sendInput() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "请输入内容", Toast.LENGTH_SHORT).show();
            return;
        }
        if (session.isRunning()) {
            session.stop("已手动停止 AI 任务。");
            return;
        }
        input.setText("");
        AiChatStore.append(this, "user", text);
        addMessage("user", text);
        session.start(this, text, sessionListener);
        if (session.isRunning()) {
            // 任务已开始：回到浏览器，让用户直接看 AI 操作页面
            handler.postDelayed(this::finish, 350);
        }
    }

    // ------------------------------------------------------------------ 消息渲染

    private void addMessage(String role, String text) {
        if (chat == null || text == null) return;
        View view;
        if ("user".equals(role)) view = userBubble(text);
        else if ("step".equals(role)) view = stepRow(text);
        else view = assistantBubble(text);
        chat.addView(view);
        rendered++;
        refreshEmpty();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void refreshEmpty() {
        if (emptyState != null) {
            emptyState.setVisibility(chat.getChildCount() == 0 ? View.VISIBLE : View.GONE);
        }
    }

    private View userBubble(String text) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.END);
        wrap.setPadding(dp(48), dp(6), 0, dp(6));
        TextView bubble = bubbleText(text, Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PURPLE);
        bg.setCornerRadii(radii(18, 18, 5, 18));
        bubble.setBackground(bg);
        wrap.addView(bubble);
        return wrap;
    }

    private View assistantBubble(String text) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.START | Gravity.TOP);
        wrap.setPadding(0, dp(6), dp(32), dp(6));
        TextView avatar = new TextView(this);
        avatar.setText("AI");
        avatar.setTextColor(Color.WHITE);
        avatar.setTextSize(10);
        avatar.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable av = new GradientDrawable();
        av.setShape(GradientDrawable.OVAL);
        av.setColor(PURPLE);
        avatar.setBackground(av);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(28), dp(28));
        ap.setMargins(0, dp(2), dp(8), 0);
        wrap.addView(avatar, ap);

        TextView bubble = bubbleText("", ThemeManager.text(this));
        bubble.setText(renderMd(text));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.barButton(this));
        bg.setCornerRadii(radii(5, 18, 18, 18));
        bg.setStroke(dp(1), ThemeManager.barStroke(this));
        bubble.setBackground(bg);
        wrap.addView(bubble);
        return wrap;
    }

    private TextView bubbleText(String text, int color) {
        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextSize(15);
        bubble.setLineSpacing(0, 1.15f);
        bubble.setTextColor(color);
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.80));
        bubble.setTextIsSelectable(true);
        bubble.setOnLongClickListener(v -> {
            copyToClipboard(text.isEmpty() ? bubble.getText().toString() : text);
            return true;
        });
        return bubble;
    }

    /** AI 执行过程的一行记录：✓ 成功（绿）、✗ 失败（红）。 */
    private View stepRow(String text) {
        TextView row = new TextView(this);
        int color = ThemeManager.subtext(this);
        String shown = text;
        if (text.startsWith("✓")) { color = GREEN; shown = "✓" + text.substring(1); }
        else if (text.startsWith("✗")) { color = RED; shown = "✗" + text.substring(1); }
        row.setText(shown);
        row.setTextColor(color);
        row.setTextSize(12);
        row.setPadding(dp(38), dp(2), dp(16), dp(2));
        return row;
    }

    private float[] radii(int tl, int tr, int br, int bl) {
        float a = dp(tl), b = dp(tr), c = dp(br), d = dp(bl);
        return new float[]{a, a, b, b, c, c, d, d};
    }

    /** 轻量 Markdown：**粗体**、`代码`、- 列表、# 标题。 */
    private CharSequence renderMd(String src) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = src.split("\n", -1);
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            boolean heading = false;
            if (line.startsWith("# ") || line.startsWith("## ") || line.startsWith("### ")) {
                line = line.replaceFirst("^#+\\s+", "");
                heading = true;
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                line = "• " + line.substring(2);
            }
            int lineStart = out.length();
            appendInline(out, line);
            if (heading) out.setSpan(new StyleSpan(Typeface.BOLD), lineStart, out.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (li < lines.length - 1) out.append('\n');
        }
        return out;
    }

    private void appendInline(SpannableStringBuilder out, String line) {
        int i = 0;
        while (i < line.length()) {
            if (line.startsWith("**", i)) {
                int j = line.indexOf("**", i + 2);
                if (j > i + 2) {
                    int s = out.length();
                    out.append(line, i + 2, j);
                    out.setSpan(new StyleSpan(Typeface.BOLD), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = j + 2;
                    continue;
                }
            }
            if (line.charAt(i) == '`') {
                int j = line.indexOf('`', i + 1);
                if (j > i + 1) {
                    int s = out.length();
                    out.append(line, i + 1, j);
                    out.setSpan(new TypefaceSpan("monospace"), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(0x22888888), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = j + 1;
                    continue;
                }
            }
            out.append(line.charAt(i));
            i++;
        }
    }

    // ------------------------------------------------------------------ 清空 / 导出

    private void confirmClearChat() {
        new AlertDialog.Builder(this)
                .setTitle("清空 AI 对话")
                .setMessage("会删除当前所有聊天记录，确定吗？")
                .setPositiveButton("清空", (d, w) -> {
                    AiChatStore.clear(this);
                    chat.removeAllViews();
                    rendered = 0;
                    refreshEmpty();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showExportDialog() {
        if (AiChatStore.load(this).isEmpty()) {
            Toast.makeText(this, "还没有可导出的对话", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = {"复制到剪贴板", "分享…", "保存为文件（下载/XP浏览器）"};
        new AlertDialog.Builder(this)
                .setTitle("导出对话（Markdown）")
                .setItems(items, (d, which) -> {
                    String md = buildExport();
                    switch (which) {
                        case 0:
                            copyToClipboard(md);
                            break;
                        case 1:
                            shareText(md);
                            break;
                        case 2:
                            saveToDownloads(md);
                            break;
                    }
                })
                .show();
    }

    /** 导出内容：不包含 API 地址和密钥，只有模型名、时间和对话。 */
    private String buildExport() {
        List<AiChatStore.Message> list = AiChatStore.load(this);
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        StringBuilder sb = new StringBuilder();
        sb.append("# XP浏览器 AI 对话记录\n\n");
        sb.append("导出时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date())).append("\n");
        if (aiConfig != null && aiConfig.isConfigured()) {
            sb.append("模型：").append(aiConfig.model).append("\n");
        }
        sb.append("消息数：").append(list.size()).append("\n\n---\n\n");
        String lastDay = "";
        boolean prevStep = false;
        for (AiChatStore.Message m : list) {
            if (m.time > 0) {
                String d = day.format(new Date(m.time));
                if (!d.equals(lastDay)) {
                    if (prevStep) { sb.append("\n"); prevStep = false; }
                    sb.append("## ").append(d).append("\n\n");
                    lastDay = d;
                }
            }
            if ("step".equals(m.role)) {
                sb.append("> ").append(m.text.replace('\n', ' ')).append("  \n");
                prevStep = true;
                continue;
            }
            if (prevStep) { sb.append("\n"); prevStep = false; }
            String who = "user".equals(m.role) ? "我" : "AI";
            sb.append("**").append(who).append("**");
            if (m.time > 0) sb.append("  ").append(time.format(new Date(m.time)));
            sb.append("\n\n").append(m.text).append("\n\n");
        }
        return sb.toString();
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("XP AI", text));
        Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
    }

    private void shareText(String md) {
        if (md.length() > 150_000) {
            Toast.makeText(this, "内容较大，请改用“保存为文件”", Toast.LENGTH_LONG).show();
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "XP浏览器 AI 对话记录");
        send.putExtra(Intent.EXTRA_TEXT, md);
        startActivity(Intent.createChooser(send, "分享对话"));
    }

    private void saveToDownloads(String md) {
        String name = "XP-AI对话-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(new Date()) + ".md";
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/markdown");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/XP浏览器");
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("无法创建文件");
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("无法写入文件");
                out.write(md.getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(this, "已保存：下载/XP浏览器/" + name, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "保存失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
