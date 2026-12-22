package com.lykeke.launcher.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * HUD 扫描状态机单测（纯 JVM，差距表 #86）。
 *
 * <p>钉三件事：<b>进度</b>（去重后计数）、<b>超时</b>（越线自己停、之后不再收结果）、
 * <b>取消与停止</b>（各自进对的那一态）。时态推进用手动毫秒数，不 sleep、不依赖系统时间。
 */
public class HudScanStateTest {

    private static final String A = "AA:BB:CC:DD:EE:01";
    private static final String B = "AA:BB:CC:DD:EE:02";

    @Test
    public void freshStateIsSearchingAndEmpty() {
        HudScanState state = new HudScanState();

        assertEquals(HudScanState.SEARCHING, state.status());
        assertTrue(state.isSearching());
        assertFalse(state.isFinished());
        assertEquals(0, state.foundCount());
        assertEquals(HudScanState.DEFAULT_TIMEOUT_MS, state.timeoutMs());
    }

    // ================================================================ 进度与去重

    @Test
    public void addsDevicesInFirstSeenOrder() {
        HudScanState state = new HudScanState();

        assertTrue(state.add(A, "HUD-A"));
        assertTrue(state.add(B, "HUD-B"));

        List<HudScanState.Found> devices = state.devices();
        assertEquals(2, devices.size());
        assertEquals(A, devices.get(0).address);
        assertEquals(B, devices.get(1).address);
    }

    @Test
    public void sameAddressIsDeduplicated() {
        HudScanState state = new HudScanState();

        assertTrue(state.add(A, "HUD-A"));
        assertFalse("同一台再来一次不算新增", state.add(A, "HUD-A"));

        assertEquals(1, state.foundCount());
        assertEquals(1, state.devices().size());
    }

    @Test
    public void deduplicationIgnoresCaseAndWhitespace() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");

        assertFalse("大小写不同仍是同一台", state.add(A.toLowerCase(), "HUD-A"));
        assertFalse("带空格仍是同一台", state.add("  " + A + "  ", "HUD-A"));

        assertEquals(1, state.foundCount());
        assertEquals("保留规范化后的地址", A, state.devices().get(0).address);
    }

    @Test
    public void emptyAddressIsIgnored() {
        HudScanState state = new HudScanState();

        assertFalse(state.add(null, "x"));
        assertFalse(state.add("", "x"));
        assertFalse(state.add("   ", "x"));

        assertEquals("没有地址的条目没法连，不进列表", 0, state.foundCount());
    }

    @Test
    public void missingNameIsTolerated() {
        HudScanState state = new HudScanState();
        state.add(A, null);

        HudScanState.Found found = state.devices().get(0);
        assertEquals("", found.name);
        assertTrue("无名设备也要有个说法", found.label().contains("未命名"));
    }

    @Test
    public void labelHidesTheFullMac() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");

        String label = state.devices().get(0).label();
        assertFalse("完整 MAC 不上界面", label.contains("AA:BB:CC:DD"));
        assertTrue("只留后 6 位", label.contains("EE:01"));
    }

    @Test
    public void devicesListIsUnmodifiable() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");

        try {
            state.devices().clear();
            throw new AssertionError("对外列表必须只读");
        } catch (UnsupportedOperationException expected) {
            // 预期
        }
    }

    // ================================================================ 超时

    @Test
    public void tickBelowTimeoutKeepsSearching() {
        HudScanState state = new HudScanState(30_000L);

        assertFalse(state.tick(29_999L));

        assertEquals(HudScanState.SEARCHING, state.status());
        assertEquals(29_999L, state.elapsedMs());
    }

    @Test
    public void tickAtTimeoutStopsAndSaysStop() {
        HudScanState state = new HudScanState(30_000L);

        assertTrue("到点必须让调用方停扫", state.tick(30_000L));

        assertEquals(HudScanState.TIMEOUT, state.status());
        assertFalse(state.isSearching());
        assertTrue(state.isFinished());
    }

    @Test
    public void tickOvershootAlsoStops() {
        HudScanState state = new HudScanState(1_000L);

        assertTrue(state.tick(99_999L));
        assertEquals(HudScanState.TIMEOUT, state.status());
    }

    @Test
    public void devicesAfterTimeoutAreRejected() {
        HudScanState state = new HudScanState(1_000L);
        state.tick(1_000L);

        assertFalse("超时之后再来的设备不再收", state.add(A, "HUD-A"));
        assertEquals(0, state.foundCount());
    }

    @Test
    public void tickIsIdempotentAfterTimeout() {
        HudScanState state = new HudScanState(1_000L);
        state.tick(1_000L);

        assertFalse("已经停过就不再要求停", state.tick(2_000L));
    }

    @Test
    public void devicesFoundBeforeTimeoutAreKept() {
        HudScanState state = new HudScanState(1_000L);
        state.add(A, "HUD-A");
        state.tick(1_000L);

        assertEquals("超时不抹掉已经找到的", 1, state.foundCount());
        assertEquals(HudScanState.TIMEOUT, state.status());
    }

    @Test
    public void elapsedNeverGoesBackwards() {
        HudScanState state = new HudScanState(30_000L);
        state.tick(5_000L);
        state.tick(3_000L);

        assertEquals("墙上时间被回拨也不该倒退", 5_000L, state.elapsedMs());
    }

    @Test
    public void zeroOrNegativeTimeoutFallsBackToDefault() {
        assertEquals(HudScanState.DEFAULT_TIMEOUT_MS, new HudScanState(0L).timeoutMs());
        assertEquals(HudScanState.DEFAULT_TIMEOUT_MS, new HudScanState(-5L).timeoutMs());
    }

    // ================================================================ 停止 / 取消

    @Test
    public void stopWithResultsGoesToFound() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");

        assertEquals(HudScanState.FOUND, state.stop());
        assertEquals(HudScanState.FOUND, state.status());
        assertTrue(state.isFinished());
    }

    @Test
    public void stopWithoutResultsGoesToEmpty() {
        HudScanState state = new HudScanState();

        assertEquals("一台都没找到要说实话", HudScanState.EMPTY, state.stop());
    }

    @Test
    public void stopIsIdempotent() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");
        state.stop();

        assertEquals("停过再停保持原态", HudScanState.FOUND, state.stop());
    }

    @Test
    public void stopAfterTimeoutKeepsTimeout() {
        HudScanState state = new HudScanState(1_000L);
        state.tick(1_000L);

        assertEquals("超时是既成事实，不该被改成 FOUND/EMPTY",
                HudScanState.TIMEOUT, state.stop());
    }

    @Test
    public void devicesAfterStopAreRejected() {
        HudScanState state = new HudScanState();
        state.stop();

        assertFalse(state.add(A, "HUD-A"));
        assertEquals(0, state.foundCount());
    }

    @Test
    public void cancelWins() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");
        state.cancel();

        assertEquals(HudScanState.CANCELLED, state.status());
        assertFalse(state.add(B, "HUD-B"));
        assertFalse(state.tick(999_999L));
    }

    // ================================================================ 再搜一次

    @Test
    public void restartKeepsResultsAndReturnsToSearching() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");
        state.stop();

        assertTrue(state.restart());

        assertEquals(HudScanState.SEARCHING, state.status());
        assertEquals("再搜一次不清掉已经找到的", 1, state.foundCount());
        assertEquals(0L, state.elapsedMs());
    }

    @Test
    public void restartWhileSearchingIsANoOp() {
        HudScanState state = new HudScanState();

        assertFalse(state.restart());
        assertEquals(HudScanState.SEARCHING, state.status());
    }

    @Test
    public void restartAfterTimeoutIsAllowed() {
        HudScanState state = new HudScanState(1_000L);
        state.tick(1_000L);

        assertTrue(state.restart());
        assertTrue(state.isSearching());
        assertFalse("计时也一起重来", state.tick(500L));
    }

    @Test
    public void clearDevicesEmptiesTheTable() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");

        assertTrue(state.clearDevices());
        assertEquals(0, state.foundCount());
        assertFalse("空表再清返回 false", state.clearDevices());
    }

    @Test
    public void foundObjectsAreImmutableValueViews() {
        HudScanState state = new HudScanState();
        state.add(A, "HUD-A");

        HudScanState.Found found = state.devices().get(0);
        assertNotNull(found.label());
        assertEquals("HUD-A · …:EE:01", found.toString());
    }
}
