package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>要钉死的迁移</b>：默认关；开了才收起态；本应用在前台时一律隐藏；
 * 展开只从收起态出发；收起回收起态（不是隐藏）；「回到前台再退出去」要重新落回收起态
 * 而不是上一轮的展开态——这一条是用户最容易感觉到「不对劲」的地方。
 */
public class DockOverlayStateTest {

    @Test
    public void defaultsToHiddenBeforeAnyUserChoice() {
        DockOverlayState state = new DockOverlayState();

        assertEquals("出厂必须是不挂窗口", DockOverlayState.MODE_HIDDEN, state.mode());
        assertFalse("默认关", state.isEnabled());
        assertFalse(state.isShowing());
        assertFalse(state.isExpanded());
    }

    @Test
    public void enablingCollapsesInsteadOfExpanding() {
        DockOverlayState state = new DockOverlayState();

        assertTrue("开关变化必须报告状态变化", state.setEnabled(true));
        assertEquals("开了先给细横条，不直接甩一整行", DockOverlayState.MODE_COLLAPSED, state.mode());
        assertTrue(state.isShowing());
        assertFalse(state.isExpanded());
    }

    @Test
    public void disablingHidesImmediately() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.expand();

        assertTrue(state.setEnabled(false));

        assertEquals(DockOverlayState.MODE_HIDDEN, state.mode());
        assertFalse(state.isShowing());
    }

    @Test
    public void selfForegroundAlwaysHidesEvenWhenEnabled() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.expand();

        assertTrue(state.setSelfForeground(true));

        assertEquals("本应用在前台时桌面自己有底栏，不该再盖一条",
                DockOverlayState.MODE_HIDDEN, state.mode());
        assertFalse(state.canShow());
    }

    @Test
    public void leavingForegroundReturnsToCollapsedNotExpanded() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.expand();
        state.setSelfForeground(true);

        assertTrue(state.setSelfForeground(false));

        assertEquals("回到后台先给细横条，不沿用上一轮的展开态",
                DockOverlayState.MODE_COLLAPSED, state.mode());
        assertFalse(state.isExpanded());
    }

    @Test
    public void expandOnlyWorksFromCollapsed() {
        DockOverlayState state = new DockOverlayState();

        assertFalse("关着时展开无效", state.expand());
        assertEquals(DockOverlayState.MODE_HIDDEN, state.mode());

        state.setEnabled(true);
        assertTrue(state.expand());
        assertEquals(DockOverlayState.MODE_EXPANDED, state.mode());

        assertFalse("已展开时再展开是空动作", state.expand());
    }

    @Test
    public void collapseReturnsToCollapsedWhileAllowed() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.expand();

        assertTrue(state.collapse());

        assertEquals(DockOverlayState.MODE_COLLAPSED, state.mode());
        assertTrue("收起不是隐藏，窗口还在", state.isShowing());
        assertFalse("已收起时再收起是空动作", state.collapse());
    }

    @Test
    public void tapTogglesBetweenCollapsedAndExpanded() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);

        assertTrue(state.tap());
        assertEquals(DockOverlayState.MODE_EXPANDED, state.mode());

        assertTrue(state.tap());
        assertEquals(DockOverlayState.MODE_COLLAPSED, state.mode());
    }

    @Test
    public void repeatedSameValueReportsNoChange() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);

        assertFalse("同值重复设置不该被当成状态变化", state.setEnabled(true));
        assertFalse(state.setSelfForeground(false));
    }

    /** 隐藏态点一下不该凭空挂出窗口——展开只从收起态出发。 */
    @Test
    public void tapOnHiddenStateDoesNothing() {
        DockOverlayState state = new DockOverlayState();

        assertFalse(state.tap());

        assertEquals(DockOverlayState.MODE_HIDDEN, state.mode());
    }
}
