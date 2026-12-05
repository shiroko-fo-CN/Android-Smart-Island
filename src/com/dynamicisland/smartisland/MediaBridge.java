package com.dynamicisland.smartisland;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.List;
import java.util.Locale;

/**
 * 媒体桥：把系统的 MediaSession（QQ音乐/网易云/B站/本地播放器…）接到灵动岛。
 *
 * 关键点：
 *  1. 以通知监听器组件身份调用 MediaSessionManager.getActiveSessions()，这是安卓上
 *     第三方应用拿到其它播放器媒体信息的唯一正规途径；
 *  2. 监听 active sessions 变化（播放器启动/切歌/退出都会触发），并定时兜底重扫；
 *  3. 同时监听 MediaController 回调，封面/标题/进度实时同步；
 *  4. 对不暴露 MediaSession 的播放器，退化为解析媒体通知（标题/大图/按钮 PendingIntent），
 *     保证“一定能看到音乐岛、一定能控制”。
 */
public class MediaBridge {

    private static final String TAG = "SmartIslandMedia";

    private static Context app;
    private static Handler h;
    private static MediaSessionManager msm;
    private static ComponentName cn;
    private static boolean listening = false;

    private static MediaController cur = null;
    /** 连续多少次扫描没有活跃会话 */
    private static int missCount = 0;
    private static SettingsStore prefs;

    // 通知兜底
    private static PendingIntent fbPrev, fbToggle, fbNext;
    private static boolean fbPlaying = false;

    private static final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { read(cur); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { read(cur); }
        @Override public void onSessionDestroyed() { scan(); }
    };

    private static final Runnable rescanRun = new Runnable() {
        @Override public void run() {
            if (cur == null) scan();
            h.postDelayed(this, 12000);
        }
    };

    // ================= 生命周期 =================

    public static void attach(Context c) {
        if (h == null) {
            app = c.getApplicationContext();
            h = new Handler(Looper.getMainLooper());
        }
        if (msm == null) {
            msm = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
        }
        if (cn == null) {
            cn = new ComponentName(app, IslandNotificationListener.class);
        }
        if (prefs == null) {
            prefs = new SettingsStore(app);
        }
        if (!listening && msm != null) {
            try {
                msm.addOnActiveSessionsChangedListener(
                        new MediaSessionManager.OnActiveSessionsChangedListener() {
                            @Override public void onActiveSessionsChanged(List<MediaController> controllers) {
                                apply(controllers);
                            }
                        }, cn, h);
                listening = true;
            } catch (Throwable t) {
                // 尚未授予通知使用权：等 onListenerConnected 再次调用
                Log.w(TAG, "addActiveSessionsListener failed: " + t.getClass().getSimpleName());
            }
        }
        scan();
        h.removeCallbacks(rescanRun);
        h.postDelayed(rescanRun, 12000);
    }

    public static void scan() {
        if (msm == null || cn == null) return;
        try {
            apply(msm.getActiveSessions(cn));
        } catch (Throwable t) {
            Log.w(TAG, "getActiveSessions failed: " + t.getClass().getSimpleName());
        }
    }

    private static void apply(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            for (MediaController mc : list) {
                try {
                    if (mc.getPackageName().equals(app.getPackageName())) continue;
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) { best = mc; break; }
                    if (best == null) best = mc;
                } catch (Throwable ignored) {}
            }
        }
        if (best != cur) {
            if (cur != null) {
                try { cur.unregisterCallback(cb); } catch (Throwable ignored) {}
            }
            cur = best;
            if (cur != null) {
                try { cur.registerCallback(cb, h); } catch (Throwable ignored) {}
            }
        }
        IslandActions.mediaCtl = best;
        if (best == null) {
            // 单次扫描拿不到会话不代表音乐停了（锁屏、播放器切后台都可能短暂读不到），
            // 连续两次都空才真正清场，避免音乐岛和歌词被误清。
            missCount++;
            if (!fbPlaying && missCount >= 2) clearMedia();
            return;
        }
        missCount = 0;
        fbPrev = fbToggle = fbNext = null;
        read(best);
    }

    // ================= 读取媒体 =================

    private static void read(MediaController mc) {
        if (mc == null) return;
        IslandController c = IslandController.get();
        if (prefs != null && !prefs.musicEnabled()) {
            if (c.state == IslandController.ST_MUSIC) IslandActions.restoreBase();
            return;
        }
        try {
            MediaMetadata md = mc.getMetadata();
            PlaybackState ps = mc.getPlaybackState();

            if (md != null) {
                String t = str(md, MediaMetadata.METADATA_KEY_TITLE);
                if (t == null) t = str(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                String ar = str(md, MediaMetadata.METADATA_KEY_ARTIST);
                if (ar == null) ar = str(md, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                if (ar == null) ar = str(md, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                if (t != null) c.trackTitle = t;
                if (ar != null) c.trackArtist = ar;
                String al = str(md, MediaMetadata.METADATA_KEY_ALBUM);
                if (al != null) c.trackAlbum = al;
                long dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
                if (dur > 0) c.songDuration = dur;

                Bitmap art = artOf(md);
                if (art != null) {
                    c.albumArt = art;
                    c.artFromPlayer = true;
                    c.accentColor = accent(art);
                } else {
                    c.artFromPlayer = false;
                }
            }
            if (ps != null) {
                boolean playing = ps.getState() == PlaybackState.STATE_PLAYING;
                float sp = ps.getPlaybackSpeed();
                c.playbackSpeed = sp > 0f ? sp : 1f;
                c.songPosition = Math.max(0, ps.getPosition());
                c.positionStamp = SystemClock.elapsedRealtime();
                c.playing = playing;
                IslandActions.mediaPb = ps;
            }
            c.appLabel = labelOf(mc.getPackageName());
            c.demoMode = false;

            try { Lyrics.request(c.trackTitle, c.trackArtist, c.trackAlbum, c.songDuration); }
            catch (Throwable ignored) {}

            if (c.trackTitle != null || c.songDuration > 0) {
                if (c.playing) {
                    IslandActions.setMusicBase();
                    // 计时器优先：倒计时进行中不被音乐顶掉
                    boolean timerBusy = c.timerRunning && c.state == IslandController.ST_TIMER;
                    if (!timerBusy && c.state != IslandController.ST_MUSIC) {
                        c.setState(IslandController.ST_MUSIC, 0);
                    }
                }
            }
            c.notifyChanged();
        } catch (Throwable t) {
            Log.w(TAG, "read failed", t);
        }
    }

    private static String str(MediaMetadata md, String key) {
        try {
            CharSequence cs = md.getText(key);
            if (cs == null) return null;
            String s = cs.toString().trim();
            return s.isEmpty() ? null : s;
        } catch (Throwable t) { return null; }
    }

    private static Bitmap artOf(MediaMetadata md) {
        Bitmap bm = null;
        try { bm = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART); } catch (Throwable ignored) {}
        if (bm == null) { try { bm = md.getBitmap(MediaMetadata.METADATA_KEY_ART); } catch (Throwable ignored) {} }
        if (bm == null) { try { bm = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON); } catch (Throwable ignored) {} }
        return scaleDown(bm, 480);
    }

    // ================= 通知兜底 =================

    /** @return true 表示这是一条媒体通知（已消费，不再当普通通知弹） */
    public static boolean handleMediaNotification(StatusBarNotification sbn) {
        Notification n = sbn == null ? null : sbn.getNotification();
        if (n == null || n.extras == null) return false;
        boolean hasToken = n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION);
        boolean transport = Notification.CATEGORY_TRANSPORT.equals(n.category);
        boolean mediaStyle = n.extras.containsKey("android.mediaSession");
        if (!hasToken && !transport && !mediaStyle) return false;

        if (cur != null) {
            scan();
            IslandController cc = IslandController.get();
            // 会话已给出标题和封面就不再重复解析
            if (cc.trackTitle != null && cc.albumArt != null) return true;
        }
        if (prefs != null && !prefs.musicEnabled()) return true;

        IslandController c = IslandController.get();
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence sub = n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
        if (title != null) c.trackTitle = title.toString();
        if (text != null) c.trackArtist = text.toString();
        if (sub != null && (c.trackArtist == null || c.trackArtist.isEmpty())) c.trackArtist = sub.toString();
        c.trackAlbum = null;
        c.songDuration = 0;
        c.appLabel = labelOf(sbn.getPackageName());

        Bitmap big = null;
        Object o = n.extras.getParcelable(Notification.EXTRA_LARGE_ICON_BIG);
        if (o instanceof Bitmap) big = (Bitmap) o;
        if (big == null) {
            o = n.extras.getParcelable(Notification.EXTRA_LARGE_ICON);
            if (o instanceof Bitmap) big = (Bitmap) o;
        }
        if (big == null) {
            o = n.extras.getParcelable(Notification.EXTRA_PICTURE);
            if (o instanceof Bitmap) big = (Bitmap) o;
        }
        if (big == null) big = bitmapOf(n.getLargeIcon());
        if (big == null) big = bitmapOf(n.getSmallIcon());
        big = scaleDown(big, 480);
        if (big != null) {
            c.albumArt = big;
            c.artFromPlayer = true;
            c.accentColor = accent(big);
        } else {
            c.artFromPlayer = false;
        }

        fbPrev = fbToggle = fbNext = null;
        Notification.Action[] acts = n.actions;
        if (acts != null) {
            for (Notification.Action a : acts) {
                String lbl = a.title == null ? "" : a.title.toString().toLowerCase(Locale.ROOT);
                if (lbl.contains("下一") || lbl.contains("next") || lbl.contains("跳过")) {
                    if (fbNext == null) fbNext = a.actionIntent;
                } else if (lbl.contains("上一") || lbl.contains("prev")) {
                    if (fbPrev == null) fbPrev = a.actionIntent;
                } else if (lbl.contains("暂停") || lbl.contains("播放") || lbl.contains("pause")
                        || lbl.contains("play") || lbl.contains("继续")) {
                    if (fbToggle == null) fbToggle = a.actionIntent;
                }
            }
            if (fbToggle == null && acts.length >= 3) {
                fbPrev = acts[0].actionIntent;
                fbToggle = acts[1].actionIntent;
                fbNext = acts[2].actionIntent;
            } else if (fbToggle == null && acts.length == 1) {
                fbToggle = acts[0].actionIntent;
            }
        }
        fbPlaying = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        c.playing = fbPlaying;
        c.positionStamp = 0;
        c.songPosition = 0;
        c.demoMode = false;
        if (cur == null) {
            IslandActions.mediaCtl = null;
            IslandActions.mediaPb = null;
        }
        IslandActions.setMusicBase();
        if (c.state != IslandController.ST_MUSIC) c.setState(IslandController.ST_MUSIC, 0);
        c.notifyChanged();
        return true;
    }

    public static boolean hasSession() { return cur != null; }

    public static void fallbackToggle() {
        send(fbToggle);
        fbPlaying = !fbPlaying;
        IslandController.get().playing = fbPlaying;
        IslandController.get().positionStamp = 0;
        IslandController.get().notifyChanged();
    }

    public static void fallbackPrev() { send(fbPrev); }

    public static void fallbackNext() { send(fbNext); }

    public static void fallbackSeek(long ms) {
        // 无会话时无法精确 seek，忽略
    }

    private static void send(PendingIntent pi) {
        if (pi == null) return;
        try { pi.send(); } catch (Throwable ignored) {}
    }

    private static void clearMedia() {
        IslandController c = IslandController.get();
        IslandActions.mediaCtl = null;
        IslandActions.mediaPb = null;
        c.trackTitle = null;
        c.trackArtist = null;
        c.trackAlbum = null;
        c.albumArt = null;
        c.artFromPlayer = false;
        c.playing = false;
        c.songDuration = 0;
        c.songPosition = 0;
        c.positionStamp = 0;
        c.demoMode = false;
        missCount = 0;
        try { Lyrics.clear(); } catch (Throwable ignored) {}
        IslandActions.clearMusicBase();
        if (c.state == IslandController.ST_MUSIC) {
            // 还在充电就把充电小胶囊还回来，否则回到空闲（通常是隐藏）
            if (c.charging) IslandActions.showCharging();
            else IslandActions.restoreBase();
        }
        c.notifyChanged();
    }

    // ================= 工具 =================

    public static String labelOf(String pkg) {
        try {
            PackageManager pm = app.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Throwable t) { return pkg; }
    }

    public static Bitmap bitmapOf(Icon icon) {
        if (icon == null) return null;
        try {
            Drawable d = icon.loadDrawable(app);
            if (d == null) return null;
            int w = Math.max(1, Math.min(480, d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 192));
            int hh = Math.max(1, Math.min(480, d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 192));
            Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            d.setBounds(0, 0, w, hh);
            d.draw(cv);
            return b;
        } catch (Throwable t) { return null; }
    }

    public static Bitmap scaleDown(Bitmap bm, int max) {
        if (bm == null) return null;
        try {
            int w = bm.getWidth(), hh = bm.getHeight();
            if (w <= max && hh <= max) return bm;
            float s = Math.min(max / (float) w, max / (float) hh);
            return Bitmap.createScaledBitmap(bm, Math.max(1, (int) (w * s)), Math.max(1, (int) (hh * s)), true);
        } catch (Throwable t) { return bm; }
    }

    /** 封面主色：加权平均 + 饱和度校正，避免取到一片灰 */
    public static int accent(Bitmap bm) {
        try {
            int w = bm.getWidth(), hh = bm.getHeight();
            if (w <= 0 || hh <= 0) return 0xFF8E8E93;
            int step = Math.max(1, (int) Math.sqrt((w * (double) hh) / 4096.0));
            long r = 0, g = 0, b = 0, n = 0;
            float[] hsv = new float[3];
            float bestScore = -1f;
            int bestPx = 0xFF8E8E93;
            for (int y = 0; y < hh; y += step) {
                for (int x = 0; x < w; x += step) {
                    int px = bm.getPixel(x, y);
                    int a = (px >>> 24);
                    if (a < 200) continue;
                    r += (px >> 16) & 0xFF;
                    g += (px >> 8) & 0xFF;
                    b += px & 0xFF;
                    n++;
                    Color.colorToHSV(px, hsv);
                    float score = hsv[1] * (hsv[2] > 0.18f && hsv[2] < 0.97f ? 1f : 0.3f);
                    if (score > bestScore) { bestScore = score; bestPx = px; }
                }
            }
            if (n == 0) return 0xFF8E8E93;
            int avg = 0xFF000000 | (((int) (r / n)) << 16) | (((int) (g / n)) << 8) | ((int) (b / n));
            Color.colorToHSV(avg, hsv);
            int base = (hsv[1] < 0.16f && bestScore > 0.12f) ? bestPx : avg;
            // 稍微提亮/加饱和，深色背景下更好看
            Color.colorToHSV(base, hsv);
            hsv[1] = Math.min(1f, hsv[1] * 1.12f + 0.06f);
            hsv[2] = Math.min(1f, Math.max(0.42f, hsv[2] * 1.05f));
            return Color.HSVToColor(hsv);
        } catch (Throwable t) {
            return 0xFF8E8E93;
        }
    }
}
