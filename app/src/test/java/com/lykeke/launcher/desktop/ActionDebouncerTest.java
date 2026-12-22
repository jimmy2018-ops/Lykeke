package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 开放服务防抖单测（纯 JVM，不碰 Android）。
 *
 * <p>时间由测试传入，边界值 499 / 500 可以精确断言。窗口语义：半开区间
 * {@code [last, last + 500)} 内拒绝，正好落在 500 上放行。
 */
public class ActionDebouncerTest {

    private static final String A1 = OpenServiceReceiver.ACTION_SHOW_FLOATBALL;
    private static final String A4 = OpenServiceReceiver.ACTION_OPEN_DESKTOP;

    private static ActionDebouncer debouncer() {
        return new ActionDebouncer(OpenServiceReceiver.DEBOUNCE_MS);
    }

    /** T1：首次调用放行。 */
    @Test
    public void firstCallAllowed() {
        assertTrue(debouncer().allow(A1, 0L));
    }

    /** T2：窗口内（499ms）重复调用被拒。 */
    @Test
    public void repeatInsideWindowDropped() {
        ActionDebouncer d = debouncer();
        assertTrue(d.allow(A1, 0L));
        assertFalse(d.allow(A1, 499L));
    }

    /** T3：正好 500ms 是窗口边界，放行。 */
    @Test
    public void repeatAtWindowBoundaryAllowed() {
        ActionDebouncer d = debouncer();
        assertTrue(d.allow(A1, 0L));
        assertTrue(d.allow(A1, 500L));
    }

    /** T4：按 action 独立计时，不同 action 不互相挡。 */
    @Test
    public void differentActionsIndependent() {
        ActionDebouncer d = debouncer();
        assertTrue(d.allow(A1, 0L));
        assertTrue(d.allow(A4, 1L));
        assertFalse(d.allow(A1, 2L));
        assertFalse(d.allow(A4, 3L));
    }

    /** T5：被拒请求不刷新计时——否则连续刷广播会把合法调用永久饿死。 */
    @Test
    public void rejectedCallDoesNotRefreshTimer() {
        ActionDebouncer d = debouncer();
        assertTrue(d.allow(A1, 0L));
        assertFalse(d.allow(A1, 400L));
        assertTrue(d.allow(A1, 600L));
    }

    /** T6：action 为 null 时拒绝，不抛异常、不记账。 */
    @Test
    public void nullActionRejected() {
        ActionDebouncer d = debouncer();
        assertFalse(d.allow(null, 0L));
        assertFalse(d.allow(null, 1000L));
        // 未记账：之后的正常 action 不受影响
        assertTrue(d.allow(A1, 1000L));
    }

    /** T7：时间回拨（NTP 校时）视为放行并重新起算，不永久卡死。 */
    @Test
    public void clockRollbackDoesNotDeadlock() {
        ActionDebouncer d = debouncer();
        assertTrue(d.allow(A1, 10_000L));
        assertTrue(d.allow(A1, 1_000L));
        assertFalse(d.allow(A1, 1_100L));
        assertTrue(d.allow(A1, 1_600L));
    }

    /** 多线程并发：每个 action 在窗口内至多放行一次，且不抛异常。 */
    @Test
    public void concurrentCallsAllowAtMostOncePerWindow() throws Exception {
        final ActionDebouncer d = debouncer();
        final int threads = 8;
        final int perThread = 200;
        final int[] allowed = new int[1];
        Thread[] pool = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            pool[i] = new Thread(new Runnable() {
                @Override
                public void run() {
                    for (int j = 0; j < perThread; j++) {
                        if (d.allow(A1, 0L)) {
                            synchronized (allowed) {
                                allowed[0]++;
                            }
                        }
                    }
                }
            });
        }
        for (Thread t : pool) {
            t.start();
        }
        for (Thread t : pool) {
            t.join();
        }
        assertEquals(1, allowed[0]);
    }

    /** 不同 action 并发：各放行一次，互不干扰。 */
    @Test
    public void concurrentDifferentActionsEachAllowedOnce() throws Exception {
        final ActionDebouncer d = debouncer();
        final int[] allowed = new int[1];
        Thread t1 = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int j = 0; j < 100; j++) {
                    if (d.allow(A1, 0L)) {
                        synchronized (allowed) {
                            allowed[0]++;
                        }
                    }
                }
            }
        });
        Thread t2 = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int j = 0; j < 100; j++) {
                    if (d.allow(A4, 0L)) {
                        synchronized (allowed) {
                            allowed[0]++;
                        }
                    }
                }
            }
        });
        t1.start();
        t2.start();
        t1.join();
        t2.join();
        assertEquals(2, allowed[0]);
    }
}
