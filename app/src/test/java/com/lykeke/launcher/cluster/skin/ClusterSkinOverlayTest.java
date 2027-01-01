package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinOverlay} 的公开契约与生命周期纪律。
 *
 * <p><b>为什么这一组是「读源码」而不是「调方法」</b>：本工程的单元测试是纯 JVM
 * （{@code app/build.gradle} 只有 {@code junit}，没有 Robolectric、没有 Mockito），
 * 拿不到真 Context，也就造不出副屏与 WindowManager。{@link ClusterSkinOverlay}
 * 的每个入口都要 Context → 副屏 → 加窗，全链路依赖系统服务，在 JVM 里无论怎么调
 * 都只会走进「没有副屏」那一条分支——那等于什么都没验。
 *
 * <p>所以分成两层：
 * <ul>
 *   <li><b>能验的都验了</b>：纯逻辑（{@link ClusterSkinThrottleTest} /
 *       {@link ClusterSkinSignalsTest} / {@link ClusterSkinGeometryTest}）、
 *       开关（{@link ClusterSkinSettingsTest}）、数据跟随的节流与注销
 *       （{@link ClusterSkinDataBinderTest}）——这些是真跑出来的；</li>
 *   <li><b>验不了的钉形状</b>：本类逐条断言「外对契约的方法签名一字不差」「窗口三条 flag 在」
 *       「不许碰硬件层」「hide 必须真的停掉跟随」「宿主三处接线在」。
 *       这类约束一旦被顺手改掉，行为测试会全绿而真机出问题（副屏焦点被抢、
 *       撤窗后还在往已销毁视图推帧），钉住它改坏了立刻红。</li>
 * </ul>
 *
 * <p>真挂窗 / 真撤窗 / 与导航飞屏并存，需要在有副屏的车机上验，缺口写在交付报告里。
 */
public class ClusterSkinOverlayTest {

    private static final String OVERLAY = "cluster/skin/ClusterSkinOverlay.java";

    @Test
    public void publicContractMethodsAreExactlyTheFiveAgreedOnes() {
        String source = SourceProbe.read(OVERLAY);
        assertTrue("show(Context)",
                source.contains("public static void show(Context context)"));
        assertTrue("hide()",
                source.contains("public static void hide()"));
        assertTrue("isShowing()",
                source.contains("public static boolean isShowing()"));
        assertTrue("applyEnabled(Context)",
                source.contains("public static void applyEnabled(Context context)"));
        assertTrue("refreshTheme()",
                source.contains("public static void refreshTheme()"));
    }

    @Test
    public void showIgnoresTheSettingBecauseItIsTheExplicitEntryPoint() {
        String source = SourceProbe.read(OVERLAY);
        int showAt = source.indexOf("public static void show(Context context)");
        int showNowAt = source.indexOf("private static void showNow(");
        int enabledAt = source.indexOf("ClusterSkinSettings.isEnabled", showNowAt);
        int bodyEnd = source.indexOf("private static void hideNow()");
        assertTrue("show 必须存在", showAt > 0);
        assertTrue("showNow 必须存在", showNowAt > showAt);
        assertTrue("show 链路上不许读开关（显式入口不看开关）",
                enabledAt < 0 || enabledAt > bodyEnd);
    }

    @Test
    public void applyEnabledIsTheOnlySwitchDrivenEntry() {
        String source = SourceProbe.read(OVERLAY);
        int applyAt = source.indexOf("public static void applyEnabled(Context context)");
        assertTrue(applyAt > 0);
        String body = source.substring(applyAt, source.indexOf("public static void refreshTheme()"));
        assertTrue("开就 show", body.contains("show(app)"));
        assertTrue("关就 hide", body.contains("hide()"));
        assertTrue("按落盘值走", body.contains("ClusterSkinSettings.isEnabled(app)"));
    }

    @Test
    public void overlayNeverRequestsHardwareLayerAndConfiguresAnUntouchableWindow() {
        String source = Strip.comments(SourceProbe.read(OVERLAY));
        assertFalse("不许碰硬件层", source.contains("setLayerType"));
        assertFalse("不许碰硬件层", source.contains("LAYER_TYPE_HARDWARE"));
        assertTrue("不抢焦点", source.contains("FLAG_NOT_FOCUSABLE"));
        assertTrue("不吃触摸", source.contains("FLAG_NOT_TOUCHABLE"));
        assertTrue("透明", source.contains("PixelFormat.TRANSLUCENT"));
    }

    @Test
    public void overlayUsesTheSameDisplayFinderAndOverlayTypeAsTheLyricStrip() {
        String source = SourceProbe.read(OVERLAY);
        assertTrue(source.contains("ClusterDisplayFinder.findClusterDisplay"));
        assertTrue(source.contains("OverlayWindowType.ofCurrent"));
        assertTrue("沿用自愈，不另起定时器", source.contains("ClusterDisplayHealHost"));
    }

    @Test
    public void lowResolutionDisplaysAreRefusedBeforeAddingAWindow() {
        String source = SourceProbe.read(OVERLAY);
        int supportedAt = source.indexOf("displaySupported(display)");
        int addAt = source.indexOf("manager.addView(built, layoutParams())");
        assertTrue("必须先判分辨率", supportedAt > 0);
        assertTrue("判完才加窗", addAt > supportedAt);
        assertTrue(source.contains("ClusterSkinView.isDisplaySupported"));
    }

    @Test
    public void hideStopsTheBinderSoNothingSurvivesTheWindow() {
        String source = SourceProbe.read(OVERLAY);
        int hideAt = source.indexOf("private static void hideNow()");
        int stopAt = source.indexOf("stopBinder();", hideAt);
        assertTrue("hideNow 必须真的停掉数据跟随", stopAt > hideAt);
        int stopBodyAt = source.indexOf("current.stop();", stopAt);
        assertTrue("stop 要落到 binder.stop()", stopBodyAt > stopAt);
    }

    @Test
    public void binderIsStartedOnlyAfterTheWindowIsActuallyAttached() {
        String source = SourceProbe.read(OVERLAY);
        int addAt = source.indexOf("manager.addView(built, layoutParams())");
        int startAt = source.indexOf("startBinder(app)");
        assertTrue("跟随必须在加窗成功之后才起", startAt > addAt && addAt > 0);
    }

    @Test
    public void overlayYieldsToNothingButNeverRewritesAPersistedSwitch() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertTrue("皮肤挂上后让歌词条让位，避免矮副屏上与底沿歌词条叠在一起",
                code.contains("ClusterLyricOverlay.hide()"));
        assertFalse("但不许改皮肤的落盘开关", code.contains("ClusterSkinSettings.setEnabled"));
        assertFalse("也不许碰歌词条的任何偏好", code.contains("LyricSettings"));
    }

    @Test
    public void overlayIsRegisteredOnHostLifecycleAndProcessTeardown() {
        String activity = SourceProbe.read("desktop/LauncherActivity.java");
        assertTrue("resume 按开关显示", activity.contains("ClusterSkinOverlay.applyEnabled(this)"));
        assertTrue("pause 撤窗", activity.contains("ClusterSkinOverlay.hide()"));
        String teardown = SourceProbe.read("desktop/LauncherTeardown.java");
        assertTrue("进程级释放撤窗", teardown.contains("ClusterSkinOverlay.hide()"));
    }

    @Test
    public void displaySupportThresholdMatchesTheViewContract() {
        assertFalse(ClusterSkinView.isDisplaySupported(1023, 600));
        assertFalse(ClusterSkinView.isDisplaySupported(1024, 599));
        assertTrue(ClusterSkinView.isDisplaySupported(1024, 600));
        assertTrue(ClusterSkinView.isDisplaySupported(1920, 720));
    }

    @Test
    public void overlayDoesNotAddAnOverlayStackSlotBecauseSameZWouldBreakItsInvariant() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertFalse("不得新增 OverlayStack.Slot（同 z ↔ 互斥 的一一对应会被破坏）",
                code.contains("OverlayStack.Slot."));
    }
}
