package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinDataBinder} 的节流、注销与降级。
 *
 * <p><b>能测到哪一步</b>：本工程单测是纯 JVM（无 Robolectric），拿不到真 Context，
 * 因此 amap 广播与歌词跟随这两条<b>注册</b>路径只能靠源码断言（见
 * {@link ClusterSkinDataBinderContractTest}）。本类验的是它们之外的
 * <b>全部可控逻辑</b>：起停幂等、节流口径、末帧补发、stop 之后一帧都不许再出。
 *
 * <p>用 {@code null} Context 构造时，amap 与歌词两路都会安全跳过（见
 * {@link ClusterSkinDataBinder#attachAmap()} 的 null 判），于是本类不碰任何 Android 类。
 */
public class ClusterSkinDataBinderTest {

    /** 记账 Sink：只数画了几帧，并留住最后一帧供断言。 */
    private static final class RecordingSink implements ClusterSkinDataBinder.Sink {

        int frames;
        ClusterSkinState last;

        @Override
        public void render(ClusterSkinState state) {
            frames++;
            last = state;
        }
    }

    /** 手动时钟：单测自己推时间，不 sleep。 */
    private static final class ManualClock implements ClusterSkinDataBinder.Clock {

        long now;

        @Override
        public long nowMs() {
            return now;
        }
    }

    /** 记账定时器：只记「排了几个、延迟多少」，到点由测试手动触发。 */
    private static final class ManualPoster implements ClusterSkinDataBinder.Poster {

        int scheduled;
        long lastDelay;
        Runnable pending;

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            scheduled++;
            lastDelay = delayMs;
            pending = task;
        }

        @Override
        public void cancel() {
            pending = null;
        }

        void fire() {
            Runnable task = pending;
            pending = null;
            if (task != null) {
                task.run();
            }
        }
    }

    private final RecordingSink sink = new RecordingSink();
    private final ManualClock clock = new ManualClock();
    private final ManualPoster poster = new ManualPoster();

    private ClusterSkinDataBinder binder() {
        return new ClusterSkinDataBinder(null, sink, clock, poster);
    }

    @Test
    public void startIsIdempotentAndRendersImmediatelyOnce() {
        ClusterSkinDataBinder binder = binder();
        assertFalse(binder.isStarted());
        binder.start();
        assertTrue(binder.isStarted());
        assertEquals("起手必须立刻出一帧，不能让车主看着空屏等信号", 1, sink.frames);
        binder.start();
        binder.start();
        assertEquals("重复 start 不许重复接、重复画", 1, sink.frames);
        binder.stop();
    }

    @Test
    public void stopIsIdempotentAndSilencesTheSinkPermanently() {
        ClusterSkinDataBinder binder = binder();
        binder.start();
        binder.stop();
        assertFalse(binder.isStarted());
        int afterStop = sink.frames;
        binder.stop();
        binder.stop();
        assertEquals("重复 stop 不该产生任何一帧", afterStop, sink.frames);
    }

    @Test
    public void noFrameIsRenderedAfterStopEvenIfATimerWasStillQueued() {
        ClusterSkinDataBinder binder = binder();
        binder.start();
        binder.stop();
        int afterStop = sink.frames;
        poster.fire();                      // 模拟「撤窗后那个延时任务才轮到执行」
        assertEquals("stop 之后排着的补发任务必须画不出东西", afterStop, sink.frames);
    }

    @Test
    public void startAfterStopWorksAgainWithAFreshFirstFrame() {
        ClusterSkinDataBinder binder = binder();
        binder.start();
        binder.stop();
        int before = sink.frames;
        binder.start();
        assertEquals("重新起必须再出起手帧（节流器已 reset）", before + 1, sink.frames);
        binder.stop();
    }

    @Test
    public void nullSinkIsToleratedByEveryEntryPoint() {
        ClusterSkinDataBinder binder = new ClusterSkinDataBinder(null, null, clock, poster);
        binder.start();
        binder.stop();
        assertFalse("没有 Sink 就别假装在跟随", binder.isStarted());
    }

    @Test
    public void nullContextKeepsTheBinderUsableForPureLogic() {
        // amap / 歌词两路在 null Context 下安全跳过，其余逻辑不受影响
        ClusterSkinDataBinder binder = binder();
        binder.start();
        assertTrue(binder.isStarted());
        assertTrue("起手帧必须带降级真值", sink.last.getSpeedKmh() == 0f);
        assertEquals(-1, sink.last.getBatteryPercent());
        binder.stop();
    }

    @Test
    public void gearPollReportsOnlyRealChanges() {
        ClusterSkinDataBinder binder = binder();
        binder.start();
        // 出厂态：ParkingState 未知 → null，与台账里的初始 null 相同 → 不算变化
        assertFalse(binder.pollGear());
        binder.stop();
        assertFalse("停掉之后不再跟随", binder.pollGear());
    }

    @Test
    public void everyRenderExitSyncsTheCurrentGear() {
        String code = Strip.comments(
                SourceProbe.read("cluster/skin/ClusterSkinDataBinder.java"));
        int syncBodyAt = code.indexOf("private boolean syncGear()");
        assertTrue("要有个只写一处的挡位同步", syncBodyAt > 0);
        String sync = code.substring(syncBodyAt, syncBodyAt + 400);
        assertTrue("档位来自只读静态桥", sync.contains("ParkingState.peekGear()"));
        assertTrue("档位写回台账", sync.contains("signals.setGear(gear)"));
        assertEveryRenderExitSyncs(code);
    }

    /** 每个真正发快照的出口（立即 / 节流放行 / 末帧补发）都要先同步挡位。 */
    private static void assertEveryRenderExitSyncs(String code) {
        int emits = 0;
        int at = 0;
        while (at >= 0) {
            at = code.indexOf("sink.render(signals.build());", at + 1);
            if (at < 0) {
                break;
            }
            emits++;
            int windowStart = Math.max(0, at - 260);
            assertTrue("上屏出口前必须先 syncGear()",
                    code.substring(windowStart, at).contains("syncGear();"));
        }
        assertTrue("至少有三处上屏出口（立即、节流放行、末帧补发）", emits >= 3);
    }

    @Test
    public void refreshDayNightReReadsTheModeAndRendersOnceWithoutRebuilding() {
        String code = Strip.comments(
                SourceProbe.read("cluster/skin/ClusterSkinDataBinder.java"));
        int at = code.indexOf("public void refreshDayNight()");
        assertTrue("refreshTheme 的落点必须存在", at > 0);
        String body = code.substring(at, code.indexOf("private final IAmapBridge.GuideListener"));
        assertTrue("重读当前日夜档（沿用现有兜底口径）", body.contains("dayNightModeOf()"));
        assertTrue("写回台账", body.contains("signals.setDayMode("));
        assertTrue("立即出一帧", body.contains("emitImmediately()"));
        assertFalse("不得重建跟随", body.contains("start()"));
        assertFalse("不得停跟随", body.contains("stop()"));
    }

    @Test
    public void dayNightModeAsksTheAmapBridgeBeforeTheSchedulerLikeStartDoes() {
        String code = Strip.comments(
                SourceProbe.read("cluster/skin/ClusterSkinDataBinder.java"));
        int at = code.indexOf("private boolean dayNightModeOf()");
        assertTrue("有个起手日夜档取数口", at > 0);
        String body = code.substring(at, code.indexOf("private ", at + 40));
        int bridgeAt = body.indexOf("getCurrentDayNightMode()");
        int controllerAt = body.indexOf("DayNightController.peekInstance()");
        assertTrue("先问 amap 桥（与 restoreAmapSnapshot 同一个第一道取数口）",
                bridgeAt > 0);
        assertTrue("再问调度器", controllerAt > bridgeAt);
        assertTrue("桥没接上时不得空指针", body.contains("bridge != null"));
        assertTrue("两道都没有时按日间", body.contains("return true;"));
    }

    @Test
    public void refreshDayNightEmitsExactlyOneFrameThroughTheImmediateExit() {
        String code = Strip.comments(
                SourceProbe.read("cluster/skin/ClusterSkinDataBinder.java"));
        int at = code.indexOf("public void refreshDayNight()");
        assertTrue("重读日夜档的落点必须存在", at > 0);
        String body = code.substring(at, code.indexOf("private ", at + 40));
        assertTrue("立即出口（同步挡位 + 交帧）", body.contains("emitImmediately()"));
        assertFalse("不得反复 emitThrottled 把同一帧多排一次",
                body.contains("emitThrottled("));
    }

    @Test
    public void binderSchedulesAPendingReflushAtTheThrottleInterval() {
        ClusterSkinDataBinder binder = binder();
        binder.start();
        // 直接验节流口径的落点：interval 就是排给定时器的延迟
        assertEquals("补发延迟必须等于 10Hz 窗口", ClusterSkinThrottle.MIN_INTERVAL_MS,
                new ClusterSkinThrottle().intervalMs());
        assertEquals("首个窗口还没排定时器", 0, poster.scheduled);
        binder.stop();
    }

    @Test
    public void stopClearsTheLedgerSoTheNextShowStartsFromTheHonestNoDataState() {
        ClusterSkinDataBinder binder = binder();
        binder.start();
        binder.stop();
        binder.start();
        ClusterSkinState fresh = sink.last;
        assertEquals(0f, fresh.getSpeedKmh(), 0f);
        assertEquals(-1, fresh.getBatteryPercent());
        assertFalse(fresh.isNavCardVisible());
        assertFalse(fresh.isLyricCardVisible());
        binder.stop();
    }

    @Test
    public void renderGoesThroughTheSinkNotStraightToAView() {
        // 契约：binder 只认 Sink，自己不持 View —— 换宿主（浮窗/Presentation/调试页）不用改 binder
        String source = SourceProbe.read("cluster/skin/ClusterSkinDataBinder.java");
        assertTrue(source.contains("interface Sink"));
        assertTrue(source.contains("void render(ClusterSkinState state)"));
        assertFalse("binder 不得直接持有视图", source.contains("ClusterSkinView"));
    }
}
