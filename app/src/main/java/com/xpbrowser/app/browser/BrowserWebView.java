package com.xpbrowser.app.browser;

import android.content.Context;
import android.view.MotionEvent;
import android.webkit.WebView;

public class BrowserWebView extends WebView {
    private boolean locked = true;

    public BrowserWebView(Context context) {
        super(context);
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (locked && event.getPointerCount() > 1) return true;
        return super.onTouchEvent(event);
    }
}
