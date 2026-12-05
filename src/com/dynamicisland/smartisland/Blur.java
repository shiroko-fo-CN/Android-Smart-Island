package com.dynamicisland.smartisland;

import android.graphics.Bitmap;

/**
 * 轻量高斯模糊：可分离盒式模糊叠加三次，逼近高斯分布。
 *
 * 为什么不用 RenderScript / RenderEffect：
 *  - RenderScript 在 Android 12+ 已弃用，且需要额外库；
 *  - RenderEffect 需要 API 31，且只能作用于 View 层，无法只模糊一段歌词；
 *  - 这里处理的是几十像素级的缩略图（歌词先降采样再模糊），CPU 开销可以忽略。
 */
public final class Blur {

    private Blur() {}

    /** 就地三次盒式模糊，半径按缩放后的像素算。 */
    public static Bitmap boxBlur(Bitmap src, int radius, int passes) {
        if (src == null || radius < 1) return src;
        int w = src.getWidth(), h = src.getHeight();
        if (w <= 1 || h <= 1) return src;
        int[] pix = new int[w * h];
        src.getPixels(pix, 0, w, 0, 0, w, h);
        // 预乘 alpha：透明像素的 RGB 是 0，直接平均会在笔画边缘混进黑色，
        // 画出来就是「发灰 + 双重影子」。先乘 alpha 再模糊，最后还原。
        for (int i = 0; i < pix.length; i++) {
            int p = pix[i];
            int a = p >>> 24;
            if (a == 255) continue;
            if (a == 0) { pix[i] = 0; continue; }
            int r = ((p >> 16) & 0xFF) * a / 255;
            int g = ((p >> 8) & 0xFF) * a / 255;
            int b = (p & 0xFF) * a / 255;
            pix[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        int[] tmp = new int[pix.length];
        for (int pass = 0; pass < passes; pass++) {
            blurX(pix, tmp, w, h, radius);
            blurY(tmp, pix, w, h, radius);
        }
        for (int i = 0; i < pix.length; i++) {
            int p = pix[i];
            int a = p >>> 24;
            if (a == 0) { pix[i] = 0; continue; }
            int r = ((p >> 16) & 0xFF) * 255 / a;
            int g = ((p >> 8) & 0xFF) * 255 / a;
            int b = (p & 0xFF) * 255 / a;
            pix[i] = (a << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
        }
        try {
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            out.setPixels(pix, 0, w, 0, 0, w, h);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    private static void blurX(int[] in, int[] out, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            long a = 0, rr = 0, gg = 0, bb = 0;
            for (int i = -r; i <= r; i++) {
                int px = in[row + clamp(i, 0, w - 1)];
                a += (px >>> 24);
                rr += (px >> 16) & 0xFF;
                gg += (px >> 8) & 0xFF;
                bb += px & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                out[row + x] = ((int) (a / div) << 24) | ((int) (rr / div) << 16)
                        | ((int) (gg / div) << 8) | (int) (bb / div);
                int add = in[row + clamp(x + r + 1, 0, w - 1)];
                int sub = in[row + clamp(x - r, 0, w - 1)];
                a += (add >>> 24) - (sub >>> 24);
                rr += ((add >> 16) & 0xFF) - ((sub >> 16) & 0xFF);
                gg += ((add >> 8) & 0xFF) - ((sub >> 8) & 0xFF);
                bb += (add & 0xFF) - (sub & 0xFF);
            }
        }
    }

    private static void blurY(int[] in, int[] out, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            long a = 0, rr = 0, gg = 0, bb = 0;
            for (int i = -r; i <= r; i++) {
                int px = in[clamp(i, 0, h - 1) * w + x];
                a += (px >>> 24);
                rr += (px >> 16) & 0xFF;
                gg += (px >> 8) & 0xFF;
                bb += px & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = ((int) (a / div) << 24) | ((int) (rr / div) << 16)
                        | ((int) (gg / div) << 8) | (int) (bb / div);
                int add = in[clamp(y + r + 1, 0, h - 1) * w + x];
                int sub = in[clamp(y - r, 0, h - 1) * w + x];
                a += (add >>> 24) - (sub >>> 24);
                rr += ((add >> 16) & 0xFF) - ((sub >> 16) & 0xFF);
                gg += ((add >> 8) & 0xFF) - ((sub >> 8) & 0xFF);
                bb += (add & 0xFF) - (sub & 0xFF);
            }
        }
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
