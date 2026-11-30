package com.xpbrowser.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.xpbrowser.app.core.ThemeManager;
import com.xpbrowser.app.core.XpLog;
import com.xpbrowser.app.data.BrowserDatabase;
import com.xpbrowser.app.model.SiteEntry;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryActivity extends Activity {
    private List<SiteEntry> entries;
    private ListView listView;
    private HistoryAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(com.xpbrowser.app.core.ThemeManager.isLight(this)
                ? com.xpbrowser.app.R.style.Theme_XPBrowser_Light
                : com.xpbrowser.app.R.style.Theme_XPBrowser);
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        enterImmersive();
        reload();
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ThemeManager.bg(this));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), dp(16), dp(16), dp(10));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(ThemeManager.text(this));
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(52), dp(48)));
        TextView title = new TextView(this);
        title.setText("历史记录");
        title.setTextColor(ThemeManager.text(this));
        title.setTextSize(26);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(0xFFEF4444);
        clear.setTextSize(14);
        clear.setPadding(dp(16), dp(8), dp(8), dp(8));
        clear.setOnClickListener(v -> confirmClear());
        header.addView(clear);
        root.addView(header);

        listView = new ListView(this);
        listView.setDividerHeight(0);
        listView.setPadding(dp(14), 0, dp(14), dp(20));
        listView.setClipToPadding(false);
        adapter = new HistoryAdapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void reload() {
        entries = BrowserDatabase.get(this).getRecent(300);
        if (adapter != null) adapter.notifyDataSetChanged();
        if (entries.isEmpty()) {
            Toast.makeText(this, "还没有历史记录", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("清空历史记录")
                .setMessage("确定删除全部历史记录吗？")
                .setPositiveButton("清空", (d, w) -> {
                    BrowserDatabase.get(this).clearHistory();
                    reload();
                    XpLog.i("History", "cleared all");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private class HistoryAdapter extends BaseAdapter {
        private final SimpleDateFormat time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

        @Override public int getCount() { return entries == null ? 0 : entries.size(); }
        @Override public SiteEntry getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return getItem(position).id; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            SiteEntry entry = getItem(position);
            LinearLayout row = new LinearLayout(HistoryActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            row.setBackground(roundRect(ThemeManager.isLight(HistoryActivity.this) ? 0xFFFFFFFF : 0xFF111827, dp(16)));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.setMargins(0, dp(5), 0, dp(5));
            row.setLayoutParams(rowParams);
            row.setOnClickListener(v -> {
                Intent result = new Intent();
                result.putExtra("url", entry.url);
                setResult(RESULT_OK, result);
                finish();
            });

            TextView title = new TextView(HistoryActivity.this);
            title.setText(TextUtils.isEmpty(entry.title) ? entry.url : entry.title);
            title.setTextColor(ThemeManager.text(HistoryActivity.this));
            title.setTextSize(16);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(title);

            TextView url = new TextView(HistoryActivity.this);
            url.setText(entry.url);
            url.setTextColor(ThemeManager.subtext(HistoryActivity.this));
            url.setTextSize(12);
            url.setSingleLine(true);
            url.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            url.setPadding(0, dp(4), 0, dp(2));
            row.addView(url);

            TextView timeView = new TextView(HistoryActivity.this);
            timeView.setText(time.format(new Date(entry.timestamp)));
            timeView.setTextColor(ThemeManager.subtext(HistoryActivity.this));
            timeView.setTextSize(10);
            row.addView(timeView);
            return row;
        }
    }

    private GradientDrawable roundRect(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private void enterImmersive() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        android.view.WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
        if (c != null) {
            c.hide(android.view.WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
