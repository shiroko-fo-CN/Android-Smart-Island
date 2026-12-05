package com.dynamicisland.smartisland;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.ImageView;

/**
 * 顶部对齐的封面图：CENTER_CROP 会把人物裁到只剩身体，
 * 这里改为“铺满宽度、从顶部开始裁”，保证脸部始终在画面里。
 */
public class CoverImageView extends ImageView {

    public CoverImageView(Context c) { this(c, null); }

    public CoverImageView(Context c, AttributeSet attrs) {
        super(c, attrs);
        setScaleType(ScaleType.MATRIX);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        apply();
    }

    @Override public void setImageDrawable(Drawable d) {
        super.setImageDrawable(d);
        post(new Runnable() { @Override public void run() { apply(); } });
    }

    private void apply() {
        Drawable d = getDrawable();
        int w = getWidth(), h = getHeight();
        if (d == null || w == 0 || h == 0) return;
        int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) return;
        float s = Math.max(w / (float) iw, h / (float) ih);
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate((w - iw * s) / 2f, 0f);
        setImageMatrix(m);
    }
}
