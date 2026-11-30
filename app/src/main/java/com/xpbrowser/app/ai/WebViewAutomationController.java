package com.xpbrowser.app.ai;

import android.webkit.WebView;

import com.xpbrowser.app.core.XpLog;

import org.json.JSONObject;

public class WebViewAutomationController implements AutomationController {
    @Override
    public void observe(WebView webView, Callback callback) {
        if (webView == null) { callback.onError("no webview"); return; }
        String js = "(function(){try{"
                + "function sel(el){if(el.id)return '#'+CSS.escape(el.id);if(el.name)return el.tagName.toLowerCase()+'[name=\"'+el.name.replace(/\"/g,'\\\"')+'\"]';if(el.getAttribute('aria-label'))return el.tagName.toLowerCase()+'[aria-label=\"'+el.getAttribute('aria-label')+'\"]';return null;}"
                + "var links=[];var inputs=[];"
                + "document.querySelectorAll('a').forEach(function(a,i){if(i<80)links.push({i:i,text:(a.innerText||'').slice(0,120),href:a.href,selector:sel(a)});});"
                + "document.querySelectorAll('input,textarea,button,select').forEach(function(el,i){if(i<80)inputs.push({i:i,tag:el.tagName,type:el.type||'',name:el.name||'',id:el.id||'',placeholder:el.placeholder||'',text:(el.innerText||'') .slice(0,120),selector:sel(el)});});"
                + "return JSON.stringify({url:location.href,title:document.title,text:(document.body?document.body.innerText:'').slice(0,12000),links:links,controls:inputs,scrollY:window.scrollY,height:document.body?document.body.scrollHeight:0});"
                + "}catch(e){return JSON.stringify({error:String(e)});}})();";
        webView.evaluateJavascript(js, value -> {
            XpLog.i("Automation", "observe result length=" + (value == null ? 0 : value.length()));
            callback.onResult(value);
        });
    }

    @Override
    public void act(WebView webView, JSONObject action, Callback callback) {
        if (webView == null || action == null) { callback.onError("bad action"); return; }
        String type = action.optString("type", "");
        String selector = action.optString("selector", "");
        String text = action.optString("text", "");
        int dy = action.optInt("dy", 0);
        String js;
        if ("click".equals(type)) {
            js = "(function(){var el=document.querySelector(" + JSONObject.quote(selector) + ");if(!el)return 'not found';el.click();return 'ok';})();";
        } else if ("clickText".equals(type)) {
            String clickText = action.optString("text", "");
            js = "(function(){var t=" + JSONObject.quote(clickText) + ";"
                    + "var all=document.querySelectorAll('a,button,[role=button],input[type=submit]');"
                    + "for(var i=0;i<all.length;i++){var el=all[i];var s=(el.innerText||el.value||'').trim();"
                    + "if(s.indexOf(t)>=0){el.click();return 'clicked: '+s;}}return 'not found: '+t;})();";
        } else if ("type".equals(type)) {
            boolean submit = action.optBoolean("submit", false);
            js = "(function(){var el=document.querySelector(" + JSONObject.quote(selector) + ");if(!el)return 'not found';el.focus();el.value=" + JSONObject.quote(text) + ";"
                    + "el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));"
                    + (submit ? "if(el.form){if(el.form.requestSubmit)el.form.requestSubmit();else el.form.submit();}" : "")
                    + "return 'ok';})();";
        } else if ("scroll".equals(type)) {
            js = "window.scrollBy(0," + dy + ");'ok';";
        } else if ("back".equals(type)) {
            if (webView.canGoBack()) webView.goBack();
            callback.onResult("{\"ok\":true}");
            return;
        } else if ("navigate".equals(type)) {
            webView.loadUrl(action.optString("url", "about:blank"));
            callback.onResult("{\"ok\":true}");
            return;
        } else if ("wait".equals(type)) {
            long ms = action.optLong("ms", 800);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    () -> callback.onResult("{\"ok\":true}"), Math.min(ms, 5000));
            return;
        } else {
            callback.onError("unsupported action: " + type);
            return;
        }
        webView.evaluateJavascript(js, value -> {
            XpLog.i("Automation", "act " + type + " => " + value);
            callback.onResult(value == null ? "null" : value);
        });
    }

    @Override
    public void runScript(WebView webView, String script, Callback callback) {
        if (webView == null) { callback.onError("no webview"); return; }
        XpLog.w("Automation", "runScript length=" + (script == null ? 0 : script.length()));
        webView.evaluateJavascript(script, value -> callback.onResult(value == null ? "null" : value));
    }
}
