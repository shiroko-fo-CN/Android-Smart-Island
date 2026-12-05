package com.dynamicisland.smartisland;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;

/**
 * 动作中枢：状态切换、媒体控制、计时器、手电筒、勿扰。
 * 不依赖前台服务，由无障碍服务 / 通知监听器共享。
 */
public class IslandActions {

    public static final IslandController ctl = IslandController.get();
    private static final Handler h = new Handler(Looper.getMainLooper());

    public static volatile MediaController mediaCtl = null;
    public static volatile PlaybackState mediaPb = null;
    private static volatile Context app;

    private static int baseState = IslandController.ST_NONE;
    private static final Runnable restoreRun = new Runnable() { public void run() { restoreBase(); } };
    private static Runnable timerTick;

    public static void init(Context c) {
        if (app == null) app = c.getApplicationContext();
        try { Lyrics.attach(app); } catch (Throwable ignored) {}
        try { MediaBridge.attach(app); } catch (Throwable ignored) {}
    }

    // ---------- 状态调度 ----------

    public static void showTransient(int state, long durationMs) {
        h.removeCallbacks(restoreRun);
        ctl.setState(state, durationMs);
        if (durationMs > 0) h.postDelayed(restoreRun, durationMs);
    }

    public static void restoreBase() {
        ctl.setState(baseState, 0);
    }

    public static void setMusicBase() {
        baseState = IslandController.ST_MUSIC;
    }

    public static void clearMusicBase() {
        if (baseState == IslandController.ST_MUSIC) baseState = IslandController.ST_NONE;
    }

    public static void setBaseState(int s) { baseState = s; }

    public static int baseState() { return baseState; }

    // ---------- 媒体 ----------

    public static boolean mediaAvailable() {
        return ctl.demoMode || MediaBridge.hasSession();
    }

    public static void mediaToggle() {
        if (ctl.demoMode) {
            if (ctl.playing) {
                ctl.songPosition = ctl.estPosition();
                ctl.positionStamp = 0;
                ctl.playing = false;
            } else {
                ctl.positionStamp = SystemClock.elapsedRealtime();
                ctl.playing = true;
            }
            ctl.notifyChanged();
            return;
        }
        if (!MediaBridge.hasSession()) { MediaBridge.fallbackToggle(); return; }
        try {
            MediaController mc = mediaCtl;
            if (mc == null) { MediaBridge.scan(); return; }
            PlaybackState ps = mc.getPlaybackState();
            if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) mc.getTransportControls().pause();
            else mc.getTransportControls().play();
        } catch (Throwable ignored) {}
    }

    public static void mediaPrev() {
        if (ctl.demoMode) {
            ctl.songPosition = 0;
            ctl.positionStamp = ctl.playing ? SystemClock.elapsedRealtime() : 0;
            ctl.notifyChanged();
            return;
        }
        if (!MediaBridge.hasSession()) { MediaBridge.fallbackPrev(); return; }
        try {
            MediaController mc = mediaCtl;
            if (mc == null) return;
            mc.getTransportControls().skipToPrevious();
            ctl.songPosition = 0;
            ctl.positionStamp = SystemClock.elapsedRealtime();
            ctl.notifyChanged();
        } catch (Throwable ignored) {}
    }

    public static void mediaNext() {
        if (ctl.demoMode) {
            ctl.songPosition = 0;
            ctl.positionStamp = ctl.playing ? SystemClock.elapsedRealtime() : 0;
            ctl.notifyChanged();
            return;
        }
        if (!MediaBridge.hasSession()) { MediaBridge.fallbackNext(); return; }
        try {
            MediaController mc = mediaCtl;
            if (mc == null) return;
            mc.getTransportControls().skipToNext();
            ctl.songPosition = 0;
            ctl.positionStamp = SystemClock.elapsedRealtime();
            ctl.notifyChanged();
        } catch (Throwable ignored) {}
    }

    /** 拖动进度条 */
    public static void mediaSeek(long ms) {
        if (ctl.songDuration <= 0) return;
        if (ms < 0) ms = 0;
        if (ms > ctl.songDuration) ms = ctl.songDuration;
        ctl.songPosition = ms;
        ctl.positionStamp = ctl.playing ? SystemClock.elapsedRealtime() : 0;
        if (!ctl.demoMode && MediaBridge.hasSession()) {
            try {
                MediaController mc = mediaCtl;
                if (mc != null) mc.getTransportControls().seekTo(ms);
            } catch (Throwable ignored) {}
        }
        ctl.notifyChanged();
    }

    /** 让用户在没有播放器时也能立刻看到真实效果 */
    public static void demoMusic() {
        Bitmap cover = null;
        try {
            cover = BitmapFactory.decodeResource(app.getResources(), R.drawable.demo_cover);
        } catch (Throwable ignored) {}
        ctl.trackTitle = "夜航星（Demo）";
        ctl.trackArtist = "SmartIsland 演示";
        ctl.trackAlbum = "灵动岛试听";
        ctl.albumArt = cover;
        ctl.artFromPlayer = cover != null;
        ctl.accentColor = cover != null ? MediaBridge.accent(cover) : 0xFF0A84FF;
        ctl.appLabel = "音乐";
        ctl.songDuration = 245000;
        ctl.songPosition = 38000;
        ctl.positionStamp = SystemClock.elapsedRealtime();
        ctl.playbackSpeed = 1f;
        ctl.playing = true;
        ctl.demoMode = true;
        try { Lyrics.useDemo(245000); } catch (Throwable ignored) {}
        baseState = IslandController.ST_MUSIC;
        ctl.setState(IslandController.ST_MUSIC, 0);
        ctl.notifyChanged();
    }

    public static void stopDemo() {
        ctl.demoMode = false;
        ctl.playing = false;
        ctl.albumArt = null;
        ctl.trackTitle = null;
        ctl.trackArtist = null;
        ctl.songDuration = 0;
        clearMusicBase();
        restoreBase();
        ctl.notifyChanged();
    }

    // ---------- 充电 ----------

    /**
     * 插上电源：自动弹开充电卡（由 IslandView 负责展开动画），
     * 没有音乐时常驻显示「正在充电 · 82%」，拔线才消失。
     */
    public static void beginCharging() {
        ctl.charging = true;
        ctl.chargePeekAt = System.currentTimeMillis();
        if (baseState == IslandController.ST_MUSIC) {
            // 有音乐在播：充电卡只盖一会儿，随后自动回到音乐岛
            showTransient(IslandController.ST_CHARGING, 4200);
        } else {
            showCharging();
        }
    }

    /** 常驻充电状态（不自动回收，直到拔线或切到音乐） */
    public static void showCharging() {
        h.removeCallbacks(restoreRun);
        ctl.setState(IslandController.ST_CHARGING, 0);
    }

    public static void endCharging() {
        ctl.charging = false;
        if (ctl.state == IslandController.ST_CHARGING) restoreBase();
    }

    // ---------- 计时器 ----------

    public static void startTimer(int seconds) {
        long total = seconds * 1000L;
        ctl.timerTotalMs = total;
        ctl.timerEndAt = System.currentTimeMillis() + total;
        ctl.timerPaused = false;
        ctl.timerRunning = true;
        baseState = IslandController.ST_TIMER;
        ctl.setState(IslandController.ST_TIMER, 0);
        startTimerTick();
        vibrate(30);
    }

    public static void timerToggle() {
        if (ctl.timerEndAt == 0) return;
        if (ctl.timerPaused) {
            ctl.timerEndAt = System.currentTimeMillis() + ctl.timerPausedRemainMs;
            ctl.timerPaused = false;
        } else {
            ctl.timerPausedRemainMs = Math.max(0, ctl.timerEndAt - System.currentTimeMillis());
            ctl.timerPaused = true;
        }
        ctl.notifyChanged();
    }

    public static void timerAddMinute() {
        ctl.timerTotalMs += 60000;
        if (ctl.timerPaused) ctl.timerPausedRemainMs += 60000;
        else if (ctl.timerEndAt > 0) ctl.timerEndAt += 60000;
        ctl.notifyChanged();
    }

    public static void timerCancel() {
        ctl.timerRunning = false;
        ctl.timerEndAt = 0;
        ctl.timerPaused = false;
        stopTimerTick();
        baseState = IslandController.ST_NONE;
        restoreBase();
        ctl.notifyChanged();
    }

    private static void startTimerTick() {
        stopTimerTick();
        timerTick = new Runnable() { public void run() {
            if (ctl.timerRunning && !ctl.timerPaused && ctl.timerEndAt > 0
                    && System.currentTimeMillis() >= ctl.timerEndAt) {
                ctl.timerRunning = false;
                ctl.timerEndAt = 0;
                baseState = IslandController.ST_NONE;
                showTransient(IslandController.ST_TIMER_DONE, 6000);
                vibrateAlert();
                return;
            }
            h.postDelayed(this, 300);
        }};
        h.postDelayed(timerTick, 300);
    }

    private static void stopTimerTick() {
        if (timerTick != null) { h.removeCallbacks(timerTick); timerTick = null; }
    }

    // ---------- 手电筒 / 勿扰 ----------

    public static void setTorch(boolean on) {
        if (app == null) return;
        try {
            CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) {
                    cm.setTorchMode(id, on);
                    ctl.torchOn = on;
                    showTransient(IslandController.ST_FLASHLIGHT, 2200);
                    vibrate(18);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void toggleDnd() {
        if (app == null) return;
        try {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (!nm.isNotificationPolicyAccessGranted()) {
                Intent i = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
                return;
            }
            boolean dnd = nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
            nm.setInterruptionFilter(dnd ? NotificationManager.INTERRUPTION_FILTER_ALL
                    : NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            ctl.ringerMode = dnd ? AudioManager.RINGER_MODE_NORMAL : AudioManager.RINGER_MODE_SILENT;
            showTransient(IslandController.ST_VOLUME, 2200);
        } catch (Throwable ignored) {}
    }

    // ---------- 震动 ----------

    public static void vibrate(int ms) {
        if (app == null) return;
        try {
            Vibrator v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Throwable ignored) {}
    }

    public static void vibrateAlert() {
        if (app == null) return;
        try {
            Vibrator v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 220, 140, 220, 140, 320}, -1));
        } catch (Throwable ignored) {}
    }

    // ---------- 演示 ----------

    public static void demoCharging() {
        ctl.batteryLevel = 67;
        ctl.charging = true;
        ctl.fastCharge = true;
        ctl.chargePeekAt = System.currentTimeMillis();
        showTransient(IslandController.ST_CHARGING, 6000);
    }

    public static void demoNotif() {
        ctl.notifTitle = "张老师";
        ctl.notifText = "今日数学作业已提交，明日 8:00 前完成口算打卡，请在「学习」应用中查看详情。";
        ctl.notifIcon = null;
        ctl.notifLargeIcon = selfIcon();
        ctl.notifAccent = 0xFF34C759;
        ctl.notifApp = "班级小助手";
        ctl.notifIntent = null;
        ctl.notifActions = null;
        showTransient(IslandController.ST_NOTIF, 5000);
    }

    /** 演示通知用的真实应用图标（不再只画一个字符） */
    private static Bitmap selfIcon() {
        if (app == null) return null;
        try {
            android.graphics.drawable.Drawable d =
                    app.getPackageManager().getApplicationIcon(app.getPackageName());
            Bitmap b = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            d.setBounds(0, 0, 160, 160);
            d.draw(c);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    public static void demoTimer() { startTimer(10); }
}
