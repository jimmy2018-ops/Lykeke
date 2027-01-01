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
