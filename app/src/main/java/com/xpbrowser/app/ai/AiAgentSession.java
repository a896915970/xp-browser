package com.xpbrowser.app.ai;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.xpbrowser.app.browser.BrowserSession;
import com.xpbrowser.app.core.XpLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * 进程内 AI 后台代理。使用不可见 WebView 执行任务，不依赖 AiActivity 生命周期。
 * 只要 App 进程还存活，切到浏览器页面后任务继续；退出 App 进程则停止。
 */
public final class AiAgentSession {
    public interface Listener {
        void onMessage(String role, String text);
        void onRunningChanged(boolean running);
    }

    private static final AiAgentSession INSTANCE = new AiAgentSession();
    public static AiAgentSession get() { return INSTANCE; }

    private static final int MAX_STEPS = 8;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AutomationController automation = new WebViewAutomationController();
    private Context appContext;
    private WebView webView;
    private boolean running;
    private int step;
    private String instruction;
    private String lastToolResult = "";
    private Listener listener;

    private AiAgentSession() {}

    public boolean isRunning() { return running; }

    public void attach(Listener l) {
        listener = l;
        if (l != null) l.onRunningChanged(running);
    }

    public void detach(Listener l) {
        if (listener == l) listener = null;
    }

    public void start(Context context, String task, Listener l) {
        if (running) {
            if (l != null) l.onMessage("assistant", "AI 正在执行任务，请先停止或等待完成。");
            return;
        }
        appContext = context.getApplicationContext();
        listener = l;
        instruction = task;
        running = true;
        step = 0;
        notifyRunning();
        lastToolResult = "";
        try {
            if (webView == null) {
                webView = new WebView(appContext);
                webView.getSettings().setJavaScriptEnabled(true);
                webView.getSettings().setDomStorageEnabled(true);
                webView.getSettings().setUserAgentString(
                        "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 "
                                + "(KHTML, like Gecko) Chrome/136.0.0.0 Mobile Safari/537.36");
                webView.setWebViewClient(new WebViewClient());
            }
            WebView foreground = BrowserSession.getActive();
            String startUrl = foreground != null && foreground.getUrl() != null
                    ? foreground.getUrl() : "about:blank";
            webView.loadUrl(startUrl);
            handler.postDelayed(() -> runStep(0), 1500);
        } catch (Throwable t) {
            stop("启动后台网页失败：" + t.getMessage());
        }
    }

    public void stop(String reason) {
        if (!running && (reason == null || reason.isEmpty())) return;
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (reason != null && !reason.isEmpty()) notifyMessage("assistant", reason);
        notifyRunning();
        XpLog.i("AiAgent", "stopped: " + reason);
    }

    private void runStep(int currentStep) {
        if (!running) return;
        if (currentStep >= MAX_STEPS) { stop("已达到最大步骤数，任务停止。"); return; }
        if (webView == null) { stop("后台网页已关闭，任务停止。"); return; }
        step = currentStep;
        XpLog.i("AiAgent", "step=" + (step + 1) + " url=" + webView.getUrl());
        automation.observe(webView, new AutomationController.Callback() {
            @Override public void onResult(String snapshot) {
                if (running) request(snapshot, currentStep);
            }
            @Override public void onError(String message) {
                if (running) stop("读取页面失败：" + message);
            }
        });
    }

    private void request(String snapshot, int currentStep) {
        try {
            AiConfig config = AiConfig.load(appContext);
            if (!config.isConfigured()) { stop("AI 接口未配置。"); return; }
            JSONArray messages = new JSONArray();
            JSONObject system = new JSONObject();
            system.put("role", "system");
            system.put("content", "你是 XP浏览器里的网页自动化代理。只输出 JSON 对象，不要 markdown："
                    + "{\"reply\":\"简短中文\",\"done\":false,\"actions\":[{\"type\":\"clickText\",\"text\":\"登录\"}]}。"
                    + "页面动作：click(selector), clickText(text), type(selector,text,submit), scroll(dy), navigate(url), wait(ms), script(code), back()。"
                    + "浏览器工具动作：open_url(url,target=active|background), add_bookmark(url,title,desktop), list_bookmarks, remove_bookmark(url), "
                    + "add_home_shortcut(name,url,icon,desktop), edit_home_shortcut(...), list_home_shortcuts, remove_home_shortcut(url), "
                    + "list_history, clear_history, set_theme(theme=dark|light|system)。"
                    + "每次只做当前页面能做的动作，需要换页用 navigate 或 open_url，下一轮会收到新页面快照。"
                    + "完成时 done=true 且 actions 为空。禁止未经确认执行支付、密码、删除、下单。不要访问本机文件。reply 简短中文。");
            messages.put(system);
            List<AiChatStore.Message> history = AiChatStore.load(appContext);
            int begin = Math.max(0, history.size() - 8);
            for (int i = begin; i < history.size(); i++) {
                AiChatStore.Message message = history.get(i);
                if (message.text.startsWith("开始执行") || message.text.startsWith("正在读取")) continue;
                JSONObject item = new JSONObject();
                item.put("role", message.role);
                item.put("content", message.text);
                messages.put(item);
            }
            JSONObject page = new JSONObject();
            page.put("role", "user");
            String safe = snapshot == null ? "" : snapshot;
            if (safe.length() > 14000) safe = safe.substring(0, 14000);
            page.put("content", "用户任务：" + instruction + "\n当前是第 " + (currentStep + 1)
                    + " 步。\n" + (lastToolResult.isEmpty() ? "" : "上一步工具结果：" + lastToolResult + "\n")
                    + "当前页面快照：\n" + safe);
            messages.put(page);
            AiClient.chat(appContext, config, messages, new AiClient.Callback() {
                @Override public void onResult(String content) {
                    if (running) handle(content, currentStep);
                }
                @Override public void onError(String message) {
                    if (running) stop("AI 请求失败：" + message);
                }
            });
        } catch (Exception e) {
            stop("AI 请求构造失败：" + e.getMessage());
        }
    }

    private void handle(String content, int currentStep) {
        String json = content == null ? "" : content.trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) json = json.substring(start, end + 1);
        try {
            JSONObject object = new JSONObject(json);
            String reply = object.optString("reply", "").trim();
            if (!reply.isEmpty()) notifyMessage("assistant", reply);
            boolean done = object.optBoolean("done", false);
            JSONArray actions = object.optJSONArray("actions");
            if (done || actions == null || actions.length() == 0) { stop(""); return; }
            execute(actions, 0, currentStep);
        } catch (Exception e) {
            if (content != null && !content.trim().isEmpty()) notifyMessage("assistant", content);
            stop("");
        }
    }

    private void execute(JSONArray actions, int index, int currentStep) {
        if (!running) return;
        if (webView == null) { stop("后台网页已关闭，任务停止。"); return; }
        if (index >= actions.length()) { next(currentStep, 1800); return; }
        JSONObject action = actions.optJSONObject(index);
        if (action == null) { execute(actions, index + 1, currentStep); return; }
        String type = action.optString("type", "");
        if (BrowserToolbox.isBrowserTool(type)) {
            lastToolResult = BrowserToolbox.execute(appContext, webView, action);
            XpLog.i("AiAgent", "browser tool " + type + " => " + lastToolResult);
            next(currentStep, 900);
            return;
        }
        if ("navigate".equals(type)) {
            String url = action.optString("url", "");
            if (!url.isEmpty()) webView.loadUrl(url);
            next(currentStep, 2500);
            return;
        }
        if ("script".equals(type)) {
            automation.runScript(webView, action.optString("code", ""), new AutomationController.Callback() {
                @Override public void onResult(String result) { execute(actions, index + 1, currentStep); }
                @Override public void onError(String message) { execute(actions, index + 1, currentStep); }
            });
            return;
        }
        automation.act(webView, action, new AutomationController.Callback() {
            @Override public void onResult(String result) { execute(actions, index + 1, currentStep); }
            @Override public void onError(String message) { execute(actions, index + 1, currentStep); }
        });
    }

    private void next(int currentStep, long delay) {
        if (!running) return;
        handler.postDelayed(() -> { if (running) runStep(currentStep + 1); }, delay);
    }

    private void notifyMessage(String role, String text) {
        AiChatStore.append(appContext, role, text);
        Listener l = listener;
        if (l != null) l.onMessage(role, text);
    }

    private void notifyRunning() {
        Listener l = listener;
        if (l != null) l.onRunningChanged(running);
    }
}
