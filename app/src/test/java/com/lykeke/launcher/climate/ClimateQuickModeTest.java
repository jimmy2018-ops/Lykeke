package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>覆盖验收里的三条：预设下发、自定义槽存取往返、无数据时降级不崩。
 * 所有下发都经 {@link HvacController}，用放行写通路替身验证「真的走既有通路」。
 */
public class ClimateQuickModeTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private ClimateModel model;
    private HvacController controller;
    private ClimateQuickMode quickMode;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        model = new ClimateModel(storage);
        controller = new HvacController(model, CapabilityGate.forTest(19), storage,
                new OpenChannel());
        quickMode = new ClimateQuickMode(controller, SettingsStores.adapt(storage));
    }

    // ---------------- 预设下发 ----------------

    @Test
    public void applyPresetDispatchesEveryField() {
        assertTrue(quickMode.applyPreset(0));

        ClimateState state = controller.getState();
        assertEquals(18.0f, state.driverTemp, 0.001f);
        assertEquals(18.0f, state.passengerTemp, 0.001f);
        assertEquals(7, state.fanLevel);
        assertTrue("预设要开压缩机", state.ac);
        assertEquals(ClimateState.BLOW_FACE, state.blowMode);
        assertTrue(state.power);
    }

    @Test
    public void applyPresetOutOfRangeReturnsFalse() {
        assertFalse(quickMode.applyPreset(-1));
        assertFalse(quickMode.applyPreset(ClimatePresets.PRESET_COUNT));
    }

    @Test
    public void everyPresetIsDispatchable() {
        for (int i = 0; i < ClimatePresets.PRESET_COUNT; i++) {
            assertTrue("第 " + i + " 个预设应可下发", quickMode.applyPreset(i));
        }
    }

    // ---------------- 自定义槽：存取往返 ----------------

    @Test
    public void saveAndRecallRoundTripsCurrentState() {
        controller.setTempDriver(255);
        controller.setFanSpeed(4);
        controller.setAc(true);
        controller.setBlowingMode(ClimateState.BLOW_FEET);
        assertTrue(quickMode.saveCurrentSlot(1));
        assertTrue(quickMode.hasSlot(1));

        controller.setTempDriver(180);
        controller.setFanSpeed(1);
        controller.setAc(false);
        controller.setBlowingMode(ClimateState.BLOW_FACE);

        assertTrue(quickMode.recallSlot(1));

        ClimateState state = controller.getState();
        assertEquals(25.5f, state.driverTemp, 0.001f);
        assertEquals(4, state.fanLevel);
        assertTrue(state.ac);
        assertEquals(ClimateState.BLOW_FEET, state.blowMode);
    }

    @Test
    public void savingAgainOverwritesTheSlot() {
        controller.setFanSpeed(2);
        assertTrue(quickMode.saveCurrentSlot(0));

        controller.setFanSpeed(6);
        assertTrue(quickMode.saveCurrentSlot(0));
        assertTrue(quickMode.recallSlot(0));

        assertEquals("覆盖后回读应是后存的档位", 6, controller.getState().fanLevel);
    }

    @Test
    public void savedSlotSurvivesRestart() {
        controller.setFanSpeed(5);
        controller.setTempDriver(235);
        assertTrue(quickMode.saveCurrentSlot(2));

        // 用同一份存储重开一个模型与控制器，模拟重启
        HvacController restarted = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new OpenChannel());
        ClimateQuickMode reopened = new ClimateQuickMode(restarted, SettingsStores.adapt(storage));

        assertTrue("重启后槽位仍可回读", reopened.recallSlot(2));
        assertEquals(5, restarted.getState().fanLevel);
        assertEquals(23.5f, restarted.getState().driverTemp, 0.001f);
    }

    // ---------------- 无数据降级 ----------------

    @Test
    public void recallEmptySlotReturnsFalseAndChangesNothing() {
        assertFalse("空槽回读必须返回 false", quickMode.recallSlot(0));
        assertFalse(quickMode.hasSlot(0));
        ClimateState state = controller.getState();
        assertEquals(22.0f, state.driverTemp, 0.001f);
        assertEquals(3, state.fanLevel);
    }

    @Test
    public void recallMalformedSlotReturnsFalse() {
        storage.putString(ClimateQuickMode.SLOT_KEY_PREFIX + 0, "not-a-preset");
        assertFalse("损坏数据必须降级为空", quickMode.recallSlot(0));
        assertFalse(quickMode.hasSlot(0));
    }

    @Test
    public void recallIncompleteSlotReturnsFalse() {
        storage.putString(ClimateQuickMode.SLOT_KEY_PREFIX + 1, "p=1;dt=44");
        assertFalse("缺字段必须降级为空", quickMode.recallSlot(1));
    }

    @Test
    public void outOfRangeSlotOperationsAreRejected() {
        assertFalse(quickMode.saveCurrentSlot(-1));
        assertFalse(quickMode.saveCurrentSlot(ClimatePresets.CUSTOM_SLOT_COUNT));
        assertFalse(quickMode.recallSlot(-1));
        assertFalse(quickMode.hasSlot(99));
    }

    @Test
    public void slotCountIsThree() {
        assertEquals(3, quickMode.slotCount());
    }

    /** 写通路放行替身：所有字段都接受。 */
    private static final class OpenChannel implements IHvacWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(HvacWrite write) {
            return null;
        }

        @Override
        public boolean hasMethod(int field) {
            return true;
        }
    }
}
