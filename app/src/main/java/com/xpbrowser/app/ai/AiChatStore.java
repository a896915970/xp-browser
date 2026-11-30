package com.xpbrowser.app.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.xpbrowser.app.core.XpLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** AI 对话持久化。最多保留 200 条，App 重启后继续使用。 */
public final class AiChatStore {
    public static class Message {
        public String role;
        public String text;
        public long time;

        public Message(String role, String text, long time) {
            this.role = role;
            this.text = text;
            this.time = time;
        }
    }

    private static final String PREFS = "xp_ai_chat";
    private static final String KEY = "messages";
    private static final int MAX = 200;

    private AiChatStore() {}

    public static List<Message> load(Context context) {
        List<Message> messages = new ArrayList<>();
        try {
            String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY, "[]");
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                messages.add(new Message(object.optString("role", "assistant"),
                        object.optString("text", ""), object.optLong("time", 0)));
            }
        } catch (Exception e) {
            XpLog.e("AiChatStore", "load failed", e);
        }
        return messages;
    }

    public static void append(Context context, String role, String text) {
        if (text == null || text.trim().isEmpty()) return;
        List<Message> messages = load(context);
        messages.add(new Message(role, text, System.currentTimeMillis()));
        while (messages.size() > MAX) messages.remove(0);
        save(context, messages);
    }

    public static void clear(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply();
        XpLog.i("AiChatStore", "cleared");
    }

    private static void save(Context context, List<Message> messages) {
        try {
            JSONArray array = new JSONArray();
            for (Message message : messages) {
                JSONObject object = new JSONObject();
                object.put("role", message.role);
                object.put("text", message.text);
                object.put("time", message.time);
                array.put(object);
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY, array.toString()).apply();
        } catch (Exception e) {
            XpLog.e("AiChatStore", "save failed", e);
        }
    }
}
