package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ForegroundApp;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>先说清本轮的诚实边界（同一段话写进了类注释与差距表 §7.16）</b>
 *
 * <p>{@code UsageStatsManager} / {@code getRunningTasks} <b>只给包名</b>，
 * 给不出「那个应用是不是全屏」——{@code RunningTaskInfo} 里没有尺寸字段，
 * {@code WindowManager} 也读不到前台窗口属性。<b>所以「任意应用是不是全屏」判不出来。</b>
 *
 * <p>能真判的只有一格：<b>前台是不是系统设置这类确定不是全屏的页面</b>（查表，不是猜）。
 */
public class FloatBallAutoHideFullscreenTest {

    // ---------------- 1. 用户开关与老口径优先 ----------------

    @Test
    public void userSwitchStillBeatsEverything() {
        assertFalse("用户关掉了球，什么都不许把它变出来",
                FloatBallAutoHide.shouldShowOnForeground(false, true, false,
                        ForegroundApp.known("com.example.navi")));
        assertFalse(FloatBallAutoHide.shouldShowOnForeground(false, false, false, null));
    }

    @Test
    public void withoutSmartHideTheBallAlwaysShows() {
        // 老口径的语义：智能显隐关掉 = 一直在，任何前台都不改变它
        assertTrue("老口径：智能显隐关掉就是一直在（自家在前台也一样）",
                FloatBallAutoHide.shouldShowOnForeground(true, false, true, null));
        assertTrue(FloatBallAutoHide.shouldShowOnForeground(true, false, true,
                ForegroundApp.known("com.android.settings")));
        assertTrue(FloatBallAutoHide.shouldShowOnForeground(true, false, false,
                ForegroundApp.notAuthorized()));
    }

    @Test
    public void launcherInFrontAlwaysHides() {
        assertFalse("本应用在前台时球收起（桌面自己有返回手段）",
                FloatBallAutoHide.shouldShowOnForeground(true, true, true,
                        ForegroundApp.known("com.example.navi")));
        assertFalse(FloatBallAutoHide.shouldShowOnForeground(true, true, true,
                ForegroundApp.known("com.android.settings")));
    }

    // ---------------- 2. 判出来了：设置类页面收起，别的显示 ----------------

    @Test
    public void settingsLikePagesHideTheBall() {
        assertFalse("系统设置不是全屏应用，球盖上去只是挡触摸",
                FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                        ForegroundApp.known("com.android.settings")));
        assertFalse(FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                ForegroundApp.known("com.android.car.settings")));
        assertFalse(FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                ForegroundApp.known("com.android.systemui")));
    }

    @Test
    public void thirdPartyAppsShowTheBall() {
        assertTrue("导航这类应用要给一个回桌面的出口",
                FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                        ForegroundApp.known("com.example.navi")));
        assertTrue(FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                ForegroundApp.known("com.example.video")));
    }

    // ---------------- 3. 不可知：退回老口径，一律显示 ----------------

    @Test
    public void notAuthorizedFallsBackToShowing() {
        assertTrue("没授权时退回早期迭代老口径：离开桌面就显示",
                FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                        ForegroundApp.notAuthorized()));
    }

    @Test
    public void unsupportedFallsBackToShowing() {
        assertTrue(FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                ForegroundApp.unsupported()));
    }

    @Test
    public void unknownFallsBackToShowing() {
        assertTrue(FloatBallAutoHide.shouldShowOnForeground(true, true, false,
                ForegroundApp.unknown()));
    }

    @Test
    public void nullProbeFallsBackToShowing() {
        assertTrue("探测器没接上时不许让球永久消失",
                FloatBallAutoHide.shouldShowOnForeground(true, true, false, null));
    }

    // ---------------- 4. 查表口径 ----------------

    @Test
    public void knownNonFullscreenPackagesAreRecognized() {
        assertTrue(FloatBallAutoHide.isNonFullscreenPage("com.android.settings"));
        assertTrue(FloatBallAutoHide.isNonFullscreenPage("com.android.car.settings"));
        assertTrue(FloatBallAutoHide.isNonFullscreenPage("com.android.systemui"));
        assertTrue(FloatBallAutoHide.isNonFullscreenPage("  com.android.settings  "));
    }

    @Test
    public void unknownPackagesAreNotTreatedAsNonFullscreen() {
        assertFalse("拿不准的一律按可能是全屏处理",
                FloatBallAutoHide.isNonFullscreenPage("com.example.navi"));
        assertFalse("不许靠「名字里带 settings」猜——会把导航应用的设置页也误藏掉",
                FloatBallAutoHide.isNonFullscreenPage("com.example.navi.SettingsActivity"));
        assertFalse(FloatBallAutoHide.isNonFullscreenPage(null));
        assertFalse(FloatBallAutoHide.isNonFullscreenPage(""));
        assertFalse(FloatBallAutoHide.isNonFullscreenPage("   "));
    }

    // ---------------- 5. 老语义未退化 ----------------

    @Test
    public void legacyShouldShowIsUntouched() {
        assertTrue(FloatBallAutoHide.shouldShow(true, false, true));
        assertTrue(FloatBallAutoHide.shouldShow(true, false, false));
        assertFalse(FloatBallAutoHide.shouldShow(true, true, true));
        assertTrue(FloatBallAutoHide.shouldShow(true, true, false));
        assertFalse(FloatBallAutoHide.shouldShow(false, true, false));
    }

    @Test
    public void hiddenStillDoesNotTakeTouches() {
        assertFalse("隐藏态必须不吃触摸", FloatBallAutoHide.touchableWhen(false));
        assertTrue(FloatBallAutoHide.touchableWhen(true));
    }

    @Test
    public void transitionStillRespectsMotionGate() {
        assertTrue(FloatBallAutoHide.shouldAnimate(true));
        assertFalse("系统关掉动画时直接落终态", FloatBallAutoHide.shouldAnimate(false));
    }

    @Test
    public void windowStateStillBundlesAlphaAndTouchability() {
        FloatBallAutoHide.WindowState hidden = FloatBallAutoHide.windowStateOf(false);
        assertEquals(0f, hidden.targetAlpha(), 0.0001f);
        assertFalse(hidden.touchable);
    }
}
