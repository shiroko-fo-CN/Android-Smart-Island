package com.dynamicisland.smartisland;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;

/**
 * 外观预览：以封面作为柔和底图，真实渲染当前主题下的灵动岛形态。
 * 主题/宽度/位移变化后调用 refresh() 立即重绘。
 */
public class IslandPreview extends View {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final SettingsStore st;
    private Bitmap bg;      // 横幅底图
    private Bitmap face;    // 封面缩略图

    public IslandPreview(Context c) {
        super(c);
        st = new SettingsStore(c);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 2;
        try { bg = BitmapFactory.decodeResource(getResources(), R.drawable.base_cover, o); } catch (Throwable ignored) {}
        try { face = BitmapFactory.decodeResource(getResources(), R.drawable.base_cover_sq, o); } catch (Throwable ignored) {}
    }

    public void refresh() { invalidate(); }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        int save = c.save();
        r.set(0, 0, w, h);
        path.reset();
        path.addRoundRect(r, dp(2), dp(2), Path.Direction.CW);
        c.clipPath(path);

        // 柔和底图
        if (bg != null) {
            float sc = Math.max(w / bg.getWidth(), h / bg.getHeight());
            float dw = bg.getWidth() * sc, dh = bg.getHeight() * sc;
            c.drawBitmap(bg, (w - dw) / 2f, (h - dh) * 0.02f, null);
        } else {
            p.setColor(0xFFEAF2FB);
            c.drawRect(r, p);
        }
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xC2FFFFFF, 0xD6FFFFFF, 0xEAFFFFFF}, null, Shader.TileMode.CLAMP));
        c.drawRect(r, p);
        p.setShader(null);

        // 状态栏
        tx.setColor(0xCC3C3C43);
        tx.setTextSize(dp(9));
        tx.setTypeface(Typeface.DEFAULT_BOLD);
        tx.setTextAlign(Paint.Align.LEFT);
        c.drawText("9:41", dp(14), dp(17), tx);
        tx.setTextAlign(Paint.Align.RIGHT);
        c.drawText("86%", w - dp(14), dp(17), tx);
        tx.setTextAlign(Paint.Align.LEFT);

        int theme = st.theme();
        float scale = Math.max(0.7f, Math.min(2f, st.widthScale()));
        float pw = Math.min(w - dp(32), dp(152) * scale);
        float ph = dp(38);
        float cx = w / 2f + dp(st.offsetX()) * 0.5f;
        float top = dp(26) + dp(st.offsetY()) * 0.5f;
        RectF pr = new RectF(cx - pw / 2, top, cx + pw / 2, top + ph);

        // 投影（浅色主题下需要）
        p.setColor(0x16000000);
        RectF sh = new RectF(pr);
        sh.offset(0, dp(3));
        c.drawRoundRect(sh, ph / 2, ph / 2, p);
        p.setAlpha(255);

        int textCol = 0xFFFFFFFF;
        if (theme == SettingsStore.THEME_LIGHT) textCol = 0xFF0B0B0F;

        // 空闲封面：预览也要看得出来
        boolean coverPill = st.idleCover() && bg != null;
        if (coverPill) {
            int s2 = c.save();
            Path cp = new Path();
            cp.addRoundRect(pr, ph / 2, ph / 2, Path.Direction.CW);
            c.clipPath(cp);
            int bw = bg.getWidth(), bh = bg.getHeight();
            float k = Math.max(pr.width() / bw, pr.height() / bh);
            int sw = Math.min(bw, Math.max(1, (int) (pr.width() / k)));
            int shh = Math.min(bh, Math.max(1, (int) (pr.height() / k)));
            int sx = (bw - sw) / 2;
            int sy = Math.max(0, Math.min(bh - shh, (int) ((bh - shh) * 0.08f)));
            c.drawBitmap(bg, new android.graphics.Rect(sx, sy, sx + sw, sy + shh), pr, null);
            c.restoreToCount(s2);
        }

        if (theme == SettingsStore.THEME_DARK) {
            p.setShader(new LinearGradient(0, top, 0, top + ph,
                    coverPill ? 0xB3050308 : 0xFF17171C,
                    coverPill ? 0xD6050308 : 0xFF060608, Shader.TileMode.CLAMP));
        } else if (theme == SettingsStore.THEME_GLASS) {
            p.setShader(new LinearGradient(0, top, 0, top + ph,
                    coverPill ? 0x9924242C : 0xF024242C,
                    coverPill ? 0xCC14141A : 0xE014141A, Shader.TileMode.CLAMP));
        } else if (theme == SettingsStore.THEME_ART) {
            int accent = IslandController.get().accentColor;
            int c1 = mix(accent, 0xFF1C1C22, 0.5f), c2 = mix(accent, 0xFF060608, 0.85f);
            if (coverPill) { c1 = mix(c1, 0x00000000, 0.0f) & 0x00FFFFFF | 0xB3000000;
                c2 = c2 & 0x00FFFFFF | 0xD6000000; }
            p.setShader(new LinearGradient(0, top, 0, top + ph, c1, c2, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new LinearGradient(0, top, 0, top + ph,
                    coverPill ? 0x99FFFFFF : 0xFFFFFFFF,
                    coverPill ? 0xDBFFFDFA : 0xFFF4F4F8, Shader.TileMode.CLAMP));
        }
        c.drawRoundRect(pr, ph / 2, ph / 2, p);
        p.setShader(null);

        if (theme == SettingsStore.THEME_LIGHT) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(0.7f)));
            p.setColor(0x1F000000);
            c.drawRoundRect(pr, ph / 2, ph / 2, p);
            p.setStyle(Paint.Style.FILL);
        }

        // 封面
        float artD = ph - dp(10);
        RectF ar = new RectF(pr.left + dp(5), pr.centerY() - artD / 2, pr.left + dp(5) + artD,
                pr.centerY() + artD / 2);
        if (face != null) {
            int sv = c.save();
            Path ap = new Path();
            ap.addRoundRect(ar, dp(9), dp(9), Path.Direction.CW);
            c.clipPath(ap);
            int bw = face.getWidth(), bh = face.getHeight();
            float sc = Math.max(ar.width() / bw, ar.height() / bh);
            int sw = Math.min(bw, Math.max(1, (int) (ar.width() / sc)));
            int ch = Math.min(bh, Math.max(1, (int) (ar.height() / sc)));
            int sx = (bw - sw) / 2, sy = (bh - ch) / 2;
            c.drawBitmap(face, new android.graphics.Rect(sx, sy, sx + sw, sy + ch), ar, null);
            c.restoreToCount(sv);
        }

        tx.setColor(textCol);
        tx.setTextSize(dp(10.5f));
        if (st.cuteFont()) tx.setTypeface(Fonts.cute(getContext()));
        else tx.setTypeface(Typeface.DEFAULT_BOLD);
        tx.setTextAlign(Paint.Align.LEFT);
        String t = IslandController.get().trackTitle;
        if (t == null || t.isEmpty()) t = "夜航星";
        CharSequence shown = TextUtils.ellipsize(t, new android.text.TextPaint(tx),
                pr.right - ar.right - dp(40), TextUtils.TruncateAt.END);
        c.drawText(shown.toString(), ar.right + dp(9), pr.centerY() + dp(3.6f), tx);

        float ex = pr.right - dp(9);
        float[] hs = {0.45f, 0.85f, 0.6f, 1f};
        for (int i = 0; i < 4; i++) {
            float bh = dp(4) + dp(9) * hs[i];
            p.setColor(textCol);
            float bx = ex - (3 - i) * dp(4);
            c.drawRoundRect(bx, pr.centerY() - bh / 2, bx + dp(2), pr.centerY() + bh / 2, dp(1), dp(1), p);
        }

        c.restoreToCount(save);

        // 角标
        String label = theme == SettingsStore.THEME_LIGHT ? "浅色"
                : theme == SettingsStore.THEME_GLASS ? "毛玻璃"
                : theme == SettingsStore.THEME_ART ? "跟随封面" : "深色";
        p.setColor(0x66000000);
        r.set(dp(12), h - dp(24), dp(12) + dp(54), h - dp(10));
        c.drawRoundRect(r, dp(7), dp(7), p);
        tx.setColor(0xFFFFFFFF);
        tx.setTextSize(dp(8.5f));
        tx.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, r.centerX(), r.centerY() + dp(3), tx);
        tx.setTextAlign(Paint.Align.LEFT);
    }

    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }
}
