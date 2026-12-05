package com.dynamicisland.smartisland;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;

/**
 * 无障碍「复活」逻辑。
 *
 * 三条路，从便宜到贵依次尝试：
 *   1. 自己就有 WRITE_SECURE_SETTINGS（之前已用 Shizuku 一次性 pm grant 过）→ 直接写设置；
 *   2. 有 Shizuku 授权 → 借 shell 身份执行 settings put；
 *   3. 都没有 → 返回失败，引导用户去开一次（或连电脑 adb 一条命令）。
 *
 * 写入时会把已有服务列表读出来做「并集」，绝不覆盖别的无障碍服务。
 */
public class AccessibilityGuard {

    private static final String TAG = "SmartIslandGuard";

    public static String component(Context c) {
        return c.getPackageName() + "/" + IslandAccessibilityService.class.getName();
    }

    public static boolean isEnabled(Context c) {
        try {
            String s = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(c.getPackageName() + "/");
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean canWriteSettings(Context c) {
        try {
            return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 直接写 Settings.Secure（需要 WRITE_SECURE_SETTINGS） */
    public static boolean writeDirect(Context c) {
        try {
            ContentResolver cr = c.getContentResolver();
            String me = component(c);
            String cur = Settings.Secure.getString(cr,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String merged;
            if (cur == null || cur.trim().isEmpty()) merged = me;
            else if (cur.contains(me)) merged = cur;
            else merged = cur + ":" + me;
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, merged);
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            Log.i(TAG, "re-armed directly");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "writeDirect failed", t);
            return false;
        }
    }

    /** 借 Shizuku 的 shell 权限写 */
    public static void writeViaShizuku(final Context c, final ShizukuBridge.Cb cb) {
        // 列表先在 Java 里算好（并集），再交给 shell 写入，避免依赖 sed 之类的外部命令
        String merged = mergedList(c);
        final String safe = merged.replace("'", "");
        String cmd2 = "settings put secure enabled_accessibility_services '" + safe + "'; "
                + "settings put secure accessibility_enabled 1";
        ShizukuBridge.exec(cmd2, cb);
    }

    private static String mergedList(Context c) {
        String me = component(c);
        String cur = null;
        try {
            cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        } catch (Throwable ignored) {}
        if (cur == null || cur.trim().isEmpty()) return me;
        if (cur.contains(me)) return cur;
        return cur + ":" + me;
    }

    /**
     * 确保无障碍服务处于开启状态。
     * 已经连着就立即回调 true；否则按能力逐级尝试。
     */
    public static void ensure(Context c, final ShizukuBridge.Cb cb) {
        if (IslandAccessibilityService.isConnected()) {
            if (cb != null) cb.onResult(true, "already");
            return;
        }
        if (canWriteSettings(c) && writeDirect(c)) {
            if (cb != null) cb.onResult(true, "direct");
            return;
        }
        ShizukuBridge.refresh();
        if (ShizukuBridge.granted && ShizukuBridge.binderReady) {
            writeViaShizuku(c, cb);
            return;
        }
        if (cb != null) cb.onResult(false, "no-permission");
    }

    /** Shizuku 授权后调用一次：把 WRITE_SECURE_SETTINGS 永久授予自己，之后不再依赖 Shizuku 在线。 */
    public static void grantWriteSecure(final Context c) {
        ShizukuBridge.exec("pm grant " + c.getPackageName()
                + " android.permission.WRITE_SECURE_SETTINGS", new ShizukuBridge.Cb() {
            @Override public void onResult(boolean ok, String out) {
                Log.i(TAG, "pm grant WRITE_SECURE_SETTINGS -> " + ok + " " + out.trim());
                if (ok) writeDirect(c);
            }
        });
    }

    /** 供设置页/守护服务显示的一句话状态 */
    public static String statusText(Context c) {
        if (!ShizukuBridge.isInstalled(c)) return "未安装 Shizuku";
        if (!ShizukuBridge.binderReady) return "Shizuku 未运行";
        if (ShizukuBridge.granted) return canWriteSettings(c) ? "已接管（永久）" : "已授权";
        return "待授权";
    }
}
