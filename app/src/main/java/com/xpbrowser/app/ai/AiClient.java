package com.xpbrowser.app.ai;

import android.os.Handler;
import android.os.Looper;

import android.content.Context;

import com.xpbrowser.app.core.XpHttp;
import com.xpbrowser.app.core.XpLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** OpenAI 兼容 /chat/completions 客户端。 */
public final class AiClient {
    public interface Callback {
        void onResult(String content);
        void onError(String message);
    }

    private AiClient() {}

    public interface ModelsCallback {
        void onResult(List<String> models);
        void onError(String message);
    }

    public static String baseUrl(String endpoint) {
        String base = endpoint == null ? "" : endpoint.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.endsWith("/chat/completions")) base = base.substring(0, base.length() - "/chat/completions".length());
        if (base.endsWith("/models")) base = base.substring(0, base.length() - "/models".length());
        return base;
    }

    public static void listModels(Context context, AiConfig config, ModelsCallback callback) {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                if (config == null || config.apiKey == null || config.apiKey.trim().isEmpty()
                        || config.endpoint == null || config.endpoint.trim().isEmpty()) {
                    throw new IllegalStateException("请先填写接口地址和 API Key");
                }
                String endpoint = baseUrl(config.endpoint) + "/models";
                URL url = new URL(endpoint);
                connection = XpHttp.open(context, url);
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(30000);
                connection.setRequestProperty("Authorization", "Bearer " + config.apiKey.trim());
                connection.setRequestProperty("Accept", "application/json");
                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                StringBuilder text = new StringBuilder();
                if (stream != null) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null) text.append(line);
                    reader.close();
                }
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("HTTP " + code + ": " + text);
                }
                JSONObject response = new JSONObject(text.toString());
                JSONArray data = response.optJSONArray("data");
                List<String> models = new ArrayList<>();
                if (data != null) {
                    for (int i = 0; i < data.length(); i++) {
                        JSONObject item = data.optJSONObject(i);
                        if (item != null) {
                            String id = item.optString("id", "");
                            if (!id.isEmpty()) models.add(id);
                        }
                    }
                }
                Collections.sort(models);
                XpLog.i("AiClient", "models=" + models.size());
                new Handler(Looper.getMainLooper()).post(() -> callback.onResult(models));
            } catch (Exception e) {
                XpLog.e("AiClient", "list models failed", e);
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                new Handler(Looper.getMainLooper()).post(() -> callback.onError(msg));
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, "xp-ai-models").start();
    }

    public static void chat(Context context, AiConfig config, JSONArray messages, Callback callback) {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                if (config == null || !config.isConfigured()) {
                    throw new IllegalStateException("AI 接口未配置");
                }
                String endpoint = baseUrl(config.endpoint) + "/chat/completions";
                JSONObject body = new JSONObject();
                body.put("model", config.model.trim());
                body.put("messages", messages);
                body.put("temperature", 0.2);
                body.put("stream", false);

                URL url = new URL(endpoint);
                connection = XpHttp.open(context, url);
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(60000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("Authorization", "Bearer " + config.apiKey.trim());
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(data.length);
                OutputStream out = connection.getOutputStream();
                out.write(data);
                out.flush();
                out.close();

                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                StringBuilder text = new StringBuilder();
                if (stream != null) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null) text.append(line);
                    reader.close();
                }
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("HTTP " + code + ": " + text);
                }
                JSONObject response = new JSONObject(text.toString());
                JSONArray choices = response.optJSONArray("choices");
                if (choices == null || choices.length() == 0) throw new IllegalStateException("响应中没有 choices");
                JSONObject message = choices.getJSONObject(0).optJSONObject("message");
                String content = message == null ? "" : message.optString("content", "");
                XpLog.i("AiClient", "response length=" + content.length());
                new Handler(Looper.getMainLooper()).post(() -> callback.onResult(content));
            } catch (Exception e) {
                XpLog.e("AiClient", "request failed", e);
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                new Handler(Looper.getMainLooper()).post(() -> callback.onError(msg));
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, "xp-ai-client").start();
    }
}
