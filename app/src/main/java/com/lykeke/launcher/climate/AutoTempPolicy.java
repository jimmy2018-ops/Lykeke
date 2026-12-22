package com.lykeke.launcher.climate;

/**
 *
 * <p>依据是<b>车内外温差</b>：车外比车内舒适点热得越多，越需要制冷；
 * 冷得越多，越需要制热。温差落在中间区间则不动，避免无谓地反复调。
 *
 * <p><b>「车内」这一侧用乘员舱舒适点（{@value #COMFORT_TEMP_C}℃）作参照</b>：
 * 本批次只接入了车外温度信号，没有独立的车内温度信号；用 22℃ 这个通用舒适点
 * 作为车内基准，比凭感觉编一个温度可靠，也让规则只依赖一个真实输入。
 * 这一条写在这里，避免以后有人误以为车内温度是实测值。
 *
 * <p>两条边界都是「同一次调整」的判据：温差达到阈值才动一次，
 * 每次把设定温度朝舒适方向挪半步、风量抬高一档，越界由
 * {@link ClimateState#clampTemp} / {@link ClimateState#clampFan} 收口。
 *
 * <p>本类是**实验性**功能的核心规则，只做「算目标值」，不碰任何写入口。
 */
public final class AutoTempPolicy {

    /** 乘员舱舒适温度（℃）：车外温度与它比出温差。 */
    public static final float COMFORT_TEMP_C = 22f;

    /** 制冷阈值：车外比舒适点高过这个值才调。 */
    public static final float HOT_DELTA_C = 5f;

    /** 制热阈值：车外比舒适点低过这个值才调。 */
    public static final float COLD_DELTA_C = -5f;

    /** 每次调整的设定温度步进（℃），与空调面板同一步进。 */
    public static final float TEMP_STEP_C = ClimateState.TEMP_STEP;

    /** 一次调整的目标值（不可变）。 */
    public static final class Target {

        /** 目标主驾温度（℃）。 */
        public final float tempC;
        /** 目标风量档位。 */
        public final int fanLevel;

        Target(float tempC, int fanLevel) {
            this.tempC = tempC;
            this.fanLevel = fanLevel;
        }
    }

    private AutoTempPolicy() {
    }

    /**
     * 算一次自动调温的目标值。
     *
     * @param setTempC     当前主驾设定温度（℃）
     * @param fanLevel     当前风量档位
     * @param outsideTempC 车外温度（℃）
     * @return 需要调整时返回目标值；温差在中间区间、无需调整时返回 {@code null}
     */
    public static Target adjust(float setTempC, int fanLevel, float outsideTempC) {
        float delta = outsideTempC - COMFORT_TEMP_C;
        int fanTarget = ClimateState.clampFan(fanLevel + 1);
        if (delta >= HOT_DELTA_C) {
            return new Target(coolTarget(setTempC), fanTarget);
        }
        if (delta <= COLD_DELTA_C) {
            return new Target(warmTarget(setTempC), fanTarget);
        }
        return null;
    }

    /** 车外偏热：设定温度朝下挪半步（制冷），再钳制到契约区间。 */
    private static float coolTarget(float setTempC) {
        return ClimateState.clampTemp(ClimateState.snapToStep(setTempC - TEMP_STEP_C));
    }

    /** 车外偏冷：设定温度朝上挪半步（制热），再钳制到契约区间。 */
    private static float warmTarget(float setTempC) {
        return ClimateState.clampTemp(ClimateState.snapToStep(setTempC + TEMP_STEP_C));
    }
}
