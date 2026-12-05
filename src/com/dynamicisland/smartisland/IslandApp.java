package com.dynamicisland.smartisland;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * 崩溃自捕获：任何未捕获异常都会写入本地，下次打开应用时可见，
 * 便于在无法连电脑的情况下定位问题。
 */
public class IslandApp extends Application {

    private static final String PREF = "crash_log";

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                save(IslandApp.this, e);
                if (def != null) def.uncaughtException(t, e);
            }
        });
        try { IslandActions.init(this); } catch (Throwable ignored) {}
        try { Lyrics.attach(this); } catch (Throwable ignored) {}
        try { Fonts.cute(this); } catch (Throwable ignored) {}
    }

    static void save(Context c, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            sw.write("时间: " + new java.util.Date().toString() + "\n");
            sw.write("机型: " + android.os.Build.MODEL + " / " + android.os.Build.DEVICE
                    + " / Android " + android.os.Build.VERSION.RELEASE + "\n\n");
            e.printStackTrace(new PrintWriter(sw));
            String s = sw.toString();
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit().putString("last", s).apply();
            try {
                File dir = c.getExternalFilesDir(null);
                if (dir != null) {
                    File f = new File(dir, "crash.txt");
                    java.io.FileWriter fw = new java.io.FileWriter(f, false);
                    fw.write(s);
                    fw.close();
                }
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    public static String last(Context c) {
        try {
            return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("last", null);
        } catch (Throwable t) { return null; }
    }

    public static void clear(Context c) {
        try { c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply(); } catch (Throwable ignored) {}
    }
}
