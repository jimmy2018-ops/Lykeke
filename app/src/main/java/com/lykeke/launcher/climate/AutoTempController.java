package com.lykeke.launcher.climate;

import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p>一个开关：开启后，按车内外温差自动调设定温度与风量。
 * <b>默认关闭</b>——它是实验性功能，行为可能随固件与信号质量变化，不默认替用户做决定。
 *
 * <p><b>无车外温度信号时置灰</b>：本机拿不到车外温度时 {@link #isAvailable()} 为 false，
 * 开关置灰并给出 {@link #unavailableReason()}，<b>不拿编出来的温度当依据</b>。
 *
 * <p><b>不新增指令通道</b>：调温走既有 {@link IHvacController#setTempDriver} /
 * {@link IHvacController#setFanSpeed}，与整屏面板、横向快控条同一条通路。
 *
 * <p><b>节拍由本类自己持有</b>：开关打开就按 {@link #TICK_INTERVAL_MS} 跑
 * {@link #tick()}，关掉就停。没有这个节拍，开关写得进存储但永远不会调温——
 * 「能点亮但没反应」是最难查的一类空实现。宿主在离屏时必须调 {@link #stop()}。
 *
 * <p>开关状态即时落盘，熄火断电不丢。调温规则本身在 {@link AutoTempPolicy}，
 * 本类只负责「读车外温度 → 调一次 → 下发」，不重复实现规则。
 */
public final class AutoTempController {

    /** 开关落盘键。 */
    public static final String KEY_ENABLED = "auto_temp_enabled";

    /**
     * 调温节拍间隔（毫秒）。
     *
     * <p>车内外温度是慢变量，30 秒一次足够；按帧跑只会白烧电。
     */
    static final long TICK_INTERVAL_MS = 30_000L;

    private final IHvacController controller;
    private OutsideTempSignalSource outsideSource;
    private final ISettingsStore storage;

    private volatile boolean enabled;

    /** 节拍器（主线程）。 */
    private final Handler ticker = new Handler(Looper.getMainLooper());

    /** 节拍任务：跑一次 {@link #tick()} 再排下一次。 */
    private final Runnable tickTask = new Runnable() {
        @Override
        public void run() {
            tick();
            ticker.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    /**
     * @param controller    空调写入口；为 null 时调温不生效
     * @param outsideSource 车外温度信号源；为 null 时按不可用处理
     * @param storage       开关落盘源；为 null 时开关只存内存
     */
    public AutoTempController(IHvacController controller, OutsideTempSignalSource outsideSource,
                              ISettingsStore storage) {
        this.controller = controller;
        this.outsideSource = outsideSource != null
                ? outsideSource : OutsideTempSignalSource.UNAVAILABLE;
        this.storage = storage;
        // 默认关：实验性功能不默认替用户开启
        this.enabled = storage != null && storage.getBoolean(KEY_ENABLED, false);
    }

    /** 开关当前是否开启（默认关）。 */
    public boolean isEnabled() {
        return enabled;
    }

    /** 本机是否具备车外温度信号。 */
    public boolean isAvailable() {
        return outsideSource.isReady();
    }

    /** 车外温度信号缺失时给人话原因；可用时返回空串。 */
    public String unavailableReason() {
        return isAvailable() ? "" : "本机没有车外温度信号，自动调温不可用";
    }

    /**
     * 换装车外温度信号源（将来探到真实温度通道后注入）。
     *
     * @param source 新信号源；null 回落到 {@link OutsideTempSignalSource#UNAVAILABLE}
     */
    public void setSignalSource(OutsideTempSignalSource source) {
        this.outsideSource = source != null ? source : OutsideTempSignalSource.UNAVAILABLE;
    }

    /**
     * 开 / 关自动调温。
     *
     * <p>开：立刻跑一次节拍并排下一次；关：停掉节拍。
     *
     * @param on 目标开关状态
     * @return true 表示状态已变更并落盘；无变化或无存储时按当前值返回
     */
    public boolean setEnabled(boolean on) {
        if (on == enabled) {
            return true;
        }
        enabled = on;
        if (storage != null) {
            storage.putBoolean(KEY_ENABLED, on);
        }
        if (on) {
            start();
        } else {
            stop();
        }
        return true;
    }

    /** 起节拍（幂等）；宿主进屏且开关原本就开着时调它。 */
    public void start() {
        ticker.removeCallbacks(tickTask);
        if (enabled) {
            ticker.post(tickTask);
        }
    }

    /** 停节拍（幂等）；宿主离屏时必须调，别让一个关掉的页面继续调温。 */
    public void stop() {
        ticker.removeCallbacks(tickTask);
    }

    /**
     * 走一次调温节拍（由定时器或触发点调用）。
     *
     * <p>三道闸门缺一不可：开关开着、车外温度信号可用、空调本身开着。
     * 任一条不满足就不动，返回 false，不假装调过了。
     *
     * @return true 表示这次真的做了调整并下发
     */
    public boolean tick() {
        if (!enabled || !isAvailable() || controller == null) {
            return false;
        }
        ClimateState state = controller.getState();
        if (!state.power) {
            return false;
        }
        Float outside = outsideSource.outsideTempC();
        if (outside == null) {
            return false;
        }
        AutoTempPolicy.Target target =
                AutoTempPolicy.adjust(state.driverTemp, state.fanLevel, outside);
        if (target == null) {
            return false;
        }
        controller.setTempDriver(HvacController.toTenths(target.tempC));
        controller.setFanSpeed(target.fanLevel);
        return true;
    }
}
