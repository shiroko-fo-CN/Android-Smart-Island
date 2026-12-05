package com.dynamicisland.smartisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** 自绘 iOS 风格开关：不依赖系统主题皮肤，避免 OEM 定制主题导致的兼容问题 */
public class IslandSwitch extends View {

    public interface OnChange { void onChanged(boolean checked); }

    private boolean checked;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float anim = 0f;      // 0..1 旋钮位置
    private OnChange listener;

    public IslandSwitch(Context c) {
        super(c);
        setClickable(true);
    }

    public void setChecked(boolean v) {
        checked = v;
        anim = v ? 1f : 0f;
        invalidate();
    }

    public boolean isChecked() { return checked; }

    public void setOnChange(OnChange l) { listener = l; }

    @Override protected void onMeasure(int w, int h) {
        int width = (int) dp(50), height = (int) dp(30);
        setMeasuredDimension(resolveSize(width, w), resolveSize(height, h));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float rad = h / 2f;
        // 轨道：开=绿，关=灰
        int trackOn = 0xFF34C759, trackOff = 0xFFE3E3E8;
        int col = blend(trackOff, trackOn, anim);
        p.setColor(col);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, p);
        // 旋钮
        float knob = h - dp(4);
        float x = dp(2) + anim * (w - knob - dp(4));
        p.setColor(Color.WHITE);
        p.setShadowLayer(dp(1.6f), 0, dp(0.8f), 0x33000000);
        r.set(x, dp(2), x + knob, dp(2) + knob);
        c.drawRoundRect(r, knob / 2f, knob / 2f, p);
        p.clearShadowLayer();
    }

    private int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int rr = (int) (ar + (br - ar) * t);
        int gg = (int) (ag + (bg - ag) * t);
        int bl = (int) (ab + (bb - ab) * t);
        return 0xFF000000 | (rr << 16) | (gg << 8) | bl;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            checked = !checked;
            animateTo(checked ? 1f : 0f);
            if (listener != null) listener.onChanged(checked);
            performClick();
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }

    private void animateTo(final float target) {
        final float from = anim;
        final long t0 = System.currentTimeMillis();
        postOnAnimation(new Runnable() {
            @Override public void run() {
                float t = Math.min(1f, (System.currentTimeMillis() - t0) / 180f);
                // ease-out
                float e = 1 - (1 - t) * (1 - t);
                anim = from + (target - from) * e;
                invalidate();
                if (t < 1f) postOnAnimation(this);
            }
        });
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
}
