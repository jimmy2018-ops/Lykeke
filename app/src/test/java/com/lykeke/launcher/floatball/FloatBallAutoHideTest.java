package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Test;

/**
 *
 * <p>覆盖：显隐判定的四象限、隐藏态必须同时「不吃触摸」、开关的默认值与落盘往返、
 * 以及 MotionGate 关闭时不做过渡。这些全部是纯逻辑，不需要窗口。
 */
public class FloatBallAutoHideTest {

    // ---------------- 1. 显隐判定（四象限） ----------------

    @Test
    public void withoutSmartHideTheBallAlwaysShows() {
        assertTrue("老口径：开关关掉就是一直在",
                FloatBallAutoHide.shouldShow(true, false, true));
        assertTrue(FloatBallAutoHide.shouldShow(true, false, false));
    }

    @Test
    public void smartHideHidesWhileTheLauncherIsInFront() {
        assertFalse("本应用在前台（桌面自己有返回手段）时球该收起",
                FloatBallAutoHide.shouldShow(true, true, true));
    }

    @Test
    public void smartHideShowsWhenSomethingElseIsInFront() {
        assertTrue("本应用退到后台（被别的东西盖住）时球该显示",
                FloatBallAutoHide.shouldShow(true, true, false));
    }

    @Test
    public void userSwitchBeatsSmartHide() {
        assertFalse("用户关掉了球，智能显隐不许把它变出来",
                FloatBallAutoHide.shouldShow(false, true, false));
        assertFalse(FloatBallAutoHide.shouldShow(false, true, true));
        assertFalse(FloatBallAutoHide.shouldShow(false, false, false));
    }

    // ---------------- 2. 隐藏后不吃触摸 ----------------

    @Test
    public void touchableOnlyWhenShown() {
        assertTrue(FloatBallAutoHide.touchableWhen(true));
        assertFalse("隐藏时窗口必须不吃触摸，否则会挡住桌面点击",
                FloatBallAutoHide.touchableWhen(false));
    }

    @Test
    public void windowStateBundlesAlphaAndTouchability() {
        FloatBallAutoHide.WindowState hidden = FloatBallAutoHide.windowStateOf(false);
        assertFalse(hidden.shown);
        assertFalse(hidden.touchable);
        assertEquals(0f, hidden.targetAlpha(), 0.0001f);

        FloatBallAutoHide.WindowState shown = FloatBallAutoHide.windowStateOf(true);
        assertTrue(shown.shown);
        assertTrue(shown.touchable);
        assertEquals(1f, shown.targetAlpha(), 0.0001f);
    }

    @Test
    public void alphaConstantsAreTheEndpoints() {
        assertEquals(1f, FloatBallAutoHide.ALPHA_SHOWN, 0.0001f);
        assertEquals(0f, FloatBallAutoHide.ALPHA_HIDDEN, 0.0001f);
    }

    // ---------------- 3. 过渡与 MotionGate ----------------

    @Test
    public void transitionOnlyWhenAnimationAllowed() {
        assertTrue("系统动画开着就播过渡，不要硬闪",
                FloatBallAutoHide.shouldAnimate(true));
        assertFalse("系统关掉动画时直接落终态，不做过渡",
                FloatBallAutoHide.shouldAnimate(false));
    }

    @Test
    public void fadeDurationIsShortEnoughToFeelImmediate() {
        assertTrue("过渡时长必须短到不觉得球慢半拍", FloatBallAutoHide.FADE_MS <= 300L);
        assertTrue("过渡时长必须长到看得出是渐显", FloatBallAutoHide.FADE_MS >= 80L);
    }

    // ---------------- 4. 落盘 ----------------

    @Test
    public void defaultIsOffSoExistingUsersSeeNoChange() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        FloatBallAutoHide.Store store = FloatBallAutoHide.real(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertFalse("默认关：升级后球的行为不能自己变",
                store.isSmartHide());
        assertEquals(FloatBallAutoHide.DEFAULT_SMART_HIDE, store.isSmartHide());
    }

    @Test
    public void smartHideRoundTripsThroughStorage() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        FloatBallAutoHide.Store store = FloatBallAutoHide.real(
                SettingsStores.adapt(new StorageRepository(prefs)));

        assertTrue(store.setSmartHide(true));
        assertTrue(store.isSmartHide());

        FloatBallAutoHide.Store reopened = FloatBallAutoHide.real(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertTrue("重启后仍是开", reopened.isSmartHide());

        assertTrue(reopened.setSmartHide(false));
        assertFalse(reopened.isSmartHide());
    }

    @Test
    public void storedKeyIsTheContract() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        FloatBallAutoHide.real(SettingsStores.adapt(new StorageRepository(prefs)))
                .setSmartHide(true);
        assertEquals("float_ball_smart_hide", FloatBallAutoHide.KEY_SMART_HIDE);
        assertTrue(prefs.getBoolean("float_ball_smart_hide", false));
    }

    @Test
    public void nullStorageNeverCrashes() {
        FloatBallAutoHide.Store bare = FloatBallAutoHide.real(null);
        assertFalse(bare.isSmartHide());
        assertFalse(bare.setSmartHide(true));
    }
}
