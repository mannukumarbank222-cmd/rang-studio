package com.playrang.rangstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * v5.0: assistant-style four coloured dots. IDLE: dots breathe softly. LISTEN: dots stretch into bars with the voice
 * level. THINK: dots circle. SPEAK: dots pulse in a wave.
 */
final class DotsView extends View {
    static final int IDLE = 0, LISTEN = 1, THINK = 2, SPEAK = 3;
    static final int[] COLORS = {0xFF3B82F6, 0xFFE8453C, 0xFFFF9933, 0xFF138808};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int mode = IDLE;
    private float level, shown;
    private final float[] jitter = new float[4];
    private long start = System.currentTimeMillis();

    DotsView(Context c) {
        super(c);
        setContentDescription(UserName.APP_HI);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setMode(int m) {
        if (m == mode) return;
        mode = m;
        start = System.currentTimeMillis();
        invalidate();
    }

    int mode() { return mode; }

    void setLevel(float l) { level = Math.max(0f, Math.min(1f, l)); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float d = Math.min(h * 0.42f, w / 9f); // dot diameter
        float gap = d * 0.55f;
        float total = 4 * d + 3 * gap;
        float x0 = (w - total) / 2f, cy = h / 2f;
        float t = (System.currentTimeMillis() - start) / 1000f;
        shown += (level - shown) * 0.35f;
        for (int i = 0; i < 4; i++) {
            p.setColor(COLORS[i]);
            float cx = x0 + i * (d + gap) + d / 2f;
            float hh = d, dy = 0, rad = d / 2f;
            switch (mode) {
                case LISTEN: {
                    jitter[i] += ((float) Math.random() - 0.5f) * 0.4f;
                    jitter[i] *= 0.8f;
                    float amp = Math.max(0f, shown + jitter[i] * shown);
                    hh = d + amp * h * 0.55f + (float) (Math.sin(t * 7 + i) * d * 0.12f);
                    break;
                }
                case THINK: {
                    double a = t * 5 + i * Math.PI / 2;
                    cx = w / 2f + (float) Math.cos(a) * d * 1.3f;
                    dy = (float) Math.sin(a) * d * 1.3f;
                    rad = d * 0.42f;
                    hh = rad * 2;
                    break;
                }
                case SPEAK:
                    dy = (float) Math.sin(t * 6 - i * 0.9) * d * 0.45f;
                    break;
                default:
                    dy = (float) Math.sin(t * 2.2 - i * 0.7) * d * 0.15f;
            }
            r.set(cx - rad, cy + dy - hh / 2f, cx + rad, cy + dy + hh / 2f);
            c.drawRoundRect(r, rad, rad, p);
        }
        if (getVisibility() == VISIBLE && isAttachedToWindow()) postInvalidateOnAnimation();
    }
}
