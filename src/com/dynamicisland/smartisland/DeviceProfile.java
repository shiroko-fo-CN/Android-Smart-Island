package com.dynamicisland.smartisland;

import android.os.Build;
import java.util.Locale;

/**
 * 设备专项适配档案（由 OTA 全量包 payload.bin 分析得出）：
 *   机型: TALIH-BK1（学而思学习机）
 *   代号: ts11_mt8781_wifi_64 / alps vext
 *   平台: MediaTek MT8781 (Helio G99), WiFi 版
 *   系统: Android 13 (SDK 33), 安全补丁 2024-05-05
 *   屏幕密度: 240dpi
 *   挖孔: framework-res config_mainBuiltInDisplayCutout = ""（无挖孔/刘海，
 *         摄像头位于边框）→ 默认“顶部居中胶囊”形态；若系统报告挖孔则自动吸附。
 */
public class DeviceProfile {

    public final String modelName;
    public final boolean isTargetDevice;
    /** 学习机类设备默认横屏使用，横屏时也保持显示 */
    public final boolean defaultLandscapeShow;
    /** 该设备无挖孔：默认使用顶部居中胶囊 */
    public final boolean noCutoutDevice;
    public final int sdkLevel;

    public DeviceProfile() {
        String dev = (Build.DEVICE + " " + Build.PRODUCT + " " + Build.MODEL).toLowerCase(Locale.US);
        isTargetDevice = dev.contains("ts11") || dev.contains("mt8781") || dev.contains("talih");
        sdkLevel = Build.VERSION.SDK_INT;
        if (isTargetDevice) {
            modelName = "学而思学习机 TALIH-BK1 (ts11 · MT8781 · Android 13 · 240dpi)";
            defaultLandscapeShow = true;
            noCutoutDevice = true;
        } else {
            modelName = Build.MODEL;
            defaultLandscapeShow = false;
            noCutoutDevice = false;
        }
    }

    /** 目标设备为大屏平板，药丸默认稍微加宽 */
    public float defaultWidthScale() {
        return isTargetDevice ? 1.05f : 1.0f;
    }

    /** 无挖孔设备：首次启动时写入默认垂直偏移，让胶囊贴住状态栏底部 */
    public float defaultOffsetY() {
        return noCutoutDevice ? 0f : 0f;
    }
}
