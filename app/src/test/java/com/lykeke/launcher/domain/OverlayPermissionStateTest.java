package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>守的是两件容易写错的事：
 * <ol>
 *   <li><b>「拿不到」不能写成「没授权」</b>——19~22 没有按应用查询的接口、
 *       定制固件会抛异常，两种情况下界面照实说「无法判定」；</li>
 *   <li><b>降级顺序不能反</b>——先专页、再应用详情、最后不给按钮。
 *       顺序一反，本来有专用授权页的车机会被送到应用详情页去翻权限。</li>
 * </ol>
 */
public class OverlayPermissionStateTest {

    private static final boolean PAGE_YES = true;
    private static final boolean PAGE_NO = false;

    // ---------------- 1. 三档映射 ----------------

    /** 系统明说可以 = 已授权。 */
    @Test
    public void explicitYesIsGranted() {
        assertEquals(OverlayPermissionState.GRANTED,
                OverlayPermissionState.of(24, true));
    }

    /** 系统明说不可以 = 未授权（要给出路）。 */
    @Test
    public void explicitNoIsDenied() {
        assertEquals(OverlayPermissionState.DENIED,
                OverlayPermissionState.of(24, false));
    }

    /**
     * 19~22 没有 {@code Settings.canDrawOverlays}：那一档的 {@code true} 是我们自己的
     * 默认假设，不是系统的答复。界面必须报「无法判定」。
     */
    @Test
    public void belowApi23IsUnknownNotGranted() {
        for (int sdk = 19; sdk < OverlayPermissionState.QUERY_API_LEVEL; sdk++) {
            assertEquals("API " + sdk + " 没有可查询的接口，不能写成已授权",
                    OverlayPermissionState.UNKNOWN, OverlayPermissionState.of(sdk, true));
        }
    }

    /** 版本够但探测抛过异常（调用方传 queryAvailable=false）= 拿不到，同样不是「未授权」。 */
    @Test
    public void failedProbeIsUnknownNotDenied() {
        assertEquals(OverlayPermissionState.UNKNOWN,
                OverlayPermissionState.of(false, false));
        assertEquals("探测失败时那个布尔值不该被采信",
                OverlayPermissionState.UNKNOWN, OverlayPermissionState.of(false, true));
    }

    /** 两档边界：恰好 23 起才问系统。 */
    @Test
    public void api23IsTheFirstQueriedLevel() {
        assertEquals(OverlayPermissionState.GRANTED, OverlayPermissionState.of(23, true));
        assertEquals(OverlayPermissionState.DENIED, OverlayPermissionState.of(23, false));
        assertEquals(OverlayPermissionState.UNKNOWN, OverlayPermissionState.of(22, true));
    }

    /** 三档两两不同：撞值会让界面上两档写成同一句话。 */
    @Test
    public void threeStatesAreDistinct() {
        assertNotEquals(OverlayPermissionState.GRANTED, OverlayPermissionState.DENIED);
        assertNotEquals(OverlayPermissionState.GRANTED, OverlayPermissionState.UNKNOWN);
        assertNotEquals(OverlayPermissionState.DENIED, OverlayPermissionState.UNKNOWN);
    }

    // ---------------- 2. 降级跳转目标 ----------------

    /** 未授权 + 本机有授权页 → 直达那一页（最省事的一条）。 */
    @Test
    public void deniedWithPageGoesToOverlayPage() {
        assertEquals(OverlayPermissionState.TARGET_OVERLAY_PAGE,
                OverlayPermissionState.grantTargetOf(
                        OverlayPermissionState.DENIED, PAGE_YES, PAGE_YES));
    }

    /** 未授权 + 授权页被裁掉 → 退到应用详情页，不是「什么都不给」。 */
    @Test
    public void deniedWithoutPageFallsBackToAppDetails() {
        assertEquals(OverlayPermissionState.TARGET_APP_DETAILS,
                OverlayPermissionState.grantTargetOf(
                        OverlayPermissionState.DENIED, PAGE_NO, PAGE_YES));
    }

    /** 两条路都没有 → 不给按钮，界面只写手动路径。 */
    @Test
    public void deniedWithoutAnyPageHasNoTarget() {
        assertEquals(OverlayPermissionState.TARGET_NONE,
                OverlayPermissionState.grantTargetOf(
                        OverlayPermissionState.DENIED, PAGE_NO, PAGE_NO));
    }

    /**
     * 专页优先于应用详情：两个都在时必须去专页。
     * 这条是降级顺序的钉子——写反了有专页的车机会被领去详情页。
     */
    @Test
    public void overlayPageWinsOverAppDetails() {
        int target = OverlayPermissionState.grantTargetOf(
                OverlayPermissionState.DENIED, PAGE_YES, PAGE_YES);
        assertNotEquals("有专页就该去专页，不能退到详情页",
                OverlayPermissionState.TARGET_APP_DETAILS, target);
        assertEquals(OverlayPermissionState.TARGET_OVERLAY_PAGE, target);
    }

    /** 已授权时不该有「去授权」这条路，哪怕两个页面都在。 */
    @Test
    public void grantedNeverOffersAGrantTarget() {
        assertEquals(OverlayPermissionState.TARGET_NONE,
                OverlayPermissionState.grantTargetOf(
                        OverlayPermissionState.GRANTED, PAGE_YES, PAGE_YES));
    }

    /** 无法判定时也不指路：连该不该授权都不知道，把人送去只会乱改开关。 */
    @Test
    public void unknownNeverOffersAGrantTarget() {
        assertEquals(OverlayPermissionState.TARGET_NONE,
                OverlayPermissionState.grantTargetOf(
                        OverlayPermissionState.UNKNOWN, PAGE_YES, PAGE_YES));
    }

    // ---------------- 3. 文案与按钮 ----------------

    /** 三档状态行两两不同：用户靠这一行分辨「系统放不放行」。 */
    @Test
    public void stateTextsAreDistinctPerState() {
        int granted = OverlayPermissionState.stateLabelRes(
                OverlayPermissionState.GRANTED, OverlayPermissionState.TARGET_NONE);
        int denied = OverlayPermissionState.stateLabelRes(
                OverlayPermissionState.DENIED, OverlayPermissionState.TARGET_OVERLAY_PAGE);
        int unknown = OverlayPermissionState.stateLabelRes(
                OverlayPermissionState.UNKNOWN, OverlayPermissionState.TARGET_NONE);
        assertTrue(granted != 0 && denied != 0 && unknown != 0);
        assertNotEquals(granted, denied);
        assertNotEquals(granted, unknown);
        assertNotEquals(denied, unknown);
    }

    /**
     * 未授权那一档分两句：有授权页 → 让用户点按钮；没有 → 直接给手动路径。
     * 同一句会让人在「本机没有这一页」的车机上点一个到不了的地方。
     */
    @Test
    public void deniedTextDependsOnWhetherThePageExists() {
        int withPage = OverlayPermissionState.stateLabelRes(
                OverlayPermissionState.DENIED, OverlayPermissionState.TARGET_OVERLAY_PAGE);
        int manual = OverlayPermissionState.stateLabelRes(
                OverlayPermissionState.DENIED, OverlayPermissionState.TARGET_APP_DETAILS);
        assertNotEquals("「点去授权」与「手动走」必须是两句不同的话", withPage, manual);
    }

    /** 已授权 / 无法判定那两档不看跳转目标——它们本来就没有按钮。 */
    @Test
    public void grantedAndUnknownTextsIgnoreTheTarget() {
        assertEquals(
                OverlayPermissionState.stateLabelRes(
                        OverlayPermissionState.GRANTED, OverlayPermissionState.TARGET_NONE),
                OverlayPermissionState.stateLabelRes(
                        OverlayPermissionState.GRANTED, OverlayPermissionState.TARGET_OVERLAY_PAGE));
        assertEquals(
                OverlayPermissionState.stateLabelRes(
                        OverlayPermissionState.UNKNOWN, OverlayPermissionState.TARGET_NONE),
                OverlayPermissionState.stateLabelRes(
                        OverlayPermissionState.UNKNOWN, OverlayPermissionState.TARGET_APP_DETAILS));
    }

    /** 按钮只在「未授权且有路」时出现；「无法判定」不给动作（没路可指）。 */
    @Test
    public void grantActionOnlyOnDeniedWithATarget() {
        assertTrue(OverlayPermissionState.showsGrantAction(
                OverlayPermissionState.DENIED, OverlayPermissionState.TARGET_OVERLAY_PAGE));
        assertTrue("退到详情页也还是给一条路",
                OverlayPermissionState.showsGrantAction(
                        OverlayPermissionState.DENIED, OverlayPermissionState.TARGET_APP_DETAILS));
        assertTrue(!OverlayPermissionState.showsGrantAction(
                OverlayPermissionState.DENIED, OverlayPermissionState.TARGET_NONE));
        assertTrue(!OverlayPermissionState.showsGrantAction(
                OverlayPermissionState.GRANTED, OverlayPermissionState.TARGET_OVERLAY_PAGE));
        assertTrue(!OverlayPermissionState.showsGrantAction(
                OverlayPermissionState.UNKNOWN, OverlayPermissionState.TARGET_OVERLAY_PAGE));
    }

    /** 越界档位按「无法判定」处理：不崩、不给空文案、不指路。 */
    @Test
    public void outOfRangeStateFallsBackToUnknown() {
        int unknown = OverlayPermissionState.stateLabelRes(
                OverlayPermissionState.UNKNOWN, OverlayPermissionState.TARGET_NONE);
        assertEquals(unknown, OverlayPermissionState.stateLabelRes(99, OverlayPermissionState.TARGET_NONE));
        assertEquals(unknown, OverlayPermissionState.stateLabelRes(-1, OverlayPermissionState.TARGET_NONE));
        assertTrue(!OverlayPermissionState.showsGrantAction(99, OverlayPermissionState.TARGET_OVERLAY_PAGE));
    }

    /** 类必须无状态：全部静态方法、构造器私有（判定可在纯 JVM 里逐档验）。 */
    @Test
    public void judgeIsStateless() {
        assertEquals("工具类不该可实例化", 1,
                OverlayPermissionState.class.getDeclaredConstructors().length);
        assertTrue(java.lang.reflect.Modifier.isPrivate(
                OverlayPermissionState.class.getDeclaredConstructors()[0].getModifiers()));
    }
}
