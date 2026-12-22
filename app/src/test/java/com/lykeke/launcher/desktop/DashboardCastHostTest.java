package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.dashboard.IDashboardCast;
import com.lykeke.launcher.dashboard.LaneCastInfo;
import com.lykeke.launcher.dashboard.NaviCastInfo;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 仪表投屏接线单测（纯 JVM，不实例化 Activity / Handler）。
 *
 * <p>锁住三块：
 * <ul>
 *   <li><b>翻译</b>：高德引导字段 → {@link NaviCastInfo} 的归一规则（箭头非正填 0、
 *       距离与剩余时间非正填 -1、{@code turnSvg} 恒 null、路名 null 归一空串）；
 *   <li><b>判停</b>：空引导包立即判停；导航中每包重置超时；{@code casting} 标志保证
 *       起停各只推一次；
 *   <li><b>车道</b>：无车道推 null（清空），车道序号从 1 起，类型与状态原值透传。
 * </ul>
 *
 * <p>超时用注入的 {@link DashboardCastHost.Scheduler} 手动触发，不等真 20 秒。
 */
public class DashboardCastHostTest {

    private static final int LANE_A = 4;
    private static final int LANE_B = 5;

    /** 记录推送序列的实现。 */
    private static final class RecordingCast implements IDashboardCast {
        final List<String> calls = new ArrayList<String>();
        NaviCastInfo lastInfo;
        LaneCastInfo[] lastLanes;
        boolean supported = true;
        boolean canSwitch = true;

        /** 开关出口的返回值：默认「真做成了」，个别用例改成 false 验「不许吞失败」。 */
        boolean switchSucceeds = true;

        /** 记录每次 {@code setPresentation} 的入参，用来钉住「真的拨了这个方向」。 */
        final List<Boolean> presentationRequests = new ArrayList<Boolean>();

        @Override
        public boolean isSupported() {
            return supported;
        }

        @Override
        public void updateNavigationInfo(NaviCastInfo info) {
            lastInfo = info;
            calls.add("update");
        }

        @Override
        public void updateLaneInfo(LaneCastInfo[] lanes) {
            lastLanes = lanes;
            calls.add("lanes");
        }

        @Override
        public void notifyStarted() {
            calls.add("started");
        }

        @Override
        public void notifyStopped() {
            calls.add("stopped");
        }

        @Override
        public void clear() {
            calls.add("clear");
        }

        @Override
        public boolean setPresentation(boolean on) {
            presentationRequests.add(Boolean.valueOf(on));
            calls.add("presentation:" + on);
            return switchSucceeds;
        }

        @Override
        public boolean canSetPresentation() {
            return canSwitch;
        }

        int count(String call) {
            int n = 0;
            for (String item : calls) {
                if (item.equals(call)) {
                    n++;
                }
            }
            return n;
        }
    }

    /** 手动调度的假定时器：不跑真线程，测试里显式 fire。 */
    private static final class ManualScheduler implements DashboardCastHost.Scheduler {
        Runnable pending;
        long delay = -1;

        @Override
        public void schedule(Runnable task, long delayMs) {
            pending = task;
            delay = delayMs;
        }

        @Override
        public void cancel(Runnable task) {
            if (pending == task) {
                pending = null;
            }
        }

        void fire() {
            Runnable task = pending;
            pending = null;
            if (task != null) {
                task.run();
            }
        }
    }

    private RecordingCast cast;
    private ManualScheduler scheduler;
    private DashboardCastHost host;

    @Before
    public void setUp() {
        cast = new RecordingCast();
        scheduler = new ManualScheduler();
        host = new DashboardCastHost(null, cast, scheduler);
    }

    // ---------------- 翻译 ----------------

    @Test
    public void validGuidePacketBecomesNavigating() {
        NaviCastInfo info = DashboardCastHost.toNaviCast("学院路", 9, 300, 1500, 180);

        assertEquals(NaviCastInfo.STATUS_NAVIGATING, info.status);
        assertEquals(9, info.turnId);
        assertNull("转向 SVG 无映射依据，必须不推", info.turnSvg);
        assertEquals("学院路", info.nextRoadName);
        assertEquals(300L, info.distToNext);
        assertEquals(1500L, info.distToDest);
        assertEquals(180L, info.eta);
    }

    @Test
    public void nonPositiveValuesBecomeUnknown() {
        NaviCastInfo info = DashboardCastHost.toNaviCast("A", -1, 0, -5, 0);

        assertEquals(0, info.turnId);
        assertEquals(NaviCastInfo.UNKNOWN, info.distToNext);
        assertEquals(NaviCastInfo.UNKNOWN, info.distToDest);
        assertEquals(NaviCastInfo.UNKNOWN, info.eta);
    }

    @Test
    public void nullRoadNameBecomesEmptyString() {
        assertEquals("", DashboardCastHost.toNaviCast(null, 1, 1, 2, 3).nextRoadName);
    }

    @Test
    public void emptyGuidePacketIsIdle() {
        assertTrue(DashboardCastHost.isIdlePacket("", -1L, 0));
        assertTrue(DashboardCastHost.isIdlePacket(null, 0L, 0));
        assertFalse("有路名就不是空包", DashboardCastHost.isIdlePacket("学院路", 0L, 0));
        assertFalse("有箭头就不是空包", DashboardCastHost.isIdlePacket("", 0L, 9));
        assertFalse("有到终点距离就不是空包", DashboardCastHost.isIdlePacket("", 1500L, 0));
    }

    @Test
    public void laneTranslationNumbersFromOne() {
        LaneCastInfo[] lanes = DashboardCastHost.toLaneCast(2, new int[]{LANE_A, LANE_B}, new int[]{0, 1});

        assertEquals(2, lanes.length);
        assertEquals(1, lanes[0].laneNumber);
        assertEquals(LANE_A, lanes[0].laneType);
        assertEquals(0, lanes[0].laneStatus);
        assertEquals(2, lanes[1].laneNumber);
        assertEquals(LANE_B, lanes[1].laneType);
        assertEquals(1, lanes[1].laneStatus);
    }

    @Test
    public void missingLaneArraysDoNotOverflow() {
        LaneCastInfo[] lanes = DashboardCastHost.toLaneCast(3, new int[]{7}, null);

        assertEquals(3, lanes.length);
        assertEquals(7, lanes[0].laneType);
        assertEquals(0, lanes[1].laneType);
        assertEquals(0, lanes[2].laneStatus);
    }

    @Test
    public void noLaneCountClearsLanes() {
        assertNull(DashboardCastHost.toLaneCast(0, null, null));
        assertNull(DashboardCastHost.toLaneCast(-1, new int[]{1}, new int[]{0}));
    }

    // ---------------- 状态机 ----------------

    @Test
    public void firstGuidePacketStartsCastingOnce() {
        host.onGuideUpdate("", "学院路", 9, 1500, 180);
        host.onGuideUpdate("", "学院路", 9, 1500, 180);

        assertEquals(1, cast.count("started"));
        assertEquals(2, cast.count("update"));
    }

    @Test
    public void guidePacketSchedulesTimeout() {
        host.onGuideUpdate("", "学院路", 9, 1500, 180);

        assertEquals(DashboardCastHost.STALE_MS, scheduler.delay);
        assertTrue(scheduler.pending != null);
    }

    @Test
    public void timeoutStopsCastingOnce() {
        host.onGuideUpdate("", "学院路", 9, 1500, 180);
        scheduler.fire();

        // clear() 契约内部已包含 notifyStopped，这里只调 clear 一次
        assertEquals(1, cast.count("clear"));
        assertEquals(0, cast.count("stopped"));
        // 已停止：再 fire 一次不重复推
        host.onGuideUpdate("", "", 0, 0, 0);
        assertEquals(1, cast.count("clear"));
    }

    @Test
    public void emptyPacketStopsImmediately() {
        host.onGuideUpdate("", "学院路", 9, 1500, 180);
        host.onGuideUpdate("", "", 0, 0, 0);

        assertEquals(1, cast.count("started"));
        assertEquals(1, cast.count("clear"));
        assertNull("空包不再推导航信息", scheduler.pending);
    }

    @Test
    public void restartAfterStopStartsAgain() {
        host.onGuideUpdate("", "学院路", 9, 1500, 180);
        host.onGuideUpdate("", "", 0, 0, 0);
        host.onGuideUpdate("", "天目山路", 7, 800, 90);

        assertEquals(2, cast.count("started"));
        assertEquals(1, cast.count("clear"));
    }

    @Test
    public void laneUpdateGoesStraightThrough() {
        host.onDriveWayUpdate(2, new int[]{LANE_A, LANE_B}, new int[]{0, 1});

        assertEquals(2, cast.lastLanes.length);
        assertEquals(1, cast.lastLanes[0].laneNumber);
        assertEquals(LANE_B, cast.lastLanes[1].laneType);
    }

    @Test
    public void laneUpdateWithoutCastingDoesNotStartNavigation() {
        host.onDriveWayUpdate(1, new int[]{LANE_A}, new int[]{0});

        assertEquals(0, cast.count("started"));
        assertEquals(1, cast.count("lanes"));
    }

    @Test
    public void dayNightChangeIsIgnored() {
        host.onDayNightModeChanged(1);
        assertTrue(cast.calls.isEmpty());
    }

    @Test
    public void attachWithoutGateDoesNothing() {
        // 生产构造：context / bridge / gate 全 null，attach 必须安全返回（不 new 客户端、不注册）
        DashboardCastHost real = new DashboardCastHost((AmapBridge) null, null, null);
        real.attach();
        real.attach();
        real.onGuideUpdate("", "学院路", 9, 1500, 180);
        real.onDriveWayUpdate(1, new int[]{LANE_A}, new int[]{0});
    }

    @Test
    public void amapBridgeGetterDefaultsAreZero() {
        AmapBridge bridge = new AmapBridge(null);
        assertEquals(0, bridge.segRemainDist());
        assertEquals(0, bridge.routeRemainDist());
    }

    @Test
    public void amapBridgeGettersKeepRawDistances() {
        AmapBridge bridge = new AmapBridge(null);
        // 合并后的 remainDist 取的是 routeDist，但投屏要的是两个原值
        bridge.dispatchGuideDirect("天目山路", "学院路", 9, 300, 1500, 180);

        assertEquals(300, bridge.segRemainDist());
        assertEquals(1500, bridge.routeRemainDist());
    }

    @Test
    public void hostReadsRawDistancesFromBridge() {
        AmapBridge bridge = new AmapBridge(null);
        DashboardCastHost real = new DashboardCastHost(bridge, cast, scheduler);
        bridge.registerGuideListener(real);
        bridge.dispatchGuideDirect("天目山路", "学院路", 9, 300, 1500, 180);

        // dispatchGuideDirect 已回调到 host，两段距离分别落到 distToNext / distToDest
        assertEquals(300L, cast.lastInfo.distToNext);
        assertEquals(1500L, cast.lastInfo.distToDest);
        assertEquals(180L, cast.lastInfo.eta);
    }

    @Test
    public void hostFallsBackToUnknownWithoutBridge() {
        // 注入构造不持 bridge：距离取不到时必须是 -1（未知），不能是 0（已到达）
        host.onGuideUpdate("", "学院路", 9, 1500, 180);

        assertEquals(NaviCastInfo.UNKNOWN, cast.lastInfo.distToNext);
        assertEquals(NaviCastInfo.UNKNOWN, cast.lastInfo.distToDest);
        assertEquals(180L, cast.lastInfo.eta);
    }


    /**
     * 可用性判据换成 {@code canSetPresentation()}：能推数据但开不了开关的机器必须判不可用。
     *
     * <p>这正是第 36~38 轮的病根——当时问的是 {@code isSupported()}，于是「能推」被当成
     * 「能开关」，页面说能用、按下去没反应。
     */
    @Test
    public void availabilityFollowsCanSetPresentationNotIsSupported() {
        cast.supported = true;
        cast.canSwitch = false;
        assertFalse("能推数据不等于能开关", host.isAvailable());

        cast.supported = false;
        cast.canSwitch = true;
        assertTrue("能开关但推不了数据，也是可用的开关出口", host.isAvailable());

        cast.canSwitch = false;
        assertFalse("两条都不成立才真不可用", host.isAvailable());
    }

    @Test
    public void toggleCallsSetPresentationWithTheRequestedDirection() {
        assertTrue("开成功时返回开态", host.toggle());
        assertEquals(1, cast.presentationRequests.size());
        assertEquals(Boolean.TRUE, cast.presentationRequests.get(0));

        assertFalse("关成功时返回关态", host.toggle());
        assertEquals(2, cast.presentationRequests.size());
        assertEquals(Boolean.FALSE, cast.presentationRequests.get(1));
    }

    /**
     * 失败不许吞：{@code setPresentation} 返回 false 时宿主必须返回 false，且状态不翻。
     */
    @Test
    public void failedSetPresentationIsReportedAndLeavesStateUntouched() {
        cast.switchSucceeds = false;

        assertFalse(host.toggle());
        assertFalse("失败后不许说自己开着", host.isCasting());
        assertEquals("失败也必须真的调了一次", 1, cast.presentationRequests.size());

        // 再按一次仍然失败，状态仍然不动（不因为「按过两次」就自己翻成 true）
        assertFalse(host.toggle());
        assertFalse(host.isCasting());
    }

    /**
     * 关的时候失败：原来开着，拨不动就必须维持「开着」并返回 false。
     */
    @Test
    public void failedStopKeepsCastingTrueAndReturnsFalse() {
        assertTrue(host.toggle());
        assertTrue(host.isCasting());

        cast.switchSucceeds = false;
        assertFalse("关失败不许报成关成功", host.toggle());
        assertTrue("拨不动就还是开着", host.isCasting());
    }

    @Test
    public void toggleReturnsFalseWhenNotAvailableAndDoesNotTouchTheCast() {
        cast.canSwitch = false;

        assertFalse(host.toggle());
        assertTrue("不可用时一次都不许调", cast.presentationRequests.isEmpty());
    }

    /**
     * 开关与推数据互不替代：{@code toggle()} 只拨画面，不推导航数据。
     */
    @Test
    public void toggleDoesNotPushNavigationData() {
        host.toggle();

        assertEquals("开关不该顺手推数据", 0, cast.count("update"));
        assertEquals("开关不该顺手清数据", 0, cast.count("clear"));
    }
}
