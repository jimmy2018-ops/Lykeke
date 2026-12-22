package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>本条的靶心是「安全」</b>，所以这里优先钉死的是「什么都不做」那几条，
 * 其次才是三档策略的行为：
 * <ol>
 *   <li>默认档是「保持不动」，并且从没存过键的老用户读到的也是它；</li>
 *   <li>信号源不可用时<b>一次都不执行</b>，即使用户把策略配成「关空调」；</li>
 *   <li>「已下车」是边沿触发：同一段状态只算一次，人回来了才复位；</li>
 *   <li>策略可落盘可回读，存坏了回落默认档（不是钳到最近端点）。</li>
 * </ol>
 */
public class ParkExitPolicyTest {

    private static final ParkExitPolicy.Action NONE = ParkExitPolicy.Action.NONE;

    // ---------------- 1. 默认档与取值 ----------------

    @Test
    public void theFactoryDefaultIsDoNothing() {
        assertEquals(ParkExitPolicy.KEEP, ParkExitPolicy.DEFAULT_POLICY);
        assertEquals("出厂默认必须是「保持不动」", NONE,
                ParkExitPolicy.actionFor(ParkExitPolicy.DEFAULT_POLICY, true));
    }

    @Test
    public void theThreePoliciesAreTheDocumentedValues() {
        assertEquals(0, ParkExitPolicy.KEEP);
        assertEquals(1, ParkExitPolicy.TURN_OFF);
        assertEquals(2, ParkExitPolicy.REMIND_ONLY);
        assertEquals(ParkExitPolicy.KEEP, ParkExitPolicy.MIN);
        assertEquals(ParkExitPolicy.REMIND_ONLY, ParkExitPolicy.MAX);
    }

    @Test
    public void aCorruptValueFallsBackToTheDefaultNotToTheNearestEnd() {
        // 存坏了说明这份配置不可信：此时最该做的是「什么都不做」，
        // 而不是把它当成「用户想要关空调」
        assertEquals(ParkExitPolicy.DEFAULT_POLICY, ParkExitPolicy.clamp(-1));
        assertEquals(ParkExitPolicy.DEFAULT_POLICY, ParkExitPolicy.clamp(99));
        assertEquals(ParkExitPolicy.DEFAULT_POLICY, ParkExitPolicy.clamp(Integer.MIN_VALUE));
        assertEquals(ParkExitPolicy.TURN_OFF, ParkExitPolicy.clamp(ParkExitPolicy.TURN_OFF));
    }

    @Test
    public void isValidRejectsOutOfRange() {
        assertTrue(ParkExitPolicy.isValid(ParkExitPolicy.KEEP));
        assertTrue(ParkExitPolicy.isValid(ParkExitPolicy.TURN_OFF));
        assertTrue(ParkExitPolicy.isValid(ParkExitPolicy.REMIND_ONLY));
        assertFalse(ParkExitPolicy.isValid(-1));
        assertFalse(ParkExitPolicy.isValid(3));
    }

    // ---------------- 2. 三档策略的动作 ----------------

    @Test
    public void keepDoesNothingEvenWhenTheAcIsRunning() {
        assertEquals(NONE, ParkExitPolicy.actionFor(ParkExitPolicy.KEEP, true));
        assertEquals(NONE, ParkExitPolicy.actionFor(ParkExitPolicy.KEEP, false));
    }

    @Test
    public void turnOffOnlyActsWhenTheAcIsActuallyOn() {
        assertEquals(ParkExitPolicy.Action.TURN_OFF,
                ParkExitPolicy.actionFor(ParkExitPolicy.TURN_OFF, true));
        assertEquals("空调本来就是关的，不该产生一次无谓下发", NONE,
                ParkExitPolicy.actionFor(ParkExitPolicy.TURN_OFF, false));
    }

    @Test
    public void remindOnlyNeverTouchesTheAc() {
        assertEquals(ParkExitPolicy.Action.REMIND,
                ParkExitPolicy.actionFor(ParkExitPolicy.REMIND_ONLY, true));
        assertEquals(ParkExitPolicy.Action.REMIND,
                ParkExitPolicy.actionFor(ParkExitPolicy.REMIND_ONLY, false));
    }

    @Test
    public void actionForNeverReturnsNull() {
        for (int policy = -5; policy <= 10; policy++) {
            for (boolean on : new boolean[]{false, true}) {
                assertNotNull(ParkExitPolicy.actionFor(policy, on));
            }
        }
    }

    // ---------------- 3. 落盘与回读 ----------------

    @Test
    public void thePolicyRoundTripsThroughStorage() {
        MemoryStore store = new MemoryStore();
        assertTrue(ParkExitPolicy.save(store, ParkExitPolicy.TURN_OFF));
        assertEquals(ParkExitPolicy.TURN_OFF, ParkExitPolicy.load(store));
    }

    @Test
    public void theKeyNameIsFixed() {
        assertEquals("hvac_park_exit_policy", ParkExitPolicy.KEY_POLICY);
    }

    @Test
    public void aFreshUserReadsTheDefault() {
        MemoryStore store = new MemoryStore();
        assertEquals("没存过键的老用户必须读到默认档", ParkExitPolicy.DEFAULT_POLICY,
                ParkExitPolicy.load(store));
        assertFalse("读默认档不该顺手把键写盘", store.values.containsKey(ParkExitPolicy.KEY_POLICY));
    }

    @Test
    public void aCorruptStoredValueReadsAsTheDefault() {
        MemoryStore store = new MemoryStore();
        store.putInt(ParkExitPolicy.KEY_POLICY, 77);
        assertEquals(ParkExitPolicy.DEFAULT_POLICY, ParkExitPolicy.load(store));
    }

    @Test
    public void anIllegalValueIsNotWrittenAtAll() {
        MemoryStore store = new MemoryStore();
        assertFalse(ParkExitPolicy.save(store, 42));
        assertFalse("非法值不该留在盘上", store.values.containsKey(ParkExitPolicy.KEY_POLICY));
    }

    @Test
    public void nullStorageDegradesToTheDefault() {
        assertEquals(ParkExitPolicy.DEFAULT_POLICY, ParkExitPolicy.load(null));
        assertFalse(ParkExitPolicy.save(null, ParkExitPolicy.TURN_OFF));
    }

    // ---------------- 4. 执行编排：边沿触发与安全默认 ----------------

    @Test
    public void anUnavailableSourceNeverExecutesAnything() {
        MemoryStore store = new MemoryStore();
        ParkExitPolicy.save(store, ParkExitPolicy.TURN_OFF);
        ParkExitCoordinator coordinator = new ParkExitCoordinator(store);
        FakeHvac hvac = new FakeHvac(true);

        assertFalse(coordinator.isAvailable());
        assertFalse("本机读不到下车信号时一次都不许执行", coordinator.onTick(hvac));
        assertEquals("空调不该被关", 0, hvac.turnOffCount);
        assertEquals(NONE, coordinator.consumeAction());
    }

    @Test
    public void theSameExitedLevelOnlyActsOnce() {
        ParkExitCoordinator coordinator = coordinatorWith(ParkExitPolicy.TURN_OFF);
        FakeHvac hvac = new FakeHvac(true);

        coordinator.setSignalSource(new FixedSource(true));
        assertTrue("第一次确证下车：执行", coordinator.onTick(hvac));
        assertFalse("同一段「已下车」不重复执行", coordinator.onTick(hvac));
        assertFalse(coordinator.onTick(hvac));
        assertEquals("关空调只该下发一次", 1, hvac.turnOffCount);
    }

    @Test
    public void comingBackAndLeavingAgainActsAgain() {
        ParkExitCoordinator coordinator = coordinatorWith(ParkExitPolicy.TURN_OFF);
        FakeHvac hvac = new FakeHvac(true);
        MutableSource source = new MutableSource(true);
        coordinator.setSignalSource(source);

        assertTrue(coordinator.onTick(hvac));
        source.exited = false;
        assertFalse("人回来了：只复位，不产生动作", coordinator.onTick(hvac));
        source.exited = true;
        assertTrue("又走一次：应当再执行", coordinator.onTick(hvac));
        assertEquals(2, hvac.turnOffCount);
    }

    @Test
    public void theConsumedActionIsClearedSoRedrawnUiDoesNotReRemind() {
        ParkExitCoordinator coordinator = coordinatorWith(ParkExitPolicy.REMIND_ONLY);
        FakeHvac hvac = new FakeHvac(true);
        coordinator.setSignalSource(new FixedSource(true));

        coordinator.onTick(hvac);
        assertEquals(ParkExitPolicy.Action.REMIND, coordinator.consumeAction());
        assertEquals("取走即清：重绘多少次都不该重复提醒", NONE, coordinator.consumeAction());
        assertEquals("只提醒档不该动空调", 0, hvac.turnOffCount);
    }

    @Test
    public void settingThePolicyWritesAndReadsBack() {
        MemoryStore store = new MemoryStore();
        ParkExitCoordinator coordinator = new ParkExitCoordinator(store);
        assertEquals(ParkExitPolicy.DEFAULT_POLICY, coordinator.policy());
        assertTrue(coordinator.setPolicy(ParkExitPolicy.REMIND_ONLY));
        assertEquals(ParkExitPolicy.REMIND_ONLY, coordinator.policy());
        assertFalse("越界值写不进去", coordinator.setPolicy(-1));
        assertEquals("写失败不该改动盘上的旧值", ParkExitPolicy.REMIND_ONLY, coordinator.policy());
    }

    @Test
    public void anAvailableSourceWithTheDefaultPolicyStillDoesNothing() {
        ParkExitCoordinator coordinator = coordinatorWith(ParkExitPolicy.KEEP);
        FakeHvac hvac = new FakeHvac(true);
        coordinator.setSignalSource(new FixedSource(true));

        assertFalse("默认档下即使确证下车也不产生动作", coordinator.onTick(hvac));
        assertEquals(0, hvac.turnOffCount);
        assertEquals(NONE, coordinator.consumeAction());
    }

    @Test
    public void aThrowingSourceIsTreatedAsNotExited() {
        ParkExitCoordinator coordinator = coordinatorWith(ParkExitPolicy.TURN_OFF);
        FakeHvac hvac = new FakeHvac(true);
        coordinator.setSignalSource(new ThrowingSource());

        assertFalse("读失败按「没下车」处理（安全侧）", coordinator.onTick(hvac));
        assertEquals(0, hvac.turnOffCount);
    }

    @Test
    public void nullSourceFallsBackToUnavailable() {
        ParkExitCoordinator coordinator = coordinatorWith(ParkExitPolicy.TURN_OFF);
        coordinator.setSignalSource(new FixedSource(true));
        coordinator.setSignalSource(null);
        assertFalse(coordinator.isAvailable());
        assertFalse(coordinator.unavailableReason().isEmpty());
    }

    @Test
    public void theDefaultUnavailableSourceSaysWhy() {
        assertFalse(UnavailableParkExitSignalSource.get().isAvailable());
        assertFalse(UnavailableParkExitSignalSource.get().isParkExited());
        assertFalse(UnavailableParkExitSignalSource.REASON.isEmpty());
    }

    // ---------------- 替身 ----------------

    private static ParkExitCoordinator coordinatorWith(int policy) {
        MemoryStore store = new MemoryStore();
        ParkExitPolicy.save(store, policy);
        return new ParkExitCoordinator(store);
    }

    /** 内存存储。 */
    private static final class MemoryStore implements ISettingsStore {

        final Map<String, Object> values = new HashMap<String, Object>();

        @Override
        public boolean putString(String key, String value) {
            values.put(key, value);
            return true;
        }

        @Override
        public String getString(String key, String defaultValue) {
            Object value = values.get(key);
            return value instanceof String ? (String) value : defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            values.put(key, value);
            return true;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Object value = values.get(key);
            return value instanceof Integer ? (Integer) value : defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            values.put(key, value);
            return true;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            values.put(key, value);
            return true;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            Object value = values.get(key);
            return value instanceof Long ? (Long) value : defaultValue;
        }

        @Override
        public boolean remove(String key) {
            values.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            values.clear();
            return true;
        }
    }

    /** 记录调用的空调口。 */
    private static final class FakeHvac implements ParkExitCoordinator.HvacPort {

        private final boolean on;
        int turnOffCount;

        FakeHvac(boolean on) {
            this.on = on;
        }

        @Override
        public boolean isHvacOn() {
            return on;
        }

        @Override
        public void turnHvacOff() {
            turnOffCount++;
        }
    }

    /** 恒返回同一电平的可用源。 */
    private static final class FixedSource implements ParkExitSignalSource {

        private final boolean exited;

        FixedSource(boolean exited) {
            this.exited = exited;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public boolean isParkExited() {
            return exited;
        }

        @Override
        public String reason() {
            return "";
        }
    }

    /** 电平可改的可用源（验「回来了再走一次」）。 */
    private static final class MutableSource implements ParkExitSignalSource {

        boolean exited;

        MutableSource(boolean exited) {
            this.exited = exited;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public boolean isParkExited() {
            return exited;
        }

        @Override
        public String reason() {
            return "";
        }
    }

    /** 读就抛异常的源：降级必须走安全侧。 */
    private static final class ThrowingSource implements ParkExitSignalSource {

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public boolean isParkExited() {
            throw new IllegalStateException("binder 断开了");
        }

        @Override
        public String reason() {
            return "";
        }
    }
}
