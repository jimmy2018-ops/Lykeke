package com.lykeke.launcher.cluster.skin;

/**
 * 测试夹具：造一个「不碰任何 Android 类」的 {@link ClusterSkinDataBinder}。
 *
 * <p><b>为什么单独抽一个类</b>：三份单测都要同一套「记账 Sink + 手动时钟 + 手动定时器」，
 * 复制三份就会在改一处口径时漏改另两份。抽到这里，字段广口给同一包的测试直接用。
 *
 * <p>用 {@code null} Context 构造，amap 与歌词两路随之安全跳过，于是整个对象活在纯 JVM 里。
 */
final class ClusterSkinDataBinderTestHarness {

    /** 记账 Sink：只数画了几帧，并留住最后一帧。 */
    static final class RecordingSink implements ClusterSkinDataBinder.Sink {

        int frames;
        ClusterSkinState last;

        @Override
        public void render(ClusterSkinState state) {
            frames++;
            last = state;
        }
    }

    /** 手动时钟：测试自己推时间，不 sleep。 */
    static final class ManualClock implements ClusterSkinDataBinder.Clock {

        long now;

        @Override
        public long nowMs() {
            return now;
        }
    }

    /** 记账定时器：只记排了什么，到点由测试手动触发。 */
    static final class ManualPoster implements ClusterSkinDataBinder.Poster {

        Runnable pending;

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            pending = task;
        }

        @Override
        public void cancel() {
            pending = null;
        }
    }

    final RecordingSink sink = new RecordingSink();
    final ManualClock clock = new ManualClock();
    final ManualPoster poster = new ManualPoster();
    final ClusterSkinDataBinder binder;

    private ClusterSkinDataBinderTestHarness() {
        binder = new ClusterSkinDataBinder(null, sink, clock, poster);
    }

    static ClusterSkinDataBinderTestHarness create() {
        return new ClusterSkinDataBinderTestHarness();
    }
}
