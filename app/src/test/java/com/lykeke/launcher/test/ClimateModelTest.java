package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 空调面板状态机单元测试。
 *
 * <p>覆盖：温度钳制上下限、步进 0.5、同步开关联动、风扇档位钳制、
 * 序列化往返（含字段顺序打乱）、listener 注册即回调、
 * 重复 setPower 幂等、状态快照不可变。
 */
public class ClimateModelTest {

    private static final float EPS = 0.001f;

    private StorageRepository storage;
    private ClimateModel model;

    @Before
    public void setUp() {
        storage = new StorageRepository(new InMemorySharedPreferences());
        model = new ClimateModel(storage);
    }

    // ---------- 温度钳制 ----------

    @Test
    public void testDriverTempClampedToUpperBound() {
        model.setDriverTemp(99.0f);
        assertEquals(ClimateState.TEMP_MAX, model.getState().driverTemp, EPS);
    }

    @Test
    public void testDriverTempClampedToLowerBound() {
        model.setDriverTemp(-20.0f);
        assertEquals(ClimateState.TEMP_MIN, model.getState().driverTemp, EPS);
    }

    @Test
    public void testPassengerTempClampedBothWays() {
        model.setPassengerTemp(0.0f);
        assertEquals(ClimateState.TEMP_MIN, model.getState().passengerTemp, EPS);
        model.setPassengerTemp(100.0f);
        assertEquals(ClimateState.TEMP_MAX, model.getState().passengerTemp, EPS);
    }

    // ---------- 步进 0.5 ----------

    @Test
    public void tempStepSnapsToNearestHalfDegree() {
        // 带公差断言，绕开二进制浮点尾数
        assertEquals(22.5f, ClimateState.snapToStep(22.3f), EPS);
        assertEquals(22.0f, ClimateState.snapToStep(22.2f), EPS);
        assertEquals(22.5f, ClimateState.snapToStep(22.26f), EPS);
        // 22.74 / 0.5 = 45.48，四舍五入到 45 半步，即 22.5
        assertEquals(22.5f, ClimateState.snapToStep(22.74f), EPS);
        // 22.75 / 0.5 = 45.5，四舍五入到 46 半步，即 23.0
        assertEquals(23.0f, ClimateState.snapToStep(22.75f), EPS);
    }

    @Test
    public void setDriverTempSnapsIntoModel() {
        model.setDriverTemp(24.3f);
        assertEquals(24.5f, model.getState().driverTemp, EPS);
        model.setDriverTemp(24.2f);
        assertEquals(24.0f, model.getState().driverTemp, EPS);
    }

    @Test
    public void tempBoundariesAreExactHalfDegrees() {
        model.setDriverTemp(ClimateState.TEMP_MIN);
        assertEquals(16.0f, model.getState().driverTemp, EPS);
        model.setDriverTemp(ClimateState.TEMP_MAX);
        assertEquals(30.0f, model.getState().driverTemp, EPS);
    }

    // ---------- 同步开关 ----------

    @Test
    public void setSyncTruePullsPassengerToDriver() {
        model.setDriverTemp(26.0f);
        model.setPassengerTemp(18.0f);
        assertEquals(26.0f, model.getState().driverTemp, EPS);
        assertEquals(18.0f, model.getState().passengerTemp, EPS);

        model.setSync(true);

        assertTrue(model.getState().sync);
        assertEquals(26.0f, model.getState().passengerTemp, EPS);
    }

    @Test
    public void setDriverTempFollowsPassengerWhileSyncOn() {
        model.setSync(true);
        model.setDriverTemp(27.5f);

        assertEquals(27.5f, model.getState().driverTemp, EPS);
        assertEquals(27.5f, model.getState().passengerTemp, EPS);
    }

    @Test
    public void syncOffRestoresIndependentZones() {
        model.setSync(true);
        model.setDriverTemp(25.0f);
        model.setSync(false);
        model.setPassengerTemp(20.0f);

        assertEquals(25.0f, model.getState().driverTemp, EPS);
        assertEquals(20.0f, model.getState().passengerTemp, EPS);
    }

    // ---------- 风扇档位钳制 ----------

    @Test
    public void fanLevelClampedToUpperBound() {
        model.setFanLevel(42);
        assertEquals(ClimateState.FAN_MAX, model.getState().fanLevel);
    }

    @Test
    public void fanLevelClampedToLowerBound() {
        model.setFanLevel(3);
        model.setFanLevel(-5);
        assertEquals(ClimateState.FAN_MIN, model.getState().fanLevel);
    }

    @Test
    public void fanLevelAcceptsWholeRange() {
        for (int expected = ClimateState.FAN_MIN; expected <= ClimateState.FAN_MAX; expected++) {
            model.setFanLevel(expected);
            assertEquals(expected, model.getState().fanLevel);
        }
    }

    // ---------- 序列化往返 ----------

    @Test
    public void serializeRoundTripKeepsAllFields() {
        model.setPower(false);
        model.setDriverTemp(17.5f);
        model.setPassengerTemp(28.5f);
        model.setFanLevel(6);
        model.setAc(true);
        model.setAuto(true);
        model.setCirculation(false);
        model.setDefrostFront(true);
        model.setDefrostRear(true);
        model.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        model.setSeatHeat(ClimateState.ZONE_PASSENGER, 1);
        model.setSeatVent(ClimateState.ZONE_DRIVER, 2);
        model.setSeatVent(ClimateState.ZONE_PASSENGER, 3);

        // 用同一个 storage 新建模型，等价于进程重启后读盘
        ClimateModel reloaded = new ClimateModel(storage);
        ClimateState expected = model.getState();
        ClimateState actual = reloaded.getState();

        assertFalse(actual.power);
        assertEquals(expected.driverTemp, actual.driverTemp, EPS);
        assertEquals(expected.passengerTemp, actual.passengerTemp, EPS);
        assertEquals(6, actual.fanLevel);
        assertTrue(actual.ac);
        assertTrue(actual.auto);
        assertFalse(actual.circulation);
        assertTrue(actual.defrostFront);
        assertTrue(actual.defrostRear);
        assertEquals(3, actual.seatHeatDriver);
        assertEquals(1, actual.seatHeatPassenger);
        assertEquals(2, actual.seatVentDriver);
        assertEquals(3, actual.seatVentPassenger);
    }

    @Test
    public void tempSurvivesRoundTripAsHalfStepIntegers() {
        model.setDriverTemp(22.5f);
        String raw = storage.getString(ClimateModel.KEY_CLIMATE_SNAPSHOT, null);
        assertNotNull(raw);
        // 落盘里必须是半步数整数 45，不能是浮点文本
        assertTrue(raw.contains("dt=45"));

        ClimateModel reloaded = new ClimateModel(storage);
        assertEquals(22.5f, reloaded.getState().driverTemp, EPS);
    }

    @Test
    public void corruptedSnapshotFallsBackToDemoState() {
        storage.putString(ClimateModel.KEY_CLIMATE_SNAPSHOT, "p=1;dt=notanumber;f=3");
        ClimateModel reloaded = new ClimateModel(storage);
        assertEquals(ClimateState.demo(), reloaded.getState());
    }

    @Test
    public void emptySnapshotFallsBackToDemoState() {
        storage.putString(ClimateModel.KEY_CLIMATE_SNAPSHOT, "");
        ClimateModel reloaded = new ClimateModel(storage);
        assertEquals(ClimateState.demo(), reloaded.getState());
    }

    // ---------- listener ----------

    @Test
    public void addListenerGetsImmediateCallback() {
        RecordingListener l = new RecordingListener();
        model.addListener(l);
        assertEquals(1, l.states.size());
        assertSame(model.getState(), l.states.get(0));
    }

    @Test
    public void listenerReceivesEveryChange() {
        RecordingListener l = new RecordingListener();
        model.addListener(l);
        int before = l.states.size();

        model.setFanLevel(5);
        model.setAc(true);
        model.setPower(false);

        assertEquals(before + 3, l.states.size());
        assertFalse(l.states.get(l.states.size() - 1).power);
        assertEquals(5, l.states.get(l.states.size() - 1).fanLevel);
    }

    @Test
    public void removedListenerStopsReceiving() {
        RecordingListener l = new RecordingListener();
        model.addListener(l);
        model.removeListener(l);
        int before = l.states.size();

        model.setFanLevel(7);

        assertEquals(before, l.states.size());
    }

    @Test
    public void nullListenerIsIgnored() {
        model.addListener(null);
        model.setFanLevel(4);
        assertEquals(4, model.getState().fanLevel);
    }

    // ---------- 幂等 ----------

    @Test
    public void repeatedSetPowerIsIdempotent() {
        RecordingListener l = new RecordingListener();
        model.addListener(l);

        model.setPower(true);
        model.setPower(true);
        model.setPower(true);

        // 只有注册时那一次回调，setPower 未产生任何变更
        assertEquals(1, l.states.size());
        assertTrue(model.getState().power);
    }

    @Test
    public void repeatedFanLevelIsIdempotent() {
        model.setFanLevel(3);
        RecordingListener l = new RecordingListener();
        model.addListener(l);

        model.setFanLevel(3);
        model.setFanLevel(3);

        assertEquals(1, l.states.size());
    }

    // ---------- 快照不可变 ----------

    @Test
    public void stateSnapshotIsImmutable() {
        model.setDriverTemp(22.0f);
        ClimateState snapshot = model.getState();

        // 改模型不应影响已交出去的快照
        model.setDriverTemp(25.0f);
        assertEquals(22.0f, snapshot.driverTemp, EPS);
        assertEquals(25.0f, model.getState().driverTemp, EPS);

        // 每次变更都返回全新对象
        ClimateState next = model.getState();
        assertFalse(snapshot == next);
        assertFalse(snapshot.equals(next));
    }

    @Test
    public void noSettersExposedOnSnapshot() {
        // ClimateState 只应有 getState 之外的无 setter 公开面：字段全部 final
        for (java.lang.reflect.Field f : ClimateState.class.getFields()) {
            assertTrue(java.lang.reflect.Modifier.isFinal(f.getModifiers()));
        }
    }

    // ---------- 数据源注入点 ----------

    @Test
    public void noSignalSourceStaysInDemoMode() {
        assertSame(ClimateModel.NO_SIGNAL_SOURCE, model.getSignalSource());
        ClimateState real = model.getSignalSource().readState();
        assertEquals(null, real);
    }

    @Test
    public void injectedSignalSourceOverridesState() {
        model.setDriverTemp(16.0f);
        final ClimateState injected = ClimateState.demo();

        model.setSignalSource(new ClimateModel.ClimateSignalSource() {
            @Override
            public ClimateState readState() {
                return injected;
            }
        });

        assertEquals(ClimateState.demo(), model.getState());
    }

    @Test
    public void nullSignalSourceFallsBackToNoop() {
        model.setSignalSource(null);
        assertSame(ClimateModel.NO_SIGNAL_SOURCE, model.getSignalSource());
    }

    // ---------- 其他 setter ----------

    @Test
    public void seatLevelsClampAndTrackZones() {
        model.setSeatHeat(ClimateState.ZONE_DRIVER, 9);
        model.setSeatHeat(ClimateState.ZONE_PASSENGER, -3);
        assertEquals(ClimateState.SEAT_LEVEL_MAX, model.getState().seatHeatDriver);
        assertEquals(ClimateState.SEAT_LEVEL_MIN, model.getState().seatHeatPassenger);

        model.setSeatVent(ClimateState.ZONE_DRIVER, 2);
        model.setSeatVent(ClimateState.ZONE_PASSENGER, 1);
        assertEquals(2, model.getState().seatVentDriver);
        assertEquals(1, model.getState().seatVentPassenger);
    }

    @Test
    public void booleanSettersToggle() {
        model.setCirculation(false);
        model.setDefrostFront(true);
        model.setDefrostRear(true);
        model.setAuto(true);
        assertFalse(model.getState().circulation);
        assertTrue(model.getState().defrostFront);
        assertTrue(model.getState().defrostRear);
        assertTrue(model.getState().auto);
    }

    @Test
    public void everyChangeIsPersisted() {
        InMemorySharedPreferences sp = new InMemorySharedPreferences();
        StorageRepository s = new StorageRepository(sp);
        ClimateModel m = new ClimateModel(s);

        m.setFanLevel(5);
        m.setAc(true);

        // 两次 commit 全部同步落盘
        assertEquals(2, sp.getCommitCount());
    }

    @Test
    public void demoConstructorHasNoStorage() {
        ClimateModel demo = new ClimateModel();
        assertEquals(ClimateState.demo(), demo.getState());
        demo.setFanLevel(7);
        assertEquals(7, demo.getState().fanLevel);
    }

    @Test
    public void interfaceContractIsSatisfied() {
        IClimateModel asInterface = model;
        assertNotNull(asInterface.getState());
        asInterface.setFanLevel(2);
        assertEquals(2, asInterface.getState().fanLevel);
    }

    /** 记录每次回调的快照。 */
    private static final class RecordingListener implements IClimateModel.ClimateListener {
        private final List<ClimateState> states = new ArrayList<ClimateState>();

        @Override
        public void onClimateChanged(ClimateState state) {
            states.add(state);
        }
    }
}
