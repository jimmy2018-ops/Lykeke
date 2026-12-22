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
 * <p>覆盖：存 / 调往返、覆盖、落盘、无数据降级，以及「无座椅信号或写通路关闭时如实置灰」。
 * 回读走既有 {@code setSeatHeat / setSeatVent} 出口，不新增指令通道。
 */
public class SeatMemoryStoreTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private ClimateModel model;
    private HvacController controller;
    private SeatMemoryStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        model = new ClimateModel(storage);
        controller = new HvacController(model, CapabilityGate.forTest(19), storage,
                new OpenChannel(), new OpenSeatChannel());
        store = new SeatMemoryStore(controller, new ReadySeatSource(), SettingsStores.adapt(storage));
        store.setSeatWriteChannel(new OpenSeatChannel());
    }

    @Test
    public void saveAndRecallRoundTripsFourSeatLevels() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, 1);
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 2);
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 3);
        assertTrue(store.saveCurrent(0));
        assertTrue(store.hasSlot(0));

        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 0);
        controller.setSeatHeat(ClimateState.ZONE_PASSENGER, 0);
        controller.setSeatVent(ClimateState.ZONE_DRIVER, 0);
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 0);

        assertTrue(store.recall(0));

        ClimateState state = controller.getState();
        assertEquals(3, state.seatHeatDriver);
        assertEquals(1, state.seatHeatPassenger);
        assertEquals(2, state.seatVentDriver);
        assertEquals(3, state.seatVentPassenger);
    }

    @Test
    public void saveOverwritesTheSlot() {
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 1);
        assertTrue(store.saveCurrent(1));
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 2);
        assertTrue(store.saveCurrent(1));
        assertTrue(store.recall(1));
        assertEquals(2, controller.getState().seatHeatDriver);
    }

    @Test
    public void savedSlotSurvivesRestart() {
        controller.setSeatVent(ClimateState.ZONE_PASSENGER, 3);
        assertTrue(store.saveCurrent(2));

        HvacController restarted = new HvacController(new ClimateModel(storage),
                CapabilityGate.forTest(19), storage, new OpenChannel(), new OpenSeatChannel());
        SeatMemoryStore reopened = new SeatMemoryStore(restarted, new ReadySeatSource(),
                SettingsStores.adapt(storage));
        reopened.setSeatWriteChannel(new OpenSeatChannel());

        assertTrue(reopened.recall(2));
        assertEquals(3, restarted.getState().seatVentPassenger);
    }

    @Test
    public void recallEmptySlotReturnsFalse() {
        assertFalse(store.recall(0));
        assertFalse(store.hasSlot(0));
        assertEquals(0, controller.getState().seatHeatDriver);
    }

    @Test
    public void recallMalformedSlotReturnsFalse() {
        storage.putString(SeatMemoryStore.SLOT_KEY_PREFIX + 0, "garbage");
        assertFalse(store.recall(0));
        assertFalse(store.hasSlot(0));
    }

    @Test
    public void outOfRangeSlotOperationsAreRejected() {
        assertFalse(store.saveCurrent(-1));
        assertFalse(store.saveCurrent(SeatMemoryStore.SLOT_COUNT));
        assertFalse(store.recall(9));
        assertFalse(store.hasSlot(-2));
    }


    @Test
    public void writeChannelOpenMakesStoreAvailable() {
        SeatMemoryStore s = new SeatMemoryStore(controller, new ReadySeatSource(),
                SettingsStores.adapt(storage));
        s.setSeatWriteChannel(new OpenSeatChannel());
        assertTrue("读通路 + 写通路都开，isAvailable() 必须 true", s.isAvailable());
        assertEquals("可用时不应有原因文字", "", s.unavailableReason());
    }

    @Test
    public void writeChannelClosedMakesStoreUnavailable() {
        SeatMemoryStore s = new SeatMemoryStore(controller, new ReadySeatSource(),
                SettingsStores.adapt(storage));
        // 默认 CLOSED，不注入写通路
        assertFalse("写通路关闭时 isAvailable() 必须 false", s.isAvailable());
        String reason = s.unavailableReason();
        assertTrue("写通路关闭时必须有原因文字", reason != null && reason.length() > 0);
    }

    @Test
    public void writeChannelClosedRecallReturnsFalse() {
        SeatMemoryStore s = new SeatMemoryStore(controller, new ReadySeatSource(),
                SettingsStores.adapt(storage));
        // 先用写通路开状态存一个槽
        s.setSeatWriteChannel(new OpenSeatChannel());
        controller.setSeatHeat(ClimateState.ZONE_DRIVER, 2);
        s.saveCurrent(0);

        // 切回关闭，回读应拒绝
        s.setSeatWriteChannel(ISeatWriteChannel.CLOSED);
        assertFalse("写通路关闭时 recall 不应假装成功", s.recall(0));
    }

    @Test
    public void writeFailureDoesNotChangeLocalState() {
        // 写通路开但每次都报失败
        HvacController ctrl = new HvacController(model, CapabilityGate.forTest(19), storage,
                new OpenChannel(), new FailingSeatChannel());
        // 把初始档位设为已知值
        model.setSeatHeat(ClimateState.ZONE_DRIVER, 1);

        ctrl.setSeatHeat(ClimateState.ZONE_DRIVER, 3);
        // 写失败：本地状态不变，仍是 1
        assertEquals("写通路失败时本地状态不能改变", 1, ctrl.getState().seatHeatDriver);
    }

    @Test
    public void writeChannelFailureReasonIsHonest() {
        // ISeatWriteChannel.CLOSED.set() 返回非 null
        String result = ISeatWriteChannel.CLOSED.set(0x10050200, 0, 2);
        assertFalse("CLOSED 通路必须返回非空原因", result == null || result.isEmpty());
    }

    // ---------------- 无座椅信号 ----------------

    @Test
    public void unavailableSourceIsReportedAndGreysOut() {
        SeatMemoryStore unavailable = new SeatMemoryStore(controller,
                SeatSignalSource.UNAVAILABLE, SettingsStores.adapt(storage));
        unavailable.setSeatWriteChannel(new OpenSeatChannel()); // 写通路开，单独隔离信号源
        assertFalse("拿不到座椅信号必须判不可用", unavailable.isAvailable());
        assertTrue("不可用要给原因", unavailable.unavailableReason().length() > 0);
        assertFalse("不可用时回读不应假装成功", unavailable.recall(0));
    }

    @Test
    public void availableSourceHasEmptyReason() {
        assertTrue(store.isAvailable());
        assertEquals("可用时不写原因", "", store.unavailableReason());
    }

    @Test
    public void nullSourceFallsBackToUnavailable() {
        SeatMemoryStore nullSource = new SeatMemoryStore(controller, null,
                SettingsStores.adapt(storage));
        nullSource.setSeatWriteChannel(new OpenSeatChannel()); // 写通路开，单独隔离信号源
        assertFalse(nullSource.isAvailable());
    }

    @Test
    public void slotCountIsThree() {
        assertEquals(3, SeatMemoryStore.SLOT_COUNT);
    }

    /** 有座椅信号的替身。 */
    private static final class ReadySeatSource implements SeatSignalSource {
        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public boolean registerUnlockListener(UnlockListener listener) {
            return true;
        }

        @Override
        public void unregisterUnlockListener(UnlockListener listener) {
        }
    }

    /** 写通路放行替身（座椅走本地语义，不经它，但仍需要一个可用控制器）。 */
    private static final class OpenChannel implements IHvacWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String send(IHvacWriteChannel.HvacWrite write) {
            return null;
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

    /** 座椅写通路失败替身：isOpen() 为 true 但 set() 每次都报失败原因。 */
    private static final class FailingSeatChannel implements ISeatWriteChannel {
        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public String set(int propertyId, int zone, int level) {
            return "权限不足：厂商接口拒绝了这次写入";
        }
    }
}
