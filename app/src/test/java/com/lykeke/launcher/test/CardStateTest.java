package com.lykeke.launcher.test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.CardRowMapper;
import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.lighting.LightingSnapshot;

import org.junit.Test;

/**
 * 卡片族状态映射单测。被测对象只有 {@link CardStateMapper}（纯 Java，零 Android 依赖）。
 */
public class CardStateTest {

    // ------------------------------------------------------------ 胎压分级阈值

    @Test
    public void tireGradingBoundaries() {
        assertEquals(CardStateMapper.TIRE_OFFLINE, CardStateMapper.classifyTire(0f));
        assertEquals(CardStateMapper.TIRE_OFFLINE, CardStateMapper.classifyTire(-1f));
        assertEquals(CardStateMapper.TIRE_OFFLINE, CardStateMapper.classifyTire(Float.NaN));
        assertEquals(CardStateMapper.TIRE_DANGER, CardStateMapper.classifyTire(1.79f));
        assertEquals(CardStateMapper.TIRE_WARN, CardStateMapper.classifyTire(1.8f));
        assertEquals(CardStateMapper.TIRE_WARN, CardStateMapper.classifyTire(1.81f));
        assertEquals(CardStateMapper.TIRE_WARN, CardStateMapper.classifyTire(1.99f));
        assertEquals(CardStateMapper.TIRE_NORMAL, CardStateMapper.classifyTire(2.0f));
        assertEquals(CardStateMapper.TIRE_NORMAL, CardStateMapper.classifyTire(2.8f));
        assertEquals(CardStateMapper.TIRE_WARN, CardStateMapper.classifyTire(2.81f));
        assertEquals(CardStateMapper.TIRE_WARN, CardStateMapper.classifyTire(2.99f));
        assertEquals(CardStateMapper.TIRE_WARN, CardStateMapper.classifyTire(3.0f));
        assertEquals(CardStateMapper.TIRE_DANGER, CardStateMapper.classifyTire(3.01f));
    }

    @Test
    public void tireGradingTakesWorstAndOffline() {
        float[] mixed = {2.2f, 3.2f, 2.5f, 0f};
        int[] statuses = CardStateMapper.classifyTires(mixed);
        assertEquals(4, statuses.length);
        assertEquals(CardStateMapper.TIRE_NORMAL, statuses[0]);
        assertEquals(CardStateMapper.TIRE_DANGER, statuses[1]);
        assertEquals(CardStateMapper.TIRE_NORMAL, statuses[2]);
        assertEquals(CardStateMapper.TIRE_OFFLINE, statuses[3]);
        assertEquals(CardStateMapper.TIRE_DANGER, CardStateMapper.worstTireStatus(statuses));
        assertEquals(CardStateMapper.TIRE_OFFLINE, CardStateMapper.worstTireStatus(null));
    }

    // ------------------------------------------------------------ 单位换算往返

    @Test
    public void pressureConversionRoundTrip() {
        float[] samples = {0f, 2.0f, 2.3f, 2.5f, 3.0f};
        for (float bar : samples) {
            float psi = CardStateMapper.convertPressure(bar, CardStateMapper.UNIT_BAR, CardStateMapper.UNIT_PSI);
            float back = CardStateMapper.convertPressure(psi, CardStateMapper.UNIT_PSI, CardStateMapper.UNIT_BAR);
            assertEquals(bar, back, 0.0001f);

            float kpa = CardStateMapper.convertPressure(bar, CardStateMapper.UNIT_BAR, CardStateMapper.UNIT_KPA);
            float backKpa = CardStateMapper.convertPressure(kpa, CardStateMapper.UNIT_KPA, CardStateMapper.UNIT_BAR);
            assertEquals(bar, backKpa, 0.0001f);
        }
    }

    @Test
    public void pressureConversionKnownValues() {
        assertEquals(2.0f, CardStateMapper.convertPressure(200f, CardStateMapper.UNIT_KPA,
                CardStateMapper.UNIT_BAR), 0.0001f);
        assertEquals(14.5038f, CardStateMapper.convertBarTo(1f, CardStateMapper.UNIT_PSI), 0.0001f);
        assertEquals(100f, CardStateMapper.convertBarTo(1f, CardStateMapper.UNIT_KPA), 0.0001f);
        assertEquals(1f, CardStateMapper.convertPressure(1f, CardStateMapper.UNIT_BAR,
                CardStateMapper.UNIT_BAR), 0.0001f);
        assertEquals(2.5f, CardStateMapper.convertPressure(2.5f, 99, 98), 0.0001f);
    }

    @Test
    public void formatPressureUsesUnitAndPlaceholder() {
        assertEquals("2.5", CardStateMapper.formatPressure(2.5f, CardStateMapper.UNIT_BAR));
        assertEquals("36.3", CardStateMapper.formatPressure(2.5f, CardStateMapper.UNIT_PSI));
        assertEquals("250.0", CardStateMapper.formatPressure(2.5f, CardStateMapper.UNIT_KPA));
        assertEquals("--", CardStateMapper.formatPressure(0f, CardStateMapper.UNIT_BAR));
        assertEquals("--", CardStateMapper.formatPressure(Float.NaN, CardStateMapper.UNIT_KPA));
    }

    // ------------------------------------------------------------ 快捷卡索引越界

    @Test
    public void quickIndexRejectsOutOfRange() {
        assertTrue(CardStateMapper.isValidQuickIndex(0));
        assertTrue(CardStateMapper.isValidQuickIndex(3));
        assertFalse(CardStateMapper.isValidQuickIndex(-1));
        assertFalse(CardStateMapper.isValidQuickIndex(4));
        assertFalse(CardStateMapper.isValidQuickIndex(Integer.MIN_VALUE));
        assertEquals(0, CardStateMapper.clampQuickIndex(-5));
        assertEquals(3, CardStateMapper.clampQuickIndex(9));
        assertEquals(2, CardStateMapper.clampQuickIndex(2));
    }

    // ------------------------------------------------------------ 声波电平钳制

    @Test
    public void waveLevelClamped() {
        assertEquals(0f, CardStateMapper.clampLevel(-0.5f), 0f);
        assertEquals(1f, CardStateMapper.clampLevel(1.5f), 0f);
        assertEquals(0f, CardStateMapper.clampLevel(0f), 0f);
        assertEquals(1f, CardStateMapper.clampLevel(1f), 0f);
        assertEquals(0.5f, CardStateMapper.clampLevel(0.5f), 0f);
        assertEquals(0f, CardStateMapper.clampLevel(Float.NaN), 0f);
        assertEquals(1f, CardStateMapper.clampLevel(Float.POSITIVE_INFINITY), 0f);
        assertEquals(0f, CardStateMapper.clampLevel(Float.NEGATIVE_INFINITY), 0f);
    }

    @Test
    public void waveLevelsArrayClampedToFiveBars() {
        float[] out = CardStateMapper.clampLevels(new float[]{-0.5f, 0.2f, 1.5f, 0f, 0.9f});
        assertEquals(5, out.length);
        assertArrayEquals(new float[]{0f, 0.2f, 1f, 0f, 0.9f}, out, 0f);
        float[] shortOut = CardStateMapper.clampLevels(new float[]{0.5f});
        assertEquals(5, shortOut.length);
        assertArrayEquals(new float[]{0.5f, 0f, 0f, 0f, 0f}, shortOut, 0f);
        float[] nullOut = CardStateMapper.clampLevels(null);
        assertArrayEquals(new float[]{0f, 0f, 0f, 0f, 0f}, nullOut, 0f);
    }

    // ------------------------------------------------------------ 空 / 异常输入

    @Test
    public void nullAndInvalidInputsDoNotThrow() {
        int[] nullTires = CardStateMapper.classifyTires(null);
        assertEquals(CardStateMapper.TIRE_WHEEL_COUNT, nullTires.length);
        for (int status : nullTires) {
            assertEquals(CardStateMapper.TIRE_OFFLINE, status);
        }
        int[] shortTires = CardStateMapper.classifyTires(new float[]{2.2f});
        assertEquals(CardStateMapper.TIRE_NORMAL, shortTires[0]);
        assertEquals(CardStateMapper.TIRE_OFFLINE, shortTires[1]);
        assertEquals(CardStateMapper.TIRE_OFFLINE, shortTires[3]);

        assertEquals("--", CardStateMapper.tireStatusText(TestCardText.source(), -7));
        assertEquals(R.color.tire_status_offline, CardStateMapper.tireStatusColorRes(-7));
        assertEquals("--", CardStateMapper.wheelName(TestCardText.source(), 9));
        assertEquals("--", CardStateMapper.unitLabel(9));
        assertFalse(CardStateMapper.isValidUnit(-1));
        assertEquals(0.04f, CardStateMapper.minVisibleLevel(), 0f);
    }

    // ------------------------------------------------------------ 车辆状态文本

    @Test
    public void vehicleStatusTextMapping() {
        assertEquals("P", CardStateMapper.gearText(CardStateMapper.GEAR_P));
        assertEquals("R", CardStateMapper.gearText(CardStateMapper.GEAR_R));
        assertEquals("N", CardStateMapper.gearText(CardStateMapper.GEAR_N));
        assertEquals("D", CardStateMapper.gearText(CardStateMapper.GEAR_D));
        assertEquals("--", CardStateMapper.gearText(42));

        assertEquals("已拉紧", CardStateMapper.handBrakeText(TestCardText.source(), true));
        assertEquals("已释放", CardStateMapper.handBrakeText(TestCardText.source(), false));

        assertEquals("--", CardStateMapper.doorSummaryText(TestCardText.source(), -1, 0));
        assertEquals("--", CardStateMapper.doorSummaryText(TestCardText.source(), 0, -1));
        assertEquals("--", CardStateMapper.doorSummaryText(TestCardText.source(), -1, -1));
        assertEquals("已关好", CardStateMapper.doorSummaryText(TestCardText.source(), 0, 0));
        assertEquals("2门未关·1窗未关", CardStateMapper.doorSummaryText(TestCardText.source(), 2, 1));

        assertEquals("--", CardStateMapper.rangeText(-1));
        assertEquals("0 km", CardStateMapper.rangeText(0));
        assertEquals("320 km", CardStateMapper.rangeText(320));

        assertEquals("--", CardStateMapper.batteryText(-1));
        assertEquals("0%", CardStateMapper.batteryText(0));
        assertEquals("76%", CardStateMapper.batteryText(76));
        assertEquals("100%", CardStateMapper.batteryText(150));
    }

    @Test
    public void tireStatusTextAndColorMapping() {
        assertEquals("正常", CardStateMapper.tireStatusText(TestCardText.source(), CardStateMapper.TIRE_NORMAL));
        assertEquals("警告", CardStateMapper.tireStatusText(TestCardText.source(), CardStateMapper.TIRE_WARN));
        assertEquals("危险", CardStateMapper.tireStatusText(TestCardText.source(), CardStateMapper.TIRE_DANGER));
        assertEquals("离线", CardStateMapper.tireStatusText(TestCardText.source(), CardStateMapper.TIRE_OFFLINE));

        // 档位 → 令牌（色值本体在 colors.xml，这里的断言只钉住「哪一档映射到哪一个令牌」）
        assertEquals(R.color.tire_status_normal,
                CardStateMapper.tireStatusColorRes(CardStateMapper.TIRE_NORMAL));
        assertEquals(R.color.tire_status_warn,
                CardStateMapper.tireStatusColorRes(CardStateMapper.TIRE_WARN));
        assertEquals(R.color.tire_status_danger,
                CardStateMapper.tireStatusColorRes(CardStateMapper.TIRE_DANGER));
        assertEquals(R.color.tire_status_offline,
                CardStateMapper.tireStatusColorRes(CardStateMapper.TIRE_OFFLINE));

        // 徽章淡底与功能色成对，四档各有各的底
        assertEquals(R.color.badge_bg_tire_normal,
                CardStateMapper.tireStatusBadgeRes(CardStateMapper.TIRE_NORMAL));
        assertEquals(R.color.badge_bg_tire_warn,
                CardStateMapper.tireStatusBadgeRes(CardStateMapper.TIRE_WARN));
        assertEquals(R.color.badge_bg_tire_danger,
                CardStateMapper.tireStatusBadgeRes(CardStateMapper.TIRE_DANGER));
        assertEquals(R.color.badge_bg_tire_offline,
                CardStateMapper.tireStatusBadgeRes(CardStateMapper.TIRE_OFFLINE));

        assertEquals("bar", CardStateMapper.unitLabel(CardStateMapper.UNIT_BAR));
        assertEquals("psi", CardStateMapper.unitLabel(CardStateMapper.UNIT_PSI));
        assertEquals("kPa", CardStateMapper.unitLabel(CardStateMapper.UNIT_KPA));
    }

    // ------------------------------------------------------------ 820A 车控三行文案

    /** 电池行：提醒状态 + 驱动模式；任一不可用显示占位符，两项都不可用整行占位符。 */
    @Test
    public void energyBatteryTextMapping() {
        assertEquals("充电中·纯电", CardStateMapper.batteryText(TestCardText.source(), 
                CardRowMapper.BATTERY_CHARGING, CardRowMapper.DRIVE_PURE_ELECTRIC));
        assertEquals("已充满·纯油", CardStateMapper.batteryText(TestCardText.source(), 
                CardRowMapper.BATTERY_CHARGE_COMPLETE, CardRowMapper.DRIVE_FUEL));
        assertEquals("充电异常·混动", CardStateMapper.batteryText(TestCardText.source(), 
                CardRowMapper.BATTERY_CHARGE_ERROR, CardRowMapper.DRIVE_PARALLEL));
        assertEquals("充电中·行车充电", CardStateMapper.batteryText(TestCardText.source(), 
                CardRowMapper.BATTERY_CHARGING, CardRowMapper.DRIVE_CHARGING));

        // 单边不可用：不可用的那半边显示占位符，不编造
        assertEquals("充电中·--", CardStateMapper.batteryText(TestCardText.source(), CardRowMapper.BATTERY_CHARGING, -1));
        assertEquals("--·纯电", CardStateMapper.batteryText(TestCardText.source(), -1, CardRowMapper.DRIVE_PURE_ELECTRIC));
        // 未知状态码不猜；两项都不可用时只留一个占位符，不拼成「--·--」
        assertEquals("--", CardStateMapper.batteryText(TestCardText.source(), 99, 88));
        assertEquals("--", CardStateMapper.batteryText(TestCardText.source(), -1, -1));
    }

    /** 续航行：纯电与纯油分开显示；两项都不可用（非插混）整行占位符。 */
    @Test
    public void energyRangeTextMapping() {
        assertEquals("纯电 45km · 纯油 320km", CardStateMapper.rangeText(TestCardText.source(), 45, 320));
        assertEquals("纯电 0km · 纯油 0km", CardStateMapper.rangeText(TestCardText.source(), 0, 0));
        // 非插混车型：两项都不可用
        assertEquals("--", CardStateMapper.rangeText(TestCardText.source(), -1, -1));
        // 只有一边可用：另一边显示占位符，不填 0
        assertEquals("纯电 45km · 纯油 --", CardStateMapper.rangeText(TestCardText.source(), 45, -1));
        assertEquals("纯电 -- · 纯油 320km", CardStateMapper.rangeText(TestCardText.source(), -1, 320));
    }

    /** 里程行：各分项独立降级，读不到的项不出现在文案里；全不可用整行占位符。 */
    @Test
    public void mileageTextMapping() {
        assertEquals("总 12345km · 小计 67km · 手刹 · 油 80% · 行驶",
                CardStateMapper.mileageText(TestCardText.source(), 12345L, 67L, CardRowMapper.HANDBRAKE_LOCK, 80,
                        CardRowMapper.ACC_RUN));
        assertEquals("松刹", CardStateMapper.mileageText(TestCardText.source(), -1L, -1L,
                CardRowMapper.HANDBRAKE_RELEASE, -1, -1));
        // 油量超上限钳到 100%，不显示 150%
        assertEquals("油 100%", CardStateMapper.mileageText(TestCardText.source(), -1L, -1L, -1, 150, -1));
        // 点火档位其余取值
        assertEquals("熄火", CardStateMapper.mileageText(TestCardText.source(), -1L, -1L, -1, -1, CardRowMapper.ACC_OFF));
        assertEquals("ACC", CardStateMapper.mileageText(TestCardText.source(), -1L, -1L, -1, -1, CardRowMapper.ACC_ON));
        assertEquals("启动", CardStateMapper.mileageText(TestCardText.source(), -1L, -1L, -1, -1, CardRowMapper.ACC_CRANK));
        // 未知状态码不进文案（不猜），整行随之降级
        assertEquals("总 1km", CardStateMapper.mileageText(TestCardText.source(), 1L, -1L, 2097000, -1, 77));
        assertEquals("--", CardStateMapper.mileageText(TestCardText.source(), -1L, -1L, -1, -1, -1));
    }

    /** 灯光行：点亮灯名连写；六灯全灭「全关」；快照为 null 显示占位符（不可用 ≠ 全关）。 */
    @Test
    public void lightingTextMapping() {
        assertEquals("--", CardStateMapper.lightingText(TestCardText.source(), null));
        assertEquals("全关", CardStateMapper.lightingText(TestCardText.source(), 
                new LightingSnapshot(false, false, false, false, false, false)));
        assertEquals("近光", CardStateMapper.lightingText(TestCardText.source(), 
                new LightingSnapshot(true, false, false, false, false, false)));
        assertEquals("近光·远光", CardStateMapper.lightingText(TestCardText.source(), 
                new LightingSnapshot(true, true, false, false, false, false)));
        assertEquals("前雾·后雾·日行·双闪", CardStateMapper.lightingText(TestCardText.source(), 
                new LightingSnapshot(false, false, true, true, true, true)));
        assertEquals("双闪", CardStateMapper.lightingText(TestCardText.source(), 
                new LightingSnapshot(false, false, false, false, false, true)));
    }
}
