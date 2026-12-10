package com.xpbrowser.app.identity;

import android.webkit.WebView;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.xpbrowser.app.core.XpLog;

import org.json.JSONObject;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class IdentityInjector {
    private static final Map<WebView, ScriptHandler> HANDLERS = new WeakHashMap<>();

    /**
     * 这些站点不做时区/语言/定位伪装。
     * 原因：Gemini、Google 登录等页面会检测原生函数是否被改写（Intl、Date、navigator、geolocation 的 toString 等），
     * 一旦发现就可能直接报错或拒绝服务。如果你更在意身份一致性，可以清空这个正则。
     */
    private static final String SKIP_HOSTS_REGEX =
            "(^|\\.)(google\\.(com|co\\.[a-z]{2}|com\\.[a-z]{2}|[a-z]{2,3})|gstatic\\.com|googleusercontent\\.com|googleapis\\.com|youtube\\.com|claude\\.ai|anthropic\\.com|cloudflare\\.com|challenges\\.cloudflare\\.com|hcaptcha\\.com|recaptcha\\.net)$";

    private IdentityInjector() {}

    public static void apply(WebView webView, IdentityProfile profile) {
        if (webView == null) return;
        ScriptHandler old = HANDLERS.remove(webView);
        if (old != null) {
            try { old.remove(); } catch (Throwable ignored) {}
        }
        if (profile == null || !profile.enabled) return;
        String script = buildScript(profile);
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                ScriptHandler handler = WebViewCompat.addDocumentStartJavaScript(webView, script,
                        Collections.singleton("*"));
                HANDLERS.put(webView, handler);
                XpLog.i("IdentityInjector", "document-start injection replaced");
            } else {
                webView.evaluateJavascript(script, null);
                XpLog.w("IdentityInjector", "fallback injection after load");
            }
        } catch (Throwable t) {
            XpLog.e("IdentityInjector", "inject failed", t);
        }
    }

    private static String buildScript(IdentityProfile profile) {
        JSONObject data = new JSONObject();
        try {
            data.put("tz", profile.timezone);
            data.put("lang", profile.language);
            if (profile.hasGeo()) {
                data.put("lat", profile.latitude);
                data.put("lng", profile.longitude);
            }
        } catch (Exception ignored) {}
        boolean skipAuth = profile.authCompat || profile.skipGoogleInjection;
        return "(function(){\n" +
                (skipAuth
                    ? "  if (/" + SKIP_HOSTS_REGEX + "/.test(location.hostname)) return;\n"
                    : "") +
                "  try {\n" +
                "    var cfg = " + data + ";\n" +
                "    if (cfg.tz) {\n" +
                "      var orig = Intl.DateTimeFormat.prototype.resolvedOptions;\n" +
                "      Intl.DateTimeFormat.prototype.resolvedOptions = function(){\n" +
                "        var o = orig.call(this); o.timeZone = cfg.tz; return o;\n" +
                "      };\n" +
                "      try {\n" +
                "        var dtf = new Intl.DateTimeFormat('en-US',{timeZone:cfg.tz,hour12:false,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit'});\n" +
                "        var origOffset = Date.prototype.getTimezoneOffset;\n" +
                "        Date.prototype.getTimezoneOffset = function(){\n" +
                "          try { var p={}; dtf.formatToParts(this).forEach(function(x){p[x.type]=x.value;});\n" +
                "            var asUTC=Date.UTC(+p.year,+p.month-1,+p.day,+p.hour,+p.minute,+p.second);\n" +
                "            return (this.getTime()-asUTC)/60000; } catch(e){ return origOffset.call(this); }\n" +
                "        };\n" +
                "      } catch(e) {}\n" +
                "    }\n" +
                "    if (cfg.lang) {\n" +
                "      try { Object.defineProperty(navigator,'language',{get:function(){return cfg.lang;},configurable:true}); } catch(e) {}\n" +
                "      try { Object.defineProperty(navigator,'languages',{get:function(){return [cfg.lang];},configurable:true}); } catch(e) {}\n" +
                "    }\n" +
                "    if (cfg.lat !== undefined) {\n" +
                "      var fake = { coords: { latitude: cfg.lat, longitude: cfg.lng, accuracy: 20, altitude: null, altitudeAccuracy: null, heading: null, speed: null }, timestamp: Date.now() };\n" +
                "      try {\n" +
                "        navigator.geolocation.getCurrentPosition = function(ok){ ok(fake); };\n" +
                "        navigator.geolocation.watchPosition = function(ok){ ok(fake); return 1; };\n" +
                "        navigator.geolocation.clearWatch = function(){};\n" +
                "      } catch(e) {}\n" +
                "      try {\n" +
                "        if (navigator.permissions && navigator.permissions.query) {\n" +
                "          var origQuery = navigator.permissions.query.bind(navigator.permissions);\n" +
                "          navigator.permissions.query = function(desc){\n" +
                "            if (desc && desc.name === 'geolocation') return Promise.resolve({state:'granted',onchange:null});\n" +
                "            return origQuery(desc);\n" +
                "          };\n" +
                "        }\n" +
                "      } catch(e) {}\n" +
                "    }\n" +
                "  } catch(e) {}\n" +
                "})();";
    }
}
