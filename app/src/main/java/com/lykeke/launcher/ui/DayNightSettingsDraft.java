package com.lykeke.launcher.ui;

import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.DayNightSettings;

/**
 * 日夜设置页的编辑草稿（纯 Java，零 android import，可单测）。
 *
 * 免得版面代码一加就撞 500 行门槛）。状态判定不该藏在 View 里——那既测不了，
 * 也容易被下一次改版顺手改出第二套校验。</p>
 *
 * <p>只做三件事：三态切换（非法档回落默认）、字段步进（小时 24 环绕 / 分钟 60 环绕）、
 * 合法性判定（唯一口径 {@link DayNightSettings#isValidTime}）。</p>
 *
 * <p><b>兼容</b>：对外形态与拆分前完全一致（构造参数、方法名、{@code static}
 * 工具方法），{@code DayNightSettingsPageTest} 只需换类型名，断言一条不改。</p>
 */
public final class DayNightSettingsDraft {

    /** 一天的小时数 / 一小时的分钟数，步进环绕用。 */
    public static final int HOURS_PER_DAY = 24;
    public static final int MINUTES_PER_HOUR = 60;

    private int mode;
    private int dayHour;
    private int dayMinute;
    private int nightHour;
    private int nightMinute;

    /**
     * @param mode        调度模式，非法值回落 {@link DayNightSettings#DEFAULT_SCHEDULE_MODE}
     * @param dayHour     日间小时，越界钳到 0~23
     * @param dayMinute   日间分钟，越界钳到 0~59
     * @param nightHour   夜间小时，越界钳到 0~23
     * @param nightMinute 夜间分钟，越界钳到 0~59
     */
    public DayNightSettingsDraft(int mode, int dayHour, int dayMinute, int nightHour,
                                 int nightMinute) {
        this.mode = DayNightSettings.normalizeScheduleMode(mode);
        this.dayHour = clamp(dayHour, HOURS_PER_DAY);
        this.dayMinute = clamp(dayMinute, MINUTES_PER_HOUR);
        this.nightHour = clamp(nightHour, HOURS_PER_DAY);
        this.nightMinute = clamp(nightMinute, MINUTES_PER_HOUR);
    }

    /** 按控制器当前落盘值建草稿；控制器为空时用默认 06:00 / 18:00 + 默认档。 */
    public static DayNightSettingsDraft from(DayNightController controller) {
        if (controller == null) {
            return new DayNightSettingsDraft(DayNightSettings.DEFAULT_SCHEDULE_MODE,
                    DayNightHelper.DAY_START_HOUR, DayNightHelper.DAY_START_MINUTE,
                    DayNightHelper.NIGHT_START_HOUR, DayNightHelper.NIGHT_START_MINUTE);
        }
        return new DayNightSettingsDraft(controller.scheduleMode(), controller.dayStartHour(),
                controller.dayStartMinute(), controller.nightStartHour(),
                controller.nightStartMinute());
    }

    public int mode() {
        return mode;
    }

    public int dayHour() {
        return dayHour;
    }

    public int dayMinute() {
        return dayMinute;
    }

    public int nightHour() {
        return nightHour;
    }

    public int nightMinute() {
        return nightMinute;
    }

    /** 切档；非法值回落默认档，不让草稿进入一个不存在的状态。 */
    public void selectMode(int mode) {
        this.mode = DayNightSettings.normalizeScheduleMode(mode);
    }

    public void stepDayHour(int delta) {
        dayHour = wrap(dayHour + delta, HOURS_PER_DAY);
    }

    public void stepDayMinute(int delta) {
        dayMinute = wrap(dayMinute + delta, MINUTES_PER_HOUR);
    }

    public void stepNightHour(int delta) {
        nightHour = wrap(nightHour + delta, HOURS_PER_DAY);
    }

    public void stepNightMinute(int delta) {
        nightMinute = wrap(nightMinute + delta, MINUTES_PER_HOUR);
    }

    /** 两个起点相同或时分越界都算非法；口径只在 {@link DayNightSettings#isValidTime}。 */
    public boolean isValidTime() {
        return DayNightSettings.isValidTime(dayHour, dayMinute, nightHour, nightMinute);
    }

    /** 越界钳制：外部传入的脏值（旧版本残留、手改配置）折回合法区间。 */
    public static int clamp(int value, int range) {
        if (value < 0) {
            return 0;
        }
        return value >= range ? range - 1 : value;
    }

    /** 步进环绕：23 加一回到 0，0 减一回 23。 */
    public static int wrap(int value, int range) {
        int wrapped = value % range;
        return wrapped < 0 ? wrapped + range : wrapped;
    }
}
