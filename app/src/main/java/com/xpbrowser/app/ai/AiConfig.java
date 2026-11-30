package com.xpbrowser.app.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.xpbrowser.app.core.SecretCodec;

public class AiConfig {
    public String endpoint = "https://api.openai.com/v1";
    public String model = "gpt-4o-mini";
    public String apiKey = "";

    public boolean isConfigured() {
        return endpoint != null && !endpoint.trim().isEmpty()
                && model != null && !model.trim().isEmpty()
                && apiKey != null && !apiKey.trim().isEmpty();
    }

    public static AiConfig load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("xp_ai", Context.MODE_PRIVATE);
        AiConfig config = new AiConfig();
        config.endpoint = prefs.getString("endpoint", "https://api.openai.com/v1");
        config.model = prefs.getString("model", "gpt-4o-mini");
        config.apiKey = SecretCodec.decrypt(prefs.getString("api_key", ""));
        return config;
    }

    public void save(Context context) {
        context.getSharedPreferences("xp_ai", Context.MODE_PRIVATE).edit()
                .putString("endpoint", endpoint == null ? "" : endpoint.trim())
                .putString("model", model == null ? "" : model.trim())
                .putString("api_key", SecretCodec.encrypt(apiKey == null ? "" : apiKey.trim()))
                .apply();
    }
}
