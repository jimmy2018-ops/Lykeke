package com.lykeke.launcher.ui;

import com.lykeke.launcher.camera360.Camera360SettingsStore;
import com.lykeke.launcher.camera360.ICamera360Settings;

/**
 * 360 触发设置页的编辑草稿（纯 Java，零 android import，可单测）。
 *
 * <p>照 {@link HudSettingsDraft} 的范式：把「切哪个开关、延时选哪档、够不够格保存」
 * 这些状态判定从 View 里搬出来，页面类只做「绑事件 + 刷界面」。
 *
 * <p><b>为什么必须有草稿</b>：五个开关如果直接读写落盘，用户每点一下就写一次闪存，
 * 老车机上熄火瞬间的写入次数越少越好；而且「点了取消」就没法回滚。草稿让整页只在
 * 按保存时落盘一次。
 */
public final class Camera360SettingsDraft {

    private boolean autoTriggerEnabled;
    private boolean openOnD;
    private boolean closeOnNp;
    private boolean openOnRadar;
    private boolean openOnTurnSignal;
    private int delayIndex;

    /**
     *
     * @param autoTriggerEnabled R 档自动开
     * @param openOnD            D 档自动开
     * @param closeOnNp          N / P 档自动关
     * @param openOnRadar        雷达触发开
     * @param delayIndex         延时档下标，越界钳到合法值
     */
    public Camera360SettingsDraft(boolean autoTriggerEnabled, boolean openOnD,
                                  boolean closeOnNp, boolean openOnRadar, int delayIndex) {
        this(autoTriggerEnabled, openOnD, closeOnNp, openOnRadar, false, delayIndex);
    }

    /**
     *
     * @param openOnTurnSignal 转向灯触发开
     */
    public Camera360SettingsDraft(boolean autoTriggerEnabled, boolean openOnD,
                                  boolean closeOnNp, boolean openOnRadar,
                                  boolean openOnTurnSignal, int delayIndex) {
        this.autoTriggerEnabled = autoTriggerEnabled;
        this.openOnD = openOnD;
        this.closeOnNp = closeOnNp;
        this.openOnRadar = openOnRadar;
        this.openOnTurnSignal = openOnTurnSignal;
        this.delayIndex = ICamera360Settings.TriggerDelay.clampIndex(delayIndex);
    }

    /** 按已落盘配置建草稿；配置为 null 时是「只有 R 档开，其余出厂默认」。 */
    public static Camera360SettingsDraft from(ICamera360Settings.Camera360Config config) {
        if (config == null) {
            return new Camera360SettingsDraft(true, false, false, false, false, 1);
        }
        return new Camera360SettingsDraft(config.autoTriggerEnabled, config.openOnD,
                config.closeOnNp, config.openOnRadar, config.openOnTurnSignal,
                ICamera360Settings.TriggerDelay.indexOf(config.triggerDelayMs));
    }

    // ---------------- 读 ----------------

    public boolean autoTriggerEnabled() {
        return autoTriggerEnabled;
    }

    public boolean openOnD() {
        return openOnD;
    }

    public boolean closeOnNp() {
        return closeOnNp;
    }

    public boolean openOnRadar() {
        return openOnRadar;
    }

    public boolean openOnTurnSignal() {
        return openOnTurnSignal;
    }

    /** 当前选中的延时档下标（恒在合法范围内）。 */
    public int delayIndex() {
        return delayIndex;
    }

    /** 当前选中的延时毫秒值。 */
    public int delayMs() {
        return ICamera360Settings.TriggerDelay.valueAt(delayIndex);
    }

    // ---------------- 改 ----------------

    /** 开关取反；下标 0=R 档 / 1=D 档 / 2=N·P 档 / 3=雷达 / 4=转向灯，未知下标忽略。 */
    public void toggle(int which) {
        if (which == 0) {
            autoTriggerEnabled = !autoTriggerEnabled;
        } else if (which == 1) {
            openOnD = !openOnD;
        } else if (which == 2) {
            closeOnNp = !closeOnNp;
        } else if (which == 3) {
            openOnRadar = !openOnRadar;
        } else if (which == 4) {
            openOnTurnSignal = !openOnTurnSignal;
        }
    }

    /** 选延时档；越界钳到合法下标，不让草稿进入不存在的状态。 */
    public void selectDelayIndex(int index) {
        delayIndex = ICamera360Settings.TriggerDelay.clampIndex(index);
    }

    /** 恢复出厂：只有 R 档自动开 + 默认延时，四个新开关（含转向灯）关。 */
    public void reset() {
        autoTriggerEnabled = true;
        openOnD = false;
        closeOnNp = false;
        openOnRadar = false;
        openOnTurnSignal = false;
        delayIndex = ICamera360Settings.TriggerDelay.indexOf(
                Camera360SettingsStore.DEFAULT_TRIGGER_DELAY_MS);
    }

    /** 导出给契约的快照。 */
    public ICamera360Settings.Camera360Config toConfig() {
        return new ICamera360Settings.Camera360Config(autoTriggerEnabled, openOnD,
                closeOnNp, openOnRadar, delayMs(), openOnTurnSignal);
    }

    /**
     * 草稿是否与已落盘配置逐项一致（用于「有没有改动」提示与保存后的回读核对）。
     *
     * @param config 已落盘配置；null 视为不一致
     */
    public boolean matches(ICamera360Settings.Camera360Config config) {
        return config != null
                && config.autoTriggerEnabled == autoTriggerEnabled
                && config.openOnD == openOnD
                && config.closeOnNp == closeOnNp
                && config.openOnRadar == openOnRadar
                && config.openOnTurnSignal == openOnTurnSignal
                && ICamera360Settings.TriggerDelay.indexOf(config.triggerDelayMs) == delayIndex;
    }
}
