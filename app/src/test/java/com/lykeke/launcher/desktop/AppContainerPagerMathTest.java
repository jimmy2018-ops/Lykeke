package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/**
 * 「应用容器卡片」（方向 B）分页容量、尺寸夹取与旋钮连续遍历纯函数单测（纯 JVM）。
 */
public class AppContainerPagerMathTest {

    @Test
    public void collapsedSlotCountRespectsMinimumSlotWidthAndBounds() {
        int count1280 = AppContainerPagerMath.collapsedSlotCount(1052, 110, 96, 8);
        assertEquals(6, count1280);
        int width1280 = AppContainerPagerMath.collapsedSlotWidth(1052, count1280, 8);
        assertTrue("单格宽不能低于 96dp 下限", width1280 >= 96);

        int tight = AppContainerPagerMath.collapsedSlotCount(240, 110, 96, 8);
        assertEquals(2, tight);
        assertTrue(AppContainerPagerMath.collapsedSlotWidth(240, tight, 8) >= 96);

        assertEquals(1, AppContainerPagerMath.collapsedSlotCount(50, 110, 96, 8));
    }

    @Test
    public void pageCountsAndSlicesHandleEmptyAndMultiPageLists() {
        assertEquals(1, AppContainerPagerMath.pageCount(0));
        assertEquals(0, AppContainerPagerMath.pageItemCount(0, 0));

        assertEquals(1, AppContainerPagerMath.pageCount(8));
        assertEquals(8, AppContainerPagerMath.pageItemCount(8, 0));

        assertEquals(2, AppContainerPagerMath.pageCount(9));
        assertEquals(8, AppContainerPagerMath.pageItemCount(9, 0));
        assertEquals(1, AppContainerPagerMath.pageItemCount(9, 1));
        assertEquals(8, AppContainerPagerMath.globalIndex(1, 0));

        assertEquals(0, AppContainerPagerMath.clampPage(-3, 2));
        assertEquals(1, AppContainerPagerMath.clampPage(5, 2));
    }

    @Test
    public void floatPanelBoundsMatch84PercentWidthAndRespectClockTopSafeArea() {
        assertEquals(1075, AppContainerPagerMath.floatPanelWidth(1280));
        assertEquals(344, AppContainerPagerMath.floatPanelHeight(720, 102, 92, 344));
        assertEquals(344, AppContainerPagerMath.floatPanelHeight(600, 102, 92, 344));
        assertEquals(220, AppContainerPagerMath.floatPanelHeight(384, 96, 68, 288));
    }

    @Test
    public void dpadRightWrapsRowsAndFlipsToNextPageSmoothly() {
        AppContainerPagerMath.FocusMove rowWrap = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_RIGHT, 0, 3, 2, 8);
        assertEquals(AppContainerPagerMath.MOVE_CELL, rowWrap.kind);
        assertEquals(0, rowWrap.page);
        assertEquals(4, rowWrap.indexInPage);

        AppContainerPagerMath.FocusMove pageFlip = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_RIGHT, 0, 7, 2, 8);
        assertEquals(AppContainerPagerMath.MOVE_CELL, pageFlip.kind);
        assertEquals(1, pageFlip.page);
        assertEquals(0, pageFlip.indexInPage);

        AppContainerPagerMath.FocusMove endStay = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_RIGHT, 1, 2, 2, 3);
        assertEquals(AppContainerPagerMath.MOVE_STAY, endStay.kind);
    }

    @Test
    public void dpadLeftUpDownTraverseGridAndControlBars() {
        AppContainerPagerMath.FocusMove prevFlip = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_LEFT, 1, 0, 2, 3);
        assertEquals(AppContainerPagerMath.MOVE_CELL, prevFlip.kind);
        assertEquals(0, prevFlip.page);
        assertEquals(7, prevFlip.indexInPage);

        AppContainerPagerMath.FocusMove upCollapse = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_UP, 0, 2, 2, 8);
        assertEquals(AppContainerPagerMath.MOVE_COLLAPSE, upCollapse.kind);

        AppContainerPagerMath.FocusMove upRow = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_UP, 0, 6, 2, 8);
        assertEquals(AppContainerPagerMath.MOVE_CELL, upRow.kind);
        assertEquals(2, upRow.indexInPage);

        AppContainerPagerMath.FocusMove downPrevBtn = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_DOWN, 0, 4, 2, 8);
        assertEquals(AppContainerPagerMath.MOVE_PREV_BTN, downPrevBtn.kind);

        AppContainerPagerMath.FocusMove downNextBtn = AppContainerPagerMath.nextInGrid(
                KeyEvent.KEYCODE_DPAD_DOWN, 0, 7, 2, 8);
        assertEquals(AppContainerPagerMath.MOVE_NEXT_BTN, downNextBtn.kind);
    }

    @Test
    public void floatPanelFirstFrameWidthFallsBackToScreenWidthInsteadOfZero() {
        // 首帧量到宽度：与常规 84% 口弸一致
        assertEquals(1075, AppContainerPagerMath.floatPanelWidthFor(1280, 1280));
        // 首帧还没量到（容器宽 0）：用屏宽兜底，绝不返回 0 铺满整屏
        assertEquals(1075, AppContainerPagerMath.floatPanelWidthFor(0, 1280));
        assertEquals(538, AppContainerPagerMath.floatPanelWidthFor(0, 640));
        assertEquals(0, AppContainerPagerMath.floatPanelWidthFor(0, 0));
    }

    @Test
    public void statusStatesOnlyToggleBetweenPrimaryActionAndCollapse() {
        int[] dpads = {KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN};
        for (int code : dpads) {
            AppContainerPagerMath.FocusMove toCollapse =
                    AppContainerPagerMath.nextInStatus(code, true);
            assertEquals("主操作钮上四个方向都只能到收起钮",
                    AppContainerPagerMath.MOVE_COLLAPSE, toCollapse.kind);
            AppContainerPagerMath.FocusMove toAction =
                    AppContainerPagerMath.nextInStatus(code, false);
            assertEquals("收起钮上四个方向都只能回主操作钮",
                    AppContainerPagerMath.MOVE_CELL, toAction.kind);
        }
        assertEquals(AppContainerPagerMath.MOVE_STAY,
                AppContainerPagerMath.nextInStatus(KeyEvent.KEYCODE_ENTER, true).kind);
    }

    @Test
    public void collapsedRowKeepsSlotWidthAboveMinimumAndScrollsWhenOverflowing() {
        AppContainerChrome.CollapsedRowMetrics metrics =
                new AppContainerChrome.CollapsedRowMetrics(96, 8);
        // 3 格放得下：平分一行（向下取整，零头不溢出）+ 不滑
        int three = AppContainerChrome.collapsedSlotWidth(1052, 3, metrics);
        assertEquals(345, three);
        assertTrue("三格总宽不能超出可用宽",
                AppContainerChrome.collapsedRowWidth(1052, 3, metrics) <= 1052);
        assertFalse(AppContainerChrome.collapsedRowScrolls(1052, 3, metrics));

        // 12 格放不下：每格压到最小格宽 + 整行横向滚（单行不换行，所以不挤压图标）
        int many = AppContainerChrome.collapsedSlotWidth(1052, 12, metrics);
        assertEquals(96, many);
        assertTrue(AppContainerChrome.collapsedRowScrolls(1052, 12, metrics));
        assertEquals(96 * 12 + 8 * 11, AppContainerChrome.collapsedRowWidth(1052, 12, metrics));

        // 还没量到宽时不能把格子算成 0
        assertEquals(96, AppContainerChrome.collapsedSlotWidth(0, 4, metrics));
    }
}
