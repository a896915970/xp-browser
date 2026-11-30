package com.xpbrowser.app.home;

import android.content.Context;
import android.content.SharedPreferences;

import com.xpbrowser.app.core.XpLog;

import org.json.JSONArray;
import org.json.JSONObject;

public final class HomeShortcutStore {
    private static final String PREFS = "xp_home_shortcuts";
    private static final String KEY = "items";

    private HomeShortcutStore() {}

    public static JSONArray load(Context context) {
        try {
            String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY, null);
            if (raw != null) return new JSONArray(raw);
        } catch (Exception e) {
            XpLog.e("HomeShortcutStore", "load failed", e);
        }
        return defaults();
    }

    public static void save(Context context, JSONArray items) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, items.toString()).apply();
        XpLog.i("HomeShortcutStore", "saved count=" + items.length());
    }

    public static void saveRaw(Context context, String json) {
        try { save(context, new JSONArray(json)); }
        catch (Exception e) { XpLog.e("HomeShortcutStore", "saveRaw failed", e); }
    }

    public static JSONObject addOrUpdate(Context context, JSONObject item) {
        JSONArray array = load(context);
        try {
            String url = item.optString("url", "");
            for (int i = 0; i < array.length(); i++) {
                JSONObject old = array.optJSONObject(i);
                if (old != null && url.equals(old.optString("url", ""))) {
                    array.put(i, item);
                    save(context, array);
                    return item;
                }
            }
            array.put(item);
            save(context, array);
        } catch (Exception e) {
            XpLog.e("HomeShortcutStore", "add failed", e);
        }
        return item;
    }

    public static boolean remove(Context context, String url) {
        JSONArray array = load(context);
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && url.equals(item.optString("url", ""))) {
                removed = true;
            } else if (item != null) {
                next.put(item);
            }
        }
        if (removed) save(context, next);
        return removed;
    }

    private static JSONArray defaults() {
        JSONArray array = new JSONArray();
        add(array, "必应", "B", "https://www.bing.com");
        add(array, "GitHub", "G", "https://github.com");
        add(array, "B站", "B", "https://www.bilibili.com");
        add(array, "YouTube", "Y", "https://www.youtube.com");
        add(array, "知乎", "知", "https://www.zhihu.com");
        add(array, "邮箱", "M", "https://mail.google.com");
        add(array, "百度", "百", "https://www.baidu.com");
        add(array, "Google", "G", "https://www.google.com");
        return array;
    }

    private static void add(JSONArray array, String name, String icon, String url) {
        try {
            JSONObject item = new JSONObject();
            item.put("name", name);
            item.put("icon", icon);
            item.put("url", url);
            item.put("desktop", false);
            item.put("iconUrl", "");
            array.put(item);
        } catch (Exception ignored) {}
    }
}
