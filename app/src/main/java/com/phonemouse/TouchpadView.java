package com.phonemouse;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Simple touchpad: one finger drag moves the pointer. Nothing else.
 * Clicks come from the LEFT / RIGHT buttons, scrolling from the scroll strip.
 */
public class TouchpadView extends View {

    public interface Callbacks {
        void onMove(int dx, int dy);
    }

    private Callbacks callbacks;
    private float sensitivity = 1.5f;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    private int activePointerId = -1;
    private float lastX, lastY, remX, remY;

    public TouchpadView(Context context) {
        this(context, null);
    }

    public TouchpadView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        bgPaint.setColor(Color.parseColor("#1E1F24"));
        borderPaint.setColor(Color.parseColor("#3A3C44"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2 * density);
        textPaint.setColor(Color.parseColor("#6B6E78"));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(14 * density);
    }

    public void setCallbacks(Callbacks c) {
        callbacks = c;
    }

    public void setSensitivity(float s) {
        sensitivity = s;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = 18 * density;
        float inset = density;
        rect.set(inset, inset, getWidth() - inset, getHeight() - inset);
        canvas.drawRoundRect(rect, r, r, bgPaint);
        canvas.drawRoundRect(rect, r, r, borderPaint);
        canvas.drawText("Touchpad", getWidth() / 2f, getHeight() / 2f, textPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = e.getPointerId(0);
                lastX = e.getX();
                lastY = e.getY();
                remX = remY = 0;
                break;

            case MotionEvent.ACTION_MOVE: {
                int i = e.findPointerIndex(activePointerId);
                if (i < 0) break;
                float x = e.getX(i), y = e.getY(i);
                float dx = x - lastX, dy = y - lastY;
                lastX = x;
                lastY = y;
                // Simple pointer acceleration: faster swipes travel further.
                float speed = (float) Math.hypot(dx, dy) / density;
                float k = sensitivity * (1f + Math.min(speed / 12f, 2.5f));
                remX += dx * k;
                remY += dy * k;
                int ix = (int) remX, iy = (int) remY;
                remX -= ix;
                remY -= iy;
                if ((ix != 0 || iy != 0) && callbacks != null) callbacks.onMove(ix, iy);
                break;
            }

            case MotionEvent.ACTION_POINTER_UP: {
                // If the finger we follow lifts, continue with another one without a jump.
                int idx = e.getActionIndex();
                if (e.getPointerId(idx) == activePointerId) {
                    int next = idx == 0 ? 1 : 0;
                    activePointerId = e.getPointerId(next);
                    lastX = e.getX(next);
                    lastY = e.getY(next);
                }
                break;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activePointerId = -1;
                break;
        }
        return true;
    }
}
