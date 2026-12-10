package com.xpbrowser.app.ai;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.WebView;

import com.xpbrowser.app.core.XpLog;

import org.json.JSONObject;

import java.util.function.BooleanSupplier;

/**
 * 在“用户正在看的真实标签页”里读取页面、执行动作。
 * 页面端逻辑在 assets/xp_agent.js；页面本身不会获得任何 JavascriptInterface。
 * observe / act 的结果都是 JSON 对象文本（不再是被二次转义的字符串）。
 */
public class WebViewAutomationController implements AutomationController {
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void observe(WebView webView, Callback callback) {
        if (webView == null) { callback.onError("没有可用的页面"); return; }
        try {
            webView.evaluateJavascript(AgentScript.wrap(webView.getContext(), "window.__xpa.snapshot()"), value -> {
                if (value == null || "null".equals(value) || value.isEmpty()) {
                    callback.onError("页面没有返回内容（可能还在加载）");
                } else {
                    callback.onResult(value);
                }
            });
        } catch (Exception e) {
            callback.onError(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    @Override
    public void act(WebView webView, JSONObject action, Callback callback) {
        if (webView == null) { callback.onError("没有可用的页面"); return; }
        String type = action.optString("type", "");
        try {
            switch (type) {
                case "navigate": {
                    String url = normalizeUrl(action.optString("url", ""));
                    if (url == null) { callback.onError("只允许打开 http/https 网址"); return; }
                    webView.loadUrl(url);
                    callback.onResult(result(true, "已打开 " + url));
                    return;
                }
                case "back": {
                    if (webView.canGoBack()) {
                        webView.goBack();
                        callback.onResult(result(true, "已后退"));
                    } else {
                        callback.onResult(result(false, "没有可后退的历史"));
                    }
                    return;
                }
                case "wait": {
                    long ms = Math.max(200, Math.min(action.optLong("ms", 1000), 5000));
                    main.postDelayed(() -> callback.onResult(result(true, "已等待 " + ms + "ms")), ms);
                    return;
                }
                default:
                    webView.evaluateJavascript(
                            AgentScript.wrap(webView.getContext(), "window.__xpa.act(" + action + ")"), value -> {
                                if (value == null || "null".equals(value)) {
                                    callback.onError("页面没有响应（可能正在跳转）");
                                } else {
                                    callback.onResult(value);
                                }
                            });
            }
        } catch (Exception e) {
            callback.onError(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    /** 保留旧接口：运行一段脚本。AI 代理已不再使用它。 */
    @Override
    public void runScript(WebView webView, String script, Callback callback) {
        if (webView == null) { callback.onError("没有可用的页面"); return; }
        webView.evaluateJavascript("(function(){try{return String(eval(" + JSONObject.quote(script) + "));}catch(e){return 'ERR:'+e;}})()",
                value -> callback.onResult(value == null ? "" : value));
    }

    /**
     * 等页面“稳定”：加载完成 + DOM 在 600ms 内没有变化。
     * 至少等 minWaitMs，最多等 timeoutMs；alive 返回 false 时直接放弃。
     */
    public void settle(WebView webView, long minWaitMs, long timeoutMs, BooleanSupplier alive, Runnable done) {
        final long start = SystemClock.uptimeMillis();
        Runnable poll = new Runnable() {
            @Override public void run() {
                if (!alive.getAsBoolean()) return;
                if (SystemClock.uptimeMillis() - start >= timeoutMs) { done.run(); return; }
                try {
                    webView.evaluateJavascript(AgentScript.wrap(webView.getContext(), "window.__xpa.settle()"), value -> {
                        if (!alive.getAsBoolean()) return;
                        boolean ok = false;
                        try {
                            JSONObject o = new JSONObject(value);
                            ok = "complete".equals(o.optString("ready"))
                                    && o.optLong("quiet") >= 600
                                    && webView.getProgress() >= 100;
                        } catch (Exception ignored) {}
                        if (ok) done.run(); else main.postDelayed(this, 250);
                    });
                } catch (Exception e) {
                    XpLog.w("Automation", "settle failed: " + e.getMessage());
                    done.run();
                }
            }
        };
        main.postDelayed(poll, minWaitMs);
    }

    /** 清除页面上的 AI 高亮框。 */
    public void clearHighlight(WebView webView) {
        if (webView == null) return;
        try {
            webView.evaluateJavascript("window.__xpa&&window.__xpa.clear&&window.__xpa.clear()", null);
        } catch (Exception ignored) {}
    }

    static String normalizeUrl(String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty()) return null;
        String lower = u.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return u;
        if (lower.contains(":") && !lower.matches("^[a-z0-9.-]+:\\d+.*")) return null; // javascript: file: content: intent: 等
        return "https://" + u;
    }

    private static String result(boolean ok, String msg) {
        try {
            return new JSONObject().put("ok", ok).put("msg", msg).toString();
        } catch (Exception e) {
            return "{\"ok\":" + ok + "}";
        }
    }
}
