package com.dynamicisland.smartisland;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;

/**
 * 无障碍悬浮层（唯一常驻组件）：
 * 用 TYPE_ACCESSIBILITY_OVERLAY 覆盖状态栏/挖孔区域，绘制灵动岛；
 * 同时接管电池、耳机、铃声、屏幕开关等系统事件。
 * 无障碍服务随系统开机自动恢复，无需前台服务与开机广播，启动更稳。
 */
public class IslandAccessibilityService extends AccessibilityService implements IslandView.WindowHost {

    private static final String TAG = "SmartIslandA11y";
    private static volatile IslandAccessibilityService sInstance;

    private WindowManager wm;
    /** 绘制层：整屏宽、原点恒为 (0,0)、尺寸永不变化，因此内容中心不可能横向漂移 */
    private IslandView islandView;
    /** 手势层：完全透明，尺寸跟着内容变，用户看不见它的 resize */
    private TouchShield touchView;
    private LayoutParams lp;
    private LayoutParams tlp;
    private int paintW, paintH;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SettingsStore st;

    private float cutCx, cutTop, cutW, cutH;
    private boolean hasCut = false;
    private boolean registered = false;

    public static boolean isConnected() { return sInstance != null; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        st = new SettingsStore(this);
        IslandActions.init(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        addIsland();
        registerReceivers();
        try { if (st.keepAlive()) KeepAliveService.start(this); } catch (Throwable ignored) {}
        Log.i(TAG, "connected");
    }

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        removeIsland();
        unregisterReceivers();
        sInstance = null;
        super.onDestroy();
    }

    @Override public boolean onUnbind(Intent intent) {
        removeIsland();
        unregisterReceivers();
        sInstance = null;
        return super.onUnbind(intent);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        h.postDelayed(new Runnable() {
            public void run() {
                measureCutout();
                applyPosition();
                if (islandView != null) islandView.onScreenChanged();
            }
        }, 350);
    }

    // ================= 悬浮窗 =================

    private void addIsland() {
        if (islandView != null && touchView != null) return;
        removeIsland();
        try {
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            paintW = sw;
            paintH = Math.min(sh, (int) Math.ceil(dp(400)));

            islandView = new IslandView(this, this);
            islandView.setWindowWidth(paintW);

            lp = new LayoutParams();
            lp.type = LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
            // 绘制层不接收触摸：手势全部交给上面的 TouchShield，避免遮挡下方应用
            lp.flags = LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_NOT_TOUCHABLE
                    | LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | LayoutParams.FLAG_HARDWARE_ACCELERATED;
            lp.format = android.graphics.PixelFormat.TRANSLUCENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.width = paintW; lp.height = paintH; lp.x = 0; lp.y = 0;
            wm.addView(islandView, lp);

            touchView = new TouchShield(this, islandView);
            tlp = new LayoutParams();
            tlp.type = LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
            tlp.flags = LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | LayoutParams.FLAG_HARDWARE_ACCELERATED
                    | LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            tlp.format = android.graphics.PixelFormat.TRANSLUCENT;
            tlp.gravity = Gravity.TOP | Gravity.START;
            tlp.width = 1; tlp.height = 1; tlp.x = -20; tlp.y = -20;
            wm.addView(touchView, tlp);

            measureCutout();
            h.postDelayed(new Runnable() { public void run() { measureCutout(); } }, 400);
        } catch (Throwable t) {
            Log.e(TAG, "addView failed", t);
            islandView = null;
            touchView = null;
        }
    }

    /**
     * 透明手势层：自己不画任何东西，只把触摸平移到绘制层的坐标系再转交。
     * 它的尺寸可以随意变化而不会被人眼察觉，正好用来做「窗口跟着胶囊走」。
     */
    static class TouchShield extends android.view.View {
        private final IslandView target;
        private int ox, oy;

        TouchShield(Context c, IslandView t) {
            super(c);
            target = t;
            setBackgroundColor(android.graphics.Color.TRANSPARENT);
        }

        void setOrigin(int x, int y) { ox = x; oy = y; }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            if (target == null) return false;
            MotionEvent m = MotionEvent.obtain(ev);
            // 手势层原点 = (ox, oy)；绘制层原点恒为 (0,0)，所以屏幕坐标就是绘制层坐标
            m.offsetLocation(ox, oy);
            try {
                return target.onTouchEvent(m);
            } catch (Throwable t) {
                return false;
            } finally {
                m.recycle();
            }
        }
    }

    private void removeIsland() {
        if (islandView != null) {
            if (IslandController.get().host == islandView) IslandController.get().host = null;
            try { wm.removeView(islandView); } catch (Throwable ignored) {}
            islandView = null;
        }
        if (touchView != null) {
            try { wm.removeView(touchView); } catch (Throwable ignored) {}
            touchView = null;
        }
    }

    private void measureCutout() {
        if (islandView == null) return;
        try {
            WindowInsets insets = islandView.getRootWindowInsets();
            hasCut = false;
            if (insets != null) {
                DisplayCutout cut = insets.getDisplayCutout();
                if (cut != null && !cut.getBoundingRects().isEmpty()) {
                    Rect best = null;
                    for (Rect r : cut.getBoundingRects()) {
                        if (best == null || r.top < best.top) best = r;
                    }
                    if (best != null) {
                        hasCut = true;
                        cutW = best.width();
                        cutH = best.height();
                        cutCx = best.centerX();
                        cutTop = best.top;
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (islandView != null) islandView.onScreenChanged();
    }

    public static void refreshPosition() {
        IslandAccessibilityService s = sInstance;
        if (s != null) {
            s.measureCutout();
            s.applyPosition();
        }
    }

    /** 旋转/改分辨率后重新贴合屏幕中心 */
    private void applyPosition() {
        if (lp == null || islandView == null) return;
        try {
            // 绘制层始终贴住整屏左上角，横向偏移交给绘制层自己在画布内完成
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            paintW = sw;
            paintH = Math.min(sh, (int) Math.ceil(dp(400)));
            lp.width = paintW; lp.height = paintH; lp.x = 0; lp.y = 0;
            islandView.setWindowWidth(paintW);
            wm.updateViewLayout(islandView, lp);
        } catch (Throwable ignored) {}
    }

    // ================= IslandView.WindowHost =================

    @Override public float getCutoutCenterX() { return cutCx; }
    @Override public float getCutoutTop() { return cutTop; }
    @Override public float getCutoutWidth() { return cutW; }
    @Override public float getCutoutHeight() { return cutH; }
    @Override public boolean hasCutout() { return hasCut; }

    /** 常驻胶囊挡住挖孔那一小块，下滑时手动把通知栏叫出来 */
    @Override public void openNotificationShade() {
        try { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); } catch (Throwable ignored) {}
    }

    @Override public boolean isScreenOn() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) { return true; }
    }

    @Override
    public void onContentFrame(float left, float top, float w, float h) {
        if (tlp == null || touchView == null) return;
        int wi = Math.round(w);
        int hi = Math.round(h);
        // 不可见时把热区挪出屏幕，免得一枚透明 1px 窗口挡住点击
        int xi = wi > 0 ? Math.round(left) : -20;
        int yi = hi > 0 ? Math.round(top) : -20;
        if (wi <= 0) { wi = 1; hi = 1; }
        if (wi == tlp.width && hi == tlp.height && xi == tlp.x && yi == tlp.y) return;
        try {
            tlp.width = wi;
            tlp.height = hi;
            tlp.x = xi;
            tlp.y = yi;
            touchView.setOrigin(xi, yi);
            wm.updateViewLayout(touchView, tlp);
        } catch (Throwable ignored) {}
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    // ================= 系统事件 =================

    private void registerReceivers() {
        if (registered) return;
        registered = true;
        try {
            IntentFilter bf = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            registerReceiver(batteryR, bf);
            IntentFilter sf = new IntentFilter();
            sf.addAction(Intent.ACTION_SCREEN_ON);
            sf.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenR, sf);
            registerReceiver(headsetR, new IntentFilter(Intent.ACTION_HEADSET_PLUG));
            IntentFilter vf = new IntentFilter();
            vf.addAction("android.media.VOLUME_CHANGED_ACTION");
            vf.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
            registerReceiver(volumeR, vf);
        } catch (Throwable t) {
            Log.w(TAG, "registerReceivers", t);
        }
        // 初始化电池状态
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) onBattery(b);
        } catch (Throwable ignored) {}
    }

    private void unregisterReceivers() {
        if (!registered) return;
        registered = false;
        for (BroadcastReceiver r : new BroadcastReceiver[]{batteryR, screenR, headsetR, volumeR}) {
            try { unregisterReceiver(r); } catch (Throwable ignored) {}
        }
    }

    private final BroadcastReceiver batteryR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { onBattery(i); }
    };

    private final BroadcastReceiver screenR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (islandView != null) islandView.onScreenChanged();
        }
    };

    private final BroadcastReceiver headsetR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                if (st.headsetEnabled() && Intent.ACTION_HEADSET_PLUG.equals(i.getAction())
                        && i.getIntExtra("state", 0) == 1) {
                    IslandActions.showTransient(IslandController.ST_HEADSET, 3000);
                }
            } catch (Throwable ignored) {}
        }
    };

    private final BroadcastReceiver volumeR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                if (!st.volumeEnabled()) return;
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                int mode = am.getRingerMode();
                boolean changed = mode != IslandController.get().ringerMode;
                IslandController.get().ringerMode = mode;
                if ("android.media.VOLUME_CHANGED_ACTION".equals(i.getAction())) {
                    IslandController.get().volumeLevel = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                    IslandController.get().volumeMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                }
                if (changed) IslandActions.showTransient(IslandController.ST_VOLUME, 2200);
            } catch (Throwable ignored) {}
        }
    };

    private void onBattery(Intent i) {
        try {
            if (st != null && !st.chargingEnabled()) return;
            IslandController ct = IslandController.get();
            int status = i.getIntExtra("status", -1);
            boolean nowCharging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                    || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
            int level = i.getIntExtra("level", -1);
            int scale = i.getIntExtra("scale", 100);
            ct.batteryLevel = scale > 0 ? level * 100 / scale : level;
            int volt = i.getIntExtra("voltage", 0);
            ct.fastCharge = nowCharging && volt >= 9000;
            if (nowCharging && !ct.charging) {
                // 插电：自动弹开充电卡，没音乐时常驻显示到拔线为止
                IslandActions.beginCharging();
            } else if (!nowCharging && ct.charging) {
                IslandActions.endCharging();
            } else {
                ct.charging = nowCharging;
            }
        } catch (Throwable ignored) {}
    }
}
