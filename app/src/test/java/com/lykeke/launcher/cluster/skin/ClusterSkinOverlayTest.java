package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Locale;

/**
 * {@link ClusterSkinOverlay} 的公开契约、生命周期纪律与「不碰歌词、不改落盘开关」约束。
 *
 * <p>纯 JVM 环境（无 Robolectric/Mockito）拿不到真 Context 与 WindowManager，
 * 因此对窗与 binder 的接线用源码契约断言，对投屏让位与开关用纯函数/状态真跑断言。
 */
public class ClusterSkinOverlayTest {

    private static final String OVERLAY = "cluster/skin/ClusterSkinOverlay.java";

    @Test
    public void publicContractMethodsAreExactlyTheFiveAgreedOnes() {
        String source = SourceProbe.read(OVERLAY);
        assertTrue(source.contains("public static void show(Context context)"));
        assertTrue(source.contains("public static void hide()"));
        assertTrue(source.contains("public static boolean isShowing()"));
        assertTrue(source.contains("public static void applyEnabled(Context context)"));
        assertTrue(source.contains("public static void refreshTheme()"));
    }

    @Test
    public void showIgnoresTheSettingBecauseItIsTheExplicitEntryPoint() {
        String source = SourceProbe.read(OVERLAY);
        int showAt = source.indexOf("public static void show(Context context)");
        int showNowAt = source.indexOf("private static void showNow(");
        int enabledAt = source.indexOf("ClusterSkinSettings.isEnabled", showNowAt);
        int bodyEnd = source.indexOf("private static void hideNow()");
        assertTrue(showAt > 0 && showNowAt > showAt);
        assertTrue(enabledAt < 0 || enabledAt > bodyEnd);
    }

    @Test
    public void applyEnabledIsTheOnlySwitchDrivenEntryAndNeverWritesIt() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int applyAt = code.indexOf("public static void applyEnabled(Context context)");
        assertTrue(applyAt > 0);
        String body = code.substring(applyAt, code.indexOf("public static void refreshTheme()"));
        assertTrue(body.contains("show(app)") && body.contains("hide()"));
        assertTrue(body.contains("ClusterSkinSettings.isEnabled(app)"));
        assertFalse(code.contains("ClusterSkinSettings.setEnabled"));
        assertFalse(code.contains("SharedPreferences"));
    }

    @Test
    public void overlayNeverRequestsHardwareLayerAndConfiguresAnUntouchableWindow() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertFalse(code.contains("setLayerType"));
        assertFalse(code.contains("LAYER_TYPE_HARDWARE"));
        assertTrue(code.contains("FLAG_NOT_FOCUSABLE"));
        assertTrue(code.contains("FLAG_NOT_TOUCHABLE"));
        assertTrue(code.contains("PixelFormat.TRANSLUCENT"));
        assertTrue(code.contains("Gravity.TOP | Gravity.START"));
    }

    @Test
    public void overlayUsesClusterDisplayFinderOverlayTypeAndSharedHealer() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertTrue(code.contains("ClusterDisplayFinder.findClusterDisplay"));
        assertTrue(code.contains("OverlayWindowType.ofCurrent"));
        assertTrue(code.contains("ClusterDisplayHealHost"));
        assertFalse(code.contains("OverlayStack.Slot."));
    }

    @Test
    public void lowResolutionDisplaysAreRefusedBeforeAddingAWindow() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int supportedAt = code.indexOf("displaySupported(display)");
        int addAt = code.indexOf("manager.addView(built, layoutParams())");
        assertTrue(supportedAt > 0 && addAt > supportedAt);
        assertTrue(code.contains("ClusterSkinView.isDisplaySupported"));
        assertFalse(code.contains("setBackgroundColor("));
    }

    @Test
    public void binderStartsAfterWindowAttachAndStopsOnHide() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int addAt = code.indexOf("manager.addView(built, layoutParams())");
        int startAt = code.indexOf("startBinder(app)");
        assertTrue(startAt > addAt && addAt > 0);
        int hideAt = code.indexOf("private static void hideNow()");
        int stopAt = code.indexOf("stopBinder();", hideAt);
        assertTrue(hideAt > 0 && stopAt > hideAt);
        assertTrue(code.indexOf("manager.removeView(current)") > stopAt);
        assertTrue(code.indexOf("current.stop();", stopAt) > stopAt);
        assertTrue(code.contains("built.render(pendingState)"));
        assertTrue(code.contains("current.render(state)"));
    }

    // ---------------- 不让歌词让位、不改设置、投屏只隐本区 ----------------

    @Test
    public void rawOverlaySourceHasZeroLyricOrYieldReferencesEvenInComments() {
        String raw = SourceProbe.read(OVERLAY);
        String lower = raw.toLowerCase(Locale.US);
        assertFalse("源码（含注释）不得出现 lyric 字样", lower.contains("lyric"));
        String[] banned = {
                "ClusterLyricOverlay", "suppressForSkin", "unsuppressForSkin",
                "yieldedLyric", "shouldYieldToLyric", "lyricCard", "LyricSettings",
        };
        for (int i = 0; i < banned.length; i++) {
            assertFalse("不得引用 " + banned[i], lower.contains(banned[i].toLowerCase(Locale.US)));
        }
    }

    @Test
    public void overlayMethodOrderAndRefreshThemeSingleFrameContract() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int showNowAt = code.indexOf("private static void showNow(");
        int hideNowAt = code.indexOf("private static void hideNow()");
        assertTrue(showNowAt > 0 && hideNowAt > showNowAt);
        assertTrue(code.indexOf("public static void show(") < code.indexOf("public static void hide("));
        assertTrue(code.indexOf("public static void hide(") < code.indexOf("public static boolean isShowing()"));
        assertTrue(code.indexOf("public static boolean isShowing()")
                < code.indexOf("public static void applyEnabled("));
        assertTrue(code.indexOf("public static void applyEnabled(")
                < code.indexOf("public static void refreshTheme()"));

        int start = code.indexOf("public static void refreshTheme()");
        int from = code.indexOf("runOnMain(", start);
        int head = code.indexOf("current.refreshDayNight();", from);
        assertTrue(start > 0 && head > from);
        String body = code.substring(from, head);
        assertTrue(body.contains("ClusterSkinDataBinder current = binder;"));
        assertFalse(body.contains("stop()") || body.contains("start()"));
        assertFalse(body.contains("render("));
        int runEnd = code.indexOf("}" , head);
        int dnIdx = code.indexOf("refreshDayNight");
        assertTrue(runEnd > head && dnIdx > head && dnIdx < runEnd
                && dnIdx == code.lastIndexOf("refreshDayNight"));
    }

    @Test
    public void castingYieldOnlyHidesItsOwnZoneAndNeverSuppressesAnythingElse() {
        ClusterSkinState base = ClusterSkinState.builder().navActive(true).build();
        assertTrue(base.isCenterCarVisible() && base.isTpmsVisible());
        assertEquals(ClusterSkinGeometry.MASK_NAV | ClusterSkinGeometry.MASK_CENTER
                | ClusterSkinGeometry.MASK_TPMS, ClusterSkinGeometry.cardVisibilityMask(base));

        ClusterSkinState navi = base.toBuilder().naviCasting(true).build();
        assertFalse(navi.isCenterCarVisible());
        assertTrue(navi.isTpmsVisible() && navi.hasNav());
        assertEquals(ClusterSkinGeometry.MASK_NAV | ClusterSkinGeometry.MASK_TPMS,
                ClusterSkinGeometry.cardVisibilityMask(navi));

        ClusterSkinState music = base.toBuilder().musicCasting(true).build();
        assertTrue(music.isCenterCarVisible() && music.hasNav());
        assertFalse(music.isTpmsVisible());
        assertEquals(ClusterSkinGeometry.MASK_NAV | ClusterSkinGeometry.MASK_CENTER,
                ClusterSkinGeometry.cardVisibilityMask(music));

        ClusterSkinState both = music.toBuilder().naviCasting(true).build();
        assertFalse(both.isCenterCarVisible() || both.isTpmsVisible());
        assertEquals(ClusterSkinGeometry.MASK_NAV, ClusterSkinGeometry.cardVisibilityMask(both));
        assertEquals(0, ClusterSkinGeometry.cardVisibilityMask(null));
    }

    @Test
    public void idempotentShowDoesNotReattachWindowAndHideClearsReferences() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int branchAt = code.indexOf("if (view != null)", code.indexOf("private static void showNow("));
        assertTrue(branchAt > 0);
        int end = code.indexOf("}", code.indexOf("return;", branchAt));
        String branch = code.substring(branchAt, end);
        assertTrue(branch.contains("render();") && !branch.contains("addView"));
        assertTrue(code.indexOf("new ClusterSkinView(") > branchAt);

        int hideAt = code.indexOf("private static void hideNow()");
        String hide = code.substring(hideAt, code.indexOf("private static void startBinder", hideAt));
        assertTrue(hide.contains("view = null;") && hide.contains("windowManager = null;"));
        assertFalse(hide.contains("ClusterSkinSettings"));
    }

    @Test
    public void overlayIsRegisteredOnHostLifecycleAndTeardownAndDisplayThreshold() {
        String activity = SourceProbe.read("desktop/LauncherActivity.java");
        assertTrue(activity.contains("ClusterSkinOverlay.applyEnabled(this)"));
        assertTrue(activity.contains("ClusterSkinOverlay.hide()"));
        assertTrue(SourceProbe.read("desktop/LauncherTeardown.java")
                .contains("ClusterSkinOverlay.hide()"));
        assertFalse(ClusterSkinView.isDisplaySupported(1023, 600));
        assertFalse(ClusterSkinView.isDisplaySupported(1024, 599));
        assertTrue(ClusterSkinView.isDisplaySupported(1024, 600));
        assertTrue(ClusterSkinView.isDisplaySupported(1920, 720));
    }

    // ---------------- 底部歌词条自身的宿主意愿/抑制模型保持不变（只读契约） ----------------

    @Test
    public void lyricStripSeparatesTheHostWishFromSuppression() {
        String code = Strip.comments(SourceProbe.read("cluster/ClusterLyricOverlay.java"));
        int at = code.indexOf("public static void suppressForSkin()");
        assertTrue(at > 0);
        String yield = code.substring(at, code.indexOf("public static void", at + 40));
        assertTrue(yield.contains("wish.suppress()") && !yield.contains("wish.hide()"));
        int backAt = code.indexOf("public static void unsuppressForSkin()");
        assertTrue(backAt > at);
        String back = code.substring(backAt, code.indexOf("public static void", backAt + 40));
        assertTrue(back.contains("wish.unsuppress()") && back.contains("wish.shouldBeShowing()"));
        assertTrue(back.contains("showNow(app)"));
    }

    @Test
    public void lyricStripWantedVisibleIsReadOnlyAndAtBottomUsesSingleOrderSource() {
        String code = Strip.comments(SourceProbe.read("cluster/ClusterLyricOverlay.java"));
        int at = code.indexOf("public static boolean isWantedVisible()");
        assertTrue(at > 0);
        String body = code.substring(at, code.indexOf("}", at + 40));
        assertTrue(body.contains("return wish.isWanted();"));
        assertFalse(body.contains("wish.show()") || body.contains("wish.hide()")
                || body.contains("wish.suppress()"));

        int bottomAt = code.indexOf("public static boolean isAtBottom()");
        assertTrue(bottomAt > 0);
        String bottom = code.substring(bottomAt, code.indexOf("}", bottomAt + 40));
        assertTrue(bottom.contains("ClusterLayerOrder.lyricBelowNavi(layerState.order())"));
    }

    @Test
    public void resumeShowsLyricStripIndependentlyOfSkinOverlay() {
        String activity = Strip.comments(SourceProbe.read("desktop/LauncherActivity.java"));
        int showAt = activity.indexOf("ClusterLyricOverlay.show(this)");
        int skinAt = activity.indexOf("ClusterSkinOverlay.applyEnabled(this)");
        assertTrue(showAt > 0 && skinAt > 0 && showAt < skinAt);
    }
}
