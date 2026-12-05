package com.dynamicisland.smartisland;

import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.app.PendingIntent;
import android.app.Notification;
import android.os.SystemClock;

/**
 * 全局状态总线：媒体/通知/电池写入，悬浮层(IslandView) 读取渲染。同进程单例。
 */
public class IslandController {

    public static final int ST_NONE = 0;
    public static final int ST_MUSIC = 1;
    public static final int ST_CHARGING = 2;
    public static final int ST_TIMER = 3;
    public static final int ST_NOTIF = 4;
    public static final int ST_VOLUME = 5;
    public static final int ST_HEADSET = 6;
    public static final int ST_FLASHLIGHT = 7;
    public static final int ST_TIMER_DONE = 8;
    public static final int ST_QUICK = 9;

    public interface Host {
        void onStateChanged();
        void onFrameSize(int w, int h);
    }

    private static volatile IslandController sInstance;

    public static IslandController get() {
        if (sInstance == null) {
            synchronized (IslandController.class) {
                if (sInstance == null) sInstance = new IslandController();
            }
        }
        return sInstance;
    }

    public volatile Host host;

    public volatile int state = ST_NONE;
    public volatile long stateUntil = 0L;

    // ---- 音乐 ----
    public volatile String trackTitle = null;
    public volatile String trackArtist = null;
    public volatile String trackAlbum = null;
    public volatile Bitmap albumArt = null;
    public volatile int accentColor = 0xFF8E8E93;
    public volatile boolean playing = false;
    public volatile long songPosition = 0L;     // ms，采样值
    public volatile long positionStamp = 0L;    // 采样时刻(elapsedRealtime)
    public volatile float playbackSpeed = 1f;
    public volatile long songDuration = 0L;     // ms
    public volatile String appLabel = null;
    /** 播放器未提供封面时，用主题色自动生成占位封面 */
    public volatile boolean artFromPlayer = false;
    /** 演示模式：无真实会话时推进进度 */
    public volatile boolean demoMode = false;
    public volatile long demoBasePos = 0L;
    public volatile long demoBaseStamp = 0L;

    // ---- 电池 ----
    public volatile int batteryLevel = -1;
    public volatile boolean charging = false;
    public volatile boolean fastCharge = false;
    /** 刚插上电源的时刻：只有这一刻才自动弹开充电卡，之后保持折叠小胶囊 */
    public volatile long chargePeekAt = 0L;

    // ---- 计时器 ----
    public volatile long timerEndAt = 0L;
    public volatile long timerTotalMs = 0L;
    public volatile boolean timerRunning = false;
    public volatile boolean timerPaused = false;
    public volatile long timerPausedRemainMs = 0L;

    // ---- 通知 ----
    public volatile CharSequence notifTitle = null;
    public volatile CharSequence notifText = null;
    public volatile Icon notifIcon = null;
    public volatile Bitmap notifLargeIcon = null;
    public volatile String notifApp = null;
    public volatile PendingIntent notifIntent = null;
    public volatile Notification.Action[] notifActions = null;
    public volatile int notifAccent = 0xFF0A84FF;

    // ---- 音量/铃声 ----
    public volatile int ringerMode = 2;
    public volatile int volumeLevel = 0;
    public volatile int volumeMax = 15;

    // ---- 手电筒 ----
    public volatile boolean torchOn = false;

    public void setState(int s, long durationMs) {
        state = s;
        stateUntil = durationMs > 0 ? System.currentTimeMillis() + durationMs : 0L;
        notifyChanged();
    }

    public void notifyChanged() {
        Host h = host;
        if (h != null) h.onStateChanged();
    }

    /** 当前播放位置（含播放中的平滑推进） */
    public long estPosition() {
        long p = songPosition;
        if (playing && positionStamp > 0) {
            p += (long) ((SystemClock.elapsedRealtime() - positionStamp) * playbackSpeed);
        }
        if (songDuration > 0 && p > songDuration) p = songDuration;
        if (p < 0) p = 0;
        return p;
    }

    /** 冻结当前位置（暂停/拖动时使用） */
    public void freezePosition() {
        songPosition = estPosition();
        positionStamp = 0L;
    }
}
