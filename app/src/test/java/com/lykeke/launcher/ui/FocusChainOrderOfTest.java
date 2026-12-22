package com.lykeke.launcher.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * {@code FocusChain.orderOf} 的纯函数单测；零 Android 实例化。
 *
 * <p>只测排序口径本身：把「上→下、同高左→右」这条规则钉死在这里，
 * 页面里 {@code link} 的装配才谈得上可预测。矩形一律写成
 * {@code [top, left, bottom, right]}，与 {@code FocusChain} 内部口径一致。
 *
 * <p>不用 Android 的 {@code Rect}、不建 {@code View}：这个方法就是靠这一点
 * 才能在没有设备的情况下守住焦点顺序。
 */
public class FocusChainOrderOfTest {

    /** 造一个 40 高、100 宽的矩形：纵向顺序用例的通用尺寸。 */
    private static int[] row(int top) {
        return new int[]{top, 0, top + 40, 100};
    }

    @Test
    public void emptyArrayReturnsEmptyOrder() {
        assertEquals(0, FocusChain.orderOf(new int[0][]).length);
        assertEquals(0, FocusChain.orderOf(null).length);
    }

    @Test
    public void singleElementIsItsOwnOrder() {
        assertArrayEquals(new int[]{0}, FocusChain.orderOf(new int[][]{row(0)}));
    }

    @Test
    public void threeStackedRowsGoTopToBottom() {
        int[][] bounds = {row(0), row(50), row(100)};
        assertArrayEquals(new int[]{0, 1, 2}, FocusChain.orderOf(bounds));
    }

    @Test
    public void shuffledRowsAreRestoredToGeometricOrder() {
        // 入参顺序是「第三行，第一行，第二行」，排序后必须回到 1 → 0 → 2
        int[][] bounds = {row(100), row(0), row(50)};
        assertArrayEquals(new int[]{1, 2, 0}, FocusChain.orderOf(bounds));
    }

    @Test
    public void sideBySideButtonsOnOneRowGoLeftToRight() {
        int[][] bounds = {
                new int[]{0, 200, 40, 300},
                new int[]{0, 0, 40, 100},
        };
        assertArrayEquals(new int[]{1, 0}, FocusChain.orderOf(bounds));
    }

    @Test
    public void sameRowIsJudgedByCenterNotByExactTop() {
        // 右边那颗矮 4px、top 高 2px，但竖向中心一致：仍是同一行，按 left 排
        int[][] bounds = {
                new int[]{2, 200, 38, 300},
                new int[]{0, 0, 40, 100},
        };
        assertArrayEquals(new int[]{1, 0}, FocusChain.orderOf(bounds));
    }

    @Test
    public void duplicateBoundsKeepInputOrder() {
        int[][] bounds = {
                new int[]{0, 0, 40, 100},
                new int[]{0, 0, 40, 100},
                new int[]{0, 0, 40, 100},
        };
        assertArrayEquals(new int[]{0, 1, 2}, FocusChain.orderOf(bounds));
    }

    @Test
    public void rowsWithTinyTopDriftStillSortTopToBottom() {
        // 上下不重叠，top 差 3px：不许当成同一行去比 left，仍按 top 排
        int[][] bounds = {
                new int[]{43, 900, 83, 1000},
                new int[]{40, 0, 80, 100},
        };
        assertArrayEquals(new int[]{1, 0}, FocusChain.orderOf(bounds));
    }

    @Test
    public void mixedGridReadsRowByRowLeftToRight() {
        // 两列网格：上排 (左, 右)、下排 (左, 右)，入参打乱
        int[][] bounds = {
                new int[]{50, 0, 90, 100},    // 下排左
                new int[]{0, 200, 40, 300},   // 上排右
                new int[]{50, 200, 90, 300},  // 下排右
                new int[]{0, 0, 40, 100},     // 上排左
        };
        assertArrayEquals(new int[]{3, 1, 0, 2}, FocusChain.orderOf(bounds));
    }

    @Test
    public void zeroHeightItemsKeepAddOrder() {
        // 尚未 layout（高度为 0）时全部归为同一行带，排序退化为稳定保序 = addView 顺序
        int[][] bounds = {
                new int[]{0, 0, 0, 0},
                new int[]{0, 0, 0, 0},
                new int[]{0, 0, 0, 0},
        };
        assertArrayEquals(new int[]{0, 1, 2}, FocusChain.orderOf(bounds));
    }
}
