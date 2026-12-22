package com.lykeke.launcher.daynight;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 日夜模式的应用端（domain 层）。
 *
 * <p>控制器算出「现在是日还是夜」之后交给本类落地：本类只负责
 * <ol>
 *   <li><b>通知界面刷新</b>：向注册了 {@link IDayNightController.Listener} 的界面派发
 *       {@link IDayNightController.Listener#onModeChanged(int)}，界面自己去换背景与卡片配色；</li>
 *   <li><b>读系统 UiMode</b>：从当前配置读 {@link Configuration#uiMode} 的夜间位，
 *       作为「传感器跟随」档的运行时信号源；</li>
 *       通过 {@link IDayNightSystemWriter} 把日夜决定写进 ECarXCarSystemsettingManager，
 *       让车机 HMI 也跟着切换。writer 为 null（非 820A / 能力门关闭）时跳过，不影响应用内切换。</li>
 * </ol>
 *
 * <p><b>为什么不去写系统 UiMode</b>：{@code UiModeManager#setNightMode} 需要
 * {@code MODIFY_DAY_NIGHT_MODE}（signature|privileged 级），本工程不依赖平台签名，
 * 见 docs/ARCHITECTURE.md 第 5 节「明确不做」。820A 车控的
 * {@code ECarXCarSystemsettingManager.CB_DayNightMode} 走 WRITE_SECURE_SETTINGS，
 * 是另一条路，能力门把守，只在 820A 实机上生效。
 *
 * <p>分层：本类不碰 View、不落盘、不判系统版本；Context 只用来读配置，
 * 为 null 时（单测 / 演示态）一律返回 {@link DayNightHelper#MODE_UNSET}。
 *
 * <p>回调同步派发在调用线程：生产调用方（Activity / BroadcastReceiver）都在主线程，
 * 界面可以直接改视图，不需要再切线程。
 */
public final class DayNightApplier {

    /** 错误文案兜底：调用方传空时用它，保证 {@code onError} 不收到 null。 */
    private static final String REASON_FALLBACK = "日夜模式应用失败";

    /** 只用于读系统 UiMode；为 null 表示没有系统信号源。 */
    private final Context appContext;

    /**
     * 可选的 820A 系统昼夜模式写入器；null 表示非 820A（能力门关），
     * apply() 跳过系统写，应用内日夜切换照常。
     */
    private final IDayNightSystemWriter systemWriter;

    private final List<IDayNightController.Listener> listeners =
            new CopyOnWriteArrayList<IDayNightController.Listener>();

    /** 最近一次真正派发出去的模式，用于去重。 */
    private volatile int appliedMode = DayNightHelper.MODE_UNSET;

    /**
     * @param context 任意 Context；为 null 时退化为纯通知（读不到系统 UiMode）
     */
    public DayNightApplier(Context context) {
        this(context, null);
    }

    /**
     * {@code EcarxSystemSettingWriter}，否则传 null。
     *
     * @param context 任意 Context；为 null 时退化为纯通知
     * @param systemWriter 可选系统写入器；null 表示无车控写通路，跳过
     */
    DayNightApplier(Context context, IDayNightSystemWriter systemWriter) {
        this.appContext = context != null ? context.getApplicationContext() : null;
        this.systemWriter = systemWriter;
    }

    // ---------------- 监听 ----------------

    /**
     * 注册界面回调；新注册者立刻拿到当前模式（与 ARCHITECTURE 2.8 节「新注册者立刻拿到当前值」一致）。
     *
     * @param l 界面回调，可为 null；重复注册同一实例不会重复回调
     */
    public void addListener(IDayNightController.Listener l) {
        if (l == null || listeners.contains(l)) {
            return;
        }
        listeners.add(l);
        int current = appliedMode;
        if (DayNightHelper.isValidMode(current)) {
            l.onModeChanged(current);
        }
    }

    /** 摘掉界面回调；页面销毁时必须调，否则回调会指向已释放的视图。 */
    public void removeListener(IDayNightController.Listener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    /** 摘掉全部回调（控制器 stop 时调用）。 */
    public void clearListeners() {
        listeners.clear();
    }

    // ---------------- 应用 ----------------

    /**
     * 最近一次真正应用出去的模式。
     *
     * 而「整条」包含两件事——落盘不动、界面不翻。落盘那一半读 {@code DayNightSettings}
     * 就够，界面那一半得看本类记下的档：它是**派发之前**的那道门，测试若只盯监听者的数组，
     * 一旦将来有人把派发改成先动 View 再记档，就验不出「应用端有没有被改」。
     *
     * <p>包内可见即可测，不对外开成公开 API（同 {@code AmapBridge#hasAnyListener} 的口径）。
     *
     * @return {@code 0} 日 / {@code 1} 夜 / {@code -1} 还没应用过任何一档
     */
    int appliedMode() {
        return appliedMode;
    }

    /**
     * 应用一个模式并通知界面；能力门开时同步写 820A 系统设置。
     *
     * @param mode {@code 0} 日 / {@code 1} 夜；其它值直接忽略
     * @return true 表示模式确实发生了变化并已派发
     */
    public boolean apply(int mode) {
        if (!DayNightHelper.isValidMode(mode)) {
            return false;
        }
        boolean changed = mode != appliedMode;
        appliedMode = mode;
        if (changed) {
            for (IDayNightController.Listener l : listeners) {
                l.onModeChanged(mode);
            }
            // 820A 能力门开时把日夜决定写进车控系统设置（WRITE_SECURE_SETTINGS 路径）
            if (systemWriter != null) {
                try {
                    systemWriter.write(mode);
                } catch (Throwable ignored) {
                    // 反射失败不影响界面已经完成的切换
                }
            }
        }
        return changed;
    }

    /**
     * 把一条人话错误说明派发给界面。
     *
     * @param reason 说明文案；空串或 null 时用兜底文案
     */
    public void reportError(String reason) {
        String text = reason != null && reason.length() > 0 ? reason : REASON_FALLBACK;
        for (IDayNightController.Listener l : listeners) {
            l.onError(text);
        }
    }

    // ---------------- 系统 UiMode（只读） ----------------

    /**
     * 系统当前配置里的日夜模式。
     *
     * @return {@code 0} 日 / {@code 1} 夜 / {@code -1} 系统没有给出夜间位
     */
    public int systemNightMode() {
        Configuration config = configuration();
        if (config == null) {
            return DayNightHelper.MODE_UNSET;
        }
        int uiMode = config.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (uiMode == Configuration.UI_MODE_NIGHT_YES) {
            return DayNightHelper.MODE_NIGHT;
        }
        if (uiMode == Configuration.UI_MODE_NIGHT_NO) {
            return DayNightHelper.MODE_DAY;
        }
        return DayNightHelper.MODE_UNSET;
    }

    /**
     * 本机是否有可跟随的系统日夜信号（高档车机的光感会体现在系统 UiMode 上）。
     *
     * <p>低档车机 {@code uiMode} 恒为 {@code UI_MODE_NIGHT_UNDEFINED}，此时返回 false，
     * 控制器据此把「传感器跟随」降级为纯定时。
     */
    public boolean hasSystemUiMode() {
        return DayNightHelper.isValidMode(systemNightMode());
    }

    /** 取当前配置；拿不到（无 Context / 系统异常）返回 null。 */
    private Configuration configuration() {
        if (appContext == null) {
            return null;
        }
        try {
            Resources res = appContext.getResources();
            return res != null ? res.getConfiguration() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
