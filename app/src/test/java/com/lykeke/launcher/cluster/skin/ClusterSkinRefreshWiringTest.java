package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 「投屏起止 / 歌词窗显隐 → 皮肤立即重画」这条接线的契约。
 *
 * <p><b>它补的是什么洞</b>：{@code naviCasting} 与 {@code musicCasting} 两项让位判据读的是
 * 歌词层状态，而歌词层状态变化不产生任何数据事件。数据跟随原先只在数据 emit 时重画，
 * 于是投屏开始时中央车要等到下一次车速 / 胎压变化才隐退。
 *
 * <p><b>能测到哪一步</b>：纯 JVM（无 Robolectric）拿不到真 Context 与 WindowManager，
 * 因此窗与 binder 的接线用源码形状断言，行为部分用「未显示时调它不抛异常 = 真 no-op」
 * 与「binder 的立即出口被转调」两条钉住。两条合起来覆盖了这次改动的全部可变部分。
 */
public class ClusterSkinRefreshWiringTest {

    private static final String OVERLAY = "cluster/skin/ClusterSkinOverlay.java";
    private static final String BINDER = "cluster/skin/ClusterSkinDataBinder.java";
    private static final String LYRIC = "cluster/ClusterLyricOverlay.java";

    // ---------------- 皮肤侧：新入口的形状与「未显示即空操作」 ----------------

    @Test
    public void refreshSignalsBailsOutOnNullViewBeforeTouchingAnyAndroidClass() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        int at = code.indexOf("public static void refreshSignals()");
        assertTrue("新入口必须存在", at > 0);
        String body = code.substring(at, code.indexOf("private static void showNow("));
        int guardAt = body.indexOf("if (view == null)");
        int handlerAt = body.indexOf("runOnMain(");
        assertTrue("一进来就得判 view", guardAt >= 0);
        assertTrue("null view 必须在碰 Handler 之前返回（JVM 单测环境安全）",
                handlerAt > guardAt);
        assertTrue("无人时直接 return", body.substring(guardAt, handlerAt).contains("return;"));
        assertTrue("走 binder 的立即出口，不复制渲染逻辑", body.contains("current.refreshNow()"));
        assertFalse("不得自建渲染", body.contains("signals.build()"));
        assertFalse("不得碰 settings", body.contains("ClusterSkinSettings"));
        assertFalse("不得改写 hostLifecycle 开关", body.contains("wantVisible ="));
    }

    @Test
    public void refreshSignalsIsAnActualNoOpWhenTheSkinIsNotShowing() {
        // 皮肤从未显示过：view 为 null，这里是纯 JVM 环境（没有真 Looper / Context）。
        // 若实现里先取主线程 Handler 再判 view，这一行会抛异常——这正是本断言的价值。
        ClusterSkinOverlay.refreshSignals();
        ClusterSkinOverlay.refreshSignals();
        assertFalse(ClusterSkinOverlay.isShowing());
    }

    @Test
    public void binderRefreshNowGoesThroughTheExistingImmediateExit() {
        String code = Strip.comments(SourceProbe.read(BINDER));
        int at = code.indexOf("public void refreshNow()");
        assertTrue("binder 要有立即重发入口", at > 0);
        String body = code.substring(at, code.indexOf("public boolean pollGear()"));
        assertTrue("复用既有立即出口", body.contains("emitImmediately()"));
        assertFalse("不复制渲染逻辑", body.contains("signals.build()"));
        assertFalse("不得重建跟随", body.contains("start()"));
        assertFalse("不得停跟随", body.contains("stop()"));
        // refreshNow 是新增的公开入口，不改动既有签名
        assertTrue(SourceProbe.read(OVERLAY).contains("public static void refreshSignals()"));
    }

    @Test
    public void refreshNowRendersOnceWhileStartedAndNothingAfterStop() {
        ClusterSkinDataBinderTestHarness h = ClusterSkinDataBinderTestHarness.create();
        h.binder.start();
        int afterStart = h.sink.frames;
        h.binder.refreshNow();
        assertEquals("在跟随期间必须真出一帧", afterStart + 1, h.sink.frames);
        h.binder.stop();
        int afterStop = h.sink.frames;
        h.binder.refreshNow();
        assertEquals("撤窗之后一帧都不许再出", afterStop, h.sink.frames);
    }

    // ---------------- 歌词层：唯一收口处调一次 ----------------

    @Test
    public void applyLayerOrderNotifiesTheSkinBecauseItIsTheSingleStateSink() {
        String code = Strip.comments(SourceProbe.read(LYRIC));
        int at = code.indexOf("private static void applyLayerOrder()");
        assertTrue(at > 0);
        String body = code.substring(at, code.indexOf("public static int currentLayerOrder()"));
        assertTrue("层序收口必须叫皮肤同步一次", body.contains("ClusterSkinOverlay.refreshSignals()"));
        assertEquals("只调一次，不重复触发", body.indexOf("ClusterSkinOverlay.refreshSignals()"),
                body.lastIndexOf("ClusterSkinOverlay.refreshSignals()"));
        assertTrue("import 要走 skin 包", SourceProbe.read(LYRIC)
                .contains("import com.lykeke.launcher.cluster.skin.ClusterSkinOverlay;"));
    }

    @Test
    public void everySkinStateChangePathReachesTheSingleSink() {
        String code = Strip.comments(SourceProbe.read(LYRIC));
        // 四种切换（投屏起止、歌词窗显隐）各自的写状态点都必须落到 applyLayerOrder
        assertCallsSink(code, "public static void restackClusterLyricAfterNavi(boolean casting)");
        assertCallsSink(code, "public static void show(Context context)");
        assertCallsSink(code, "public static void hide()");
        assertCallsSink(code, "public static void suppressForSkin()");
        assertCallsSink(code, "public static void unsuppressForSkin()");
        assertCallsSink(code, "public static int resetPosition()");
    }

    /** 该方法体里必须经 applyLayerOrder 收口（直接调或经 showNow / hideNow 转调）。 */
    private static void assertCallsSink(String code, String signature) {
        int at = code.indexOf(signature);
        assertTrue("找不到 " + signature, at > 0);
        int next = code.indexOf("\n    private static", at + 1);
        int nextPublic = code.indexOf("\n    public static", at + signature.length());
        int end = next > 0 && (nextPublic < 0 || next < nextPublic) ? next : nextPublic;
        assertTrue("找不到 " + signature + " 的结尾", end > at);
        String body = code.substring(at, end);
        assertTrue(signature + " 必须经层序收口（applyLayerOrder 或转调 showNow/hideNow）",
                body.contains("applyLayerOrder()") || body.contains("showNow(")
                        || body.contains("hideNow("));
    }

    @Test
    public void skinRefreshNeverWritesBackIntoTheLyricLayer() {
        String code = Strip.comments(SourceProbe.read(OVERLAY));
        // 皮肤自己的 show(Context) / hide() 是既有契约，不在禁列；
        // 禁的是「反向去调歌词层的写方法」。
        String[] banned = {"ClusterLyricOverlay.restackClusterLyricAfterNavi",
                "ClusterLyricOverlay.suppressForSkin", "ClusterLyricOverlay.unsuppressForSkin",
                "ClusterLyricOverlay.show(", "ClusterLyricOverlay.hide("};
        for (int i = 0; i < banned.length; i++) {
            assertFalse("皮肤不得反向回调歌词层：" + banned[i], code.contains(banned[i]));
        }
    }
}
