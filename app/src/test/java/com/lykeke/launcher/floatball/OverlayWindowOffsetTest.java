package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么这份落点要单独测</b>：多个窗口如果能摆到同一个位置，用户只看得见上面那个，
 * 会以为「只开了一个」——这不是崩溃，是「功能看起来没生效」，最难被投诉也最难被定位。
 * 落点算术是纯函数，直接跑完所有坑位比在车机上一个个点快得多。
 *
 * <p><b>回卷而不是夹取</b>：夹取会让起步位置之后的窗口全部叠在右下角（开了 6 个却只多出
 * 3 个位置）；取模回卷则保证每个坑位都不同，只要屏放得下。
 */
public class OverlayWindowOffsetTest {

    /** 1080×600 屏上的典型参数：步长 24dp≈36px，窗口 200dp×120dp。 */
    private static final int[] ORIGIN = {72, 144};

    private static final int STEP = 36;

    /** 窗口左上角能取到的最大值（屏 - 窗口）。 */
    private static final int[] LIMIT = {880, 480};

    // ---------------- 1. 基本行为 ----------------

    /** 第 0 个窗口就落在起点。 */
    @Test
    public void firstWindowSitsAtTheOrigin() {
        assertArrayEquals(ORIGIN, OverlayWindowWiring.offsetFor(0, ORIGIN, STEP, LIMIT));
    }

    /** 每多一个窗口往右下挪一格。 */
    @Test
    public void eachWindowStepsDownRight() {
        int[] first = OverlayWindowWiring.offsetFor(0, ORIGIN, STEP, LIMIT);
        int[] second = OverlayWindowWiring.offsetFor(1, ORIGIN, STEP, LIMIT);
        int[] third = OverlayWindowWiring.offsetFor(2, ORIGIN, STEP, LIMIT);

        assertEquals(STEP, second[0] - first[0]);
        assertEquals(STEP, second[1] - first[1]);
        assertEquals(STEP, third[0] - second[0]);
        assertEquals(STEP, third[1] - second[1]);
    }

    /** 各不相同的落点：任意两个坑位都不能完全相同（否则看起来像少开了一个）。 */
    @Test
    public void noTwoWindowsShareTheSameSpot() {
        for (int i = 0; i < OverlayWindowStack.MAX_WINDOWS; i++) {
            int[] a = OverlayWindowWiring.offsetFor(i, ORIGIN, STEP, LIMIT);
            for (int j = i + 1; j < OverlayWindowStack.MAX_WINDOWS; j++) {
                int[] b = OverlayWindowWiring.offsetFor(j, ORIGIN, STEP, LIMIT);
                assertTrue("第 " + i + " 个与第 " + j + " 个窗口摆在了同一位置",
                        a[0] != b[0] || a[1] != b[1]);
            }
        }
    }

    // ---------------- 2. 边界 ----------------

    /** 落点永远夹在可用区内：左/上不为负，右/下不超出 {@code limit}。 */
    @Test
    public void spotsAlwaysStayInsideTheLimit() {
        for (int i = 0; i < 40; i++) {
            int[] at = OverlayWindowWiring.offsetFor(i, ORIGIN, STEP, LIMIT);
            assertTrue("第 " + i + " 个窗口 x 越界：" + at[0], at[0] >= 0 && at[0] < LIMIT[0]);
            assertTrue("第 " + i + " 个窗口 y 越界：" + at[1], at[1] >= 0 && at[1] < LIMIT[1]);
        }
    }

    /** 步长非正时按 1 处理（不返回原地不动的结果，也不除零）。 */
    @Test
    public void nonPositiveStepFallsBackToOne() {
        int[] first = OverlayWindowWiring.offsetFor(0, ORIGIN, 0, LIMIT);
        int[] second = OverlayWindowWiring.offsetFor(1, ORIGIN, 0, LIMIT);
        assertArrayEquals(ORIGIN, first);
        assertEquals(ORIGIN[0] + 1, second[0]);
    }

    /** 负下标按 0 处理（调用方传错时不许算出负坐标）。 */
    @Test
    public void negativeIndexFallsBackToTheOrigin() {
        assertArrayEquals(ORIGIN, OverlayWindowWiring.offsetFor(-3, ORIGIN, STEP, LIMIT));
    }

    /** 起点为负时归零（窗口左上角不能是负的）。 */
    @Test
    public void negativeOriginIsClamped() {
        int[] at = OverlayWindowWiring.offsetFor(0, new int[]{-50, -80}, STEP, LIMIT);
        assertEquals(0, at[0]);
        assertEquals(0, at[1]);
    }

    /** 入参为空：返回 {0, 0}，不抛（调用方漏传时宁可叠在左上角也不要崩）。 */
    @Test
    public void degenerateInputReturnsOriginZero() {
        assertArrayEquals(new int[]{0, 0},
                OverlayWindowWiring.offsetFor(0, null, STEP, LIMIT));
        assertArrayEquals(new int[]{0, 0},
                OverlayWindowWiring.offsetFor(0, ORIGIN, STEP, null));
        assertArrayEquals(new int[]{0, 0},
                OverlayWindowWiring.offsetFor(0, new int[]{1}, STEP, LIMIT));
    }

    /** limit 为非正时按 1 处理：结果必然是 0（不除零、不越界）。 */
    @Test
    public void nonPositiveLimitFallsBackToZeroSpot() {
        int[] at = OverlayWindowWiring.offsetFor(3, ORIGIN, STEP, new int[]{0, 0});
        assertEquals(0, at[0]);
        assertEquals(0, at[1]);
    }
}
