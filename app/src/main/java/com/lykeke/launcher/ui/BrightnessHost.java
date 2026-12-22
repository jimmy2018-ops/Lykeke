package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.Window;
import android.view.WindowManager;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.BrightnessPolicy;
import com.lykeke.launcher.domain.BrightnessSettings;

/**
 * 屏幕亮度接线（UI 表现层）：把「该用多少亮度」落到窗口上。
 *
 * <p><b>为什么是窗口级而不是系统级</b>：改系统背光要 {@code WRITE_SETTINGS}
 * （特殊授权），而 {@code AndroidManifest.xml} 在本工程是零 diff 红线。
 * 窗口级亮度走 {@link WindowManager.LayoutParams#screenBrightness}，
 * <b>不需要任何权限</b>，语义是「本应用在前台时按我们的档走，退出即还原」——
 * 桌面要的正是这个效果，而不是去改整个车机的背光。
 *
 * <p><b>为什么不自己起定时器</b>：亮度跟随日夜，日夜的口径只有一个
 * （{@code DayNightController} 定时 / 光感 / 高德广播都汇到同一处）。
 * 本类只提供 {@link #applyMode(int)} 这一个入口，由既有日夜链路推过来，
 * 不读时钟、不注册闹钟、不另存一份「现在几点」。
 *
 * <p><b>优先级只有一条</b>：手动值压过自动值（{@link BrightnessPolicy#resolve}）。
 * 用户拧过一次就一直按他的值走，跨过 18:00 也不会被静默改回去——
 * 直到他主动点回「跟随日夜」。
 *
 * <p><b>落盘同步写</b>：每次设置都走 {@link BrightnessSettings#saveAndVerify}，
 * 底层是 {@code commit()} 同步写闪存，熄火断电不丢；写完回读核对，
 * 写不进去就如实返回 false，界面据此提示，不假装成功。
 *
 * <p><b>分层</b>：本类只碰 {@link Window} 与 {@link BrightnessSettings}，
 * 不算日夜、不读时钟、不判系统版本；亮度算术全在 {@link BrightnessPolicy}（纯函数，可单测）。
 */
public final class BrightnessHost {

    /** 落盘与回读的唯一来源。 */
    private final BrightnessSettings settings;

    /** 目标窗口；Context 不是 Activity（单测 / 演示态）时为 null，此时只保留状态不写窗口。 */
    private Window window;

    /** 最近一次收到的日夜档，用于「回前台重贴」时不再问一遍日夜来源。 */
    private int lastMode = DayNightHelper.MODE_UNSET;

    /**
     * 生产装配：从任意 Context 沿包装链找到宿主 Activity，取它的窗口。
     *
     * @param context 任意 Context；为 null 或找不到 Activity 时退化为「只落盘不写窗口」
     * @return 亮度接线对象，永不为 null
     */
    public static BrightnessHost attach(Context context) {
        Activity activity = findActivity(context);
        Window target = activity == null ? null : activity.getWindow();
        return new BrightnessHost(target, BrightnessSettings.create(context));
    }

    /**
     * 便于单测与浮层场景：窗口与设置都由调用方给。
     *
     * @param window   目标窗口；允许为 null
     * @param settings 亮度落盘；允许为 null（纯内存）
     */
    public BrightnessHost(Window window, BrightnessSettings settings) {
        this.window = window;
        this.settings = settings == null ? new BrightnessSettings(null) : settings;
    }

    // ---------------- 日夜联动 ----------------

    /**
     * 日夜档变了：按新档重算亮度并写窗口（自动档才会真的变）。
     *
     * <p>{@code -1}（未判定）按日间处理，与全站口径一致；本类不自己再算一遍时钟。
     *
     * @param dayNightMode {@link DayNightHelper#MODE_DAY} / {@code MODE_NIGHT} / {@code MODE_UNSET}
     */
    public void applyMode(int dayNightMode) {
        lastMode = DayNightHelper.isValidMode(dayNightMode) ? dayNightMode : DayNightHelper.MODE_DAY;
        writeWindow(currentPercent());
    }

    /**
     * 回前台重贴一次。
     *
     * <p><b>为什么要重贴</b>：窗口级亮度挂在这次窗口的属性上，切走应用 / 系统弹过
     * 亮度面板之后属性会被系统重置，只在 {@code onCreate} 贴一次不够。
     * 还没收到过日夜档时按系统时钟定一次，避免开屏那一下用错档。
     */
    public void reapply() {
        if (!DayNightHelper.isValidMode(lastMode)) {
            lastMode = DayNightHelper.calculateModeBySystemTime();
        }
        writeWindow(currentPercent());
    }

    /** 摘掉窗口引用；宿主销毁时调，可重复调用。 */
    public void release() {
        window = null;
    }

    // ---------------- 查询 ----------------

    /** 当前是不是自动档。 */
    public boolean isAuto() {
        return BrightnessPolicy.isAuto(settings.load());
    }

    /** 当前实际生效的百分比（自动档按最近一次日夜档折算）。 */
    public int currentPercent() {
        return BrightnessPolicy.resolve(isNight(), settings.load());
    }

    /** 最近一次收到的档是不是夜间。 */
    public boolean isNight() {
        return DayNightHelper.isNightMode(lastMode);
    }

    // ---------------- 手动设置 ----------------

    /**
     * 手动设定亮度：越界自动钳制，落盘并立即生效。
     *
     * @param percent 目标百分比
     * @return true 表示已落盘且回读一致
     */
    public boolean setPercent(int percent) {
        int target = BrightnessPolicy.clamp(percent);
        boolean ok = settings.saveAndVerify(target);
        writeWindow(currentPercent());
        return ok;
    }

    /** 切回「跟随日夜」，并立即按当前档写一次窗口。 */
    public boolean setAuto() {
        boolean ok = settings.saveAndVerify(BrightnessPolicy.AUTO);
        writeWindow(currentPercent());
        return ok;
    }

    /** 在现有值上单步调整：自动档从「此刻自动值」起步，不会先跳回某个默认数。 */
    public boolean step(int delta) {
        int base = currentPercent();
        return setPercent(BrightnessPolicy.step(base, delta));
    }

    // ---------------- 窗口写入（唯一碰 LayoutParams 的地方） ----------------

    /**
     * 写窗口亮度。
     *
     * <p>窗口为空（单测 / 非 Activity 场景）时静默跳过：亮度配置照常落盘，
     * 下次进桌面自然生效，不因为拿不到窗口就抛异常。
     *
     * @param percent 百分比，越界由 {@link BrightnessPolicy#fraction(int)} 钳制
     */
    private void writeWindow(int percent) {
        Window target = window;
        if (target == null) {
            return;
        }
        try {
            WindowManager.LayoutParams params = target.getAttributes();
            if (params == null) {
                return;
            }
            params.screenBrightness = BrightnessPolicy.fraction(percent);
            target.setAttributes(params);
        } catch (RuntimeException e) {
            // 窗口正在销毁 / 某些固件拒绝改属性：亮度退回系统档，界面仍可用
            window = null;
        }
    }

    /** 沿 Context 包装链找宿主 Activity（Dialog 里挂的 View，getContext() 常是 ContextThemeWrapper）。 */
    private static Activity findActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return current instanceof Activity ? (Activity) current : null;
    }
}
