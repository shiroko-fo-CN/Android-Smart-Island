package com.dynamicisland.smartisland;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * 圆角封面视图：自己裁剪绘制，不依赖 clipToOutline（部分 ROM 上会失效）。
 */
public class RoundedImageView extends View {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final RectF dst = new RectF();
    private final android.graphics.Rect src = new android.graphics.Rect();
    private Bitmap bm;
    private float radiusDp = 16f;
    /** 0=顶部对齐 0.5=居中 */
    private float anchorY = 0.42f;

    public RoundedImageView(Context c) { super(c); }

    public void setRadiusDp(float v) { radiusDp = v; invalidate(); }

    /** 0=顶部对齐 0.5=居中；整幅背景图用它控制裁切重心 */
    public void setAnchorY(float v) { anchorY = v; invalidate(); }

    /** 原尺寸解码（用于大图背景，避免二次缩放糊掉） */
    public void setImageResourceFull(int resId) {
        try {
            bm = BitmapFactory.decodeResource(getResources(), resId);
        } catch (Throwable ignored) {}
        invalidate();
    }

    public void setImageBitmap(Bitmap b) { bm = b; invalidate(); }

    public void setImageResource(int resId) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            bm = BitmapFactory.decodeResource(getResources(), resId, o);
        } catch (Throwable ignored) {}
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (bm == null) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        r.set(0, 0, w, h);
        path.reset();
        path.addRoundRect(r, dp(radiusDp), dp(radiusDp), Path.Direction.CW);
        int save = c.save();
        c.clipPath(path);
        // 居中裁切：用 src/dst 矩形，才能真正把图铺满（drawBitmap(bm,x,y,p) 不缩放）
        int bw = bm.getWidth(), bh = bm.getHeight();
        float sc = Math.max(w / bw, h / bh);
        int sw = Math.min(bw, Math.max(1, (int) (w / sc)));
        int sh = Math.min(bh, Math.max(1, (int) (h / sc)));
        int sx = (bw - sw) / 2;
        int sy = Math.max(0, Math.min(bh - sh, (int) ((bh - sh) * anchorY)));
        src.set(sx, sy, sx + sw, sy + sh);
        dst.set(0, 0, w, h);
        c.drawBitmap(bm, src, dst, p);
        c.restoreToCount(save);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
}
