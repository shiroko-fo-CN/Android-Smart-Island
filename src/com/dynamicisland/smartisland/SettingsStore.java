package com.dynamicisland.smartisland;

import android.content.Context;
import android.content.SharedPreferences;

/** 全局设置存取。 */
public class SettingsStore {
    private static final String P = "island_prefs";

    /** 外观主题 */
    public static final int THEME_DARK = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_GLASS = 2;
    public static final int THEME_ART = 3;

    public final SharedPreferences sp;

    public SettingsStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(P, Context.MODE_PRIVATE);
    }

    public boolean musicEnabled()      { return sp.getBoolean("music", true); }
    public boolean chargingEnabled()   { return sp.getBoolean("charging", true); }
    public boolean timerEnabled()      { return sp.getBoolean("timer", true); }
    public boolean notifEnabled()      { return sp.getBoolean("notif", true); }
    public boolean headsetEnabled()    { return sp.getBoolean("headset", true); }
    public boolean volumeEnabled()     { return sp.getBoolean("volume", true); }
    /** 常驻显示（默认）：空闲也留一枚小胶囊，点一下展开快捷面板 */
    public boolean alwaysOn()          { return sp.getBoolean("always_on", true); }
    /** 关掉常驻后，只有音乐 / 通知 / 充电等交互才出现 */
    public boolean idleHidden()        { return !alwaysOn(); }
    public boolean idleVisible()       { return alwaysOn(); }
    /** 空闲胶囊与快捷面板用「底层封面」作背景，而不是纯色 */
    public boolean idleCover()         { return sp.getBoolean("idle_cover", true); }
    public boolean hapticsEnabled()    { return sp.getBoolean("haptics", true); }
    public boolean landscapeHide()     { return sp.getBoolean("landscape_hide", false); }

    /** 歌词（离线缓存 + 在线拉取） */
    public boolean lyricsEnabled()     { return sp.getBoolean("lyrics", true); }
    /** 在线歌词：LRCLIB，关掉则只用本地缓存 */
    public boolean onlineLyrics()      { return sp.getBoolean("online_lyrics", true); }
    /** 娃娃体 */
    public boolean cuteFont()          { return sp.getBoolean("cute_font", true); }
    /** 守护服务：无障碍被收回时自动恢复 */
    public boolean keepAlive()         { return sp.getBoolean("keepalive", true); }

    /** 垂直偏移(dp)，可正可负，用于微调贴住挖孔。 */
    public float offsetY()   { return sp.getFloat("offset_y", 0f); }
    /** 宽度缩放 0.6~2.0 */
    public float widthScale(){ return sp.getFloat("width_scale", 1f); }
    /** 水平偏移(dp) */
    public float offsetX()   { return sp.getFloat("offset_x", 0f); }

    public int theme() { return sp.getInt("theme", THEME_DARK); }
    public void putTheme(int t) { sp.edit().putInt("theme", t).apply(); }

    public boolean getBoolean(String k, boolean def) { return sp.getBoolean(k, def); }
    public void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    public void put(String k, float v)   { sp.edit().putFloat(k, v).apply(); }
    public void put(String k, int v)     { sp.edit().putInt(k, v).apply(); }
}
