package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 *
 * <p>钉住「按车内外温差自动调风量/温度」的边界：温差阈值两侧各调一次，
 * 中间不调；温度与风量的钳制不越界。
 */
public class AutoTempPolicyTest {

    @Test
    public void hotOutsideLowersTempAndRaisesFan() {
        AutoTempPolicy.Target target = AutoTempPolicy.adjust(22f, 3, 27f);
        assertEquals("车外偏热应降低设定温度", 21.5f, target.tempC, 0.001f);
        assertEquals(4, target.fanLevel);
    }

    @Test
    public void coldOutsideRaisesTempAndRaisesFan() {
        AutoTempPolicy.Target target = AutoTempPolicy.adjust(22f, 3, 17f);
        assertEquals("车外偏冷应升高设定温度", 22.5f, target.tempC, 0.001f);
        assertEquals(4, target.fanLevel);
    }

    @Test
    public void middleDeltaReturnsNull() {
        assertNull("温差在中间区间不调", AutoTempPolicy.adjust(22f, 3, 22f));
        assertNull("略低于制冷阈值不调", AutoTempPolicy.adjust(22f, 3, 26.9f));
        assertNull("略高于制热阈值不调", AutoTempPolicy.adjust(22f, 3, 17.1f));
    }

    @Test
    public void thresholdsAreInclusive() {
        assertNotNull("正好达到制冷阈值要调", AutoTempPolicy.adjust(22f, 3,
                AutoTempPolicy.COMFORT_TEMP_C + AutoTempPolicy.HOT_DELTA_C));
        assertNotNull("正好达到制热阈值要调", AutoTempPolicy.adjust(22f, 3,
                AutoTempPolicy.COMFORT_TEMP_C + AutoTempPolicy.COLD_DELTA_C));
    }

    @Test
    public void fanIsClampedAtMax() {
        AutoTempPolicy.Target target = AutoTempPolicy.adjust(22f, 7, 30f);
        assertEquals("风量到顶后不再加", ClimateState.FAN_MAX, target.fanLevel);
    }

    @Test
    public void tempIsClampedAtBothBounds() {
        AutoTempPolicy.Target cool = AutoTempPolicy.adjust(ClimateState.TEMP_MIN, 3, 30f);
        assertEquals("下限不越界", ClimateState.TEMP_MIN, cool.tempC, 0.001f);

        AutoTempPolicy.Target warm = AutoTempPolicy.adjust(ClimateState.TEMP_MAX, 3, 10f);
        assertEquals("上限不越界", ClimateState.TEMP_MAX, warm.tempC, 0.001f);
    }
}
