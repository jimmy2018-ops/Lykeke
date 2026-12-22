package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.amap.IAmapBridge;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 导航状态订阅器单测。
 *
 * <p>用假的高德总线与假时钟，把广播与真实时间都挡在外面：
 * 验证「首个引导信息 = 导航开始」「后续 = 更新」「空引导 = 结束」
 * 「超时 = 结束」四条事件边，以及 attach/detach 的幂等与解绑。
 */
public class NavBridgeSubscriberTest {

    private FakeBridge bridge;
    private FakeClock clock;
    private RecordingCallback callback;
    private NavBridgeSubscriber subscriber;

    @Before
    public void setUp() {
        bridge = new FakeBridge();
        clock = new FakeClock();
        callback = new RecordingCallback();
        subscriber = new NavBridgeSubscriber(bridge, clock, 1000L);
        subscriber.setCallback(callback);
    }

    @Test
    public void firstGuideUpdateStartsNavigation() {
        subscriber.attach();

        bridge.fireGuide("人民路", "南京西路", 4, 800, 120);

        assertEquals(1, callback.started);
        assertEquals(0, callback.updated);
        assertTrue(subscriber.isNavigating());
        assertEquals("南京西路", callback.lastState.nextRoad);
        assertEquals(800, callback.lastState.remainDist);
    }

    @Test
    public void subsequentGuideUpdatesAreUpdates() {
        subscriber.attach();
        bridge.fireGuide("人民路", "南京西路", 4, 800, 120);

        clock.now = 2000L;
        bridge.fireGuide("人民路", "南京西路", 4, 500, 90);

        assertEquals(1, callback.started);
        assertEquals(1, callback.updated);
        assertEquals(500, callback.lastState.remainDist);
    }

    @Test
    public void emptyGuideInfoStopsNavigation() {
        subscriber.attach();
        bridge.fireGuide("人民路", "南京西路", 4, 800, 120);

        bridge.fireGuide("", "", 0, 0, 0);

        assertEquals(1, callback.stopped);
        assertFalse(subscriber.isNavigating());
        assertFalse(subscriber.currentState().navigating);
    }

    @Test
    public void idleGuideBeforeAnyNavigationDoesNotStop() {
        subscriber.attach();

        bridge.fireGuide("", "", 0, 0, 0);

        assertEquals(0, callback.stopped);
        assertFalse(subscriber.isNavigating());
    }

    @Test
    public void staleTimeoutStopsNavigation() {
        subscriber.attach();
        clock.now = 1000L;
        bridge.fireGuide("人民路", "南京西路", 4, 800, 120);

        assertFalse("未到超时不应结束", subscriber.tick(1500L));
        assertTrue("超过超时窗口应结束", subscriber.tick(2100L));
        assertEquals(1, callback.stopped);
        assertFalse(subscriber.isNavigating());
    }

    @Test
    public void tickWhenIdleIsNoOp() {
        subscriber.attach();

        assertFalse(subscriber.tick(99999L));
        assertEquals(0, callback.stopped);
    }

    @Test
    public void detachStopsReceivingUpdates() {
        subscriber.attach();
        subscriber.detach();

        bridge.fireGuide("人民路", "南京西路", 4, 800, 120);

        assertEquals(0, callback.started);
        assertEquals(0, bridge.listenerCount());
        assertEquals(1, bridge.registeredCount);
    }

    @Test
    public void attachIsIdempotent() {
        subscriber.attach();
        subscriber.attach();

        assertEquals(1, bridge.registeredCount);
    }

    @Test
    public void isNavigatingPredicateBoundaries() {
        assertFalse(NavBridgeSubscriber.isNavigating("", 0, 0));
        assertFalse(NavBridgeSubscriber.isNavigating(null, 0, 0));
        assertTrue(NavBridgeSubscriber.isNavigating("", 0, 50));
        assertTrue(NavBridgeSubscriber.isNavigating("", 4, 0));
        assertTrue(NavBridgeSubscriber.isNavigating("南京西路", 0, 0));
    }

    /** 假高德总线：只保存监听器并允许测试主动触发广播。 */
    private static final class FakeBridge implements IAmapBridge {
        private final List<GuideListener> listeners = new ArrayList<GuideListener>();
        int registeredCount;

        void fireGuide(String cur, String next, int icon, int dist, int time) {
            for (GuideListener l : new ArrayList<GuideListener>(listeners)) {
                l.onGuideUpdate(cur, next, icon, dist, time);
            }
        }

        int listenerCount() {
            return listeners.size();
        }

        @Override
        public void startListening() {
        }

        @Override
        public void stopListening() {
        }

        @Override
        public void registerGuideListener(GuideListener listener) {
            if (listener != null && !listeners.contains(listener)) {
                listeners.add(listener);
                registeredCount++;
            }
        }

        @Override
        public void unregisterGuideListener(GuideListener listener) {
            listeners.remove(listener);
        }

        /** 导航订阅器不关心路况色带：空实现，仅为满足 IAmapBridge 契约。 */
        @Override
        public void registerTmcListener(TmcListener listener) {
        }

        @Override
        public void unregisterTmcListener(TmcListener listener) {
        }
    }

    private static final class FakeClock implements NavBridgeSubscriber.Clock {
        long now;

        @Override
        public long nowMs() {
            return now;
        }
    }

    /** 记录回调次数与最近一次状态；替代 Mockito，避免额外依赖。 */
    private static final class RecordingCallback implements NavBridgeSubscriber.Callback {
        int started;
        int updated;
        int stopped;
        NavBridgeSubscriber.NavState lastState;

        @Override
        public void onNavStarted(NavBridgeSubscriber.NavState state) {
            started++;
            lastState = state;
        }

        @Override
        public void onNavUpdated(NavBridgeSubscriber.NavState state) {
            updated++;
            lastState = state;
        }

        @Override
        public void onNavStopped() {
            stopped++;
        }
    }
}
