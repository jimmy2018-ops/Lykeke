package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinDataBinder} 的接线清单契约（源码形状）。
 *
 * <p>这七条都是「注册/注销成对」与「接的是哪个公开口」的纪律。行为测不出——
 * 少一次 {@code unregister} 在 JVM 里毫无症状，而在车机上表现为撤窗后广播还在推已销毁的视图。
 * 因此逐条钉住，并顺手把「接哪个公开口」写死在断言里：
 * 将来谁把 amap 换成私有桥、或者跳过 {@code startListening()} 只登记监听者，
 * 这两条历史坑（见 {@code daynight/AmapThemeBridge} 类头）会立刻被判红。
 */
public class ClusterSkinDataBinderContractTest {

    private static final String BINDER = "cluster/skin/ClusterSkinDataBinder.java";

    @Test
    public void navigationAndLanesComeFromThePublicAmapGuideListener() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertTrue("走公开桥 IAmapBridge.GuideListener",
                code.contains("IAmapBridge.GuideListener"));
        assertTrue("导航引导", code.contains("onGuideUpdate"));
        assertTrue("车道", code.contains("onDriveWayUpdate"));
        assertTrue("日夜", code.contains("onDayNightModeChanged"));
    }

    @Test
    public void amapListeningIsStartedNotMerelyRegistered() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertTrue("必须 startListening：只登记监听者收不到任何广播",
                code.contains("startListening()"));
        assertTrue(code.contains("registerGuideListener(guideListener)"));
        assertTrue("注册与注销必须成对",
                code.contains("unregisterGuideListener(guideListener)"));
    }

    @Test
    public void binderNeverStopsTheProcessWideAmapReceiver() {
        String source = SourceProbe.read(BINDER);
        // 只看真代码：注释里提到这个方法（解释为什么不调它）不算违规
        String code = Strip.comments(source);
        assertFalse("不许 stopListening：接收器是进程级的，摘掉会让整个进程又聋了",
                code.contains(".stopListening("));
    }

    @Test
    public void lyricFollowsThroughTheSharedClusterLyricSource() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertTrue("与副屏歌词条同一份实现", code.contains("ClusterLyricSource"));
        assertTrue("只在起时接监听", code.contains("setListener("));
        assertTrue("停时必须解监听", code.contains("setListener(null)"));
        assertTrue("并停掉取词线程", code.contains(".stop()"));
    }

    @Test
    public void gearComesFromTheExistingParkingStateBridge() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertTrue("复用 data/ParkingState 静态桥", code.contains("ParkingState.peekGear()"));
        assertFalse("不许用展示串 lastGear() 当判断依据",
                code.contains("ParkingState.lastGear()"));
    }

    @Test
    public void speedAndBatteryAreDocumentedAsUnavailableNotFaked() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertFalse("本工程没有车速源，不许假装有", code.contains("setSpeedKmh("));
        assertFalse("EnergySnapshot 没有百分比字段，不许编", code.contains("setBatteryPercent("));
        assertTrue("降级理由必须写在类里", source.contains("没有"));
    }

    @Test
    public void tiresComeFromTheTireHostSubscriptionNotFromItsCards() {
        String code = Strip.comments(SourceProbe.read(
                "cluster/skin/ClusterSkinVehicleSignals.java"));
        assertTrue("接 TireHost 单例的读数", code.contains("TireHost.get(appContext)"));
        assertTrue("取最近一次四轮压力", code.contains("host.pressures()"));
        assertTrue("取分级", code.contains("host.levels()"));
        assertTrue("注册与注销必须成对", code.contains("addTireListener(")
                && code.contains("removeTireListener("));
        assertTrue("皮肤上屏报“需要读数”，不自己起链路", code.contains("setClusterSkinDemand("));
        assertFalse("皮肤不直接调起链口（起停裁决只在 TireHost）",
                code.contains("startReading()"));
    }

    @Test
    public void fuelComesFromTheMileageSourceAndOnlyPollsOffTheMainThread() {
        String code = Strip.comments(SourceProbe.read(
                "cluster/skin/ClusterSkinVehicleSignals.java"));
        assertTrue("接既有信号源选择点", code.contains("VehicleSignalSources.getInstance(appContext).mileage()"));
        assertTrue("读一次摘要", code.contains("readSnapshot()"));
        assertTrue("读数字段", code.contains("snapshot.fuelLevel"));
        assertTrue("轮询在后台线程", code.contains("new Thread("));
        assertTrue("stop 必须打断线程", code.contains("worker.interrupt()"));
        assertTrue("轮询间隔 ≥5s", ClusterSkinVehicleSignals.FUEL_POLL_MS >= 5_000L);
    }

    @Test
    public void clockIsWrittenOnEverySnapshotAndRefreshedEveryMinute() {
        String code = Strip.comments(SourceProbe.read(BINDER));
        assertTrue("快照里带时间", code.contains("signals.setClockText("));
        String vehicle = Strip.comments(SourceProbe.read(
                "cluster/skin/ClusterSkinVehicleSignals.java"));
        assertTrue("24 小时制的 HH:mm", vehicle.contains("HOUR_OF_DAY"));
        assertTrue("固定 locale，防止阿拉伯数字字形", vehicle.contains("Locale.US"));
        assertTrue("分钟对齐", vehicle.contains("delayToNextMinute("));
        assertTrue("stop 清掉分钟任务", vehicle.contains("task.cancel(minuteTick)"));
    }

    @Test
    public void theSkinKeepsTheTireLinkAliveForAsLongAsItIsOnScreen() {
        String vehicle = Strip.comments(SourceProbe.read(
                "cluster/skin/ClusterSkinVehicleSignals.java"));
        String start = methodBody(vehicle, "void start()");
        String stop = methodBody(vehicle, "void stop()");
        assertTrue("上屏即报需求", start.contains("demandTires(true)"));
        assertTrue("撤窗撤需求", stop.contains("demandTires(false)"));
        assertTrue("报的是需求，不是直接起链路", vehicle.contains("setClusterSkinDemand("));
        assertFalse("皮肤不碰链路的起停口", vehicle.contains("startReading()")
                || vehicle.contains("stopReading()"));
        assertTrue("宿主不在时也能安全撤需求", vehicle.contains("TireHost.peek()"));
    }

    /**
     * 取一个方法的方法体（从声明到配对的右花括号）。
     *
     * <p>只看形状：用来验「哪个方法里调了什么」，而不是全文里出现过就行——
     * 需求写在 {@code start()} 还是别处，行为完全不一样。
     */
    private static String methodBody(String code, String signature) {
        int at = code.indexOf(signature);
        assertTrue("找不到方法 " + signature, at >= 0);
        int depth = 0;
        int i = code.indexOf('{', at);
        for (int j = i; j < code.length(); j++) {
            char c = code.charAt(j);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(at, j + 1);
                }
            }
        }
        throw new AssertionError("方法体没闭合 " + signature);
    }

    @Test
    public void castingConcessionIsReadOnEverySnapshotExit() {
        String code = Strip.comments(SourceProbe.read(BINDER));
        assertTrue("读地图投屏", code.contains("ClusterLyricOverlay.naviCasting()"));
        assertTrue("读歌词窗是否在屏上", code.contains("ClusterLyricOverlay.isShowing()"));
        int emits = 0;
        int at = 0;
        while (at >= 0) {
            at = code.indexOf("sink.render(signals.build());", at + 1);
            if (at < 0) {
                break;
            }
            emits++;
            assertTrue("上屏出口前必须先同步投屏让位",
                    code.substring(Math.max(0, at - 260), at).contains("syncCasting();"));
        }
        assertTrue(emits >= 3);
    }

    @Test
    public void demoNumbersFromTheLayoutSheetNeverReachTheLogic() {
        String binder = Strip.comments(SourceProbe.read(BINDER));
        String vehicle = Strip.comments(SourceProbe.read(
                "cluster/skin/ClusterSkinVehicleSignals.java"));
        String signals = Strip.comments(SourceProbe.read("cluster/skin/ClusterSkinSignals.java"));
        assertFalse("样张电量 84% 不得入逻辑", binder.contains("84"));
        assertFalse("样张油量 76% 不得入逻辑", vehicle.contains("76"));
        assertFalse(signals.contains("76"));
        assertTrue("功率保持未知档", binder.contains("ClusterSkinState.POWER_UNKNOWN"));
    }

    @Test
    public void everyHighFrequencyPathGoesThroughTheSharedThrottle() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertTrue(code.contains("ClusterSkinThrottle"));
        assertTrue(code.contains("emitThrottled("));
        assertTrue("低频事件走立即渲染", code.contains("emitImmediately("));
        assertTrue("被丢的帧要记账补发（末帧必到）", code.contains("hasPending"));
    }

    @Test
    public void binderHoldsNoStaticViewAndNoStaticContext() {
        String source = SourceProbe.read(BINDER);
        String code = Strip.comments(source);
        assertFalse("不许挂静态视图引用", code.contains("static ClusterSkinView"));
        assertFalse("不许挂静态 Activity", code.contains("static Activity"));
        assertTrue("Context 只留应用级", code.contains("getApplicationContext()"));
    }
}
