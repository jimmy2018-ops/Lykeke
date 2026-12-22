package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.HvacController;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.climate.ISeatWriteChannel;
import com.lykeke.launcher.data.IHvacWriteChannel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 空调同步框架单元测试。
 *
 * <p>覆盖：14 个契约方法的读写、温度 0.1 ℃ 整数换算与钳制、吹风模式钳制与落盘、
 * 能力门分档（基础能力可用 / 不可用）、不可用时写操作不生效、
 * 监听器注册即回调与摘除、真实信号源注入后升到实据态。
 *
 * 假实现（{@link FakeChannel}），把「通路拒写时本地一个字都不动」与
 * 「通路放行时下发值正确」两组用例钉住。
 */
public class HvacControllerTest {

    private static final float EPS = 0.001f;

    private StorageRepository storage;
    private ClimateModel model;
    private FakeChannel channel;
    private HvacController controller;

    @Before
    public void setUp() {
        storage = new StorageRepository(new InMemorySharedPreferences());
        model = new ClimateModel(storage);
        channel = new FakeChannel();
        controller = new HvacController(model, CapabilityGate.forTest(19), storage, channel,
                new OpenSeatChannel());
    }

    // ---------- 读：契约 14 个方法 ----------

    @Test
    public void readsMirrorClimateModel() {
        model.setDriverTemp(24.5f);
        model.setPassengerTemp(19.0f);
        model.setFanLevel(5);
        model.setCirculation(false);
        model.setDefrostFront(true);

        assertEquals(245, controller.getTempDriver());
        assertEquals(190, controller.getTempPassenger());
        assertEquals(5, controller.getFanSpeed());
        assertEquals(IHvacController.CIRCULATION_OUTER, controller.getCirculation());
        assertTrue(controller.isDefrostFront());
        assertFalse(controller.isDefrostRear());
    }

    @Test
    public void circulationMapsToContractConstants() {
        model.setCirculation(true);
        assertEquals(IHvacController.CIRCULATION_INNER, controller.getCirculation());
        model.setCirculation(false);
        assertEquals(IHvacController.CIRCULATION_OUTER, controller.getCirculation());
    }

    // ---------- 写：温度 0.1 ℃ 整数 ----------

    @Test
    public void setTempDriverConvertsTenthsToCelsius() {
        controller.setTempDriver(235);
        assertEquals(23.5f, controller.getState().driverTemp, EPS);
        assertEquals(235, controller.getTempDriver());
    }

    @Test
    public void setTempPassengerConvertsTenthsToCelsius() {
        controller.setTempPassenger(180);
        assertEquals(18.0f, controller.getState().passengerTemp, EPS);
    }

    @Test
    public void setTempClampsOutOfRange() {
        controller.setTempDriver(9999);
        assertEquals(IHvacController.TEMP_TENTHS_MAX, controller.getTempDriver());
        controller.setTempDriver(-9999);
        assertEquals(IHvacController.TEMP_TENTHS_MIN, controller.getTempDriver());
    }

    @Test
    public void setTempSnapsToHalfDegreeStep() {
        controller.setTempDriver(223);
        assertEquals(225, controller.getTempDriver());
        controller.setTempDriver(222);
        assertEquals(220, controller.getTempDriver());
    }

    // ---------- 写：风量 / 开关 ----------

    @Test
    public void setFanSpeedClamps() {
        controller.setFanSpeed(42);
        assertEquals(ClimateState.FAN_MAX, controller.getFanSpeed());
        controller.setFanSpeed(-1);
        assertEquals(ClimateState.FAN_MIN, controller.getFanSpeed());
    }

    @Test
    public void toggleAcFlipsState() {
        boolean before = controller.getState().ac;
        controller.toggleAc();
        assertEquals(!before, controller.getState().ac);
        controller.toggleAc();
        assertEquals(before, controller.getState().ac);
    }

    @Test
    public void toggleCirculationFlipsState() {
        int before = controller.getCirculation();
        controller.toggleCirculation();
        assertEquals(before == IHvacController.CIRCULATION_INNER
                ? IHvacController.CIRCULATION_OUTER : IHvacController.CIRCULATION_INNER,
                controller.getCirculation());
    }

    @Test
    public void toggleDefrostsFlipIndependently() {
        controller.toggleDefrostFront();
        assertTrue(controller.isDefrostFront());
        assertFalse(controller.isDefrostRear());
        controller.toggleDefrostRear();
        assertTrue(controller.isDefrostRear());
        controller.toggleDefrostFront();
        assertFalse(controller.isDefrostFront());
        assertTrue(controller.isDefrostRear());
    }

    @Test
    public void seatLevelsAreDelegatedAndClamped() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 9);
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, 1);
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 2);
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, -1);

        ClimateState state = controller.getState();
        assertEquals(ClimateState.SEAT_LEVEL_MAX, state.seatHeatDriver);
        assertEquals(1, state.seatHeatPassenger);
        assertEquals(2, state.seatVentDriver);
        assertEquals(ClimateState.SEAT_LEVEL_MIN, state.seatVentPassenger);
    }

    // ---------- 吹风模式 ----------

    @Test
    public void blowingModeDefaultsToFace() {
        assertEquals(IHvacController.BLOWING_FACE, controller.getBlowingMode());
    }

    @Test
    public void blowingModeClampsAndPersists() {
        controller.setBlowingMode(99);
        assertEquals(IHvacController.BLOWING_MAX, controller.getBlowingMode());
        controller.setBlowingMode(-3);
        assertEquals(IHvacController.BLOWING_MIN, controller.getBlowingMode());

        controller.setBlowingMode(IHvacController.BLOWING_FEET);
        // 同一个 storage 重建，等价于熄火断电后重新上电
        HvacController reloaded = new HvacController(
                new ClimateModel(storage), CapabilityGate.forTest(19), storage, new FakeChannel());
        assertEquals(IHvacController.BLOWING_FEET, reloaded.getBlowingMode());
    }

    @Test
    public void blowingModeIsIdempotent() {
        controller.setBlowingMode(IHvacController.BLOWING_FEET);
        RecordingListener l = new RecordingListener();
        controller.addListener(l);
        controller.setBlowingMode(IHvacController.BLOWING_FEET);
        // 注册时那一次，加值未变不产生第二次
        assertEquals(1, l.count);
    }

    // ---------- 分档 ----------

    @Test
    public void baseCapabilityGivesDemoTier() {
        assertEquals(IHvacController.TIER_DEMO, controller.getTier());
        assertEquals("", controller.unavailableReason());
    }

    @Test
    public void missingGateIsUnsupported() {
        HvacController noGate = new HvacController(model, null, storage, channel);
        assertEquals(IHvacController.TIER_UNSUPPORTED, noGate.getTier());
        assertFalse(noGate.unavailableReason().isEmpty());
    }

    @Test
    public void unknownCapabilityIsUnsupported() {
        ICapabilityGate rejecting = new ICapabilityGate() {
            @Override
            public boolean can(int feature) {
                return false;
            }

            @Override
            public int sdkInt() {
                return 19;
            }

            @Override
            public String reasonOf(int feature) {
                return "本车机不支持";
            }

            @Override
            public String unsupportedToast() {
                return "不支持";
            }
        };
        HvacController gated = new HvacController(new ClimateModel(storage), rejecting, storage,
                new FakeChannel());
        assertEquals(IHvacController.TIER_UNSUPPORTED, gated.getTier());
        assertEquals("本车机不支持", gated.unavailableReason());
    }

    @Test
    public void unsupportedTierRejectsEveryWrite() {
        FakeChannel open = new FakeChannel();
        HvacController gated = new HvacController(model, null, storage, open);
        int fanBefore = gated.getFanSpeed();
        int tempBefore = gated.getTempDriver();

        gated.setFanSpeed(7);
        gated.setTempDriver(280);
        gated.toggleAc();
        gated.toggleCirculation();
        gated.toggleDefrostFront();
        gated.toggleDefrostRear();
        gated.setBlowingMode(IHvacController.BLOWING_DEFROST);

        assertEquals(fanBefore, gated.getFanSpeed());
        assertEquals(tempBefore, gated.getTempDriver());
        assertEquals(IHvacController.BLOWING_FACE, gated.getBlowingMode());
        assertEquals("能力门关上时连下发都不该发生", 0, open.sent.size());
    }


    @Test
    public void acceptedWriteIsSentWithFieldAndValue() {
        channel.open = true;
        controller.setTempDriver(245);

        assertEquals(1, channel.sent.size());
        IHvacWriteChannel.HvacWrite write = channel.sent.get(0);
        assertEquals(IHvacWriteChannel.HvacWrite.FIELD_TEMP_DRIVER, write.field());
        assertEquals("温度按契约用 0.1 ℃ 整数下发", 245, write.value());
        assertEquals(245, controller.getTempDriver());
    }

    @Test
    public void rejectedWriteLeavesLocalStateUntouched() {
        int before = controller.getTempDriver();
        channel.failure = "写通路未开启：找不到写方法";

        controller.setTempDriver(280);

        assertEquals("下发失败时本地一个字都不能改", before, controller.getTempDriver());
        assertEquals(1, channel.sent.size());
    }

    @Test
    public void missingChannelRejectsEveryWrite() {
        HvacController noChannel = new HvacController(model, CapabilityGate.forTest(19), storage,
                null);
        int fanBefore = noChannel.getFanSpeed();
        int tempBefore = noChannel.getTempDriver();

        noChannel.setFanSpeed(7);
        noChannel.setTempDriver(290);

        assertEquals(fanBefore, noChannel.getFanSpeed());
        assertEquals(tempBefore, noChannel.getTempDriver());
    }

    @Test
    public void togglesAreDerivedThenSent() {
        channel.open = true;
        boolean acBefore = controller.getState().ac;

        controller.toggleAc();

        assertEquals(IHvacWriteChannel.HvacWrite.FIELD_AC, channel.sent.get(0).field());
        assertEquals("开关量按 1 / 0 下发", acBefore ? 0 : 1, channel.sent.get(0).value());
        assertEquals(!acBefore, controller.getState().ac);
    }

    @Test
    public void blowingModeWriteFailureKeepsOldMode() {
        controller.setBlowingMode(IHvacController.BLOWING_FEET);
        channel.failure = "权限不足";

        controller.setBlowingMode(IHvacController.BLOWING_DEFROST);

        assertEquals("写失败时吹风模式停在旧值", IHvacController.BLOWING_FEET,
                controller.getBlowingMode());
    }

    @Test
    public void injectedSignalSourceRaisesToLiveTier() {
        assertEquals(IHvacController.TIER_DEMO, controller.getTier());
        model.setSignalSource(new ClimateModel.ClimateSignalSource() {
            @Override
            public ClimateState readState() {
                return ClimateState.demo();
            }
        });
        assertEquals(IHvacController.TIER_LIVE, controller.getTier());
    }

    // ---------- 监听 ----------

    @Test
    public void addListenerGetsImmediateCallback() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);
        assertEquals(1, l.count);
    }

    @Test
    public void listenerReceivesModelAndControllerChanges() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);

        controller.setFanSpeed(6);
        controller.setBlowingMode(IHvacController.BLOWING_DEFROST);

        assertEquals(3, l.count);
    }

    @Test
    public void removedListenerStopsReceiving() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);
        controller.removeListener(l);
        controller.setFanSpeed(2);
        assertEquals(1, l.count);
    }

    @Test
    public void nullListenerIsIgnored() {
        controller.addListener(null);
        controller.setFanSpeed(4);
        assertEquals(4, controller.getFanSpeed());
    }

    @Test
    public void stateSnapshotIsNeverNull() {
        assertNotNull(controller.getState());
        assertNotNull(controller.getState().toString());
    }

    /** 记录回调次数。 */
    private static final class RecordingListener implements IHvacController.HvacListener {
        private final List<String> calls = new ArrayList<String>();
        private int count;

        @Override
        public void onHvacChanged() {
            count++;
            calls.add("changed");
        }
    }

    /**
     *
     * <p>默认 {@code failure = null}（放行），于是既有的「写生效」用例不用挨个改；
     * 要测拒写路径的用例自己设 {@code failure}。
     */
    private static final class FakeChannel implements IHvacWriteChannel {

        final List<IHvacWriteChannel.HvacWrite> sent = new ArrayList<IHvacWriteChannel.HvacWrite>();
        String failure;
        boolean open = true;

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public String send(IHvacWriteChannel.HvacWrite write) {
            sent.add(write);
            return failure;
        }

        @Override
        public boolean hasMethod(int field) {
            return true;
        }
    }

    /** 座椅写通路放行替身：set() 永远成功。 */
    private static final class OpenSeatChannel implements ISeatWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String set(int propertyId, int zone, int level) {
            return null;
        }
    }
}
