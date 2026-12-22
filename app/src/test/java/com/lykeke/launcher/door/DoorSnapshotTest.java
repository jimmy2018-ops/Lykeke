package com.lykeke.launcher.door;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link DoorSnapshot} 单测（纯 JVM）。
 *
 * <p>覆盖逐门/逐窗取值、计数一致不变量、越界返回 false、构造防御性拷贝，
 * 以及仅留总数时两参兼容构造的语义。
 */
public class DoorSnapshotTest {

    /** 数组构造：计数由逐门/逐窗布尔推导，取值与入参一致。 */
    @Test
    public void arrayConstructorDerivesCountsAndPerPositionFlags() {
        DoorSnapshot snapshot = new DoorSnapshot(
                new boolean[]{true, false, true, false},
                new boolean[]{false, true, false, true});

        assertEquals("门计数应等于 true 个数", 2, snapshot.openedDoorCount);
        assertEquals("窗计数应等于 true 个数", 2, snapshot.openedWindowCount);

        assertTrue(snapshot.isDoorOpened(1));
        assertFalse(snapshot.isDoorOpened(2));
        assertTrue(snapshot.isDoorOpened(3));
        assertFalse(snapshot.isDoorOpened(4));

        assertFalse(snapshot.isWindowOpened(1));
        assertTrue(snapshot.isWindowOpened(2));
        assertFalse(snapshot.isWindowOpened(3));
        assertTrue(snapshot.isWindowOpened(4));
    }

    /** 不变量：计数恒等于对应布尔数组中 true 的个数。 */
    @Test
    public void countAlwaysEqualsTrueBooleanCount() {
        assertEquals(4, new DoorSnapshot(new boolean[]{true, true, true, true},
                new boolean[4]).openedDoorCount);
        assertEquals(0, new DoorSnapshot(new boolean[4], new boolean[4]).openedWindowCount);
        assertEquals(3, new DoorSnapshot(new boolean[]{false, true, true, true},
                new boolean[]{true, false, false, false}).openedDoorCount);
        assertEquals(1, new DoorSnapshot(new boolean[4],
                new boolean[]{false, false, false, true}).openedWindowCount);
    }

    /** 越界位置（0 / 5 / -1）返回 false，不抛异常。 */
    @Test
    public void outOfRangePositionReturnsFalse() {
        DoorSnapshot snapshot = new DoorSnapshot(new boolean[]{true, true, true, true},
                new boolean[]{true, true, true, true});

        for (int bad : new int[]{0, 5, -1, Integer.MAX_VALUE}) {
            assertFalse("门越界应为 false: " + bad, snapshot.isDoorOpened(bad));
            assertFalse("窗越界应为 false: " + bad, snapshot.isWindowOpened(bad));
        }
    }

    /** 构造时防御性拷贝：构造后改动入参数组不影响已建快照。 */
    @Test
    public void constructionDefensivelyCopiesInputArrays() {
        boolean[] doors = new boolean[]{true, false, false, false};
        boolean[] windows = new boolean[]{false, true, false, false};
        DoorSnapshot snapshot = new DoorSnapshot(doors, windows);

        doors[0] = false;
        doors[3] = true;
        windows[1] = false;
        windows[2] = true;

        assertTrue("原门位 1 应保持 true", snapshot.isDoorOpened(1));
        assertFalse("原门位 4 应保持 false", snapshot.isDoorOpened(4));
        assertTrue("原窗位 2 应保持 true", snapshot.isWindowOpened(2));
        assertFalse("原窗位 3 应保持 false", snapshot.isWindowOpened(3));
        assertEquals(1, snapshot.openedDoorCount);
        assertEquals(1, snapshot.openedWindowCount);
    }

    /** 两参兼容构造：0~4 范围内逐门布尔布局仍满足计数不变量。 */
    @Test
    public void countConstructorKeepsInvariantInValidRange() {
        DoorSnapshot snapshot = new DoorSnapshot(2, 1);

        assertEquals(2, snapshot.openedDoorCount);
        assertEquals(1, snapshot.openedWindowCount);
        assertTrue(snapshot.isDoorOpened(1));
        assertTrue(snapshot.isDoorOpened(2));
        assertFalse(snapshot.isDoorOpened(3));
        assertFalse(snapshot.isDoorOpened(4));
        assertTrue(snapshot.isWindowOpened(1));
        assertFalse(snapshot.isWindowOpened(2));

        int doorTrue = 0;
        int windowTrue = 0;
        for (int p = 1; p <= DoorSnapshot.POSITION_COUNT; p++) {
            if (snapshot.isDoorOpened(p)) {
                doorTrue++;
            }
            if (snapshot.isWindowOpened(p)) {
                windowTrue++;
            }
        }
        assertEquals(snapshot.openedDoorCount, doorTrue);
        assertEquals(snapshot.openedWindowCount, windowTrue);
    }

    /** 两参兼容构造：-1 不可用哨兵保留，逐门布尔无意义全为 false。 */
    @Test
    public void countConstructorKeepsUnavailableSentinel() {
        DoorSnapshot snapshot = new DoorSnapshot(-1, -1);

        assertEquals(-1, snapshot.openedDoorCount);
        assertEquals(-1, snapshot.openedWindowCount);
        for (int p = 1; p <= DoorSnapshot.POSITION_COUNT; p++) {
            assertFalse(snapshot.isDoorOpened(p));
            assertFalse(snapshot.isWindowOpened(p));
        }
    }

    /** 两参兼容构造：契约外计数（>4 / < -1）归一后不变量仍成立。 */
    @Test
    public void countConstructorNormalizesOutOfRangeCounts() {
        DoorSnapshot high = new DoorSnapshot(9, 5);
        assertEquals(4, high.openedDoorCount);
        assertEquals(4, high.openedWindowCount);
        for (int p = 1; p <= DoorSnapshot.POSITION_COUNT; p++) {
            assertTrue(high.isDoorOpened(p));
            assertTrue(high.isWindowOpened(p));
        }

        DoorSnapshot negative = new DoorSnapshot(-7, -2);
        assertEquals(-1, negative.openedDoorCount);
        assertEquals(-1, negative.openedWindowCount);
        for (int p = 1; p <= DoorSnapshot.POSITION_COUNT; p++) {
            assertFalse(negative.isDoorOpened(p));
            assertFalse(negative.isWindowOpened(p));
        }
    }

    /** 入参数组长度不足时按缺省 false 补齐，不越界、不抛异常。 */
    @Test
    public void shortInputArrayIsPaddedWithFalse() {
        DoorSnapshot snapshot = new DoorSnapshot(
                new boolean[]{true, false},
                new boolean[]{true});

        assertEquals(1, snapshot.openedDoorCount);
        assertEquals(1, snapshot.openedWindowCount);
        assertFalse(snapshot.isDoorOpened(3));
        assertFalse(snapshot.isDoorOpened(4));
        assertFalse(snapshot.isWindowOpened(2));
    }
}
