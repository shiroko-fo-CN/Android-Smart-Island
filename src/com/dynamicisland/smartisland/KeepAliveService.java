package com.dynamicisland.smartisland;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * 守护服务：前台常驻，每 12 秒体检一次「无障碍是不是又被关了」。
 *
 * 这里只做一件事——发现开关被关掉就立刻用 WRITE_SECURE_SETTINGS 或 Shizuku 写回去。
 * 通知栏常驻一条极低优先级的提示，杀掉应用/关机后不会自启（避免被系统判定为流氓行为）。
 */
public class KeepAliveService extends Service {

    private static final String TAG = "SmartIslandKeepAlive";
    private static final String CH = "island_keepalive";
    private static final int NID = 0x51A0;
    public static final String ACTION_START = "com.dynamicisland.smartisland.KEEPALIVE_START";
    public static final String ACTION_STOP = "com.dynamicisland.smartisland.KEEPALIVE_STOP";

    private final Handler h = new Handler(Looper.getMainLooper());
    private int reviveCount = 0;
    /** 只有「曾经真的连上过」才去恢复，避免和用户手动关闭设置打架 */
    private boolean everConnected = false;
    private long lastCheck = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { check(); } catch (Throwable ignored) {}
            h.postDelayed(this, 12000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        try { startForeground(NID, buildNotification()); } catch (Throwable t) {
            Log.w(TAG, "startForeground failed", t);
        }
        h.postDelayed(tick, 3000);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void check() {
        SettingsStore st = new SettingsStore(this);
        if (!st.keepAlive()) { stopSelf(); return; }
        if (IslandAccessibilityService.isConnected()) {
            everConnected = true;
            lastCheck = System.currentTimeMillis();
            return;
        }
        if (!everConnected) return;
        if (!AccessibilityGuard.isEnabled(this)) {
            reviveCount++;
            Log.i(TAG, "无障碍被关闭，第 " + reviveCount + " 次尝试恢复");
            AccessibilityGuard.ensure(this, new ShizukuBridge.Cb() {
                @Override public void onResult(boolean ok, String out) {
                    if (ok) updateNotification();
                }
            });
        }
        lastCheck = System.currentTimeMillis();
    }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "灵动岛守护",
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.setDescription("无障碍被系统关闭时自动恢复");
            try { nm.createNotificationChannel(ch); } catch (Throwable ignored) {}
        }
        PendingIntent pi = null;
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            pi = PendingIntent.getActivity(this, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable ignored) {}
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setContentTitle("SmartIsland 守护中")
                .setContentText(reviveCount > 0
                        ? "已自动恢复无障碍 " + reviveCount + " 次" : "无障碍被系统收回时会自动恢复")
                .setSmallIcon(R.drawable.ic_stat_island)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(Notification.PRIORITY_MIN);
        if (pi != null) b.setContentIntent(pi);
        return b.build();
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NID, buildNotification());
        } catch (Throwable ignored) {}
    }

    @Override public void onDestroy() {
        h.removeCallbacks(tick);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, KeepAliveService.class);
            i.setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) {
            Log.w(TAG, "start failed", t);
        }
    }

    public static void stop(Context c) {
        try {
            Intent i = new Intent(c, KeepAliveService.class);
            i.setAction(ACTION_STOP);
            c.startService(i);
        } catch (Throwable ignored) {}
    }
}
