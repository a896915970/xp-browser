package com.xpbrowser.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

public class ProgressView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int progress;

    public ProgressView(Context context) {
        super(context);
    }

    public void setProgress(int progress) {
        this.progress = progress;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (progress <= 0) return;
        float width = getWidth() * Math.min(progress, 100) / 100f;
        paint.setColor(0xFF4DA3FF);
        canvas.drawRect(0, 0, width, getHeight(), paint);
    }
}
