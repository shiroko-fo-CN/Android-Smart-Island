package com.dynamicisland.smartisland;

import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * 灵动岛渲染视图：全 Canvas 绘制，弹簧物理驱动形变。
 *
 * 设计要点
 *  - 所有文本走 fontMetrics 居中基线，不再用 "+4dp" 之类的手工偏移，杜绝字偏移；
 *  - 收起态内容按“图标+文字”整组水平居中，而不是从药丸左边缘起排；
 *  - 四种外观：深色 / 浅色 / 毛玻璃 / 跟随封面，药丸不再是“永远黑色”；
 *  - 音乐卡片含封面、标题、歌手、可拖动进度条、标准三键控制。
 */
public class IslandView extends View implements IslandController.Host {

    public interface WindowHost {
        float getCutoutCenterX();
        float getCutoutTop();
        float getCutoutWidth();
        float getCutoutHeight();
        boolean hasCutout();
        /** 内容热区（相对绘制窗口的坐标，绘制窗口原点恒为 0,0）。w<=0 表示当前不可交互 */
        void onContentFrame(float left, float top, float width, float height);
        /** 常驻胶囊上的下滑手势要还给系统：展开通知栏 */
        void openNotificationShade();
        boolean isScreenOn();
    }

    private static final int ICON_PLAY = 1, ICON_PAUSE = 2, ICON_PREV = 3, ICON_NEXT = 4,
            ICON_TORCH = 5, ICON_MOON = 6;

    private final SettingsStore st;
    private final IslandController ctl = IslandController.get();
    private final WindowHost whost;

    // ---- 弹簧 ----
    private final Spring wS = new Spring(132);
    private final Spring hS = new Spring(34);
    private final Spring rS = new Spring(17);
    private final Spring aS = new Spring(0f);
    private final Spring cS = new Spring(0f);
    private final Spring eS = new Spring(0f);

    private float pillTop;
    private float pillCx;
    /**
     * 绘制画布宽度。绘制窗口是「整屏宽 + 原点 0,0 + 尺寸永不变化」，
     * 所以这个值只在屏幕旋转/服务重建时改变，动画期间恒定不动。
     */
    private int winW = 0;
    private float curW, curH, curR;

    // ---- 绘制 ----
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tx = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path path2 = new Path();
    private final RectF rect = new RectF();
    private final RectF tmp = new RectF();

    // ---- 主题 ----
    private int theme = SettingsStore.THEME_DARK;
    private int colText = 0xFFF7F7F9;
    private int colSub = 0xFF9E9EA6;
    private int colTrack = 0x33FFFFFF;
    private int colBtn = 0x24FFFFFF;
    private int colBtnPressed = 0x3AFFFFFF;
    private int colHair = 0x16FFFFFF;
    private int colDanger = 0xFFFF6B61;
    /** 当前是否用封面铺底（决定按钮/副标题要不要加对比） */
    private boolean coverBgOn;
    private int accentUi = 0xFF0A84FF;

    private Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint hairPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int bgKey = 0;
    private float bgKeyH = -1f;

    private LinearGradient artGrad;
    private int artGradColor = 0;
    private int artGradW = 0, artGradH = 0;

    // ---- 字体 / 模糊 / 兜底封面 ----
    private Typeface tfNormal = Typeface.DEFAULT;
    private Typeface tfBold = Typeface.DEFAULT_BOLD;
    private final LruCache<String, Bitmap> lineCache = new LruCache<>(20);
    private Bitmap bgBlur;
    private int bgBlurKey = 0;
    /** 绘制窗口宽度。只在窗口创建/旋转时由 Service 设定，动画期间不再变化 */
    public void setWindowWidth(int w) { if (w > 0) winW = w; }

    private Bitmap baseArt;
    private boolean baseArtTried;
    private final RectF dstRect = new RectF();

    // ---- 手势 ----
    private boolean expanded = false;
    private float downX, downY;
    private boolean longPressFired;
    private boolean seekDrag;
    /** 本组手势已经用来拉通知栏，别再当点击处理 */
    private boolean shadeFired;
    private float seekFrac;
    private final RectF seekBar = new RectF();
    private final RectF seekHit = new RectF();

    private final Runnable longPressRun = new Runnable() {
        @Override public void run() {
            longPressFired = true;
            if (!expanded) {
                if (ctl.state == IslandController.ST_NONE) openQuick();
                else expand();
            }
        }
    };
    private final Runnable autoCollapseRun = new Runnable() {
        @Override public void run() { if (expanded) collapse(); }
    };

    private static class Btn {
        final RectF b = new RectF();
        final String label;
        final int icon;
        final Runnable act;
        final boolean accent;
        final boolean danger;
        /** 0=默认 1=主色 2=危险 3=白底黑字 4=无底 */
        int style = 0;
        Btn(String l, int i, Runnable a, boolean ac, boolean dg) {
            label = l; icon = i; act = a; accent = ac; danger = dg;
            style = ac ? 1 : (dg ? 2 : 0);
        }
    }
    private final List<Btn> btns = new ArrayList<>();
    private int pressedIdx = -1;

    private long frameClock = 0;
    private long startNs = 0, lastNs = 0;
    private boolean running = false;
    private long lastLayoutSig = 0;
    private int lastState = IslandController.ST_NONE;
    /** 用主线程 Handler 而不是 View.post：不会因为视图还没挂到窗口上就被压进 RunQueue */
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    public IslandView(Context c, WindowHost wh) {
        super(c);
        st = new SettingsStore(c);
        whost = wh;
        ctl.host = this;
        // 近临界阻尼：形变一路滑到终点，不来回弹，也不拖泥带水
        wS.stiffness = 320; wS.damping = 35.5;
        hS.stiffness = 340; hS.damping = 36.5;
        rS.stiffness = 340; rS.damping = 36.5;
        cS.stiffness = 260; cS.damping = 30;
        aS.stiffness = 260; aS.damping = 30;
        eS.stiffness = 280; eS.damping = 32;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        loadFont();
    }

    private void loadFont() {
        Typeface base = st.cuteFont() ? Fonts.cute(getContext()) : Typeface.DEFAULT;
        tfNormal = base;
        tfBold = Typeface.create(base, Typeface.BOLD);
    }

    private float dp(double v) { return (float) (v * getResources().getDisplayMetrics().density); }

    // ================= 动画循环 =================

    private void startLoop() {
        if (running) return;
        running = true;
        startNs = 0;
        lastNs = 0;
        Choreographer.getInstance().postFrameCallback(frameCb);
    }

    private void stopLoop() {
        if (!running) return;
        running = false;
        try { Choreographer.getInstance().removeFrameCallback(frameCb); } catch (Throwable ignored) {}
    }

    private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!running) return;
            if (startNs == 0) { startNs = ns; lastNs = ns; }
            double dt = (ns - lastNs) / 1e9;
            lastNs = ns;
            if (dt <= 0 || dt > 0.05) dt = 0.016;
            frameClock = (ns - startNs) / 1000000L;
            tick(dt);
            if (running) Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void tick(double dt) {
        boolean moving = false;
        moving |= !wS.step(dt);
        moving |= !hS.step(dt);
        moving |= !rS.step(dt);
        moving |= !aS.step(dt);
        moving |= !cS.step(dt);
        moving |= !eS.step(dt);

        int s = ctl.state;
        if (s != IslandController.ST_NONE && !expanded && ctl.stateUntil > 0
                && System.currentTimeMillis() > ctl.stateUntil && s != IslandController.ST_MUSIC
                && s != IslandController.ST_TIMER) {
            IslandActions.restoreBase();
            s = ctl.state;
            retargetAll();
        }

        curW = (float) wS.position;
        curH = (float) hS.position;
        curR = (float) rS.position;
        pillTop = whost.getCutoutTop() + dp(st.offsetY()) + (whost.hasCutout() ? 0 : dp(1));

        setAlpha(clamp01((float) aS.position));
        pillCx = centerX();
        syncTouchArea();
        invalidate();

        boolean live = (s == IslandController.ST_MUSIC && ctl.playing) || seekDrag;
        if (!moving && !live) {
            stopLoop();
            scheduleStaticRefresh(s);
        }
    }

    // ---- 窗口尺寸：仅在需要时更新，避免每帧 updateViewLayout ----
    private final Runnable staticRefresh = new Runnable() {
        @Override public void run() {
            invalidate();
            int s = ctl.state;
            if (s == IslandController.ST_TIMER && !ctl.timerPaused) ui.postDelayed(this, 500);
            if (s == IslandController.ST_TIMER_DONE) ui.postDelayed(this, 500);
        }
    };

    private void scheduleStaticRefresh(int s) {
        if (s == IslandController.ST_TIMER || s == IslandController.ST_TIMER_DONE
                || (s == IslandController.ST_MUSIC && !ctl.playing)) {
            ui.removeCallbacks(staticRefresh);
            ui.postDelayed(staticRefresh, 450);
        }
    }

    /** 药丸中心（绘制窗口坐标）。窗口原点固定、宽度固定，所以这个值只随横向偏移变化 */
    private float centerX() {
        float base = winW > 0 ? winW : (getWidth() > 0 ? getWidth() : 1);
        // 用「最大卡片宽度」做夹取，而不是当前宽度：
        // 当前宽度在收放动画里一直在变，拿它夹会让中心跟着动，等于换了个方式继续弹。
        float maxCard = Math.min(dp(358), base - dp(20));
        float half = maxCard / 2f + dp(2);
        float cx = base / 2f + dp(st.offsetX());
        return Math.max(half, Math.min(base - half, cx));
    }

    /**
     * 只同步「触摸热区」，不再动窗口尺寸。
     *
     * 之前窗口跟着动画一层层缩小，而 WindowManager 应用新尺寸是异步的：
     * 那几帧 View 已经按新宽度重新居中、窗口却还在旧位置，
     * 内容在屏幕上整体左偏 (旧宽-新宽)/2，等窗口追上再弹回来 —— 这就是「收回往左弹」。
     *
     * 现在绘制窗口整屏宽、原点恒为 (0,0)、尺寸永不变化，胶囊永远画在 winW/2，
     * 中心在数学上就没有可移动的余地；尺寸变化只发生在完全透明的触摸层上，看不见。
     */
    private void syncTouchArea() {
        float alpha = clamp01((float) aS.position);
        boolean hit = alpha > 0.06f && visibleTarget();
        if (!hit) {
            whost.onContentFrame(0f, 0f, 0f, 0f);
            return;
        }
        whost.onContentFrame(pillCx - curW / 2f - dp(4), pillTop - dp(2),
                curW + dp(8), curH + dp(4));
    }

    private void retargetAll() {
        int s = expanded && ctl.state == IslandController.ST_NONE ? IslandController.ST_QUICK : ctl.state;
        computeTargets(s);
    }

    private float idleW() {
        float base = whost.hasCutout() ? whost.getCutoutWidth() + dp(20) : dp(132);
        return Math.max(base * st.widthScale(), dp(72));
    }

    private float idleH() {
        float base = whost.hasCutout() ? whost.getCutoutHeight() + dp(10) : dp(34);
        return Math.max(base, dp(30));
    }

    private float scaled(float baseDp) {
        return Math.max(dp(baseDp) * st.widthScale(), dp(72));
    }

    private void computeTargets(int s) {
        float tw, th, tr;
        if (expanded) {
            float maxW = (winW > 0 ? winW : getResources().getDisplayMetrics().widthPixels) - dp(20);
            tw = Math.min(dp(340), maxW);
            switch (s) {
                case IslandController.ST_MUSIC: tw = Math.min(dp(358), maxW); th = dp(268); break;
                case IslandController.ST_TIMER: th = dp(200); break;
                case IslandController.ST_NOTIF: th = dp(168); break;
                case IslandController.ST_QUICK: th = dp(168); break;
                case IslandController.ST_CHARGING: th = dp(182); break;
                case IslandController.ST_VOLUME: th = dp(168); break;
                case IslandController.ST_HEADSET:
                case IslandController.ST_FLASHLIGHT:
                case IslandController.ST_TIMER_DONE: th = dp(158); break;
                default: th = dp(150); break;
            }
            float maxH = getResources().getDisplayMetrics().heightPixels * 0.58f;
            if (th > maxH) th = maxH;
            tr = dp(30);
        } else {
            tw = idleW();
            th = idleH();
            switch (s) {
                case IslandController.ST_MUSIC: tw = Math.max(tw, scaled(186)); th = Math.max(th, dp(42)); break;
                case IslandController.ST_CHARGING: {
                    // 宽度跟着文字走，短文案不该撑出一条空荡荡的长胶囊
                    int lvl = ctl.batteryLevel;
                    String lbl = (ctl.fastCharge ? "快速充电" : "正在充电")
                            + (lvl >= 0 ? " " + lvl + "%" : "");
                    tw = Math.max(tw, fitWidth(lbl, 12.5f, 14 + 7 + 16, 120, 240));
                    th = Math.max(th, dp(38));
                    break;
                }
                case IslandController.ST_TIMER: tw = Math.max(tw, scaled(122)); th = Math.max(th, dp(38)); break;
                case IslandController.ST_NOTIF: {
                    String t = ctl.notifTitle == null ? "新通知" : ctl.notifTitle.toString();
                    tw = Math.max(tw, fitWidth(t, 12f, 20 + 8 + 18, 150, 286));
                    th = Math.max(th, dp(38));
                    break;
                }
                case IslandController.ST_VOLUME: tw = Math.max(tw, scaled(112)); th = Math.max(th, dp(36)); break;
                case IslandController.ST_HEADSET: tw = Math.max(tw, scaled(132)); th = Math.max(th, dp(36)); break;
                case IslandController.ST_FLASHLIGHT: tw = Math.max(tw, scaled(132)); th = Math.max(th, dp(36)); break;
                case IslandController.ST_TIMER_DONE: tw = Math.max(tw, scaled(126)); th = Math.max(th, dp(38)); break;
            }
            tr = th / 2f;
        }
        wS.setTarget(tw);
        hS.setTarget(th);
        rS.setTarget(tr);
        // 之前在这里补初速度制造“弹开感”，反而让宽度冲过头再回弹，看起来像抽动。
        // 现在交给近临界阻尼弹簧，起步就已经够快。
        aS.setTarget(visibleTarget() ? 1f : 0f);
        cS.setTarget(visibleTarget() && (s != IslandController.ST_NONE || expanded) ? 1f : 0f);
        eS.setTarget(expanded ? 1f : 0f);
        startLoop();
    }

    private boolean visibleTarget() {
        if (!whost.isScreenOn()) return false;
        if (expanded) return true;
        if (ctl.state != IslandController.ST_NONE) return true;
        return st.idleVisible();
    }

    // ================= Host =================

    @Override public void onStateChanged() {
        ui.post(new Runnable() { @Override public void run() {
            int s = ctl.state;
            boolean switched = s != lastState;
            // 刚插上电源：自动弹开一次充电卡；之后保持折叠的常驻小胶囊
            boolean chargePeek = s == IslandController.ST_CHARGING && switched
                    && ctl.charging
                    && System.currentTimeMillis() - ctl.chargePeekAt < 1500;
            // 换了一种卡片：内容先淡下去再随形变淡入，避免文字在旧尺寸里一闪
            if (switched && s != IslandController.ST_NONE && cS.position > 0.4) cS.jumpTo(0.4);
            lastState = s;
            retargetAll();
            if (chargePeek && !expanded && whost.isScreenOn()) {
                expand();
                ui.removeCallbacks(autoCollapseRun);
                ui.postDelayed(autoCollapseRun, 3600);
            }
        }});
    }

    @Override public void onFrameSize(int w, int h) { }

    public void onScreenChanged() { retargetAll(); }

    // ================= 主题 =================

    private void resolveTheme() {
        theme = st.theme();
        switch (theme) {
            case SettingsStore.THEME_LIGHT:
                colText = 0xFF0B0B0F;
                colSub = 0xFF6E6E75;
                colTrack = 0x1F000000;
                colBtn = 0x0F000000;
                colBtnPressed = 0x1F000000;
                colHair = 0x1A000000;
                break;
            case SettingsStore.THEME_GLASS:
                colText = 0xFFFBFBFD;
                colSub = 0xFFB9B9C1;
                colTrack = 0x3DFFFFFF;
                colBtn = 0x30FFFFFF;
                colBtnPressed = 0x44FFFFFF;
                colHair = 0x2EFFFFFF;
                break;
            case SettingsStore.THEME_ART:
                colText = 0xFFFFFFFF;
                colSub = 0xCCFFFFFF;
                colTrack = 0x40FFFFFF;
                colBtn = 0x33FFFFFF;
                colBtnPressed = 0x4DFFFFFF;
                colHair = 0x33FFFFFF;
                break;
            default:
                colText = 0xFFF7F7F9;
                colSub = 0xFF9E9EA6;
                colTrack = 0x33FFFFFF;
                colBtn = 0x24FFFFFF;
                colBtnPressed = 0x3AFFFFFF;
                colHair = 0x16FFFFFF;
                break;
        }
        accentUi = 0xFF0A84FF;
    }

    /** 药丸底色（含渐变）。缓存 shader，按主题/主色/高度失效。 */
    private Bitmap coverBmp;
    private int coverBmpKey = -1;

    /** 深色用压暗版、浅色用去灰版；ambient=小胶囊用的模糊图 */
    private Bitmap coverBmpFor(boolean ambient) {
        int key = theme * 2 + (ambient ? 1 : 0);
        if (coverBmp != null && coverBmpKey == key) return coverBmp;
        int res;
        if (isLightTheme()) {
            // 浅色主题原先用的 ambient_light 已经洗成近白，再叠一层白蒙版就成了纯白块，
            // 这里改用保留色彩与笔触的模糊图，才和设置页预览里看到的一致。
            res = ambient ? R.drawable.cover_pill_light : R.drawable.base_cover_sq;
        } else {
            res = ambient ? R.drawable.cover_ambient : R.drawable.cover_bg_dark;
        }
        try {
            coverBmp = BitmapFactory.decodeResource(getResources(), res);
            coverBmpKey = key;
        } catch (Throwable t) {
            coverBmp = null;
        }
        return coverBmp;
    }

    /** 封面做底时，按钮与副标题需要更实的对比，否则糊在插画里 */
    private void tuneCoverContrast() {
        if (isLightTheme()) {
            colSub = 0xFF55555C;
            colBtn = 0x1C000000;
            colBtnPressed = 0x33000000;
        } else {
            colSub = 0xE8FFFFFF;
            colBtn = 0x3CFFFFFF;
            colBtnPressed = 0x55FFFFFF;
        }
    }

    /** 用内置封面铺底：裁切铺满 + 主题蒙版，让空岛也有画面感 */
    private void drawCoverBg(Canvas c, RectF r, float a, boolean expandedBg) {
        Bitmap bm = coverBmpFor(!expandedBg);
        if (bm == null) return;
        int save = c.save();
        c.clipPath(path);

        int bw = bm.getWidth(), bh = bm.getHeight();
        float sc = Math.max(r.width() / Math.max(1, bw), r.height() / Math.max(1, bh));
        int sw = Math.min(bw, Math.max(1, (int) (r.width() / sc)));
        int sh = Math.min(bh, Math.max(1, (int) (r.height() / sc)));
        int sx = (bw - sw) / 2;
        // 小胶囊取脸部附近（像一枚头像条），大卡片取上半身
        float anchor = expandedBg ? 0.14f : 0.26f;
        int sy = Math.max(0, Math.min(bh - sh, (int) ((bh - sh) * anchor)));

        dstRect.set(r);
        p.setShader(null);
        p.setFilterBitmap(true);
        p.setAlpha((int) (255 * a));
        c.drawBitmap(bm, new android.graphics.Rect(sx, sy, sx + sw, sy + sh), dstRect, p);
        p.setFilterBitmap(false);

        if (isLightTheme()) {
            // 浅色主题：只压一层薄薄的暖白，插画必须还看得见（80% 以上白会直接糊成白块）
            p.setShader(expandedBg
                    ? new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{0x14FFFFFF, 0x73FFFDFA}, null, Shader.TileMode.CLAMP)
                    : new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{0x1FFFFFFF, 0x66FFFDFA}, null, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    expandedBg ? new int[]{0x26000000, 0x8C05030A}
                            : new int[]{0x14000000, 0x7A05030A}, null, Shader.TileMode.CLAMP));
        }
        p.setAlpha((int) (255 * a));
        c.drawRect(dstRect, p);
        p.setShader(null);
        p.setAlpha(255);
        c.restoreToCount(save);
    }

    private void ensureBg(float hh) {
        int accent = ctl.accentColor;
        int key = (theme << 24) ^ (accent & 0xFFFFFF) ^ (ctl.state << 4);
        if (bgPaint.getShader() != null && key == bgKey && Math.abs(hh - bgKeyH) < 1f) return;
        bgKey = key;
        bgKeyH = hh;
        float top = pillTop, bottom = pillTop + Math.max(1f, hh);
        switch (theme) {
            case SettingsStore.THEME_LIGHT:
                bgPaint.setShader(null);
                bgPaint.setColor(0xFFFBFBFE);
                break;
            case SettingsStore.THEME_GLASS:
                bgPaint.setShader(new LinearGradient(0, top, 0, bottom,
                        new int[]{0xF024242C, 0xE015151A}, null, Shader.TileMode.CLAMP));
                break;
            case SettingsStore.THEME_ART:
                bgPaint.setShader(new LinearGradient(0, top, 0, bottom,
                        new int[]{mix(accent, 0xFF1C1C22, 0.52f), mix(accent, 0xFF060608, 0.86f)},
                        null, Shader.TileMode.CLAMP));
                break;
            default:
                bgPaint.setShader(new LinearGradient(0, top, 0, bottom,
                        new int[]{0xFF17171C, 0xFF060608}, null, Shader.TileMode.CLAMP));
                break;
        }
    }

    private static int mix(int a, int b, float t) {
        t = clamp01(t);
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    private static float clamp01(float v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    private boolean isLightTheme() { return theme == SettingsStore.THEME_LIGHT; }

    /** 音乐卡上的前景色：浅色主题用近黑，其余用白 */
    private int onMusic() { return isLightTheme() ? 0xFF15111A : 0xFFFFFFFF; }

    // ================= 文本 =================

    private float baselined(float centerY, float sp) {
        tx.setTextSize(dp(sp));
        Paint.FontMetrics fm = tx.getFontMetrics();
        return centerY - (fm.ascent + fm.descent) / 2f;
    }

    /** 填充：保留颜色自带透明度（轨道 0x33FFFFFF 这类不会被压成纯白） */
    private void setFill(int color, float a) {
        p.setColor(color);
        p.setAlpha((int) (Color.alpha(color) * clamp01(a)));
    }

    private void text(Canvas c, CharSequence s, float x, float centerY, float sp, int color,
                      boolean bold, Paint.Align align, float alpha, float maxW) {
        if (s == null) s = "";
        tx.setTextSize(dp(sp));
        tx.setTypeface(bold ? tfBold : tfNormal);
        tx.setColor(color);
        tx.setAlpha((int) (255 * clamp01(alpha)));
        tx.setTextAlign(align);
        CharSequence out = maxW > 0 ? TextUtils.ellipsize(s, tx, maxW, TextUtils.TruncateAt.END) : s;
        c.drawText(out.toString(), x, baselined(centerY, sp), tx);
    }

    private float widthOf(CharSequence s, float sp, boolean bold) {
        tx.setTextSize(dp(sp));
        tx.setTypeface(bold ? tfBold : tfNormal);
        return tx.measureText(s == null ? "" : s.toString());
    }

    /** 按文字实际宽度算出胶囊宽度，夹在 [minDp, maxDp] 之间（边距跟随用户的宽度缩放） */
    private float fitWidth(String label, float sp, float extraDp, float minDp, float maxDp) {
        float scale = st.widthScale();
        float need = dp(extraDp) * scale + widthOf(label, sp, true);
        return Math.max(dp(minDp) * scale, Math.min(dp(maxDp) * scale, need));
    }

    // ================= 绘制 =================

    @Override protected void onDraw(Canvas canvas) {
        resolveTheme();
        float a = clamp01((float) cS.position);
        float overall = clamp01((float) aS.position);
        if (overall <= 0.004f) return;
        pillCx = centerX();

        // 不再做挤压拉伸：宽度弹簧超调时会画出超过窗口的宽度而被窗口裁掉，
        // 这正是之前“抽一下”的来源。现在形变完全由宽高弹簧本身负责。
        float w = curW, h = curH;
        rect.set(pillCx - w / 2, pillTop, pillCx + w / 2, pillTop + h);
        tmp.set(rect);

        path.reset();
        path.addRoundRect(tmp, curR, curR, Path.Direction.CW);

        int s = ctl.state;
        if (expanded && s == IslandController.ST_NONE) s = IslandController.ST_QUICK;
        if (coverBgOn) tuneCoverContrast();

        // 空闲胶囊 / 快捷面板：可以换成「底层封面」，不再是纯色
        boolean coverBg = st.idleCover() && baseCover() != null
                && (s == IslandController.ST_NONE || (expanded && s == IslandController.ST_QUICK));
        coverBgOn = coverBg;
        if (coverBg) {
            drawCoverBg(canvas, tmp, overall, expanded);
        } else {
            ensureBg(h);
            bgPaint.setAlpha((int) (255 * overall));
            canvas.drawPath(path, bgPaint);
            bgPaint.setAlpha(255);
        }

        // 发丝描边：浅色主题靠它立住轮廓
        if (theme == SettingsStore.THEME_LIGHT || theme == SettingsStore.THEME_GLASS) {
            hairPaint.setStyle(Paint.Style.STROKE);
            hairPaint.setStrokeWidth(Math.max(1f, dp(0.8f)));
            hairPaint.setColor(colHair);
            hairPaint.setAlpha((int) (Color.alpha(colHair) * overall));
            canvas.drawPath(path, hairPaint);
        }
        if (a > 0.01f) {
            int save = canvas.save();
            canvas.clipPath(path);
            if (expanded) drawExpanded(canvas, s, a);
            else drawCollapsed(canvas, s, a);
            canvas.restoreToCount(save);
        }
    }

    // ---------- 收起态 ----------

    private void drawCollapsed(Canvas c, int s, float a) {
        float h = curH, top = pillTop, cy = top + h / 2f;
        float left = pillCx - curW / 2f, right = pillCx + curW / 2f;

        switch (s) {
            case IslandController.ST_MUSIC: {
                float artD = Math.min(h - dp(12), dp(30));
                float ax = left + dp(6);
                RectF artR = new RectF(ax, cy - artD / 2f, ax + artD, cy + artD / 2f);
                drawArt(c, artR, dp(9), a);

                float barsW = dp(26);
                float tLeft = artR.right + dp(9);
                float tRight = right - dp(8) - barsW - dp(6);
                float maxW = Math.max(dp(10), tRight - tLeft);
                text(c, ctl.trackTitle == null ? "正在播放" : ctl.trackTitle, tLeft, cy, 11.5f,
                        colText, true, Paint.Align.LEFT, a, maxW);

                float ex = right - dp(10);
                int n = 4;
                float bw = dp(2.4f), gap = dp(3.2f);
                double tt = frameClock / 1000.0;
                for (int i = 0; i < n; i++) {
                    float f = ctl.playing
                            ? (float) (0.45 + 0.55 * Math.abs(Math.sin(tt * 5.4 + i * 1.35)))
                            : 0.18f;
                    float bh = dp(4.5f) + dp(11) * f;
                    p.setColor(colText);
                    p.setAlpha((int) (215 * a));
                    float bx = ex - (n - i) * (bw + gap);
                    c.drawRoundRect(bx, cy - bh / 2f, bx + bw, cy + bh / 2f, bw / 2f, bw / 2f, p);
                }
                p.setAlpha(255);
                break;
            }
            case IslandController.ST_TIMER: {
                drawIconText(c, ICON_HOURGLASS, fmtTimer(), pillCx, cy, 13f, colText, colText, a);
                break;
            }
            case IslandController.ST_NOTIF: {
                float d = dp(20);
                float iw = d + dp(8);
                float sp = 12f;
                String title = ctl.notifTitle == null ? "新通知" : ctl.notifTitle.toString();
                float tw = widthOf(title, sp, true);
                float maxTw = (right - left) - iw - dp(14);
                if (tw > maxTw) tw = Math.max(dp(12), maxTw);
                float total = iw + tw;
                float x0 = pillCx - total / 2f;
                drawNotifIcon(c, x0 + d / 2f, cy, d, a);
                text(c, title, x0 + iw, cy, sp, colText, true, Paint.Align.LEFT, a, tw + dp(2));
                break;
            }
            case IslandController.ST_CHARGING: {
                int lvl = ctl.batteryLevel;
                String lbl = (ctl.fastCharge ? "快速充电" : "正在充电")
                        + (lvl >= 0 ? " " + lvl + "%" : "");
                drawIconText(c, ICON_BOLT, lbl, pillCx, cy, 12.5f, 0xFF32D74B, colText, a);
                break;
            }
            case IslandController.ST_VOLUME: {
                String lbl = ctl.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT ? "静音"
                        : ctl.ringerMode == android.media.AudioManager.RINGER_MODE_VIBRATE ? "振动" : "响铃";
                drawIconText(c, ICON_BELL, lbl, pillCx, cy, 12.5f, colText, colText, a);
                break;
            }
            case IslandController.ST_HEADSET: {
                drawIconText(c, ICON_HEADSET, "耳机已连接", pillCx, cy, 12f, 0xFF30D158, colText, a);
                break;
            }
            case IslandController.ST_FLASHLIGHT: {
                drawIconText(c, ICON_TORCH, ctl.torchOn ? "手电筒已开" : "手电筒已关",
                        pillCx, cy, 12f, ctl.torchOn ? 0xFFFFD60A : colSub, colText, a);
                break;
            }
            case IslandController.ST_TIMER_DONE: {
                drawIconText(c, ICON_CHECK, "计时结束", pillCx, cy, 12.5f, 0xFF30D158, colText, a);
                break;
            }
            default:
                break; // 闲置：空药丸
        }
    }

    /** 图标 + 文字整组居中 */
    private void drawIconText(Canvas c, int icon, String label, float cx, float cy,
                              float sp, int iconColor, int textColor, float a) {
        float iconW = dp(14);
        float gap = dp(7);
        float tw = widthOf(label, sp, true);
        float total = iconW + gap + tw;
        float x0 = cx - total / 2f;
        drawIcon(c, icon, x0 + iconW / 2f, cy, iconW * 0.82f, iconColor, a);
        text(c, label, x0 + iconW + gap, cy, sp, textColor, true, Paint.Align.LEFT, a, tw + dp(4));
    }

    // ---------- 通知图标 ----------

    private final RectF iconRect = new RectF();

    /**
     * 通知图标：优先用真实位图（通知大图 / 应用图标），
     * 只有在完全拿不到时才退回系统单色小图标——那玩意常常只有一个白色字形。
     */
    private void drawNotifIcon(Canvas c, float cx, float cy, float d, float a) {
        Bitmap bm = ctl.notifLargeIcon;
        if (bm != null && !bm.isRecycled() && bm.getWidth() > 0 && bm.getHeight() > 0) {
            float rad = d * 0.31f;
            iconRect.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f);
            // 透明底图标（图标本身留白多）后面垫一层主色，避免糊在岛上看不清
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(ctl.notifAccent);
            p.setAlpha((int) (255 * clamp01(a)));
            c.drawRoundRect(iconRect, rad, rad, p);
            drawBitmapCropped(c, bm, iconRect, rad, a);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(0.8f)));
            p.setColor(0x40FFFFFF);
            p.setAlpha((int) (0x40 * clamp01(a)));
            c.drawRoundRect(iconRect, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        // 兜底：主色圆 + 系统小图标
        p.setColor(ctl.notifAccent);
        p.setAlpha((int) (255 * clamp01(a)));
        c.drawCircle(cx, cy, d / 2f, p);
        if (ctl.notifIcon != null) {
            try {
                android.graphics.drawable.Drawable dw = ctl.notifIcon.loadDrawable(getContext());
                if (dw != null) {
                    float q = d * 0.33f;
                    dw.setBounds((int) (cx - q), (int) (cy - q), (int) (cx + q), (int) (cy + q));
                    dw.setAlpha((int) (255 * clamp01(a)));
                    dw.draw(c);
                }
            } catch (Throwable ignored) {}
        }
    }

    // ---------- 展开态 ----------

    private void drawExpanded(Canvas c, int s, float a) {
        btns.clear();
        accentUi = s == IslandController.ST_MUSIC ? ctl.accentColor
                : s == IslandController.ST_NOTIF ? (ctl.notifAccent | 0xFF000000)
                : 0xFF0A84FF;
        float left = pillCx - curW / 2f, top = pillTop, w = curW, h = curH;
        float pad = dp(18);

        switch (s) {
            case IslandController.ST_MUSIC: {
                drawMusicCard(c, left, top, w, h, a);
                break;
            }
            case IslandController.ST_TIMER: {
                text(c, "计时器", left + pad, top + dp(22), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);
                text(c, fmtTimer(), left + w / 2f, top + dp(88), 40f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);

                float py = top + dp(126);
                float f = 0f;
                if (ctl.timerTotalMs > 0) {
                    if (ctl.timerPaused) f = ctl.timerPausedRemainMs / (float) ctl.timerTotalMs;
                    else f = Math.max(0f, (ctl.timerEndAt - System.currentTimeMillis()) / (float) ctl.timerTotalMs);
                }
                setFill(colTrack, a);
                c.drawRoundRect(left + pad, py, left + w - pad, py + dp(5), dp(2.5f), dp(2.5f), p);
                p.setColor(accentUi);
                p.setAlpha((int) (255 * a));
                c.drawRoundRect(left + pad, py, left + pad + (w - 2 * pad) * Math.max(0f, Math.min(1f, f)),
                        py + dp(5), dp(2.5f), dp(2.5f), p);

                float by = top + dp(166);
                btns.add(mkBtn(left + pad, by - dp(15), dp(84), dp(30),
                        ctl.timerPaused ? "继续" : "暂停", 0,
                        new Runnable() { public void run() { IslandActions.timerToggle(); } }, false));
                btns.add(mkBtn(left + pad + dp(92), by - dp(15), dp(74), dp(30), "+1 分钟", 0,
                        new Runnable() { public void run() { IslandActions.timerAddMinute(); } }, false));
                btns.add(mkBtn(left + w - pad - dp(70), by - dp(15), dp(70), dp(30), "取消", 0,
                        new Runnable() { public void run() { IslandActions.timerCancel(); } }, true));
                drawBtnRow(c, a);
                break;
            }
            case IslandController.ST_NOTIF: {
                float iy = top + dp(24);
                float d = dp(26);
                drawNotifIcon(c, left + pad + d / 2f, iy, d, a);
                text(c, ctl.notifApp == null ? "通知" : ctl.notifApp, left + pad + d + dp(9), iy,
                        11f, colSub, false, Paint.Align.LEFT, a, w - 2 * pad - d - dp(12));

                text(c, ctl.notifTitle == null ? "" : ctl.notifTitle, left + pad, top + dp(58),
                        15f, colText, true, Paint.Align.LEFT, a, w - 2 * pad);

                TextPaint bp = new TextPaint(tx);
                bp.setColor(mix(colText, colSub, 0.35f));
                bp.setTextSize(dp(12.5f));
                bp.setTypeface(Typeface.DEFAULT);
                bp.setTextAlign(Paint.Align.LEFT);
                bp.setAlpha((int) (255 * a));
                int availW = (int) (w - 2 * pad);
                StaticLayout sl = new StaticLayout(ctl.notifText == null ? "" : ctl.notifText, bp,
                        availW, Layout.Alignment.ALIGN_NORMAL, 1.22f, 0f, false);
                c.save();
                c.translate(left + pad, top + dp(70));
                c.clipRect(0, 0, availW, (int) dp(31));
                sl.draw(c);
                c.restore();

                float by = top + h - dp(28);
                Notification.Action[] acts = ctl.notifActions;
                int n = acts == null ? 0 : Math.min(3, acts.length);
                if (n > 0) {
                    float bwid = (w - 2 * pad - dp(8) * (n - 1)) / Math.max(1, n);
                    for (int i = 0; i < n; i++) {
                        final Notification.Action act = acts[i];
                        String lbl = act.title == null ? "" : act.title.toString();
                        Btn bb = new Btn(lbl, 0, new Runnable() {
                            public void run() {
                                try { act.actionIntent.send(); } catch (Throwable ignored) {}
                                collapse();
                            }
                        }, i == n - 1, false);
                        bb.b.set(left + pad + i * (bwid + dp(8)), by - dp(15),
                                left + pad + i * (bwid + dp(8)) + bwid, by + dp(15));
                        btns.add(bb);
                    }
                } else {
                    btns.add(mkBtnAccent(left + pad, by - dp(15), w - 2 * pad, dp(30), "打开", 0,
                            new Runnable() {
                                public void run() {
                                    try { if (ctl.notifIntent != null) ctl.notifIntent.send(); } catch (Throwable ignored) {}
                                    collapse();
                                }
                            }));
                }
                drawBtnRow(c, a);
                break;
            }
            case IslandController.ST_CHARGING: {
                float cxm = left + w / 2f, cym = top + dp(80);
                float rr = dp(44);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(7));
                p.setStrokeCap(Paint.Cap.ROUND);
                setFill(colTrack, a);
                c.drawCircle(cxm, cym, rr, p);
                int lvl = Math.max(0, Math.min(100, ctl.batteryLevel));
                p.setColor(0xFF32D74B);
                p.setAlpha((int) (255 * a));
                c.drawArc(cxm - rr, cym - rr, cxm + rr, cym + rr, -90, 360f * lvl / 100f, false, p);
                p.setStyle(Paint.Style.FILL);
                p.setStrokeCap(Paint.Cap.BUTT);

                text(c, lvl + "%", cxm, cym, 24f, colText, true, Paint.Align.CENTER, a, rr * 2);
                text(c, ctl.fastCharge ? "快速充电中" : "正在充电", cxm, top + dp(152), 12f,
                        colSub, false, Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_VOLUME: {
                String m = ctl.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT ? "静音模式"
                        : ctl.ringerMode == android.media.AudioManager.RINGER_MODE_VIBRATE ? "振动模式" : "响铃模式";
                text(c, m, left + w / 2f, top + dp(34), 15f, colText, true, Paint.Align.CENTER, a, w - 2 * pad);
                float py = top + dp(62);
                setFill(colTrack, a);
                c.drawRoundRect(left + pad, py, left + w - pad, py + dp(6), dp(3), dp(3), p);
                float f = ctl.volumeMax > 0 ? ctl.volumeLevel / (float) ctl.volumeMax : 0;
                p.setColor(0xFFFFFFFF);
                p.setAlpha((int) (230 * a));
                c.drawRoundRect(left + pad, py, left + pad + (w - 2 * pad) * Math.max(0.02f, f),
                        py + dp(6), dp(3), dp(3), p);
                text(c, ctl.volumeLevel + " / " + ctl.volumeMax, left + w / 2f, top + dp(96),
                        11f, colSub, false, Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_HEADSET: {
                drawIcon(c, ICON_HEADSET, left + w / 2f, top + dp(52), dp(24), 0xFF30D158, a);
                text(c, "耳机已连接", left + w / 2f, top + dp(96), 15f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);
                text(c, "声音已切换到耳机", left + w / 2f, top + dp(118), 11.5f, colSub, false,
                        Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_FLASHLIGHT: {
                drawIcon(c, ICON_TORCH, left + w / 2f, top + dp(52), dp(24),
                        ctl.torchOn ? 0xFFFFD60A : colSub, a);
                text(c, ctl.torchOn ? "手电筒已开启" : "手电筒已关闭", left + w / 2f, top + dp(96),
                        15f, colText, true, Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_TIMER_DONE: {
                drawIcon(c, ICON_CHECK, left + w / 2f, top + dp(52), dp(24), 0xFF30D158, a);
                text(c, "计时结束", left + w / 2f, top + dp(96), 15f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_QUICK: {
                text(c, "快捷操作", left + pad, top + dp(20), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);

                float rowY = top + dp(52);
                float bwid = (w - 2 * pad - dp(10)) / 2f;
                btns.add(mkBtn(left + pad, rowY - dp(17), bwid, dp(34),
                        ctl.torchOn ? "关闭手电筒" : "打开手电筒", ICON_TORCH,
                        new Runnable() { public void run() { IslandActions.setTorch(!ctl.torchOn); } }, false));
                btns.add(mkBtn(left + pad + bwid + dp(10), rowY - dp(17), bwid, dp(34),
                        "勿扰模式", ICON_MOON,
                        new Runnable() { public void run() { IslandActions.toggleDnd(); } }, false));

                text(c, "开始计时", left + pad, top + dp(92), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);
                float tw2 = (w - 2 * pad - dp(10) * 2) / 3f;
                int[] mins = {1, 3, 5};
                for (int i = 0; i < 3; i++) {
                    final int m = mins[i];
                    btns.add(mkBtn(left + pad + i * (tw2 + dp(10)), top + dp(104), tw2, dp(32),
                            m + " 分钟", 0,
                            new Runnable() { public void run() { IslandActions.startTimer(m * 60); } }, false));
                }
                drawBtnRow(c, a);
                break;
            }
        }
    }

    // ================= 音乐卡（模糊封面 + 模糊歌词） =================

    private void drawMusicCard(Canvas c, float left, float top, float w, float h, float a) {
        float pad = dp(18);
        drawMusicBackdrop(c, left, top, w, h, a);

        // 顶部：收起箭头 + 应用名 + 律动条
        drawChevron(c, left + pad + dp(5), top + dp(27), dp(7f), colText, a * 0.7f);
        text(c, ctl.appLabel == null ? "正在播放" : ctl.appLabel, left + pad + dp(20), top + dp(27),
                9.5f, colText, false, Paint.Align.LEFT, a * 0.72f, w - 2 * pad - dp(56));
        if (ctl.playing) drawBars(c, left + w - pad - dp(6), top + dp(27), a);

        Btn close = mkBtn(left + pad - dp(6), top + dp(12), dp(64), dp(30), "", 0,
                new Runnable() { public void run() { collapse(); } }, false);
        close.style = 4;
        btns.add(close);

        // 封面
        float art = dp(86);
        RectF artR = new RectF(left + pad, top + dp(46), left + pad + art, top + dp(46) + art);
        drawArt(c, artR, dp(14), a);

        // 歌词（封面右侧，实时跟随播放位置连续滚动）
        float lx = artR.right + dp(14);
        float lw = left + w - pad - lx;
        drawLyrics(c, lx, top + dp(38), lw, dp(106), a);

        // 左下：歌名在上，作者在下（歌词不再占用这块）
        float ty = top + dp(158);
        text(c, ctl.trackTitle == null ? "未知曲目" : ctl.trackTitle, left + pad, ty, 16f,
                colText, true, Paint.Align.LEFT, a, w - 2 * pad);
        text(c, ctl.trackArtist == null ? "" : ctl.trackArtist, left + pad, ty + dp(21), 11f,
                colSub, false, Paint.Align.LEFT, a, w - 2 * pad);

        // 进度
        float py = top + dp(196);
        float pw = w - 2 * pad;
        seekBar.set(left + pad, py - dp(3), left + w - pad, py + dp(5));
        seekHit.set(left + pad - dp(8), py - dp(16), left + w - pad + dp(8), py + dp(11));

        float prog = 0f;
        if (ctl.songDuration > 0) {
            prog = seekDrag ? seekFrac
                    : Math.min(1f, Math.max(0f, ctl.estPosition() / (float) ctl.songDuration));
        }
        setFill(colTrack, a);
        c.drawRoundRect(left + pad, py, left + w - pad, py + dp(3), dp(1.5f), dp(1.5f), p);
        if (prog > 0.002f) {
            p.setColor(onMusic());
            p.setAlpha((int) (240 * a));
            c.drawRoundRect(left + pad, py, left + pad + pw * prog, py + dp(3),
                    dp(1.5f), dp(1.5f), p);
        }
        if (ctl.songDuration > 0) {
            float kx = left + pad + pw * prog;
            p.setColor(onMusic());
            p.setAlpha((int) (255 * a));
            c.drawCircle(kx, py + dp(1.5f), seekDrag ? dp(6) : dp(3.6f), p);
        }

        long shownPos = ctl.songDuration > 0
                ? (seekDrag ? (long) (seekFrac * ctl.songDuration) : ctl.estPosition()) : 0;
        text(c, fmtMs(shownPos), left + pad, py + dp(15), 8.5f, colSub, false,
                Paint.Align.LEFT, a, dp(60));
        if (ctl.songDuration > 0) {
            text(c, "-" + fmtMs(Math.max(0, ctl.songDuration - shownPos)), left + w - pad,
                    py + dp(15), 8.5f, colSub, false, Paint.Align.RIGHT, a, dp(70));
        }

        // 控制：上一首 / 白色圆形播放键 / 下一首
        float by = top + dp(232);
        float cx = left + w / 2f;
        Btn prev = mkBtn(cx - dp(96), by - dp(22), dp(46), dp(44), "", ICON_PREV,
                new Runnable() { public void run() { IslandActions.mediaPrev(); } }, false);
        prev.style = 4;
        btns.add(prev);
        Btn play = mkBtn(cx - dp(24), by - dp(24), dp(48), dp(48), "",
                ctl.playing ? ICON_PAUSE : ICON_PLAY,
                new Runnable() { public void run() { IslandActions.mediaToggle(); } }, false);
        play.style = 3;
        btns.add(play);
        Btn next = mkBtn(cx + dp(50), by - dp(22), dp(46), dp(44), "", ICON_NEXT,
                new Runnable() { public void run() { IslandActions.mediaNext(); } }, false);
        next.style = 4;
        btns.add(next);
        drawBtnRow(c, a);
    }

    /** 卡片底：封面高斯模糊 + 主题化蒙版（浅色主题压白，深色主题压暗） */
    private void drawMusicBackdrop(Canvas c, float left, float top, float w, float h, float a) {
        dstRect.set(left, top, left + w, top + h);
        Bitmap art = ctl.albumArt != null ? ctl.albumArt : baseCover();
        if (art != null) {
            Bitmap sm = thumbnail(art);
            if (sm != null) {
                p.setShader(null);
                p.setAlpha((int) (255 * a));
                p.setFilterBitmap(true);
                p.setColorFilter(satFilter());
                c.drawBitmap(sm, null, dstRect, p);
                p.setColorFilter(null);
                p.setFilterBitmap(false);
            }
        } else {
            int accent = ctl.accentColor;
            p.setShader(new LinearGradient(left, top, left + w, top + h,
                    new int[]{mix(accent, 0xFFFFFFFF, 0.22f), mix(accent, 0xFF120F14, 0.62f)},
                    null, Shader.TileMode.CLAMP));
            p.setAlpha((int) (255 * a));
            c.drawRect(dstRect, p);
            p.setShader(null);
        }

        // 一点主色薄雾，让整块更「有颜色」，而不是灰
        p.setShader(null);
        p.setColor((ctl.accentColor & 0xFFFFFF) | 0x30000000);
        p.setAlpha((int) (0x30 * a));
        c.drawRect(dstRect, p);

        if (theme == SettingsStore.THEME_LIGHT) {
            p.setShader(new LinearGradient(0, top, 0, top + h,
                    new int[]{0x8CFFFFFF, 0xB4FFFDFA, 0xE0FFFFFF}, null, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new LinearGradient(0, top, 0, top + h,
                    new int[]{0x26000000, 0x480A060F, 0x990A060F}, null, Shader.TileMode.CLAMP));
        }
        p.setAlpha((int) (255 * a));
        c.drawRect(dstRect, p);
        p.setShader(null);
        p.setAlpha(255);
    }

    private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private android.graphics.ColorFilter satFilter;

    /** 提饱和 + 压亮度：让模糊背景有「杂志级」的色彩，而不是一片灰 */
    private android.graphics.ColorFilter satFilter() {
        if (satFilter != null) return satFilter;
        try {
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(2.1f);
            android.graphics.ColorMatrix dim = new android.graphics.ColorMatrix(new float[]{
                    0.58f, 0, 0, 0, 10,
                    0, 0.58f, 0, 0, 10,
                    0, 0, 0.58f, 0, 12,
                    0, 0, 0, 1, 0});
            cm.postConcat(dim);
            satFilter = new android.graphics.ColorMatrixColorFilter(cm);
        } catch (Throwable t) {
            satFilter = null;
        }
        return satFilter;
    }

    /** 缩略图：降采样后再做盒式模糊，画的时候线性拉伸 → 廉价高斯 */
    private Bitmap thumbnail(Bitmap art) {
        int key = System.identityHashCode(art);
        if (bgBlur != null && key == bgBlurKey) return bgBlur;
        try {
            int tw = 28;
            int th = Math.max(16, Math.round(tw * art.getHeight() / (float) Math.max(1, art.getWidth())));
            Bitmap small = Bitmap.createScaledBitmap(art, tw, th, true);
            bgBlur = Blur.boxBlur(small, 2, 3);
            bgBlurKey = key;
            return bgBlur;
        } catch (Throwable t) {
            return art;
        }
    }

    /**
     * 封面右侧的歌词窗：整列跟着播放位置连续上移（不是一句一句硬跳）。
     * 越靠近中心越清晰、越亮；离开中心的句子渐糊渐淡，窗口上下边缘再过一层淡出。
     */
    private void drawLyrics(Canvas c, float x, float yTop, float width, float height, float a) {
        String[] ls = Lyrics.lines;
        float centerY = yTop + height / 2f;
        if (ls == null || ls.length == 0) {
            drawLyricPlaceholder(c, x, centerY, width, a);
            return;
        }

        long pos = ctl.estPosition();
        float[] sc = lyricScroll(pos);
        int idx = (int) sc[0];
        float e = sc[1];

        float lineH = dp(22);
        float textW = width + dp(6);

        int save = c.save();
        c.clipRect(x - dp(2), yTop, x + width + dp(6), yTop + height);
        int first = Math.max(0, idx - 2);
        int last = Math.min(ls.length - 1, idx + 3);
        for (int i = first; i <= last; i++) {
            String line = ls[i];
            if (line == null || line.isEmpty()) continue;
            float d = i - idx - e;                 // 相对窗口中心的距离（以行为单位）
            float y = centerY + d * lineH;
            if (y < yTop - lineH || y > yTop + height + lineH) continue;

            float ad = Math.abs(d);
            float al = a * (1f - 0.30f * Math.min(2f, ad));              // 越远越淡
            al *= clamp01((y - yTop) / dp(13));                          // 顶边淡出
            al *= clamp01((yTop + height - y) / dp(13));                 // 底边淡出
            if (al <= 0.02f) continue;

            // 清晰 → 模糊 的交叉淡入：跨句时不会突然“变糊”
            float k = clamp01((ad - 1.02f) / 0.38f);
            if (k < 0.995f) {
                text(c, line, x, y, 13f, colText, false, Paint.Align.LEFT, al * (1f - k), textW);
            }
            if (k > 0.005f) {
                drawBlurLine(c, line, x, y, 13f, colText, al * k, textW);
            }
        }
        c.restoreToCount(save);
    }

    /**
     * 当前句索引 + 已上滑的行数（0 = 停在正中）。
     * 平时保持在正中，只在距下一句不足 0.42 秒时用缓动滑上去，
     * 换句那一刻 e 从 1 接上 0，整列位移连续、不会跳。
     */
    float[] lyricScroll(long pos) {
        int idx = Lyrics.indexAtExact(pos);
        if (idx < 0) idx = 0;
        float e = 0f;
        long[] tm = Lyrics.times;
        if (tm != null && idx + 1 < tm.length) {
            long t0 = tm[idx], t1 = tm[idx + 1];
            long dur = Math.min(420L, Math.max(120L, (t1 - t0) / 2));
            long left = t1 - pos;
            if (left < dur) {
                e = clamp01(1f - Math.max(0L, left) / (float) dur);
                e = e * e * (3f - 2f * e);
            }
        }
        return new float[]{idx, e};
    }

    /** 没有歌词时的静默占位：匹配中用呼吸圆点，确认没有才写字（避免切歌时闪一行「加载」） */
    private void drawLyricPlaceholder(Canvas c, float x, float cy, float width, float a) {
        boolean loading = Lyrics.status == 1;
        if (loading) {
            double t = frameClock / 1000.0;
            for (int i = 0; i < 3; i++) {
                float ph = (float) (0.5 + 0.5 * Math.sin(t * 3.4 - i * 0.8));
                p.setShader(null);
                p.setColor(colText);
                p.setAlpha((int) (255 * a * (0.18f + 0.42f * ph)));
                float dx = x + dp(3) + i * dp(7);
                c.drawCircle(dx, cy, dp(2.1f), p);
            }
            p.setAlpha(255);
        } else {
            int col = isLightTheme() ? 0x73000000 : 0x73FFFFFF;
            text(c, "暂无歌词", x, cy, 11f, col, false, Paint.Align.LEFT, a * 0.95f, width);
        }
    }

    /** 一行「高斯模糊」的歌词：0.7 倍尺寸绘制 + 盒式模糊，再放大 —— 比整句降采样清楚得多 */
    private void drawBlurLine(Canvas c, String s, float x, float cy, float sp, int color,
                              float alpha, float maxW) {
        if (s == null || s.isEmpty() || alpha <= 0.02f) return;
        Bitmap bm = blurLineBitmap(s, sp, color, maxW);
        if (bm == null) return;
        float sc = BLUR_SCALE;
        float dw = bm.getWidth() / sc;
        float dh = bm.getHeight() / sc;
        float ox = BLUR_PAD / sc;   // 位图左边缘到文字原点的距离
        dstRect.set(x - ox, cy - dh / 2f, x - ox + dw, cy + dh / 2f);
        p.setShader(null);
        p.setFilterBitmap(true);
        p.setAlpha((int) (255 * clamp01(alpha)));
        c.drawBitmap(bm, null, dstRect, p);
        p.setFilterBitmap(false);
        p.setAlpha(255);
    }

    private static final float BLUR_SCALE = 1.0f;
    private static final int BLUR_PAD = 10;

    private Bitmap blurLineBitmap(String s, float sp, int color, float maxW) {
        String key = sp + "|" + color + "|" + ((int) maxW) + "|" + s;
        Bitmap cached = lineCache.get(key);
        if (cached != null) return cached;
        try {
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(tfNormal);
            tp.setTextSize(dp(sp) * BLUR_SCALE);
            tp.setColor(color);
            String txt = TextUtils.ellipsize(s, tp, dp(maxW) * BLUR_SCALE,
                    TextUtils.TruncateAt.END).toString();
            float tw = tp.measureText(txt);
            Paint.FontMetrics fm = tp.getFontMetrics();
            int padPx = BLUR_PAD;
            int bw = Math.max(4, (int) Math.ceil(tw) + padPx * 2);
            int bh = Math.max(4, (int) Math.ceil(fm.descent - fm.ascent) + padPx * 2);
            Bitmap raw = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas cc = new Canvas(raw);
            cc.drawText(txt, padPx, padPx - fm.ascent, tp);
            Bitmap out = Blur.boxBlur(raw, 1, 1);
            lineCache.put(key, out);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 小律动条 */
    private void drawBars(Canvas c, float right, float cy, float a) {
        double t = frameClock / 1000.0;
        for (int i = 0; i < 3; i++) {
            float f = (float) (0.35 + 0.65 * Math.abs(Math.sin(t * 5.2 + i * 1.1)));
            float bh = dp(3) + dp(9) * f;
            p.setColor(colText);
            p.setAlpha((int) (190 * a));
            float bx = right - (2 - i) * dp(5);
            c.drawRoundRect(bx - dp(1.2f), cy - bh / 2f, bx + dp(1.2f), cy + bh / 2f, dp(1.2f), dp(1.2f), p);
        }
        p.setAlpha(255);
    }

    private void drawChevron(Canvas c, float cx, float cy, float size, int color, float a) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(dp(1.6f), dp(1.6f)));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        p.setAlpha((int) (255 * clamp01(a)));
        Path pp = new Path();
        pp.moveTo(cx - size, cy - size * 0.45f);
        pp.lineTo(cx, cy + size * 0.5f);
        pp.lineTo(cx + size, cy - size * 0.45f);
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setAlpha(255);
    }

    private Btn mkBtnAccent(float l, float t, float w, float h, String label, int icon, Runnable act) {
        Btn b = new Btn(label, icon, act, true, false);
        b.b.set(l, t, l + w, t + h);
        return b;
    }

    private Btn mkBtn(float l, float t, float w, float h, String label, int icon, Runnable act, boolean danger) {
        Btn b = new Btn(label, icon, act, false, danger);
        b.b.set(l, t, l + w, t + h);
        return b;
    }

    private void drawBtnRow(Canvas c, float a) {
        for (int i = 0; i < btns.size(); i++) {
            Btn b = btns.get(i);
            boolean pressed = i == pressedIdx;
            float rad = b.b.height() / 2f;

            int fill;
            switch (b.style) {
                case 1: fill = accentUi; break;
                case 2: fill = 0x33FF453A; break;
                case 3: fill = onMusic(); break;
                case 4: fill = pressed ? 0x22FFFFFF : 0; break;
                default: fill = pressed ? colBtnPressed : colBtn; break;
            }
            if (fill != 0) {
                setFill(fill, a);
                c.drawRoundRect(b.b, rad, rad, p);
                if (coverBgOn && b.style == 0) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, dp(0.7f)));
                    p.setColor(isLightTheme() ? 0x22000000 : 0x2EFFFFFF);
                    p.setAlpha((int) (255 * a));
                    c.drawRoundRect(b.b, rad, rad, p);
                    p.setStyle(Paint.Style.FILL);
                }
            }

            int textColor = b.style == 3 ? (isLightTheme() ? 0xFFFFFFFF : 0xFF111114)
                    : b.style == 1 ? Color.WHITE
                    : b.style == 2 ? colDanger : colText;

            boolean iconOnly = b.label == null || b.label.isEmpty();
            if (iconOnly && b.icon != 0) {
                float size = b.style == 3 ? dp(18) : dp(17);
                drawIcon(c, b.icon, b.b.centerX(), b.b.centerY(), size, textColor, a);
                continue;
            }

            if (b.icon != 0) {
                float iconCx = b.b.left + dp(19);
                drawIcon(c, b.icon, iconCx, b.b.centerY(), dp(12.5f), textColor, a);
                text(c, b.label, (iconCx + b.b.right) / 2f, b.b.centerY(), 12.5f, textColor,
                        true, Paint.Align.CENTER, a, b.b.width() - dp(34));
            } else {
                text(c, b.label, b.b.centerX(), b.b.centerY(), 12.5f, textColor, true,
                        Paint.Align.CENTER, a, b.b.width() - dp(12));
            }
        }
    }

    // ================= 封面 =================

    /** 应用内置的「底层封面」：播放器不给图时用它兜底，而不是一块死板渐变 */
    private Bitmap baseCover() {
        if (!baseArtTried) {
            baseArtTried = true;
            try {
                baseArt = BitmapFactory.decodeResource(getResources(), R.drawable.base_cover_sq);
            } catch (Throwable ignored) {}
        }
        return baseArt;
    }

    private void drawArt(Canvas c, RectF r, float rad, float a) {
        Bitmap bm = ctl.albumArt != null ? ctl.albumArt : baseCover();
        if (bm == null) {
            // 用主题色生成柔和渐变占位，而不是死黑
            int accent = ctl.accentColor;
            if (artGrad == null || artGradColor != accent
                    || Math.abs(artGradW - r.width()) > 1 || Math.abs(artGradH - r.height()) > 1) {
                artGrad = new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{mix(accent, 0xFFFFFFFF, 0.12f), mix(accent, 0xFF000000, 0.45f)},
                        null, Shader.TileMode.CLAMP);
                artGradColor = accent;
                artGradW = (int) r.width();
                artGradH = (int) r.height();
            }
            p.setShader(artGrad);
            p.setAlpha((int) (255 * a));
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            drawNoteIcon(c, r.centerX(), r.centerY(), r.width() * 0.26f, 0xCCFFFFFF, a);
            return;
        }
        p.setColor(mix(ctl.accentColor, 0xFF000000, 0.3f));
        p.setAlpha((int) (255 * a));
        c.drawRoundRect(r, rad, rad, p);
        drawBitmapCropped(c, bm, r, rad, a);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(0.8f)));
        p.setColor(0x22FFFFFF);
        p.setAlpha((int) (0x22 * a));
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }

    private final android.graphics.Rect srcRect = new android.graphics.Rect();

    /** 居中裁切绘制：用 src/dst 矩形，避免 canvas 变换与裁剪互相干扰 */
    private void drawBitmapCropped(Canvas c, Bitmap bm, RectF r, float rad, float a) {
        int bw = bm.getWidth(), bh = bm.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float sc = Math.max(r.width() / bw, r.height() / bh);
        int sw = Math.min(bw, Math.max(1, (int) (r.width() / sc)));
        int sh = Math.min(bh, Math.max(1, (int) (r.height() / sc)));
        int sx = (bw - sw) / 2, sy = (bh - sh) / 2;
        srcRect.set(sx, sy, sx + sw, sy + sh);

        int save = c.save();
        path2.reset();
        path2.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.clipPath(path2);
        p.setAlpha((int) (255 * a));
        c.drawBitmap(bm, srcRect, r, p);
        c.restoreToCount(save);
        p.setAlpha(255);
    }

    // ================= 图标 =================

    private void drawIcon(Canvas c, int icon, float x, float y, float size, int color, float a) {
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
        switch (icon) {
            case ICON_PLAY: drawPlayIcon(c, x, y, size, color, a); break;
            case ICON_PAUSE: drawPauseIcon(c, x, y, size, color, a); break;
            case ICON_PREV: drawSkipIcon(c, x, y, size, color, a, true); break;
            case ICON_NEXT: drawSkipIcon(c, x, y, size, color, a, false); break;
            case ICON_TORCH: drawTorch(c, x, y, size * 0.62f, color, a); break;
            case ICON_MOON: drawMoon(c, x, y, size * 0.6f, color, a); break;
            case ICON_BOLT: drawBolt(c, x, y, size * 0.52f, color, a); break;
            case ICON_HOURGLASS: drawHourglass(c, x, y, size * 0.5f, color, a); break;
            case ICON_HEADSET: drawHeadset(c, x, y, size * 0.5f, color, a); break;
            case ICON_BELL: drawBell(c, x, y, size * 0.5f, color, a); break;
            case ICON_CHECK: drawCheck(c, x, y, size * 0.5f, color, a); break;
        }
    }

    private static final int ICON_BOLT = 7, ICON_HOURGLASS = 8, ICON_HEADSET = 9,
            ICON_BELL = 10, ICON_CHECK = 11;

    private void drawPlayIcon(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.moveTo(x - s * 0.34f, y - s * 0.55f);
        pp.lineTo(x + s * 0.52f, y);
        pp.lineTo(x - s * 0.34f, y + s * 0.55f);
        pp.close();
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawPath(pp, p);
    }

    private void drawPauseIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        float bw = s * 0.19f, bh = s * 0.98f;
        c.drawRoundRect(x - s * 0.30f - bw / 2, y - bh / 2, x - s * 0.30f + bw / 2, y + bh / 2, bw / 2, bw / 2, p);
        c.drawRoundRect(x + s * 0.30f - bw / 2, y - bh / 2, x + s * 0.30f + bw / 2, y + bh / 2, bw / 2, bw / 2, p);
    }

    private void drawSkipIcon(Canvas c, float x, float y, float s, int color, float a, boolean prev) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        float d = prev ? -1 : 1;
        Path pp = new Path();
        pp.moveTo(x - d * s * 0.42f, y - s * 0.46f);
        pp.lineTo(x + d * s * 0.38f, y);
        pp.lineTo(x - d * s * 0.42f, y + s * 0.46f);
        pp.close();
        c.drawPath(pp, p);
        c.drawRoundRect(x + d * s * 0.46f - s * 0.07f, y - s * 0.46f,
                x + d * s * 0.46f + s * 0.07f, y + s * 0.46f, s * 0.07f, s * 0.07f, p);
    }

    private void drawBolt(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.moveTo(x + s * 0.2f, y - s);
        pp.lineTo(x - s * 0.55f, y + s * 0.15f);
        pp.lineTo(x - s * 0.05f, y + s * 0.15f);
        pp.lineTo(x - s * 0.2f, y + s);
        pp.lineTo(x + s * 0.55f, y - s * 0.2f);
        pp.lineTo(x + s * 0.05f, y - s * 0.2f);
        pp.close();
        p.setColor(color); p.setAlpha((int) (255 * clamp01(a)));
        c.drawPath(pp, p);
    }

    private void drawHourglass(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.moveTo(x - s * 0.6f, y - s);
        pp.lineTo(x + s * 0.6f, y - s);
        pp.lineTo(x + s * 0.08f, y);
        pp.lineTo(x + s * 0.6f, y + s);
        pp.lineTo(x - s * 0.6f, y + s);
        pp.lineTo(x - s * 0.08f, y);
        pp.close();
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawPath(pp, p);
    }

    private void drawHeadset(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(s * 0.26f);
        c.drawArc(x - s * 0.72f, y - s * 0.5f, x + s * 0.72f, y + s * 0.9f, 180, 180, false, p);
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(x - s * 0.82f, y - s * 0.02f, x - s * 0.46f, y + s * 0.72f, s * 0.14f, s * 0.14f, p);
        c.drawRoundRect(x + s * 0.46f, y - s * 0.02f, x + s * 0.82f, y + s * 0.72f, s * 0.14f, s * 0.14f, p);
    }

    private void drawBell(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.moveTo(x - s * 0.7f, y + s * 0.5f);
        pp.quadTo(x - s * 0.6f, y - s * 0.9f, x, y - s * 0.9f);
        pp.quadTo(x + s * 0.6f, y - s * 0.9f, x + s * 0.7f, y + s * 0.5f);
        pp.close();
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawPath(pp, p);
        c.drawCircle(x, y + s * 0.74f, s * 0.15f, p);
    }

    private void drawTorch(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        Path pp = new Path();
        pp.moveTo(x - s * 0.52f, y - s);
        pp.lineTo(x + s * 0.52f, y - s);
        pp.lineTo(x + s * 0.22f, y - s * 0.25f);
        pp.lineTo(x + s * 0.22f, y + s);
        pp.lineTo(x - s * 0.22f, y + s);
        pp.lineTo(x - s * 0.22f, y - s * 0.25f);
        pp.close();
        c.drawPath(pp, p);
    }

    private void drawMoon(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.addCircle(x, y, s, Path.Direction.CW);
        Path hole = new Path();
        hole.addCircle(x + s * 0.52f, y - s * 0.42f, s * 0.86f, Path.Direction.CW);
        pp.op(hole, Path.Op.DIFFERENCE);
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawPath(pp, p);
    }

    private void drawCheck(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawCircle(x, y, s, p);
        p.setColor(0xFF06210C);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, s * 0.2f));
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - s * 0.42f, y, x - s * 0.08f, y + s * 0.34f, p);
        c.drawLine(x - s * 0.08f, y + s * 0.34f, x + s * 0.46f, y - s * 0.32f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawNoteIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color);
        p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x - s * 0.34f, y + s * 0.46f, s * 0.3f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.17f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - s * 0.06f, y + s * 0.46f, x - s * 0.06f, y - s * 0.56f, p);
        c.drawLine(x - s * 0.06f, y - s * 0.56f, x + s * 0.56f, y - s * 0.8f, p);
        c.drawLine(x + s * 0.56f, y - s * 0.8f, x + s * 0.56f, y + s * 0.14f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x + s * 0.56f, y + s * 0.3f, s * 0.28f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    // ================= 手势 =================

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
            if (expanded) collapse();
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = x;
                downY = y;
                longPressFired = false;
                shadeFired = false;
                pressedIdx = -1;
                if (expanded && ctl.state == IslandController.ST_MUSIC
                        && ctl.songDuration > 0 && seekHit.contains(x, y) && seekHit.width() > 0) {
                    seekDrag = true;
                    seekFrac = clamp01((x - seekBar.left) / Math.max(1f, seekBar.width()));
                    startLoop();
                    invalidate();
                    ui.removeCallbacks(autoCollapseRun);
                    return true;
                }
                if (expanded) {
                    pressedIdx = hitBtn(x, y);
                    invalidate();
                }
                ui.removeCallbacks(autoCollapseRun);
                ui.postDelayed(longPressRun, 460);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (seekDrag) {
                    seekFrac = clamp01((x - seekBar.left) / Math.max(1f, seekBar.width()));
                    invalidate();
                    return true;
                }
                if (Math.abs(x - downX) > dp(14) || Math.abs(y - downY) > dp(14)) ui.removeCallbacks(longPressRun);
                // 常驻空闲时手势层正好盖住挖孔这一块：下拉要还给系统，否则通知栏拉不下来
                if (!expanded && ctl.state == IslandController.ST_NONE && !shadeFired
                        && y - downY > dp(10) && Math.abs(x - downX) < dp(40)) {
                    shadeFired = true;
                    whost.openNotificationShade();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                ui.removeCallbacks(longPressRun);
                if (seekDrag) {
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        IslandActions.mediaSeek((long) (seekFrac * ctl.songDuration));
                    }
                    seekDrag = false;
                    scheduleAutoCollapse();
                    invalidate();
                    return true;
                }
                if (expanded) {
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        int idx = hitBtn(x, y);
                        if (idx >= 0) {
                            btns.get(idx).act.run();
                        } else if (ctl.state == IslandController.ST_NOTIF) {
                            try { if (ctl.notifIntent != null) ctl.notifIntent.send(); } catch (Throwable ignored) {}
                            collapse();
                        } else if (!inCard(x, y)) {
                            collapse();
                        }
                    }
                    pressedIdx = -1;
                    invalidate();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP && !longPressFired && !shadeFired) {
                    if (ctl.state == IslandController.ST_NONE) openQuick();
                    else expand();
                }
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }

    private int hitBtn(float x, float y) {
        for (int i = 0; i < btns.size(); i++) {
            if (btns.get(i).b.contains(x, y)) return i;
        }
        return -1;
    }

    private boolean inCard(float x, float y) {
        return x >= pillCx - curW / 2 && x <= pillCx + curW / 2
                && y >= pillTop && y <= pillTop + curH;
    }

    private void scheduleAutoCollapse() {
        ui.removeCallbacks(autoCollapseRun);
        ui.postDelayed(autoCollapseRun, 9000);
    }

    // ================= 对外 =================

    public void expand() {
        if (ctl.state == IslandController.ST_NONE) ctl.setState(IslandController.ST_QUICK, 0);
        expanded = true;
        retargetAll();
        scheduleAutoCollapse();
        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    public void collapse() {
        expanded = false;
        pressedIdx = -1;
        seekDrag = false;
        ui.removeCallbacks(autoCollapseRun);
        int s = ctl.state;
        if (s == IslandController.ST_CHARGING) {
            // 有音乐时充电卡只是“盖一下”，收起后回音乐岛；没音乐就保持常驻小胶囊
            if (IslandActions.baseState() == IslandController.ST_MUSIC) IslandActions.restoreBase();
        } else if (s != IslandController.ST_MUSIC && s != IslandController.ST_TIMER) {
            IslandActions.restoreBase();
        }
        retargetAll();
        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    public void openQuick() {
        expanded = true;
        ctl.setState(IslandController.ST_QUICK, 0);
        retargetAll();
        scheduleAutoCollapse();
    }

    public void notifyPeek() {
        ui.post(new Runnable() { @Override public void run() {
            if (!expanded) {
                hS.kick(dp(2.5f));
                scheduleAutoCollapse();
            }
        }});
    }

    private String fmtTimer() {
        long remain;
        if (ctl.timerPaused) remain = Math.max(0, ctl.timerPausedRemainMs);
        else if (ctl.timerEndAt == 0) remain = 0;
        else remain = Math.max(0, ctl.timerEndAt - System.currentTimeMillis());
        long s = remain / 1000;
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    private String fmtMs(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    @Override protected void onSizeChanged(int w, int hh, int ow, int oh) {
        super.onSizeChanged(w, hh, ow, oh);
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(new Runnable() { @Override public void run() { retargetAll(); } });
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopLoop();
        ui.removeCallbacks(staticRefresh);
        ui.removeCallbacks(longPressRun);
        ui.removeCallbacks(autoCollapseRun);
    }

    // ---- 离屏截图 / 自动化测试 ----
    void debugRetarget() { retargetAll(); }

    void debugStep(double dt) { tick(dt); }

    float debugPillCx() { return pillCx; }

    float debugCurW() { return curW; }

    float debugTargetW() { return (float) wS.target; }

    float debugAlpha() { return (float) aS.position; }

    boolean debugExpanded() { return expanded; }

    boolean debugSettled() { return wS.isSettled() && hS.isSettled() && rS.isSettled(); }

    void debugSettle() {
        wS.jumpTo(wS.target); hS.jumpTo(hS.target); rS.jumpTo(rS.target);
        aS.jumpTo(aS.target); cS.jumpTo(cS.target); eS.jumpTo(eS.target);
        curW = (float) wS.position;
        curH = (float) hS.position;
        curR = (float) rS.position;
        pillCx = centerX();
        pillTop = whost.getCutoutTop() + dp(st.offsetY()) + (whost.hasCutout() ? 0 : dp(1));
        invalidate();
    }
}
