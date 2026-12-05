package com.dynamicisland.smartisland;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 设置页：iOS「设置」式分组列表。
 *  #F2F2F7 画布 / 白色圆角卡片 / 发丝分隔线 / 单一 systemBlue
 *  顶部 Hero 用「底层封面」整幅铺满（播放器有歌时右下角显示实时封面）。
 */
public class MainActivity extends Activity {

    private static final int CANVAS = 0xFFF2F2F7;
    private static final int CARD = 0xFFFFFFFF;
    private static final int LABEL = 0xFF111114;
    private static final int SECONDARY = 0xFF8A8A8E;
    private static final int SEPARATOR = 0xFFE6E6EA;
    private static final int BLUE = 0xFF007AFF;
    private static final int GREEN = 0xFF34C759;
    private static final int FIELD = 0xFFF4F4F7;

    private final DeviceProfile profile = new DeviceProfile();
    private TextView statusLine;
    private TextView mediaLine;
    private TextView a11yChip;
    private TextView nlsChip;
    private TextView shizukuChip;
    private RoundedImageView heroCover;
    private IslandPreview preview;
    private TextView[] chips;
    private SettingsStore st;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        st = new SettingsStore(this);
        try {
            ShizukuBridge.init(this);
        } catch (Throwable ignored) {}
        try {
            build();
        } catch (Throwable t) {
            IslandApp.save(this, t);
            TextView tv = new TextView(this);
            tv.setText("初始化失败：\n" + android.util.Log.getStackTraceString(t));
            tv.setTextSize(12);
            tv.setPadding(dp(20), dp(40), dp(20), dp(20));
            setContentView(tv);
        }
        if (st.keepAlive()) KeepAliveService.start(this);
    }

    // ================= 基础 =================

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return tv;
    }

    /** 娃娃体：标题、Hero、分组标题用 */
    private TextView textCute(String s, float sp, int color, boolean bold) {
        TextView tv = text(s, sp, color, bold);
        if (st.cuteFont()) Fonts.apply(tv, bold);
        return tv;
    }

    private void header(LinearLayout parent, String title) {
        TextView tv = text(title, 12.5f, SECONDARY, false);
        tv.setPadding(dp(30), dp(20), dp(20), dp(7));
        parent.addView(tv);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 14));
        c.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), 0, dp(16), 0);
        c.setLayoutParams(lp);
        parent.addView(c);
        return c;
    }

    private void sep(LinearLayout card) {
        if (card.getChildCount() == 0) return;
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(16), 0, 0, 0);
        v.setLayoutParams(lp);
        v.setBackgroundColor(SEPARATOR);
        card.addView(v);
    }

    private LinearLayout addRow(LinearLayout card, String title, String subtitle,
                                View trailing, View.OnClickListener click) {
        sep(card);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(16), dp(11), dp(16), dp(11));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(textCute(title, 15f, LABEL, false));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(subtitle, 11.5f, SECONDARY, false);
            s.setPadding(0, dp(2), 0, 0);
            col.addView(s);
        }
        r.addView(col);

        if (trailing != null) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.setMargins(dp(12), 0, 0, 0);
            trailing.setLayoutParams(tp);
            r.addView(trailing);
        }
        if (click != null) {
            r.setOnClickListener(click);
            TypedValue tv = new TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                r.setBackgroundResource(tv.resourceId);
            }
        }
        card.addView(r);
        return r;
    }

    private void addSliderRow(LinearLayout card, String title, final String key,
                              final int min, final int max, final String unit) {
        sep(card);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(12), dp(16), dp(4));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = textCute(title, 15f, LABEL, false);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(t);
        final TextView val = text("", 13.5f, SECONDARY, false);
        head.addView(val);
        wrap.addView(head);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgressTintList(ColorStateList.valueOf(BLUE));
        sb.setThumbTintList(ColorStateList.valueOf(BLUE));
        sb.setPadding(dp(2), dp(6), dp(2), dp(2));

        float cur;
        if ("width_scale".equals(key)) cur = st.widthScale() * 100f;
        else if ("offset_y".equals(key)) cur = st.offsetY();
        else cur = st.offsetX();
        cur = Math.max(min, Math.min(max, cur));
        sb.setProgress((int) cur - min);
        val.setText((int) cur + unit);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int prog, boolean fromUser) {
                float v = min + prog;
                val.setText((int) v + unit);
                if (!fromUser) return;
                if ("width_scale".equals(key)) st.put(key, v / 100f);
                else st.put(key, v);
                if (preview != null) preview.refresh();
                IslandController.get().notifyChanged();
                IslandAccessibilityService.refreshPosition();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        wrap.addView(sb);
        card.addView(wrap);
    }

    private View iosSwitch(final String key, boolean def) {
        final IslandSwitch sw = new IslandSwitch(this);
        sw.setChecked(st.getBoolean(key, def));
        sw.setOnChange(new IslandSwitch.OnChange() {
            @Override public void onChanged(boolean v) {
                st.put(key, v);
                IslandController.get().notifyChanged();
                if (preview != null) preview.refresh();
                if ("keepalive".equals(key)) {
                    if (v) KeepAliveService.start(MainActivity.this);
                    else KeepAliveService.stop(MainActivity.this);
                }
                if ("cute_font".equals(key)) recreate();
            }
        });
        return sw;
    }

    private View chevron() {
        return text("›", 18f, 0xFFC4C4C8, false);
    }

    // ================= 页面 =================

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CANVAS);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(26), 0, dp(36));
        sv.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = textCute("灵动岛", 32f, LABEL, true);
        title.setPadding(dp(20), dp(12), dp(20), dp(2));
        root.addView(title);
        TextView sub = text("SmartIsland · " + profile.modelName, 12f, SECONDARY, false);
        sub.setPadding(dp(20), dp(3), dp(20), dp(12));
        root.addView(sub);

        // ---------- Hero：底层封面整幅铺满 ----------
        FrameLayout hero = new FrameLayout(this);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(236));
        hlp.setMargins(dp(16), 0, dp(16), 0);
        hero.setLayoutParams(hlp);
        hero.setBackground(round(0xFF15151B, 20));
        hero.setClipToOutline(true);

        RoundedImageView bg = new RoundedImageView(this);
        bg.setRadiusDp(20);
        bg.setAnchorY(0.035f);
        try { bg.setImageResourceFull(R.drawable.base_cover); } catch (Throwable ignored) {}
        hero.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View scrim = new View(this);
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xF20B0712, 0xD00B0712, 0x730B0712, 0x1A0B0712});
        scrim.setBackground(gd);
        hero.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 右上角：播放器的实时封面（没有就隐藏）
        heroCover = new RoundedImageView(this);
        heroCover.setRadiusDp(14);
        heroCover.setBackground(round(0x33FFFFFF, 14));
        FrameLayout.LayoutParams cvp = new FrameLayout.LayoutParams(dp(58), dp(58));
        cvp.gravity = Gravity.END | Gravity.TOP;
        cvp.setMargins(0, dp(16), dp(16), 0);
        heroCover.setVisibility(View.GONE);
        hero.addView(heroCover, cvp);

        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setPadding(dp(18), dp(14), dp(18), dp(16));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.gravity = Gravity.BOTTOM;
        heroInfo.setLayoutParams(ilp);
        heroInfo.setGravity(Gravity.BOTTOM);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        IslandBadge badge = new IslandBadge(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(28), dp(28));
        blp.setMargins(0, 0, dp(8), 0);
        badge.setLayoutParams(blp);
        nameRow.addView(badge);

        TextView heroTitle = textCute("SmartIsland", 22f, Color.WHITE, true);
        nameRow.addView(heroTitle);
        heroInfo.addView(nameRow);

        statusLine = text("检测中…", 12.5f, 0xFFE8DFF0, false);
        statusLine.setPadding(0, dp(7), 0, 0);
        heroInfo.addView(statusLine);

        TextView model = text(profile.isTargetDevice ? "TALIH-BK1 · Android 13 · 240dpi" : "Android " + profile.sdkLevel,
                10.5f, 0xFFB7A9C2, false);
        model.setPadding(0, dp(4), 0, 0);
        heroInfo.addView(model);

        hero.addView(heroInfo);
        hero.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAccessibility(); }
        });
        root.addView(hero);

        // ---------- 权限 ----------
        header(root, "权限");
        LinearLayout perm = card(root);
        a11yChip = stateChip(IslandAccessibilityService.isConnected());
        addRow(perm, "无障碍服务", "绘制灵动岛的核心权限（可覆盖状态栏）",
                a11yChip, new View.OnClickListener() { @Override public void onClick(View v) { openAccessibility(); } });
        nlsChip = stateChip(IslandNotificationListener.isConnected());
        addRow(perm, "通知使用权", "读取音乐会话与通知，音乐岛依赖它",
                nlsChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    openIntent(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } });
        boolean ov = false;
        try { ov = Settings.canDrawOverlays(this); } catch (Throwable ignored) {}
        addRow(perm, "显示在其他应用上层", "无障碍不可用时的降级显示", stateChip(ov),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    try {
                        openIntent(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) { toast("无法打开设置"); }
                } });
        boolean dnd = false;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            dnd = nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Throwable ignored) {}
        addRow(perm, "勿扰模式控制", "快捷面板中的免打扰开关", stateChip(dnd),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    openIntent(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                } });

        // ---------- 保活 ----------
        header(root, "保活 · Shizuku");
        LinearLayout live = card(root);
        shizukuChip = stateChip(ShizukuBridge.granted && ShizukuBridge.binderReady);
        addRow(live, "Shizuku 授权", "拿到 shell 权限后，被收回的无障碍可以自动写回",
                shizukuChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    requestShizuku();
                } });
        addRow(live, "无障碍守护", "每 12 秒体检一次，被关掉就自动恢复",
                iosSwitch("keepalive", true), null);
        addRow(live, "立即修复", "手动触发一次恢复（授权后可用）", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!canFix()) return;
                    AccessibilityGuard.ensure(MainActivity.this, new ShizukuBridge.Cb() {
                        @Override public void onResult(boolean ok, String out) {
                            toast(ok ? "已尝试恢复无障碍" : "恢复失败，请检查 Shizuku 授权");
                            updateStatus();
                        }
                    });
                } });
        TextView kaNote = text("原理：国产 ROM 常在后台直接把「无障碍」开关关掉，"
                + "此时应用自己再保活也没用，只有 shell 权限能写回系统设置。"
                + "Shizuku 用无线调试授权一次，之后无需电脑。\n"
                + "也可以连电脑执行：adb shell pm grant " + getPackageName()
                + " android.permission.WRITE_SECURE_SETTINGS",
                11f, SECONDARY, false);
        kaNote.setPadding(dp(16), dp(12), dp(16), dp(14));
        kaNote.setLineSpacing(dp(3), 1f);
        live.addView(kaNote);

        // ---------- 外观 ----------
        header(root, "外观");
        LinearLayout look = card(root);
        preview = new IslandPreview(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(132));
        plp.setMargins(dp(8), dp(8), dp(8), dp(6));
        preview.setLayoutParams(plp);
        look.addView(preview);

        chips = new TextView[4];
        String[] names = {"深色", "浅色", "毛玻璃", "跟随封面"};
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(12), dp(2), dp(12), dp(12));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = textCute(names[i], 12f, LABEL, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, dp(10), 0, dp(10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(dp(4), 0, dp(4), 0);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    st.putTheme(idx);
                    styleChips();
                    if (preview != null) preview.refresh();
                    IslandController.get().notifyChanged();
                    toast("外观：" + names[idx]);
                }
            });
            chips[i] = chip;
            chipRow.addView(chip);
        }
        look.addView(chipRow);
        styleChips();

        addRow(look, "空闲封面", "空闲胶囊与快捷面板用插画铺底，而不是纯色",
                iosSwitch("idle_cover", true), null);
        addRow(look, "华康娃娃体", "灵动岛与设置页使用娃娃体字型",
                iosSwitch("cute_font", true), null);
        addSliderRow(look, "垂直位置", "offset_y", -20, 24, " dp");
        addSliderRow(look, "水平位置", "offset_x", -30, 30, " dp");
        addSliderRow(look, "胶囊宽度", "width_scale", 60, 180, "%");

        // ---------- 音乐 ----------
        header(root, "音乐");
        LinearLayout musicCard = card(root);
        LinearLayout mediaRow = addRow(musicCard, "当前播放", "点击可刷新媒体会话", null,
                new View.OnClickListener() { @Override public void onClick(View v) {
                    MediaBridge.scan();
                    updateStatus();
                    toast("已刷新媒体会话");
                } });
        mediaLine = text("未检测到播放器", 12f, SECONDARY, false);
        mediaLine.setPadding(0, dp(3), 0, 0);
        ((LinearLayout) mediaRow.getChildAt(0)).addView(mediaLine);

        addRow(musicCard, "音乐灵动岛", "封面、歌词、进度与播放控制",
                iosSwitch("music", true), null);
        addRow(musicCard, "歌词", "封面右侧滚动显示，上下句高斯模糊",
                iosSwitch("lyrics", true), null);
        addRow(musicCard, "在线歌词", "LRCLIB 匹配 + 本地缓存，关闭后只用缓存",
                iosSwitch("online_lyrics", true), null);
        addRow(musicCard, "模拟播放（带封面与歌词）", "无需播放器，立即查看完整音乐岛",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoMusic();
                    toast("已推入演示音乐");
                } });
        addRow(musicCard, "停止播报 / 关闭音乐岛", "退出演示或隐藏当前音乐",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) {
                    IslandActions.stopDemo();
                    toast("已关闭音乐岛");
                } });

        // ---------- 功能 ----------
        header(root, "功能");
        LinearLayout feat = card(root);
        addRow(feat, "充电动画", "插电自动弹开，没音乐时常驻显示电量", iosSwitch("charging", true), null);
        addRow(feat, "计时器", "快捷面板内置倒计时", iosSwitch("timer", true), null);
        addRow(feat, "通知提醒", "通知以胶囊形式弹出，显示真实应用图标", iosSwitch("notif", true), null);
        addRow(feat, "耳机连接提示", "插入耳机时轻提示", iosSwitch("headset", true), null);
        addRow(feat, "铃声与音量提示", "静音/振动/音量变化", iosSwitch("volume", true), null);
        addRow(feat, "常驻显示", "空闲也留一枚小胶囊，点一下展开快捷面板", iosSwitch("always_on", true), null);
        addRow(feat, "触感反馈", "点击与展开时轻微震动", iosSwitch("haptics", true), null);

        // ---------- 试一试 ----------
        header(root, "试一试");
        LinearLayout demo = card(root);
        addRow(demo, "音乐卡片（封面 + 歌词 + 进度）", "模拟一首歌，可拖动进度条",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoMusic();
                } });
        addRow(demo, "充电动画", "电量环 + 快充识别", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoCharging();
                } });
        addRow(demo, "推送一条通知", "应用图标 + 标题 + 正文 + 按钮", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoNotif();
                } });
        addRow(demo, "启动 10 秒计时器", "可暂停、加时、取消", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoTimer();
                } });
        addRow(demo, "开关手电筒", null, chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.setTorch(!IslandController.get().torchOn);
                } });

        header(root, "使用");
        LinearLayout helpCard = card(root);
        TextView help = text("单击药丸：展开当前卡片\n长按药丸：快捷面板（手电筒 / 勿扰 / 计时）\n"
                + "音乐卡：拖动进度条可跳转，点击左右键切歌，点左上角箭头收起\n展开卡片静置 9 秒自动收起",
                13f, SECONDARY, false);
        help.setPadding(dp(16), dp(14), dp(16), dp(14));
        help.setLineSpacing(dp(4), 1f);
        helpCard.addView(help);

        String crash = IslandApp.last(this);
        if (!TextUtils.isEmpty(crash)) {
            header(root, "上次异常");
            LinearLayout crashCard = card(root);
            TextView tv = text(crash.length() > 700 ? crash.substring(0, 700) + "…" : crash,
                    10.5f, 0xFF8A4B00, false);
            tv.setPadding(dp(16), dp(12), dp(16), dp(8));
            tv.setTextIsSelectable(true);
            crashCard.addView(tv);
            addRow(crashCard, "清除记录", null, chevron(), new View.OnClickListener() {
                @Override public void onClick(View v) { IslandApp.clear(MainActivity.this); recreate(); }
            });
        }

        TextView foot = text("目标设备：TALIH-BK1 · ts11_mt8781_wifi_64\n"
                + "Android " + profile.sdkLevel + " · 240dpi · 顶部居中胶囊\n"
                + "歌词来自 LRCLIB，仅在播放时按需请求，不做任何数据上报",
                11f, 0xFFA0A0A4, false);
        foot.setPadding(dp(20), dp(22), dp(20), 0);
        foot.setLineSpacing(dp(3), 1f);
        root.addView(foot);

        setContentView(sv);
        updateStatus();
    }

    private void styleChips() {
        if (chips == null) return;
        int sel = st.theme();
        for (int i = 0; i < chips.length; i++) {
            TextView c = chips[i];
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(10));
            if (i == sel) {
                d.setColor(BLUE);
                c.setTextColor(Color.WHITE);
                if (st.cuteFont()) Fonts.apply(c, true); else c.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            } else {
                d.setColor(FIELD);
                d.setStroke(Math.max(1, dp(0.8f)), SEPARATOR);
                c.setTextColor(0xFF3C3C43);
                if (st.cuteFont()) Fonts.apply(c, false); else c.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            }
            c.setBackground(d);
        }
    }

    /** 权限状态胶囊 */
    private TextView stateChip(boolean ok) {
        TextView tv = text(ok ? "已开启" : "去开启", 12.5f, ok ? GREEN : BLUE, false);
        tv.setPadding(dp(6), dp(2), dp(2), dp(2));
        return tv;
    }

    private void setChip(TextView tv, boolean ok, String on, String off) {
        if (tv == null) return;
        tv.setText(ok ? on : off);
        tv.setTextColor(ok ? GREEN : BLUE);
    }

    private boolean ensureService() {
        if (!IslandAccessibilityService.isConnected()) {
            toast("请先在「权限」中开启无障碍服务");
            return false;
        }
        return true;
    }

    private boolean canFix() {
        if (AccessibilityGuard.canWriteSettings(this)) return true;
        ShizukuBridge.refresh();
        if (ShizukuBridge.granted && ShizukuBridge.binderReady) return true;
        toast("先完成 Shizuku 授权（或用 adb 授权一次）");
        return false;
    }

    private void requestShizuku() {
        ShizukuBridge.init(this);
        ShizukuBridge.refresh();
        if (!ShizukuBridge.isInstalled(this)) {
            toast("未安装 Shizuku：先安装并启动 Shizuku 服务");
            return;
        }
        if (!ShizukuBridge.binderReady) {
            toast("Shizuku 服务未运行，请先打开 Shizuku 应用启动服务");
            return;
        }
        if (ShizukuBridge.granted) {
            AccessibilityGuard.grantWriteSecure(this);
            toast("已授权 · 正在接管无障碍守护");
            updateStatus();
            return;
        }
        if (!ShizukuBridge.request(this)) toast("无法唤起 Shizuku 授权，请检查服务状态");
    }

    // ================= 状态 =================

    @Override protected void onResume() {
        super.onResume();
        try { ShizukuBridge.refresh(); } catch (Throwable ignored) {}
        updateStatus();
    }

    private void updateStatus() {
        if (statusLine == null) return;
        boolean a11y = IslandAccessibilityService.isConnected();
        boolean nls = IslandNotificationListener.isConnected();
        statusLine.setText(a11y
                ? (nls ? "运行中 · 音乐与通知已接入" : "运行中 · 还需开启通知使用权")
                : "未运行 · 请开启无障碍服务");

        setChip(a11yChip, a11y, "已开启", "去开启");
        setChip(nlsChip, nls, "已开启", "去开启");
        boolean sz = ShizukuBridge.granted && ShizukuBridge.binderReady;
        if (shizukuChip != null) {
            shizukuChip.setText(sz ? (AccessibilityGuard.canWriteSettings(this) ? "已接管" : "已授权")
                    : (ShizukuBridge.isInstalled(this) ? "去授权" : "未安装"));
            shizukuChip.setTextColor(sz ? GREEN : (ShizukuBridge.isInstalled(this) ? BLUE : SECONDARY));
        }

        if (heroCover != null) {
            Bitmap art = IslandController.get().albumArt;
            if (art != null) {
                heroCover.setImageBitmap(art);
                heroCover.setVisibility(View.VISIBLE);
            } else {
                heroCover.setVisibility(View.GONE);
            }
        }

        if (mediaLine != null) {
            IslandController c = IslandController.get();
            if (c.trackTitle != null) {
                String s = c.trackTitle + (c.trackArtist == null ? "" : " — " + c.trackArtist);
                mediaLine.setText(s);
                mediaLine.setTextColor(0xFF3C3C43);
            } else if (c.demoMode) {
                mediaLine.setText("演示模式播放中");
                mediaLine.setTextColor(0xFF3C3C43);
            } else {
                mediaLine.setText(nls ? "未检测到播放器，可点此重试" : "需开启通知使用权");
                mediaLine.setTextColor(SECONDARY);
            }
        }
    }

    private void openAccessibility() {
        try {
            openIntent(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Throwable t) {
            try { openIntent(new Intent("android.settings.ACCESSIBILITY_SETTINGS")); }
            catch (Throwable t2) { toast("请手动进入 设置 → 无障碍"); }
        }
    }

    private void openIntent(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Throwable t) { toast("无法打开该设置页"); }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
