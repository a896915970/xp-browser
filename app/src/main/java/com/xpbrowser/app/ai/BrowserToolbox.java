package com.xpbrowser.app.ai;

import android.content.Context;
import android.webkit.WebView;

import com.xpbrowser.app.browser.BrowserSession;
import com.xpbrowser.app.core.ThemeManager;
import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.data.BrowserDatabase;
import com.xpbrowser.app.home.HomeShortcutStore;
import com.xpbrowser.app.model.SiteEntry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** AI 可调用的浏览器原生工具。 */
public final class BrowserToolbox {
    private BrowserToolbox() {}

    public static String execute(Context context, WebView backgroundWebView, JSONObject action) {
        JSONObject result = new JSONObject();
        try {
            String type = action.optString("type", "");
            result.put("ok", true);
            switch (type) {
                case "open_url": {
                    String url = action.optString("url", "");
                    String target = action.optString("target", "background");
                    WebView targetView = "active".equals(target)
                            ? BrowserSession.getActive() : backgroundWebView;
                    if (targetView == null) throw new IllegalStateException("目标页面不可用");
                    targetView.loadUrl(url);
                    result.put("message", "已打开 " + url + " 到 " + target);
                    break;
                }
                case "add_bookmark": {
                    String url = action.optString("url", "");
                    String title = action.optString("title", url);
                    BrowserDatabase.get(context).addBookmark(url, title, action.optBoolean("desktop", false));
                    result.put("message", "书签已添加");
                    break;
                }
                case "list_bookmarks": {
                    List<SiteEntry> entries = BrowserDatabase.get(context).getBookmarks();
                    JSONArray data = new JSONArray();
                    for (SiteEntry e : entries) {
                        JSONObject o = new JSONObject();
                        o.put("title", e.title); o.put("url", e.url); o.put("desktop", e.desktop);
                        data.put(o);
                    }
                    result.put("data", data);
                    break;
                }
                case "remove_bookmark": {
                    BrowserDatabase.get(context).removeBookmark(action.optString("url", ""));
                    result.put("message", "书签已删除");
                    break;
                }
                case "add_home_shortcut":
                case "edit_home_shortcut": {
                    JSONObject item = new JSONObject();
                    item.put("name", action.optString("name", "快捷方式"));
                    item.put("url", action.optString("url", ""));
                    item.put("icon", action.optString("icon",
                            action.optString("name", "?").substring(0, 1)));
                    item.put("desktop", action.optBoolean("desktop", false));
                    item.put("iconUrl", action.optString("iconUrl", ""));
                    HomeShortcutStore.addOrUpdate(context, item);
                    result.put("message", "主页快捷方式已保存");
                    break;
                }
                case "add_home_folder": {
                    JSONObject item = new JSONObject();
                    item.put("type", "folder");
                    item.put("name", action.optString("name", "文件夹"));
                    item.put("icon", action.optString("icon", "夹"));
                    item.put("children", new JSONArray());
                    HomeShortcutStore.addOrUpdate(context, item);
                    result.put("message", "主页文件夹已创建");
                    break;
                }
                case "list_home_shortcuts": {
                    result.put("data", HomeShortcutStore.load(context));
                    break;
                }
                case "remove_home_shortcut": {
                    boolean removed = HomeShortcutStore.remove(context, action.optString("url", ""));
                    result.put("message", removed ? "主页快捷方式已删除" : "未找到该快捷方式");
                    break;
                }
                case "list_history": {
                    List<SiteEntry> entries = BrowserDatabase.get(context).getRecent(30);
                    JSONArray data = new JSONArray();
                    for (SiteEntry e : entries) {
                        JSONObject o = new JSONObject();
                        o.put("title", e.title); o.put("url", e.url);
                        data.put(o);
                    }
                    result.put("data", data);
                    break;
                }
                case "clear_history": {
                    BrowserDatabase.get(context).clearHistory();
                    result.put("message", "历史记录已清空");
                    break;
                }
                case "set_theme": {
                    ThemeManager.setMode(context, action.optString("theme", "dark"));
                    result.put("message", "主题已切换，重新打开页面后生效");
                    break;
                }
                default:
                    result.put("ok", false);
                    result.put("message", "未知浏览器工具: " + type);
            }
        } catch (Exception e) {
            XpLog.e("BrowserToolbox", "execute failed", e);
            try {
                result.put("ok", false);
                result.put("message", e.getMessage() == null ? e.toString() : e.getMessage());
            } catch (Exception ignored) {}
        }
        return result.toString();
    }

    public static boolean isBrowserTool(String type) {
        switch (type) {
            case "open_url": case "add_bookmark": case "list_bookmarks": case "remove_bookmark":
            case "add_home_shortcut": case "edit_home_shortcut": case "add_home_folder": case "list_home_shortcuts":
            case "remove_home_shortcut": case "list_history": case "clear_history": case "set_theme":
                return true;
            default:
                return false;
        }
    }
}
