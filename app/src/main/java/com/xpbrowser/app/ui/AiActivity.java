package com.xpbrowser.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.xpbrowser.app.ai.AiAgentSession;
import com.xpbrowser.app.ai.AiChatStore;
import com.xpbrowser.app.ai.AiClient;
import com.xpbrowser.app.ai.AiConfig;
import com.xpbrowser.app.ai.AutomationController;
import com.xpbrowser.app.ai.WebViewAutomationController;
import com.xpbrowser.app.browser.BrowserSession;
import com.xpbrowser.app.core.ThemeManager;
import com.xpbrowser.app.core.XpLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

public class AiActivity extends Activity {
    private LinearLayout chat;
    private ScrollView scroll;
    private EditText input;
    private final AutomationController automation = new WebViewAutomationController();
    private AiConfig aiConfig;
    private static final int MAX_AGENT_STEPS = 8;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean agentRunning;
    private int agentStep;
    private TextView stopButton;
    private TextView sendButton;
    private ProgressBar agentSpinner;
    private WebView agentWebView;
    private String agentStartUrl = "about:blank";
    private final AiAgentSession agentSession = AiAgentSession.get();
    private final AiAgentSession.Listener sessionListener = new AiAgentSession.Listener() {
        @Override public void onMessage(String role, String text) {
            if ("assistant".equals(role)) addBubble(text, false);
            else addBubble(text, true);
        }
        @Override public void onRunningChanged(boolean running) {
            setAgentUi(running);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        aiConfig = AiConfig.load(this);
        agentSession.attach(sessionListener);
        setAgentUi(agentSession.isRunning());
    }

    @Override
    protected void onPause() {
        super.onPause();
        agentSession.detach(sessionListener);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(com.xpbrowser.app.core.ThemeManager.isLight(this)
                ? com.xpbrowser.app.R.style.Theme_XPBrowser_Light
                : com.xpbrowser.app.R.style.Theme_XPBrowser);
        super.onCreate(savedInstanceState);
        aiConfig = AiConfig.load(this);
        setContentView(buildUi());
        enterImmersive();
        List<AiChatStore.Message> history = AiChatStore.load(this);
        for (AiChatStore.Message message : history) {
            addBubble(message.text, "user".equals(message.role));
        }
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ThemeManager.bg(this));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), dp(16), dp(16), dp(10));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(ThemeManager.text(this));
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(52), dp(48)));
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("AI 助手");
        title.setTextColor(ThemeManager.text(this));
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleBox.addView(title);
        TextView sub = new TextView(this);
        sub.setText("实验性功能 · 待完善");
        sub.setTextColor(ThemeManager.subtext(this));
        sub.setTextSize(11);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stopButton = new TextView(this);
        stopButton.setText("停止");
        stopButton.setTextColor(0xFFEF4444);
        stopButton.setTextSize(13);
        stopButton.setPadding(dp(10), dp(8), dp(8), dp(8));
        stopButton.setVisibility(View.GONE);
        stopButton.setOnClickListener(v -> agentSession.stop("已手动停止 AI 任务。"));
        header.addView(stopButton);

        TextView settings = new TextView(this);
        settings.setText("设置");
        settings.setTextColor(ThemeManager.accent(this));
        settings.setTextSize(13);
        settings.setPadding(dp(12), dp(8), dp(8), dp(8));
        settings.setOnClickListener(v -> startActivity(new android.content.Intent(this, SettingsActivity.class)));
        header.addView(settings);
        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(0xFFEF4444);
        clear.setTextSize(13);
        clear.setPadding(dp(10), dp(8), dp(8), dp(8));
        clear.setOnClickListener(v -> confirmClearChat());
        header.addView(clear);
        root.addView(header);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        chat = new LinearLayout(this);
        chat.setOrientation(LinearLayout.VERTICAL);
        chat.setPadding(dp(16), dp(4), dp(16), dp(20));
        scroll.addView(chat, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout inputBar = new LinearLayout(this);
        inputBar.setGravity(Gravity.CENTER_VERTICAL);
        inputBar.setPadding(dp(12), dp(6), dp(12), dp(16));
        input = new EditText(this);
        input.setHint("告诉 AI 你想做什么，例如：总结这个页面");
        input.setTextColor(ThemeManager.text(this));
        input.setHintTextColor(ThemeManager.subtext(this));
        input.setTextSize(14);
        input.setSingleLine(false);
        input.setMaxLines(3);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        GradientDrawable field = new GradientDrawable();
        field.setColor(ThemeManager.field(this));
        field.setCornerRadius(dp(18));
        field.setStroke(dp(1), ThemeManager.barStroke(this));
        input.setBackground(field);
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        inputBar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        agentSpinner = new ProgressBar(this);
        agentSpinner.setIndeterminate(true);
        agentSpinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(dp(28), dp(28));
        spinnerParams.setMargins(dp(6), 0, dp(2), 0);
        inputBar.addView(agentSpinner, spinnerParams);
        sendButton = new TextView(this);
        sendButton.setText("发送");
        sendButton.setTextColor(Color.WHITE);
        sendButton.setTextSize(14);
        sendButton.setGravity(Gravity.CENTER);
        GradientDrawable sendBg = new GradientDrawable();
        sendBg.setColor(ThemeManager.accent(this));
        sendBg.setCornerRadius(dp(18));
        sendButton.setBackground(sendBg);
        sendButton.setPadding(dp(18), dp(11), dp(18), dp(11));
        sendButton.setOnClickListener(v -> {
            if (agentSession.isRunning()) agentSession.stop("已手动停止 AI 任务。");
            else sendInput();
        });
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendParams.setMargins(dp(8), 0, 0, 0);
        inputBar.addView(sendButton, sendParams);
        root.addView(inputBar);
        return root;
    }

    private TextView chip(String text, View.OnClickListener listener) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextColor(ThemeManager.text(this));
        chip.setTextSize(12);
        chip.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ThemeManager.barButton(this));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), ThemeManager.barStroke(this));
        chip.setBackground(bg);
        chip.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(4), 0, dp(4), 0);
        chip.setLayoutParams(params);
        return chip;
    }

    private void sendInput() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "请输入内容", Toast.LENGTH_SHORT).show();
            return;
        }
        if (agentSession.isRunning()) {
            agentSession.stop("已手动停止 AI 任务。");
            return;
        }
        input.setText("");
        addUser(text);
        if (aiConfig != null && aiConfig.isConfigured()) {
            agentSession.start(this, text, sessionListener);
        } else {
            addAssistant("还没有配置 AI 接口，无法执行你的指令。\n请点右上角“设置” → “AI 接口”填写接口地址、模型和 API Key。");
        }
    }

    private void startAgent(String instruction) {
        WebView foreground = BrowserSession.getActive();
        agentStartUrl = foreground != null && foreground.getUrl() != null ? foreground.getUrl() : "about:blank";
        if (agentWebView == null) {
            agentWebView = new WebView(this);
            agentWebView.getSettings().setJavaScriptEnabled(true);
            agentWebView.getSettings().setDomStorageEnabled(true);
            agentWebView.getSettings().setUserAgentString("Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Mobile Safari/537.36");
            agentWebView.setWebViewClient(new android.webkit.WebViewClient());
        }
        agentRunning = true;
        agentStep = 0;
        setAgentUi(true);
        addAssistant("开始执行任务。AI 会在后台网页中操作，不改变你当前正在看的页面。");
        agentWebView.loadUrl(agentStartUrl);
        handler.postDelayed(() -> runAgentStep(instruction, 0), 1500);
    }

    private void setAgentUi(boolean running) {
        if (sendButton != null) {
            sendButton.setText(running ? "停止" : "发送");
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(running ? 0xFFEF4444 : ThemeManager.accent(this));
            bg.setCornerRadius(dp(18));
            sendButton.setBackground(bg);
        }
        if (agentSpinner != null) agentSpinner.setVisibility(running ? View.VISIBLE : View.GONE);
        if (stopButton != null) stopButton.setVisibility(running ? View.VISIBLE : View.GONE);
    }

    private void runAgentStep(String instruction, int step) {
        if (!agentRunning) return;
        if (step >= MAX_AGENT_STEPS) {
            stopAgent("已达到最大步骤数，任务停止。");
            return;
        }
        agentStep = step;
        WebView webView = agentWebView;
        if (webView == null) {
            stopAgent("后台网页已关闭，任务停止。");
            return;
        }
        XpLog.i("AI", "agent step=" + (step + 1) + " url=" + webView.getUrl());
        automation.observe(webView, new AutomationController.Callback() {
            @Override public void onResult(String snapshot) {
                if (agentRunning) requestAgent(instruction, snapshot, step);
            }
            @Override public void onError(String message) {
                if (agentRunning) stopAgent("读取页面失败：" + message);
            }
        });
    }

    private void requestAgent(String instruction, String snapshot, int step) {
        try {
            JSONArray messages = new JSONArray();
            JSONObject system = new JSONObject();
            system.put("role", "system");
            system.put("content", "你是 XP浏览器里的网页自动化代理。你会收到当前页面快照和用户任务。"
                    + "只输出一个 JSON 对象，不要输出 markdown，格式："
                    + "{\"reply\":\"给用户看的简短中文说明\",\"done\":false,\"actions\":[{\"type\":\"clickText\",\"text\":\"登录\"}]}。"
                    + "可用动作："
                    + "click(selector), clickText(text), type(selector,text,submit), scroll(dy), navigate(url), wait(ms), script(code), back()。"
                    + "每次只做当前页面能做的动作；需要去另一个网页时用 navigate，下一轮你会收到新页面快照。"
                    + "任务完成或无需继续时 done=true 且 actions 为空数组。"
                    + "尽量避免一次性给出很多动作；点击/跳转后系统会重新读取页面。"
                    + "禁止未经用户明确确认执行支付、密码、删除、下单等高风险操作。不要访问本地文件或设备隐私数据。"
                    + "reply 用简短中文，不要重复整页内容。");
            messages.put(system);
            List<AiChatStore.Message> history = AiChatStore.load(this);
            int start = Math.max(0, history.size() - 8);
            for (int i = start; i < history.size(); i++) {
                AiChatStore.Message message = history.get(i);
                if (message.text.startsWith("开始执行") || message.text.startsWith("正在读取")) continue;
                JSONObject old = new JSONObject();
                old.put("role", message.role);
                old.put("content", message.text);
                messages.put(old);
            }
            JSONObject page = new JSONObject();
            page.put("role", "user");
            String safeSnapshot = snapshot == null ? "" : snapshot;
            if (safeSnapshot.length() > 14000) safeSnapshot = safeSnapshot.substring(0, 14000);
            page.put("content", "用户任务：" + instruction + "\n当前是第 " + (step + 1) + " 步。\n"
                    + "当前页面快照：\n" + safeSnapshot);
            messages.put(page);
            AiClient.chat(this, aiConfig, messages, new AiClient.Callback() {
                @Override public void onResult(String content) {
                    if (agentRunning) handleAgentResult(content, instruction, step);
                }
                @Override public void onError(String message) {
                    if (agentRunning) stopAgent("AI 请求失败：" + message);
                }
            });
        } catch (Exception e) {
            stopAgent("AI 请求构造失败：" + e.getMessage());
        }
    }

    private void handleAgentResult(String content, String instruction, int step) {
        String json = content == null ? "" : content.trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) json = json.substring(start, end + 1);
        try {
            JSONObject object = new JSONObject(json);
            String reply = object.optString("reply", "").trim();
            if (!reply.isEmpty()) addAssistant(reply);
            boolean done = object.optBoolean("done", false);
            JSONArray actions = object.optJSONArray("actions");
            if (done || actions == null || actions.length() == 0) {
                stopAgent("");
                return;
            }
            executeAgentActions(agentWebView, actions, 0, instruction, step);
        } catch (Exception e) {
            if (content != null && !content.trim().isEmpty()) addAssistant(content);
            stopAgent("");
        }
    }

    private void executeAgentActions(WebView webView, JSONArray actions, int index, String instruction, int step) {
        if (!agentRunning) return;
        if (webView == null) { stopAgent("网页已关闭，任务停止。"); return; }
        if (index >= actions.length()) {
            scheduleNextStep(instruction, step, 1800);
            return;
        }
        JSONObject action = actions.optJSONObject(index);
        if (action == null) { executeAgentActions(webView, actions, index + 1, instruction, step); return; }
        String type = action.optString("type", "");
        XpLog.i("AI", "agent action " + type);
        if ("navigate".equals(type)) {
            String url = action.optString("url", "");
            if (!url.isEmpty()) webView.loadUrl(url);
            scheduleNextStep(instruction, step, 2500);
            return;
        }
        if ("script".equals(type)) {
            automation.runScript(webView, action.optString("code", ""), new AutomationController.Callback() {
                @Override public void onResult(String result) { executeAgentActions(webView, actions, index + 1, instruction, step); }
                @Override public void onError(String message) { addAssistant("脚本失败：" + message); executeAgentActions(webView, actions, index + 1, instruction, step); }
            });
            return;
        }
        automation.act(webView, action, new AutomationController.Callback() {
            @Override public void onResult(String result) {
                XpLog.i("AI", "action result " + result);
                executeAgentActions(webView, actions, index + 1, instruction, step);
            }
            @Override public void onError(String message) {
                addAssistant("动作失败：" + message);
                executeAgentActions(webView, actions, index + 1, instruction, step);
            }
        });
    }

    private void scheduleNextStep(String instruction, int step, long delayMs) {
        if (!agentRunning) return;
        handler.postDelayed(() -> {
            if (agentRunning) runAgentStep(instruction, step + 1);
        }, delayMs);
    }

    private void stopAgent(String message) {
        if (!agentRunning && (message == null || message.isEmpty())) return;
        agentRunning = false;
        setAgentUi(false);
        if (message != null && !message.isEmpty()) addAssistant(message);
        XpLog.i("AI", "agent stopped: " + message);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (agentWebView != null) {
            agentWebView.stopLoading();
            agentWebView.destroy();
            agentWebView = null;
        }
    }

    private void runQuick(String command) {
        WebView webView = BrowserSession.getActive();
        if (webView == null) {
            addAssistant("当前没有打开的网页。请先在浏览器里打开一个页面。");
            return;
        }
        String text = command.trim();
        if (text.contains("读取") || text.contains("总结") || text.contains("摘要")) {
            addAssistant("正在读取页面…");
            automation.observe(webView, new AutomationController.Callback() {
                @Override public void onResult(String json) { showSnapshot(json, text.contains("读取")); }
                @Override public void onError(String message) { addAssistant("读取失败：" + message); }
            });
        } else if (text.contains("到底")) {
            actScroll(webView, 4000);
        } else if (text.contains("顶部")) {
            actScroll(webView, -99999);
        } else if (text.startsWith("打开 ")) {
            String url = text.substring(3).trim();
            webView.loadUrl(url.startsWith("http") ? url : "https://" + url);
            addAssistant("已打开：" + url);
        } else if (text.startsWith("点击 ")) {
            clickByText(webView, text.substring(3).trim());
        } else {
            addAssistant("我暂时还不能理解复杂自由指令。\n\n你可以：\n• 点上方快捷按钮\n• 说“读取页面”“总结正文”“滚动到底”\n• 说“点击 登录”\n• 点“运行脚本”执行自定义 JS\n\n接入 AI 模型后，这里会变成真正的对话控制。");
        }
    }

    private void actScroll(WebView webView, int dy) {
        try {
            JSONObject action = new JSONObject();
            action.put("type", "scroll");
            action.put("dy", dy);
            automation.act(webView, action, new AutomationController.Callback() {
                @Override public void onResult(String result) { addAssistant("已滚动页面。"); }
                @Override public void onError(String message) { addAssistant("滚动失败：" + message); }
            });
        } catch (Exception e) {
            addAssistant("动作失败：" + e.getMessage());
        }
    }

    private void clickByText(WebView webView, String text) {
        String js = "(function(){var t=" + JSONObject.quote(text) + ";"
                + "var all=document.querySelectorAll('a,button,input[type=submit],[role=button]');"
                + "for(var i=0;i<all.length;i++){var el=all[i];var s=(el.innerText||el.value||'').trim();"
                + "if(s.indexOf(t)>=0){el.click();return '已点击: '+s;}}return '未找到: '+t;})();";
        automation.runScript(webView, js, new AutomationController.Callback() {
            @Override public void onResult(String result) { addAssistant(result); }
            @Override public void onError(String message) { addAssistant("点击失败：" + message); }
        });
    }

    private void showSnapshot(String json, boolean full) {
        try {
            String raw = json;
            if (raw != null && raw.startsWith("\"") && raw.endsWith("\"")) {
                raw = new JSONObject("{\"v\":" + raw + "}").getString("v");
            }
            JSONObject object = new JSONObject(raw);
            String title = object.optString("title", "");
            String url = object.optString("url", "");
            String body = object.optString("text", "").replaceAll("\\s+", " ").trim();
            if (!full && body.length() > 600) body = body.substring(0, 600) + "…";
            StringBuilder result = new StringBuilder();
            result.append("页面：").append(title.isEmpty() ? url : title).append("\n");
            result.append(url).append("\n\n");
            result.append(body.isEmpty() ? "页面没有可读取的正文。" : body);
            addAssistant(result.toString());
        } catch (Exception e) {
            addAssistant("页面读取成功，但解析失败。");
        }
    }

    private void showScriptDialog() {
        WebView webView = BrowserSession.getActive();
        if (webView == null) {
            addAssistant("当前没有打开的网页。");
            return;
        }
        EditText script = new EditText(this);
        script.setText("document.title");
        script.setMinLines(5);
        script.setGravity(Gravity.TOP | Gravity.START);
        script.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        script.setTextColor(ThemeManager.text(this));
        new AlertDialog.Builder(this)
                .setTitle("运行脚本")
                .setView(script)
                .setPositiveButton("运行", (d, w) -> {
                    addAssistant("正在运行脚本…");
                    automation.runScript(webView, script.getText().toString(),
                            new AutomationController.Callback() {
                                @Override public void onResult(String result) { addAssistant("脚本结果：\n" + result); }
                                @Override public void onError(String message) { addAssistant("脚本失败：" + message); }
                            });
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void addUser(String text) {
        AiChatStore.append(this, "user", text);
        addBubble(text, true);
    }

    private void addAssistant(String text) {
        AiChatStore.append(this, "assistant", text);
        addBubble(text, false);
    }

    private String welcomeText() {
        if (aiConfig != null && aiConfig.isConfigured()) {
            return "我是 XP 页面助手，已连接 AI 接口。\n\n你可以直接说：\n• 总结这个页面\n• 点击登录按钮\n• 帮我在搜索框输入 XP浏览器\n• 滚动到底部\n\n我会读取页面、规划动作并执行。";
        }
        return "我是 XP 页面助手。\n\n当前还没有配置 AI 接口。\n请点右上角“设置” → “AI 接口”填写接口地址、模型和 API Key。\n\n配置好后，直接告诉我你要做什么即可。";
    }

    private void confirmClearChat() {
        new AlertDialog.Builder(this)
                .setTitle("清空 AI 对话")
                .setMessage("会删除当前所有聊天记录，确定吗？")
                .setPositiveButton("清空", (d, w) -> {
                    AiChatStore.clear(this);
                    chat.removeAllViews();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void addBubble(String text, boolean user) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setGravity(user ? Gravity.END : Gravity.START);
        wrapper.setPadding(0, dp(6), 0, dp(6));
        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextSize(14);
        bubble.setTextColor(user ? Color.WHITE : ThemeManager.text(this));
        bubble.setPadding(dp(15), dp(11), dp(15), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(user ? ThemeManager.accent(this) : ThemeManager.barButton(this));
        bg.setCornerRadius(dp(18));
        if (!user) bg.setStroke(dp(1), ThemeManager.barStroke(this));
        bubble.setBackground(bg);
        bubble.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels * 0.82));
        bubble.setTextIsSelectable(true);
        bubble.setOnLongClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("AI消息", text));
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
            return true;
        });
        wrapper.addView(bubble);
        chat.addView(wrapper);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        XpLog.i("AI", (user ? "user: " : "assistant: ") + text.substring(0, Math.min(80, text.length())));
    }

    private void enterImmersive() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        android.view.WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
        if (c != null) {
            c.hide(android.view.WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
