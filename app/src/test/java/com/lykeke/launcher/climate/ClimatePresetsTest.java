package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>钉住验收要求里的「预设表完整性（7 条不为空、字段合法）」：
 * 表条数、每条字段落在契约区间、预设名不重复、越界取值返回空。
 */
public class ClimatePresetsTest {

    @Test
    public void presetTableHasExactlySevenEntries() {
        assertEquals(7, ClimatePresets.PRESET_COUNT);
        assertEquals(7, ClimatePresets.count());
        assertEquals(7, ClimatePresets.all().size());
    }

    @Test
    public void everyPresetHasValidFieldsAndAName() {
        for (ClimatePreset preset : ClimatePresets.all()) {
            assertNotNull(preset);
            assertTrue("预设必须有名字", preset.nameRes() != ClimatePreset.NO_NAME);
            assertTrue("总开关应为开", preset.power());
            assertTrue("主驾温度在区间内",
                    preset.driverTemp() >= ClimateState.TEMP_MIN
                            && preset.driverTemp() <= ClimateState.TEMP_MAX);
            assertTrue("副驾温度在区间内",
                    preset.passengerTemp() >= ClimateState.TEMP_MIN
                            && preset.passengerTemp() <= ClimateState.TEMP_MAX);
            assertTrue("风量在 0~7",
                    preset.fanLevel() >= ClimateState.FAN_MIN
                            && preset.fanLevel() <= ClimateState.FAN_MAX);
            assertTrue("吹风模式在区间内",
                    preset.blowMode() >= ClimateState.BLOW_MIN
                            && preset.blowMode() <= ClimateState.BLOW_MAX);
        }
    }

    @Test
    public void presetNamesAreAllDistinct() {
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        for (ClimatePreset preset : ClimatePresets.all()) {
            assertTrue("预设名不许重复", seen.add(preset.nameRes()));
        }
        assertEquals(7, seen.size());
    }

    @Test
    public void presetsCoverBothCoolingAndHeating() {
        // 表里必须既有制冷（AC 开、温度偏低）也有制热（AC 关、温度偏高），
        // 否则「快速模式」就只剩一半。
        boolean cooling = false;
        boolean heating = false;
        for (ClimatePreset preset : ClimatePresets.all()) {
            if (preset.ac() && preset.driverTemp() < AutoTempPolicy.COMFORT_TEMP_C) {
                cooling = true;
            }
            if (!preset.ac() && preset.driverTemp() > AutoTempPolicy.COMFORT_TEMP_C) {
                heating = true;
            }
        }
        assertTrue("必须有制冷预设", cooling);
        assertTrue("必须有制热预设", heating);
    }

    @Test
    public void customSlotCountIsThree() {
        assertEquals(3, ClimatePresets.CUSTOM_SLOT_COUNT);
        assertEquals(3, ClimatePresets.customSlotCount());
    }

    @Test
    public void atReturnsPresetOrNull() {
        assertNotNull(ClimatePresets.at(0));
        assertNotNull(ClimatePresets.at(6));
        assertNull("越界返回空", ClimatePresets.at(-1));
        assertNull("越界返回空", ClimatePresets.at(7));
    }

    @Test
    public void outOfRangeValuesAreClampedAtConstruction() {
        ClimatePreset preset = new ClimatePreset(0, true, 5f, 99f, 42, true, 99);
        assertEquals(ClimateState.TEMP_MIN, preset.driverTemp(), 0.001f);
        assertEquals(ClimateState.TEMP_MAX, preset.passengerTemp(), 0.001f);
        assertEquals(ClimateState.FAN_MAX, preset.fanLevel());
        assertEquals(ClimateState.BLOW_MAX, preset.blowMode());
    }
}
