package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ForegroundApp;

import org.junit.Test;

/**
 *
 * <p><b>测的是「哪些情况下该出球、回桌面走哪条路」</b>：这两条判定一旦错，
 * 用户看到的分别是「桌面被盖住却回不去」与「球盖在设置页上什么也点不动」。
 * 现在「桌面被盖住」这一条用「我是默认桌面 + 我不在前台」两条已知事实真判了，
 * 九种组合全部在这里钉住。
 */
public class ReturnBallPolicyTest {

    // ---------------- 1. 全屏应用判定 ----------------

    /** 我是默认桌面 + 我不在前台 → 确实有个应用盖住了桌面。 */
    @Test
    public void defaultHomeBehindAnotherAppCountsAsCovered() {
        assertTrue(ReturnBallPolicy.isFullscreenAppOnTop(true, false, ForegroundApp.known("com.amap")));
    }

    /** 我在前台 → 不出球（桌面自己有返回手段）。 */
    @Test
    public void selfForegroundIsNotCovered() {
        assertFalse(ReturnBallPolicy.isFullscreenAppOnTop(true, true, ForegroundApp.known("com.amap")));
    }

    /** 不是默认桌面 → 不判「被盖住」（用户可能就在另一个桌面里）。 */
    @Test
    public void notDefaultHomeIsNeverCovered() {
        assertFalse(ReturnBallPolicy.isFullscreenAppOnTop(false, false, ForegroundApp.known("com.amap")));
    }

    /** 系统设置这类确定非全屏的页面不打扰。 */
    @Test
    public void settingsPageIsNotFullscreen() {
        assertFalse(ReturnBallPolicy.isFullscreenAppOnTop(true, false,
                ForegroundApp.known("com.android.settings")));
        assertFalse(ReturnBallPolicy.isFullscreenAppOnTop(true, false,
                ForegroundApp.known("com.android.systemui")));
    }

    /** 探测器没接上：仍按「桌面被盖住」处理（宁可多给一个出口）。 */
    @Test
    public void missingProbeStillAllowsReturnBall() {
        assertTrue(ReturnBallPolicy.isFullscreenAppOnTop(true, false, null));
    }

    /** 判不出是谁：与没接上同档。 */
    @Test
    public void unknownForegroundStillAllowsReturnBall() {
        assertTrue(ReturnBallPolicy.isFullscreenAppOnTop(true, false, ForegroundApp.unknown()));
        assertTrue(ReturnBallPolicy.isFullscreenAppOnTop(true, false,
                ForegroundApp.notAuthorized()));
        assertTrue(ReturnBallPolicy.isFullscreenAppOnTop(true, false,
                ForegroundApp.unsupported()));
    }

    // ---------------- 2. 可见性总判定 ----------------

    /** 用户关掉球 → 永远不显示（智能显隐不能把球变出来）。 */
    @Test
    public void disabledBallNeverShows() {
        assertEquals(ReturnBallPolicy.HIDE, ReturnBallPolicy.visibility(false, true, true, false,
                ForegroundApp.known("com.amap")));
    }

    /** 用户关掉智能显隐 → 一直显示（老口径不被本类改写）。 */
    @Test
    public void smartHideOffMeansAlwaysShow() {
        assertEquals(ReturnBallPolicy.SHOW, ReturnBallPolicy.visibility(true, false, true, true,
                ForegroundApp.known("com.amap")));
    }

    /** 智能显隐开着且桌面被盖住 → 显示。 */
    @Test
    public void smartHideOnShowsWhenCovered() {
        assertEquals(ReturnBallPolicy.SHOW, ReturnBallPolicy.visibility(true, true, true, false,
                ForegroundApp.known("com.amap")));
    }

    /** 智能显隐开着但我在前台 → 收起。 */
    @Test
    public void smartHideOnHidesOnDesktop() {
        assertEquals(ReturnBallPolicy.HIDE, ReturnBallPolicy.visibility(true, true, true, true,
                ForegroundApp.known("com.amap")));
    }

    @Test
    public void notDefaultHomeHidesBall() {
        assertEquals(ReturnBallPolicy.HIDE, ReturnBallPolicy.visibility(true, true, false, false,
                ForegroundApp.known("com.amap")));
    }

    // ---------------- 3. 回桌面路径 ----------------

    /** 无障碍服务在 → 走全局动作（优先，任何应用在前台都能回）。 */
    @Test
    public void globalActionWins() {
        assertEquals(ReturnBallPolicy.PATH_GLOBAL_ACTION,
                ReturnBallPolicy.returnHomePath(true, true));
        assertEquals(ReturnBallPolicy.PATH_GLOBAL_ACTION,
                ReturnBallPolicy.returnHomePath(true, false));
    }

    /** 无障碍不在但是默认桌面 → 拉自己的桌面 Intent（不需要任何授权）。 */
    @Test
    public void homeIntentWhenDefaultHome() {
        assertEquals(ReturnBallPolicy.PATH_HOME_INTENT,
                ReturnBallPolicy.returnHomePath(false, true));
    }

    /** 两条都不通 → 如实报不可用。 */
    @Test
    public void noPathWhenNeitherAvailable() {
        assertEquals(ReturnBallPolicy.PATH_NONE, ReturnBallPolicy.returnHomePath(false, false));
    }

    /** 只有 PATH_NONE 才置灰。 */
    @Test
    public void onlyUnavailablePathIsDimmed() {
        assertFalse(ReturnBallPolicy.shouldDimReturnHome(ReturnBallPolicy.PATH_GLOBAL_ACTION));
        assertFalse(ReturnBallPolicy.shouldDimReturnHome(ReturnBallPolicy.PATH_HOME_INTENT));
        assertTrue(ReturnBallPolicy.shouldDimReturnHome(ReturnBallPolicy.PATH_NONE));
    }

    /** 路径可用时提示为空；不可用时给一句说清去哪开的话。 */
    @Test
    public void hintOnlyWhenUnavailable() {
        assertEquals("", ReturnBallPolicy.unavailableHint(ReturnBallPolicy.PATH_GLOBAL_ACTION));
        assertEquals("", ReturnBallPolicy.unavailableHint(ReturnBallPolicy.PATH_HOME_INTENT));
        String hint = ReturnBallPolicy.unavailableHint(ReturnBallPolicy.PATH_NONE);
        assertFalse(hint.isEmpty());
        assertTrue("提示要说清怎么解决", hint.contains("无障碍") || hint.contains("默认桌面"));
    }

    // ---------------- 4. 语义口径 ----------------

    /** 只有「默认桌面 + 自己不在前台」才配说成「桌面被盖住」。 */
    @Test
    public void coveredDesktopSemantics() {
        assertTrue(ReturnBallPolicy.describedAsCoveredDesktop(true, false));
        assertFalse(ReturnBallPolicy.describedAsCoveredDesktop(true, true));
        assertFalse(ReturnBallPolicy.describedAsCoveredDesktop(false, false));
        assertFalse(ReturnBallPolicy.describedAsCoveredDesktop(false, true));
    }
}
