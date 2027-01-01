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

    // ---------------- 让位与恢复（修 1） ----------------

    @Test
    public void overlayYieldsBySuppressingWithTheLyricStripNeverRewritesAPersistedSwitch() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertTrue("皮肤挂上后让歌词条让位，避免矮副屏上与底沿歌词条叠在一起",
                code.contains("ClusterLyricOverlay.suppressForSkin()"));
        assertFalse("让位不得走 hide()——那会把宿主意愿一起清掉，恢复永远不触发",
                code.contains("ClusterLyricOverlay.hide()"));
        assertFalse("但不许改皮肤的落盘开关", code.contains("ClusterSkinSettings.setEnabled"));
        assertFalse("也不许碰歌词条的任何偏好", code.contains("LyricSettings"));
    }

    /**
     * 四支持屏的右卡几何（屏幕像素）。
     *
     * <p>1920×720 scale=1、dy=0；1280×720 scale=0.6667、dy=120；
     * 1600×720 scale=0.8333、dy=120；1024×600 scale=0.5333、dy=40。
     * 右卡底沿都在「屏底带起点（h-120）」之上，顶沿也都远在「屏顶带终点 120」之下。
     */
    @Test
    public void yieldHappensOnlyWhenTheLyricCardReallyOverlapsTheStripArea() {
        assertFalse("1920×720：右卡底沿 600、屏底带起点 600，不该让位",
                ClusterSkinOverlay.shouldYieldToLyric(1920, 720, true));
        assertFalse("1280×720：等比缩放 + 居中留白后底沿 520，不该让位",
                ClusterSkinOverlay.shouldYieldToLyric(1280, 720, true));
        assertFalse("1600×720：底沿 620 仍触不到屏底带起点 600 之下",
                ClusterSkinOverlay.shouldYieldToLyric(1600, 720, true));
        assertFalse("1024×600：底沿 360，屏底带起点 480",
                ClusterSkinOverlay.shouldYieldToLyric(1024, 600, true));
        assertFalse("非正尺寸算不出缩放，不得让位",
                ClusterSkinOverlay.shouldYieldToLyric(0, 0, true));
    }

    @Test
    public void fourSupportedDisplaysNeverYieldInEitherBand() {
        int[][] displays = {{1920, 720}, {1280, 720}, {1600, 720}, {1024, 600}};
        for (int[] d : displays) {
            String tag = d[0] + "×" + d[1];
            assertFalse(tag + " 歌词在屏底：右卡底沿碰不到屏底带",
                    ClusterSkinOverlay.shouldYieldToLyric(d[0], d[1], true));
            assertFalse(tag + " 歌词在屏顶：右卡顶沿碰不到屏顶带",
                    ClusterSkinOverlay.shouldYieldToLyric(d[0], d[1], false));
        }
    }

    @Test
    public void yieldHappensWhenAShortDisplayPushesTheCardIntoTheStripArea() {
        // 宽高比大于 8:3 的屏开始让位：1442×600 → scale=0.7510、dy=29.6
        // → 右卡底沿 = 29.6 + 600×0.7510 = 480.3，屏底带起点 = 600-120 = 480 → 刚叠上
        assertTrue("1442×600：右卡底沿 480.3 已转进屏底 120px 带，让位",
                ClusterSkinOverlay.shouldYieldToLyric(1442, 600, true));
        assertTrue("同档更高的屏（1680×620）同理",
                ClusterSkinOverlay.shouldYieldToLyric(1680, 620, true));
        assertTrue("极矮屏（1024×480）右卡底沿 400、屏底带起点 360，让位",
                ClusterSkinOverlay.shouldYieldToLyric(1024, 480, true));
    }

    @Test
    public void yieldGeometryIsPackagePrivateBecauseItIsNotPartOfThePublicContract() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertTrue("让位判定只供包内与单测用，不入公开契约",
                code.contains("static boolean shouldYieldToLyric("));
        assertFalse("不得是 public",
                code.contains("public static boolean shouldYieldToLyric("));
        assertTrue("按歌词条真实位置（顶带 / 底带）各算一次",
                code.contains("boolean lyricAtBottom"));
    }

    @Test
    public void yieldGeometryReadsTheRealDisplayMetricsNotAnUnlaidOutView() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        assertTrue("尺寸取屏的真实值（与 displaySupported 同一口径）",
                code.contains("display.getRealMetrics(metrics)"));
        assertFalse("刚 addView 的视图还没布局，getWidth() 必为 0，不得拿它算重叠",
                code.contains("built.getWidth()") || code.contains("built.getHeight()"));
        assertTrue("歌词条在顶还是在底，问 ClusterLyricOverlay 这一处口径",
                code.contains("ClusterLyricOverlay.isAtBottom()"));
    }

    @Test
    public void idempotentShowNeverResetsTheYieldRecord() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int alreadyShownAt = code.indexOf("render();", code.indexOf("if (view != null)"));
        assertTrue("幂等分支必须存在", alreadyShownAt > 0);
        int branchStart = code.lastIndexOf("if (view != null)", alreadyShownAt);
        int branchEnd = code.indexOf("}", code.indexOf("return;", branchStart));
        String branch = code.substring(branchStart, branchEnd);
        assertFalse("已显示时的幂等分支不得动 yieldedLyric",
                branch.contains("yieldedLyric"));
    }

    @Test
    public void yieldFlagIsSetOnlyRightBeforeAnActualSuppressCall() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int suppressAt = code.indexOf("ClusterLyricOverlay.suppressForSkin()");
        int flagAt = code.indexOf("yieldedLyric = true", suppressAt);
        assertTrue("先真的让位，再记下让位事实", suppressAt > 0 && flagAt > suppressAt);
        assertTrue("记下让位前先问宿主是否本来就要显示歌词条",
                code.indexOf("ClusterLyricOverlay.isWantedVisible()") > 0);
        assertTrue("让位判定走可单测的纯函数", code.contains("shouldYieldToLyric("));
    }

    @Test
    public void hideRestoresTheLyricStripByUnsuppressingInsteadOfGuessingTheHostWish() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int restoreAt = code.indexOf("private static void restoreLyricIfYielded()");
        assertTrue("撤窗要有个恢复出口", restoreAt > 0);
        int hideNowAt = code.indexOf("private static void hideNow()");
        assertTrue("hideNow 必须调恢复出口",
                code.indexOf("restoreLyricIfYielded();", hideNowAt) > hideNowAt);
        String restore = code.substring(restoreAt, code.indexOf("private static void", restoreAt + 40));
        assertTrue("未让位过就不恢复", restore.contains("if (!yieldedLyric)"));
        assertTrue("恢复后清标记", restore.contains("yieldedLyric = false"));
        assertTrue("解除抑制（要不要重新挂窗由 ClusterLyricOverlay 按宿主意愿自己判）",
                restore.contains("ClusterLyricOverlay.unsuppressForSkin()"));
        assertFalse("本类不再自己当闸判意愿（两处各判一次就是两份口径）",
                restore.contains("ClusterLyricOverlay.isWantedVisible()"));
        assertTrue("清标记在恢复之前",
                restore.indexOf("yieldedLyric = false")
                        < restore.indexOf("ClusterLyricOverlay.unsuppressForSkin("));
    }

    @Test
    public void refreshThemeLetsTheBinderEmitExactlyOneFrame() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int start = code.indexOf("public static void refreshTheme()");
        int from = code.indexOf("runOnMain(", start);
        String call = "current.refreshDayNight();";
        int head = code.indexOf(call, from);
        int end = head + call.length();
        assertTrue("refreshTheme 要重读当前日夜档", start > 0 && head > from && end > head);
        String body = code.substring(from, end);
        assertFalse("不得再 stop 重建跟随（会拆歌词取词线程、清节流计时）",
                body.contains("stop()"));
        assertFalse("不得再 start 重建跟随", body.contains("start()"));
        assertFalse("refreshDayNight 自己就立即出一帧，再 render() 就是同一帧画两遍",
                body.contains("render()"));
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

    @Test
    public void lyricStripSeparatesTheHostWishFromTheSkinYield() {
        String code = Strip.comments(SourceProbe.read("cluster/ClusterLyricOverlay.java"));
        int at = code.indexOf("public static void suppressForSkin()");
        assertTrue("让位是个独立入口，不走 hide()", at > 0);
        String yield = code.substring(at, code.indexOf("public static void", at + 40));
        assertTrue("让位只置抑制标记", yield.contains("wish.suppress()"));
        assertFalse("让位不得清宿主意愿", yield.contains("wish.hide()"));

        int backAt = code.indexOf("public static void unsuppressForSkin()");
        assertTrue("恢复是另一个独立入口", backAt > at);
        String back = code.substring(backAt, code.indexOf("public static void", backAt + 40));
        assertTrue("先清抑制", back.contains("wish.unsuppress()"));
        assertTrue("再按宿主意愿决定要不要重挂", back.contains("wish.shouldBeShowing()"));
        assertTrue("宿主要显示则重走 showNow", back.contains("showNow(app)"));
    }

    @Test
    public void lyricStripExposesAReadOnlyWantedVisibleQueryForTheYieldContract() {
        String code = Strip.comments(SourceProbe.read("cluster/ClusterLyricOverlay.java"));
        int at = code.indexOf("public static boolean isWantedVisible()");
        assertTrue("让位/恢复靠它问「宿主还要不要歌词条」", at > 0);
        String body = code.substring(at, code.indexOf("}", at + 40));
        assertTrue("只答宿主意愿（让位不改它）", body.contains("return wish.isWanted();"));
        assertFalse("只读查询不得改状态",
                body.contains("wish.show()") || body.contains("wish.hide()")
                        || body.contains("wish.suppress()"));
    }

    @Test
    public void lyricStripTellsWhetherItIsAtTheBottomUsingTheSingleLayerOrderSource() {
        String code = Strip.comments(SourceProbe.read("cluster/ClusterLyricOverlay.java"));
        int at = code.indexOf("public static boolean isAtBottom()");
        assertTrue("皮肤的让位判定要知道歌词条此刻在屏底还是屏顶", at > 0);
        String body = code.substring(at, code.indexOf("}", at + 40));
        assertTrue("与 layoutParams 同一口径",
                body.contains("ClusterLayerOrder.lyricBelowNavi(layerState.order())"));
    }

    @Test
    public void resumeStartsTheLyricStripBeforeTheSkinCanYieldIt() {
        String activity = Strip.comments(SourceProbe.read("desktop/LauncherActivity.java"));
        int showAt = activity.indexOf("ClusterLyricOverlay.show(this)");
        int skinAt = activity.indexOf("ClusterSkinOverlay.applyEnabled(this)");
        assertTrue("两个落点都要在", showAt > 0 && skinAt > 0);
        assertTrue("先立歌词意愿再挂皮肤：否则皮肤让位时看到的意愿恒为否", showAt < skinAt);
    }
}
