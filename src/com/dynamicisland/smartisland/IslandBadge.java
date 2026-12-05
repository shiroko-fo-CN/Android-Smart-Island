package com.dynamicisland.smartisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** 应用图标徽标：黑色圆角方块 + 白色药丸 + 橙色指示点 */
public class IslandBadge extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public IslandBadge(Context c) { super(c); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float rad = w * 0.23f;
        // 底：近黑
        p.setColor(0xFF0B0B0F);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, p);
        // 顶部微高光（单色，不做彩色渐变）
        p.setColor(0x14FFFFFF);
        r.set(w * 0.10f, h * 0.08f, w * 0.90f, h * 0.46f);
        c.drawRoundRect(r, rad * 0.8f, rad * 0.8f, p);
        // 药丸
        float pw = w * 0.58f, ph = h * 0.20f;
        float pl = (w - pw) / 2f, pt = (h - ph) / 2f;
        p.setColor(Color.WHITE);
        r.set(pl, pt, pl + pw, pt + ph);
        c.drawRoundRect(r, ph / 2f, ph / 2f, p);
        // 摄像头
        p.setColor(0xFF0B0B0F);
        c.drawCircle(pl + pw * 0.30f, pt + ph / 2f, ph * 0.24f, p);
        // 状态点
        p.setColor(0xFFFF9F0A);
        c.drawCircle(pl + pw * 0.72f, pt + ph / 2f, ph * 0.13f, p);
    }
}
