package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.GlobalActionBridge;

import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：这是「人会不会被困在别人的应用里」这件事。用户原话是
 * 「当没有打开无障碍功能，没办法返回桌面，没办法点悬浮球的返回」。
 * 三条兜底路径的组合、边缘手势的阈值、以及「哪一档必须给跳转」都钉在这里，
 * 不靠现场试出来。
 */
public class ExitFallbackPolicyTest {

    // ---------------- 1. 无障碍可用性 ----------------

    /** 授权记录在 + 服务真连上 → 可用。 */
    @Test
    public void bothEnabledAndConnectedIsReady() {
        assertTrue(ExitFallbackPolicy.accessibilityReady(true, true));
    }

    /** 只有其中一条成立都不算可用（记录在但服务没绑上，发动作同样失败）。 */
    @Test
    public void partialAuthorizationIsNotReady() {
        assertFalse("只有设置记录、服务没连上", ExitFallbackPolicy.accessibilityReady(true, false));
        assertFalse("服务连上但设置记录不在", ExitFallbackPolicy.accessibilityReady(false, true));
        assertFalse(ExitFallbackPolicy.accessibilityReady(false, false));
    }

    // ---------------- 2. 回桌面的三条路 ----------------

    /** 无障碍可用 → 全局 HOME 动作（最可靠）。 */
    @Test
    public void readyAccessibilityUsesGlobalAction() {
        assertEquals(ExitFallbackPolicy.STEP_GLOBAL_ACTION,
                ExitFallbackPolicy.nextStep(true, false));
        assertEquals(ExitFallbackPolicy.STEP_GLOBAL_ACTION,
                ExitFallbackPolicy.nextStep(true, true));
    }

    /** 无障碍不可用但本应用是默认桌面 → 零授权的桌面 Intent。 */
    @Test
    public void defaultHomeWithoutAccessibilityUsesHomeIntent() {
        assertEquals(ExitFallbackPolicy.STEP_HOME_INTENT,
                ExitFallbackPolicy.nextStep(false, true));
    }

    /**
     * <b>本轮的核心</b>：两条都不通时必须给「跳设置页」，
     * 不许像过去那样只弹一句提示就把人留在原地。
     */
    @Test
    public void nothingAvailableStillOffersTheSettingsPage() {
        assertEquals("没授权 + 不是默认桌面 = 必须给一键跳转，否则是死路",
                ExitFallbackPolicy.STEP_OPEN_SETTINGS,
                ExitFallbackPolicy.nextStep(false, false));
    }

    /** 只有「两条都不通」那一档需要引导用户去开无障碍。 */
    @Test
    public void onlyTheLastStepNeedsTheGuide() {
        assertFalse(ExitFallbackPolicy.needsAccessibilityGuide(ExitFallbackPolicy.STEP_GLOBAL_ACTION));
        assertFalse(ExitFallbackPolicy.needsAccessibilityGuide(ExitFallbackPolicy.STEP_HOME_INTENT));
        assertTrue(ExitFallbackPolicy.needsAccessibilityGuide(ExitFallbackPolicy.STEP_OPEN_SETTINGS));
    }

    // ---------------- 3. 返回 / 最近任务 ----------------

    /** 这两项没有不要授权的替代路：没开就置灰。 */
    @Test
    public void navActionsBlockedWithoutAccessibility() {
        assertTrue(ExitFallbackPolicy.navActionsBlocked(false));
        assertFalse(ExitFallbackPolicy.navActionsBlocked(true));
    }

    // ---------------- 4. 边缘滑动返回 ----------------

    /** 边缘带宽 = 屏宽的 12%。 */
    @Test
    public void edgeBandIsTwelvePercentOfWidth() {
        assertEquals(153, ExitFallbackPolicy.edgeBandPx(1280));
        assertEquals(0, ExitFallbackPolicy.edgeBandPx(0));
        assertEquals(0, ExitFallbackPolicy.edgeBandPx(-1));
    }

    /** 最小横向位移 = 屏宽的 8%（比翻页那 48px 大一档，防误触）。 */
    @Test
    public void swipeMinimumIsEightPercentOfWidth() {
        assertEquals(102, ExitFallbackPolicy.edgeSwipeMinPx(1280));
        assertEquals(0, ExitFallbackPolicy.edgeSwipeMinPx(0));
    }

    /** 左边缘与右边缘都算「从边上起手」；屏幕中间不算。 */
    @Test
    public void bothEdgesQualify() {
        assertTrue("左边缘", ExitFallbackPolicy.isEdgeStart(10, 1280));
        assertTrue("正好在左带边界上", ExitFallbackPolicy.isEdgeStart(153, 1280));
        assertTrue("右边缘", ExitFallbackPolicy.isEdgeStart(1270, 1280));
        assertTrue("正好在右带边界上", ExitFallbackPolicy.isEdgeStart(1127, 1280));
        assertFalse("屏幕中间", ExitFallbackPolicy.isEdgeStart(640, 1280));
    }

    /** 从边缘起手 + 划够距离 = 一次返回手势（左右都认）。 */
    @Test
    public void edgeSwipeInBothDirectionsTriggersBack() {
        assertTrue("左边缘向右划", ExitFallbackPolicy.isEdgeBackGesture(10, 200, 1280));
        assertTrue("右边缘向左划", ExitFallbackPolicy.isEdgeBackGesture(1270, -200, 1280));
    }

    /** 从中间划、或者划得不够长，都不算返回（那可能是翻页）。 */
    @Test
    public void middleOrShortSwipeDoesNotTriggerBack() {
        assertFalse("中间起手", ExitFallbackPolicy.isEdgeBackGesture(640, 300, 1280));
        assertFalse("边缘起手但只划了 50px", ExitFallbackPolicy.isEdgeBackGesture(10, 50, 1280));
    }

    /** 屏宽非法时一律不成立（不除以零、不误触发）。 */
    @Test
    public void invalidWidthNeverTriggers() {
        assertFalse(ExitFallbackPolicy.isEdgeStart(10, 0));
        assertFalse(ExitFallbackPolicy.isEdgeBackGesture(10, 500, -100));
    }

    // ---------------- 5. 提示文案 ----------------

    /** 提示必须同时说清「去开」与「不用授权也能滑」，不能像旧文案那样只让人自己去找。 */
    @Test
    public void blockedHintMentionsBothWaysOut() {
        String hint = ExitFallbackPolicy.blockedHint("回桌面");
        assertTrue("要点名那个动作：" + hint, hint.contains("回桌面"));
        assertTrue("要给「按按钮去开」这条路：" + hint, hint.contains("按钮"));
        assertTrue("要说清边缘滑动也能用：" + hint, hint.contains("边缘"));
    }

    /** 没给动作名时返回空串，由调用方回落自己的默认文案（不拼半句话）。 */
    @Test
    public void blockedHintIsEmptyWithoutActionName() {
        assertEquals("", ExitFallbackPolicy.blockedHint(null));
        assertEquals("", ExitFallbackPolicy.blockedHint("  "));
    }

    // ---------------- 6. 哪些动作受授权约束 ----------------

    /** 返回 / 回桌面 / 最近任务三项受授权约束；息屏只受版本约束。 */
    @Test
    public void onlyTheThreeNavActionsNeedAccessibility() {
        assertTrue(ExitFallbackPolicy.requiresAccessibility(GlobalActionBridge.ACTION_BACK));
        assertTrue(ExitFallbackPolicy.requiresAccessibility(GlobalActionBridge.ACTION_HOME));
        assertTrue(ExitFallbackPolicy.requiresAccessibility(GlobalActionBridge.ACTION_RECENTS));
        assertFalse("息屏走版本门槛，与授权是两件事",
                ExitFallbackPolicy.requiresAccessibility(GlobalActionBridge.ACTION_DISPLAY_OFF));
    }
}
