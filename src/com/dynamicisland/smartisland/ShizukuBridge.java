package com.dynamicisland.smartisland;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/**
 * Shizuku 桥：拿到 shell 级权限，用来「把被系统收回的无障碍服务重新打开」。
 *
 * 为什么需要它：国产 ROM 经常在后台把无障碍开关直接关掉（不是杀进程，是改设置），
 * 一旦设置被清空，应用自身再怎么保活都没用——只有 shell / adb 权限能写回
 * Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES。Shizuku 通过无线调试授予的
 * shell 权限正好能长期做这件事，不需要每次连电脑。
 *
 * 全部调用都做了异常兜底：没装 Shizuku、没授权、被拒绝，都只是「该功能不可用」。
 */
public class ShizukuBridge {

    private static final String TAG = "SmartIslandShizuku";
    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    public static final int REQ_CODE = 0x5150;

    public static volatile boolean binderReady = false;
    public static volatile boolean granted = false;
    private static boolean inited = false;
    private static final Handler main = new Handler(Looper.getMainLooper());

    public interface Cb {
        void onResult(boolean ok, String output);
    }

    public static void init(Context c) {
        final Context app = c.getApplicationContext();
        if (inited) return;
        inited = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(new Shizuku.OnBinderReceivedListener() {
                @Override public void onBinderReceived() {
                    binderReady = true;
                    refresh();
                    Log.i(TAG, "binder received");
                }
            });
            Shizuku.addBinderDeadListener(new Shizuku.OnBinderDeadListener() {
                @Override public void onBinderDead() {
                    binderReady = false;
                    granted = false;
                }
            });
            Shizuku.addRequestPermissionResultListener(
                    new Shizuku.OnRequestPermissionResultListener() {
                        @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
                            if (requestCode != REQ_CODE) return;
                            granted = grantResult == PackageManager.PERMISSION_GRANTED;
                            Log.i(TAG, "permission result " + granted);
                            IslandController.get().notifyChanged();
                            main.post(new Runnable() {
                                @Override public void run() {
                                    if (!granted) return;
                                    AccessibilityGuard.grantWriteSecure(app);
                                    AccessibilityGuard.ensure(app, null);
                                }
                            });
                        }
                    });
        } catch (Throwable t) {
            Log.w(TAG, "init failed", t);
        }
        refresh();
    }

    public static void refresh() {
        try {
            if (!Shizuku.pingBinder()) { binderReady = false; granted = false; return; }
            binderReady = true;
            granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {}
    }

    public static boolean isInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 请求授权：必须在 Activity 前台、主线程调用。 */
    public static boolean request(Activity a) {
        try {
            if (!Shizuku.pingBinder()) return false;
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                granted = true;
                return true;
            }
            Shizuku.requestPermission(REQ_CODE);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "request failed", t);
            return false;
        }
    }

    /** 用 shell 身份执行一条命令（后台线程执行，回调在主线程）。 */
    public static void exec(final String cmd, final Cb cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                final StringBuilder out = new StringBuilder();
                boolean ok = false;
                try {
                    Process p = spawn(new String[]{"sh", "-c", cmd});
                    if (p != null) {
                        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                        String line;
                        while ((line = r.readLine()) != null) {
                            out.append(line).append('\n');
                            if (out.length() > 800) break;
                        }
                        BufferedReader er = new BufferedReader(new InputStreamReader(p.getErrorStream()));
                        while ((line = er.readLine()) != null) {
                            out.append(line).append('\n');
                            if (out.length() > 800) break;
                        }
                        int code = p.waitFor();
                        ok = code == 0;
                    }
                } catch (Throwable t) {
                    out.append(t);
                }
                final boolean fok = ok;
                if (cb != null) {
                    main.post(new Runnable() {
                        @Override public void run() { cb.onResult(fok, out.toString()); }
                    });
                }
            }
        }, "shizuku-exec").start();
    }

    /** Shizuku 13 把 newProcess 收成了 private，用反射拿回来；失败则返回 null。 */
    private static Process spawn(String[] cmd) {
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess",
                    String[].class, String[].class, String.class);
            m.setAccessible(true);
            Object p = m.invoke(null, cmd, null, null);
            if (p instanceof Process) return (Process) p;
        } catch (Throwable t) {
            Log.w(TAG, "newProcess unavailable: " + t.getClass().getSimpleName());
        }
        return null;
    }
}
