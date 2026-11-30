package com.xpbrowser.app.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.model.SiteEntry;

import java.util.ArrayList;
import java.util.List;

public class BrowserDatabase extends SQLiteOpenHelper {
    private static final String NAME = "xp_browser.db";
    private static final int VERSION = 2;
    private static BrowserDatabase instance;

    public static synchronized BrowserDatabase get(Context context) {
        if (instance == null) instance = new BrowserDatabase(context.getApplicationContext());
        return instance;
    }

    private BrowserDatabase(Context context) {
        super(context, NAME, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, title TEXT, visited INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE bookmarks(id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT UNIQUE NOT NULL, title TEXT, created INTEGER NOT NULL, desktop INTEGER NOT NULL DEFAULT 0)");
        XpLog.i("BrowserDatabase", "database created");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        XpLog.w("BrowserDatabase", "upgrade " + oldVersion + " -> " + newVersion);
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE bookmarks ADD COLUMN desktop INTEGER NOT NULL DEFAULT 0");
        }
    }

    public void addHistory(String url, String title) {
        if (url == null || !url.startsWith("http")) return;
        try {
            ContentValues values = new ContentValues();
            values.put("url", url);
            values.put("title", title == null ? url : title);
            values.put("visited", System.currentTimeMillis());
            getWritableDatabase().insert("history", null, values);
            getWritableDatabase().delete("history", "id NOT IN (SELECT id FROM history ORDER BY visited DESC LIMIT 500)", null);
        } catch (Exception e) {
            XpLog.e("BrowserDatabase", "addHistory failed", e);
        }
    }

    public List<SiteEntry> getRecent(int limit) {
        List<SiteEntry> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("history",
                new String[]{"id", "url", "title", "visited"}, null, null,
                null, null, "visited DESC", String.valueOf(limit))) {
            while (cursor.moveToNext()) {
                result.add(new SiteEntry(cursor.getLong(0), cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3)));
            }
        } catch (Exception e) {
            XpLog.e("BrowserDatabase", "getRecent failed", e);
        }
        return result;
    }

    public void clearHistory() {
        getWritableDatabase().delete("history", null, null);
        XpLog.i("BrowserDatabase", "history cleared");
    }

    public void addBookmark(String url, String title, boolean desktop) {
        if (url == null || !url.startsWith("http")) return;
        try {
            ContentValues values = new ContentValues();
            values.put("url", url);
            values.put("title", title == null ? url : title);
            values.put("created", System.currentTimeMillis());
            values.put("desktop", desktop ? 1 : 0);
            getWritableDatabase().insertWithOnConflict("bookmarks", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            XpLog.i("BrowserDatabase", "bookmark added: " + url + " desktop=" + desktop);
        } catch (Exception e) {
            XpLog.e("BrowserDatabase", "addBookmark failed", e);
        }
    }

    public void removeBookmark(String url) {
        getWritableDatabase().delete("bookmarks", "url=?", new String[]{url});
    }

    public boolean isBookmarked(String url) {
        try (Cursor cursor = getReadableDatabase().query("bookmarks", new String[]{"id"},
                "url=?", new String[]{url}, null, null, null)) {
            return cursor.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    public List<SiteEntry> getBookmarks() {
        List<SiteEntry> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("bookmarks",
                new String[]{"id", "url", "title", "created", "desktop"}, null, null,
                null, null, "created DESC")) {
            while (cursor.moveToNext()) {
                SiteEntry entry = new SiteEntry(cursor.getLong(0), cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3));
                entry.desktop = cursor.getInt(4) == 1;
                result.add(entry);
            }
        } catch (Exception e) {
            XpLog.e("BrowserDatabase", "getBookmarks failed", e);
        }
        return result;
    }
}
