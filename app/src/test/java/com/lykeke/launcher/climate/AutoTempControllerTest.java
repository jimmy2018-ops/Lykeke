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
 * <p>覆盖：默认关、开关落盘、无车外温度信号时置灰不调、空调没开时不动，
 * 以及「有信号且开着」时按温差真的调一次。
 */
public class AutoTempControllerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private HvacController controller;
    private FakeOutsideSource source;
    private AutoTempController autoTemp;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new HvacController(new ClimateModel(storage), CapabilityGate.forTest(19),
                storage, new OpenChannel());
        source = new FakeOutsideSource();
        autoTemp = new AutoTempController(controller, source, SettingsStores.adapt(storage));
    }

    @Test
    public void defaultIsDisabled() {
        assertFalse("实验性功能默认关", autoTemp.isEnabled());
    }

    @Test
    public void setEnabledPersists() {
        autoTemp.setEnabled(true);
        assertTrue(autoTemp.isEnabled());
        assertTrue("开关必须落盘",
                storage.getBoolean(AutoTempController.KEY_ENABLED, false));

        AutoTempController reopened =
                new AutoTempController(controller, source, SettingsStores.adapt(storage));
        assertTrue("重启后仍为开", reopened.isEnabled());
    }

    @Test
    public void unavailableSourceGreysOut() {
        source.ready = false;
        assertFalse(autoTemp.isAvailable());
        assertTrue(autoTemp.unavailableReason().length() > 0);
        assertFalse("没信号不调", autoTemp.tick());
    }

    @Test
    public void tickWhenDisabledReturnsFalse() {
        source.ready = true;
        source.temp = 30f;
        assertFalse(autoTemp.tick());
        assertEquals("关着时不许动温度", 22.0f, controller.getState().driverTemp, 0.001f);
    }

    @Test
    public void tickWithoutPowerReturnsFalse() {
        source.ready = true;
        source.temp = 30f;
        autoTemp.setEnabled(true);
        controller.setPower(false);
        assertFalse("空调没开时不调", autoTemp.tick());
    }

    @Test
    public void tickWithoutTemperatureDataReturnsFalse() {
        source.ready = true;
        source.temp = null;
        autoTemp.setEnabled(true);
        assertFalse("信号在但读不到值不调", autoTemp.tick());
    }

    @Test
    public void tickAdjustsTempAndFanWhenEnabledAndHot() {
        source.ready = true;
        source.temp = 30f;
        autoTemp.setEnabled(true);

        assertTrue(autoTemp.tick());

        ClimateState state = controller.getState();
        assertEquals(21.5f, state.driverTemp, 0.001f);
        assertEquals(4, state.fanLevel);
    }

    @Test
    public void tickAdjustsWhenColdOutside() {
        source.ready = true;
        source.temp = 10f;
        autoTemp.setEnabled(true);

        assertTrue(autoTemp.tick());
        assertEquals(22.5f, controller.getState().driverTemp, 0.001f);
    }

    @Test
    public void swappingSourceFlipsAvailabilityAndEnablesTick() {
        source.ready = false;
        assertFalse(autoTemp.isAvailable());

        FakeOutsideSource ready = new FakeOutsideSource();
        ready.ready = true;
        ready.temp = 30f;
        autoTemp.setSignalSource(ready);

        assertTrue("换到可用源后要判可用", autoTemp.isAvailable());
        autoTemp.setEnabled(true);
        assertTrue("有信号且开着时才真的调", autoTemp.tick());
    }

    /** 有车外温度信号的替身。 */
    private static final class FakeOutsideSource implements OutsideTempSignalSource {
        private boolean ready;
        private Float temp;

        @Override
        public boolean isReady() {
            return ready;
        }

        @Override
        public Float outsideTempC() {
            return temp;
        }
    }

    /** 写通路放行替身。 */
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
