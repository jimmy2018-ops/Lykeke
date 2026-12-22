package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/**
 * 告警带焦点路由单测（§4A.8.2 那张表，逐行）。
 *
 * <p><b>为什么值得逐行验</b>：焦点链错了不会崩、不会抛异常，只会表现为「按了键结果动了别处」
 *
 * <p>本轮的硬要求全在这几条里：
 * <ol>
 *   <li><b>带默认不进主焦点链</b>：非最后一站的 UP 不许跳到带；</li>
 *   <li><b>入口唯一</b>：只有 Dock 最后一站 + UP 能进带；</li>
 *   <li><b>出口唯一</b>：只有 DOWN 能回 Dock 最后一站；</li>
 *   <li><b>BACK 一次只做一件事</b>：先收带，焦点回 Dock，不掉到桌面；</li>
 *   <li><b>站数</b>：① 8 / ② 无动作 8 / ② 有动作 9。</li>
 * </ol>
 */
public class AlertBandKeyRouteTest {

    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final int ENTER = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final int ENTER2 = KeyEvent.KEYCODE_ENTER;
    private static final int BACK = KeyEvent.KEYCODE_BACK;

    // ---------------- 入口唯一：Dock 最后一站 + UP ----------------

    @Test
    public void lastDockStationGoesUpIntoTheBand() {
        assertEquals("§4A.8.2：进入带的唯一入口",
                AlertBandKeyRoute.FOCUS_ACTION,
                AlertBandKeyRoute.onBandKey(UP, true, false, true, true));
    }

    @Test
    public void otherDockStationsGoUpToDesktopContentNotTheBand() {
        assertEquals("非最后一站的 UP 不跳到带（§4A.8.2 第二行）",
                AlertBandKeyRoute.DESKTOP_CONTENT,
                AlertBandKeyRoute.onBandKey(UP, true, false, false, true));
    }

    @Test
    public void lastDockStationUpDoesNothingWhenTheBandHasNoAction() {
        // 带没有可获焦元素（8 站那一档）：UP 仍走桌面内容区，不许落到一个不存在的站上
        assertEquals(AlertBandKeyRoute.DESKTOP_CONTENT,
                AlertBandKeyRoute.onBandKey(UP, true, false, true, false));
    }

    // ---------------- 带不在链上时：其它键一律交回既有路由 ----------------

    @Test
    public void dockKeysPassThroughWhileFocusIsNotOnTheBand() {
        int[] keys = {DOWN, LEFT, RIGHT, ENTER, ENTER2};
        for (int key : keys) {
            assertEquals("带与焦点无关时不许拦截：" + key, AlertBandKeyRoute.PASS,
                    AlertBandKeyRoute.onBandKey(key, true, false, false, true));
        }
    }

    // ---------------- 带在链上时：逐行 ----------------

    @Test
    public void leftRightAndUpStayOnTheBand() {
        // 带内只有这一站，左右上下都没有别的站 → 自指，焦点不许跑去桌面
        assertEquals(AlertBandKeyRoute.STAY_ON_BAND,
                AlertBandKeyRoute.onBandKey(LEFT, true, true, false, true));
        assertEquals(AlertBandKeyRoute.STAY_ON_BAND,
                AlertBandKeyRoute.onBandKey(RIGHT, true, true, false, true));
        assertEquals("带上没有上站，UP 自指（§4A.8.2 第四行）",
                AlertBandKeyRoute.STAY_ON_BAND,
                AlertBandKeyRoute.onBandKey(UP, true, true, false, true));
    }

    @Test
    public void downIsTheOnlyWayBackToTheDock() {
        assertEquals("§4A.8.2：离开带的唯一出口",
                AlertBandKeyRoute.DOCK_LAST_SLOT,
                AlertBandKeyRoute.onBandKey(DOWN, true, true, false, true));
        assertEquals("与 Dock 最后一站是否获焦无关，DOWN 一律回那一站",
                AlertBandKeyRoute.DOCK_LAST_SLOT,
                AlertBandKeyRoute.onBandKey(DOWN, true, true, true, true));
    }

    @Test
    public void bothEnterKeysOpenTheDetailPage() {
        assertEquals(AlertBandKeyRoute.OPEN_DETAIL,
                AlertBandKeyRoute.onBandKey(ENTER, true, true, false, true));
        assertEquals(AlertBandKeyRoute.OPEN_DETAIL,
                AlertBandKeyRoute.onBandKey(ENTER2, true, true, false, true));
    }

    @Test
    public void backRetractsTheBandInsteadOfLeavingTheScreen() {
        assertEquals("§4A.8.2 最后一行：BACK 先收带",
                AlertBandKeyRoute.RETRACT_BAND,
                AlertBandKeyRoute.onBandKey(BACK, true, true, false, true));
    }

    //
    // 判据：BACK 一次只做一件事，且**任何时候按 BACK 都不空跑**——带在屏上就是用户眼前
    // 最近的一层，无论焦点在带上还是在 Dock，第一下 BACK 都收带；只有带不在屏上才交回
    // 既有路由。修前「带可见 + 焦点不在带上」这一条会走到 PASS，被层清单吃掉却什么都不做。

    @Test
    public void backRetractsTheBandWhenFocusIsOnTheBand() {
        assertEquals("① 焦点在带上：BACK 先收带",
                AlertBandKeyRoute.RETRACT_BAND,
                AlertBandKeyRoute.onBandKey(BACK, true, true, false, true));
        assertTrue("收带结论必须吃掉按键",
                AlertBandKeyRoute.consumes(AlertBandKeyRoute.onBandKey(BACK, true, true, false, true)));
    }

    @Test
    public void backRetractsTheBandWhenVisibleButFocusIsOnTheDock() {
        assertEquals("② 带可见、焦点不在带上：BACK 仍先收带（不许空跑）",
                AlertBandKeyRoute.RETRACT_BAND,
                AlertBandKeyRoute.onBandKey(BACK, true, false, false, true));
        assertTrue("收带结论必须吃掉按键",
                AlertBandKeyRoute.consumes(AlertBandKeyRoute.onBandKey(BACK, true, false, false, true)));
    }

    @Test
    public void backPassesThroughWhenBandIsNotVisible() {
        assertEquals("③ 带不可见：BACK 交回既有路由",
                AlertBandKeyRoute.PASS,
                AlertBandKeyRoute.onBandKey(BACK, false, false, false, true));
        assertFalse("交回既有路由就不吃按键",
                AlertBandKeyRoute.consumes(AlertBandKeyRoute.onBandKey(BACK, false, false, false, true)));
    }

    @Test
    public void unknownKeysPassThroughEvenOnTheBand() {
        assertEquals(AlertBandKeyRoute.PASS,
                AlertBandKeyRoute.onBandKey(KeyEvent.KEYCODE_MENU, true, true, false, true));
    }

    // ---------------- 收带后焦点去哪 ----------------

    @Test
    public void focusReturnsToTheDockAfterRetractNeverToTheDesktop() {
        assertEquals("§4A.8.2：焦点回 Dock 最后一站，不掉到桌面（早期迭代那个坑）",
                AlertBandKeyRoute.DOCK_LAST_SLOT, AlertBandKeyRoute.focusAfterRetract());
    }

    // ---------------- 消费语义 ----------------

    @Test
    public void routeConsumptionMatchesIntent() {
        assertFalse("PASS 交回既有路由", AlertBandKeyRoute.consumes(AlertBandKeyRoute.PASS));
        assertFalse("桌面内容区由既有路由决定吃什么",
                AlertBandKeyRoute.consumes(AlertBandKeyRoute.DESKTOP_CONTENT));
        int[] consumed = {
                AlertBandKeyRoute.FOCUS_ACTION, AlertBandKeyRoute.STAY_ON_BAND,
                AlertBandKeyRoute.DOCK_LAST_SLOT, AlertBandKeyRoute.OPEN_DETAIL,
                AlertBandKeyRoute.RETRACT_BAND,
        };
        for (int route : consumed) {
            assertTrue("本类给出明确去向时必须吃掉按键：" + route,
                    AlertBandKeyRoute.consumes(route));
        }
    }

    // ---------------- 站数（§4A.8.1） ----------------

    @Test
    public void stationCountMatchesTheThreeRowsOfTheTable() {
        assertEquals("① 空闲 / ② 无动作：8 站", 8, AlertBandKeyRoute.stationCount(8, false));
        assertEquals("② 有「查看」：9 站", 9, AlertBandKeyRoute.stationCount(8, true));
        assertEquals("没有 Dock 时报 0 / 1，不出现负数",
                0, AlertBandKeyRoute.stationCount(0, false));
        assertEquals(1, AlertBandKeyRoute.stationCount(0, true));
    }

    @Test
    public void dockStationsAreEightPerSection35() {
        // 快捷 ×3 + 应用 ×2 + 读数 ×2 + 临态宽格 ×1
        assertEquals(8, AlertBandHost.dockStations());
    }
}
