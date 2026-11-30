package com.xpbrowser.app.ai;

import android.webkit.WebView;

import org.json.JSONObject;

/**
 * AI 自动化预留接口：读取页面、执行动作、运行脚本。
 * 页面本身不会获得 JavascriptInterface，所有调用由原生侧发起。
 */
public interface AutomationController {
    interface Callback {
        void onResult(String json);
        void onError(String message);
    }

    void observe(WebView webView, Callback callback);
    void act(WebView webView, JSONObject action, Callback callback);
    void runScript(WebView webView, String script, Callback callback);
}
