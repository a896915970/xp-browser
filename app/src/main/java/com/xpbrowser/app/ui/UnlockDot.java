package com.xpbrowser.app.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import com.xpbrowser.app.core.ThemeManager;

public class UnlockDot extends View implements View.OnTouchListener {
    public interface Listener {
        void onDoubleTap();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector detector;
    private final Listener listener;
    private final SharedPreferences prefs;
    private final int touchSlop;
    private boolean lockedVisual = true;
    private boolean dragging;
    private float downRawX, downRawY, startX, startY;

    public UnlockDot(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.prefs = context.getSharedPreferences("xp_browser", Context.MODE_PRIVATE);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.detector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { listener.onDoubleTap(); return true; }
            @Override public void onLongPress(MotionEvent e) {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                listener.onDoubleTap();
            }
        });
        setOnTouchListener(this);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setAlpha(0.92f);
        setClickable(true);
        setContentDescription("双击解锁或锁定");
    }

    public void setLocked(boolean locked) {
        lockedVisual = locked;
        invalidate();
    }

    public void restorePosition(View parent) {
        parent.post(() -> {
            int x = prefs.getInt("unlock_dot_x", -1);
            int y = prefs.getInt("unlock_dot_y", -1);
            if (x < 0 || y < 0) {
                x = parent.getWidth() - dp(54);
                y = parent.getHeight() / 2;
            }
            clamp(parent, x, y);
            ensureVisible(parent);
        });
    }

    public void ensureVisible(View parent) {
        if (parent == null) return;
        parent.post(() -> {
            if (parent.getWidth() <= 0 || parent.getHeight() <= 0) return;
            if (getWidth() <= 0 || getHeight() <= 0) return;
            if (getX() < 0 || getY() < 0
                    || getX() + getWidth() > parent.getWidth()
                    || getY() + getHeight() > parent.getHeight()) {
                clamp(parent, Math.max(0, getX()), Math.max(0, getY()));
            }
            setVisibility(VISIBLE);
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (getParent() instanceof View) ensureVisible((View) getParent());
    }

    private void clamp(View parent, float x, float y) {
        float maxX = Math.max(0, parent.getWidth() - getWidth());
        float maxY = Math.max(0, parent.getHeight() - getHeight());
        setX(Math.max(0, Math.min(x, maxX)));
        setY(Math.max(0, Math.min(y, maxY)));
    }

    private void save() {
        prefs.edit().putInt("unlock_dot_x", (int) getX()).putInt("unlock_dot_y", (int) getY()).apply();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - dp(2);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(lockedVisual
                ? (ThemeManager.isLight(getContext()) ? 0x22000000 : 0x33FFFFFF)
                : 0x334DA3FF);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(lockedVisual
                ? (ThemeManager.isLight(getContext()) ? 0x66000000 : 0x99FFFFFF)
                : 0xCC4DA3FF);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(13));
        paint.setColor(lockedVisual
                ? (ThemeManager.isLight(getContext()) ? 0xCC111827 : 0xCCFFFFFF)
                : 0xEE4DA3FF);
        Paint.FontMetrics fm = paint.getFontMetrics();
        canvas.drawText(lockedVisual ? "锁" : "开", cx, cy - (fm.ascent + fm.descent) / 2f, paint);
        if (!lockedVisual) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(0xCC4DA3FF);
            canvas.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), dp(10), dp(10), paint);
        }
    }

    @Override
    public boolean onTouch(View v, MotionEvent event) {
        detector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = false;
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                startX = getX();
                startY = getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) > touchSlop) dragging = true;
                if (dragging && getParent() instanceof View) clamp((View) getParent(), startX + dx, startY + dy);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) save();
                return true;
        }
        return false;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
