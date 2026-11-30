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
        return "(function(){\n" +
                "  try {\n" +
                "    var cfg = " + data + ";\n" +
                "    if (cfg.tz) {\n" +
                "      var orig = Intl.DateTimeFormat.prototype.resolvedOptions;\n" +
                "      Intl.DateTimeFormat.prototype.resolvedOptions = function(){\n" +
                "        var o = orig.call(this); o.timeZone = cfg.tz; return o;\n" +
                "      };\n" +
                "      var origTz = Date.prototype.toTimeString;\n" +
                "      Date.prototype.toTimeString = function(){\n" +
                "        var s = origTz.call(this); return s;\n" +
                "      };\n" +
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
                "    }\n" +
                "  } catch(e) {}\n" +
                "})();";
    }
}
