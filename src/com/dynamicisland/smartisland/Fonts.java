package com.dynamicisland.smartisland;

import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;
import android.widget.TextView;

/**
 * 字体中心：可选内置「华康娃娃体」。
 *
 * 娃娃体是圆润跳跃的儿童手写风格——正是参考图里歌词用的那款。
 * 仓库默认不带这款字体（商业字体不便随源码分发），把 wawa.ttf 放进 res/font/ 就会自动启用；
 * 没有时装系统字体，任何情况下都不会崩。
 */
public class Fonts {

    private static final String TAG = "SmartIslandFont";
    private static Typeface cute;
    private static boolean tried;

    public static Typeface cute(Context c) {
        if (!tried) {
            tried = true;
            try {
                // 用资源名查，避免仓库里没有 wawa.ttf 时编译期就缺 R.font.wawa
                int id = c.getResources().getIdentifier("wawa", "font", c.getPackageName());
                if (id != 0) cute = c.getResources().getFont(id);
            } catch (Throwable ignored) {
            }
            if (cute == null) {
                try {
                    cute = Typeface.createFromAsset(c.getAssets(), "wawa.ttf");
                } catch (Throwable t2) {
                    Log.w(TAG, "未内置娃娃体，使用系统字体");
                    cute = Typeface.DEFAULT;
                }
            }
        }
        return cute == null ? Typeface.DEFAULT : cute;
    }

    /** 给 TextView 套上娃娃体（bold 用同族加粗，保持字形不变形） */
    public static void apply(TextView tv, boolean bold) {
        if (tv == null) return;
        Typeface f = cute(tv.getContext());
        tv.setTypeface(bold ? Typeface.create(f, Typeface.BOLD) : f);
    }
}
