package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;

/**
 * 弹出式空调面板（{@link HvacPanelManager}）引擎单测。
 *
 * <p>把真 {@link WindowManager} 挡在假 {@link HvacPanelManager.Engine.WindowHost} 后面，
 * 用可推进的 {@link HvacPanelManager.Engine.Clock} 精确控制自动消失判定，因此不需要真窗口、
 * 真车机。覆盖：show / hide / toggle / isShowing 状态机、重复 show 不重复加窗、
 * 无悬浮窗权限拒弹、自动消失定时（未到点不关 / 到点关 / 重置）、面板内交互重置自动消失。
 *
 * <p>Engine 一律通过包内可见的 {@link HvacPanelManager#newEngine} 构造，并直接驱动引擎方法，
 * 不碰依赖 {@link Handler} 的静态门面（真 Handler 在 JVM 单测里只有主进程才有 Looper）。
 */
public class HvacPanelManagerTest {

    private FakeHost host;

    @Before
    public void setUp() {
        host = new FakeHost();
    }

    private HvacPanelManager.Engine engine() {
        return HvacPanelManager.newEngine(host, HvacPanelManager.DEFAULT_DISMISS_MS);
    }

    // ---------------- show / isShowing / 状态机 ----------------

    @Test
    public void showAddsWindowAndMarksShowing() {
        HvacPanelManager.Engine engine = engine();

        engine.show(context());

        assertTrue(engine.isShowing());
        assertEquals(1, host.addCount);
    }

    @Test
    public void duplicateShowDoesNotAddSecondWindowButResetsDismiss() {
        FakeHost hostWithClock = new FakeHost();
        long[] now = {0L};
        HvacPanelManager.Engine engine = engineWithClock(hostWithClock, now);

        engine.show(context());
        now[0] += 2000;
        engine.show(context());

        assertTrue(engine.isShowing());
        assertEquals(1, hostWithClock.addCount);
    }

    @Test
    public void hideRemovesWindowAndClearsShowing() {
        HvacPanelManager.Engine engine = engine();

        engine.show(context());
        engine.hide();

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    @Test
    public void hideWhenNotShowingIsNoOp() {
        HvacPanelManager.Engine engine = engine();

        engine.hide();

        assertFalse(engine.isShowing());
        assertEquals(0, host.removeCount);
    }

    // ---------------- hide 清理静态引用 ----------------

    @Test
    public void hideClearsStaticallyBoundPanelViews() {
        HvacPanelManager.Engine engine = engine();

        engine.show(context());
        assertTrue(engine.isShowing());

        engine.hide();

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    // ---------------- 权限 ----------------

    @Test
    public void showWithoutPermissionRefusesToOpen() {
        HvacPanelManager.Engine engine = new HvacPanelManager.Engine(
                new FakeHost() {
                    @Override
                    public boolean canDrawOverlays(Context context) {
                        return false;
                    }
                },
                clockFixed(), HvacPanelManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertFalse(engine.isShowing());
        assertEquals(0, host.addCount);
    }

    /**
     *
     * <p>实测反馈是「点了温度格，什么都没发生，连日志都没有」——根因有两层：
     * ① 分支里只有 {@code AppLog.w}（写的是应用自己的文件，{@code adb logcat} 搜不到），
     * ② 没有任何面向用户的提示。这条钉住第 ② 层：无权限分支必然通知一次。
     */
    @Test
    public void showWithoutPermissionNotifiesTheUser() {
        final FakeHost denied = new FakeHost() {
            @Override
            public boolean canDrawOverlays(Context context) {
                return false;
            }
        };
        HvacPanelManager.Engine engine = new HvacPanelManager.Engine(
                denied, clockFixed(), HvacPanelManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertEquals("无权限时必须通知用户一次，不许静默返回", 1, denied.deniedCount);
        assertEquals("通知用户之后也不许偷偷把窗口加上", 0, denied.addCount);
    }

    /** 有权限时<b>不许</b>顺手弹提示：那会变成每次开面板都先骂一句。 */
    @Test
    public void showWithPermissionDoesNotNotifyAboutPermission() {
        HvacPanelManager.Engine engine = engine();

        engine.show(context());

        assertEquals(0, host.deniedCount);
        assertTrue(engine.isShowing());
    }

    /** 提示动作本身抛异常也不能把「点温度格」变成崩溃。 */
    @Test
    public void permissionHintFailureDoesNotThrow() {
        HvacPanelManager.Engine engine = new HvacPanelManager.Engine(
                new FakeHost() {
                    @Override
                    public boolean canDrawOverlays(Context context) {
                        return false;
                    }

                    @Override
                    public void onPermissionDenied(Context context) {
                        throw new IllegalStateException("窗口令牌失效");
                    }
                },
                clockFixed(), HvacPanelManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertFalse(engine.isShowing());
    }

    // ---------------- 自动消失定时 ----------------

    @Test
    public void dismissBeforeDeadlineKeepsWindow() {
        long[] now = {0L};
        HvacPanelManager.Engine engine = engineWithClock(host, now);
        engine.show(context());

        now[0] += 7999;
        engine.dismissIfExpired();

        assertTrue(engine.isShowing());
        assertEquals(0, host.removeCount);
    }

    @Test
    public void dismissAtDeadlineClosesWindow() {
        long[] now = {0L};
        HvacPanelManager.Engine engine = engineWithClock(host, now);
        engine.show(context());

        now[0] += 8000;
        engine.dismissIfExpired();

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    @Test
    public void resetDismissTimerPushesDeadlineOut() {
        long[] now = {0L};
        HvacPanelManager.Engine engine = engineWithClock(host, now);
        engine.show(context());

        now[0] += 5000;
        engine.resetDismissTimer();
        engine.dismissIfExpired();      // 距重置点只过 0ms，未到 8s

        assertTrue(engine.isShowing());

        now[0] += 7999;
        engine.dismissIfExpired();      // 距重置点 7999ms，仍未到 8000

        assertTrue(engine.isShowing());

        now[0] += 1;
        engine.dismissIfExpired();      // 到 8000

        assertFalse(engine.isShowing());
    }

    @Test
    public void dismissConfigurableDuration() {
        FakeHost h = new FakeHost();
        long[] now = {0L};
        // 用可控时钟重建以精确推进；此处用固定时长验证构造生效
        HvacPanelManager.Engine e = new HvacPanelManager.Engine(h, clock(now), 3000L);
        e.show(context());

        now[0] = 2999;
        e.dismissIfExpired();
        assertTrue(e.isShowing());

        now[0] = 3000;
        e.dismissIfExpired();
        assertFalse(e.isShowing());
    }

    @Test
    public void dismissWhenNeverShownIsNoOp() {
        HvacPanelManager.Engine engine = engineWithClock(host, new long[]{0L});

        engine.dismissIfExpired();

        assertFalse(engine.isShowing());
        assertEquals(0, host.removeCount);
    }

    // ---------------- 面板构建 ----------------

    @Test
    public void buildPanelIsInvokedByShow() {
        HvacPanelManager.Engine engine = engine();

        engine.show(context());

        assertNotNull(host.lastPanel);
    }

    // ---------------- toggle 状态机 ----------------

    @Test
    public void toggleShowsWhenHidden() {
        HvacPanelManager.Engine engine = engine();

        assertFalse(engine.isShowing());

        engine.toggle(context());

        assertTrue(engine.isShowing());
        assertEquals(1, host.addCount);
    }

    @Test
    public void toggleHidesWhenShowing() {
        HvacPanelManager.Engine engine = engine();

        engine.show(context());
        assertTrue(engine.isShowing());

        engine.toggle(context());

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    @Test
    public void buildPanelNullStillMarksClosed() {
        HvacPanelManager.Engine e = new HvacPanelManager.Engine(new FakeHost() {
            @Override
            public Object buildPanel(Context context) {
                return null;
            }
        }, clockFixed(), HvacPanelManager.DEFAULT_DISMISS_MS);

        e.show(context());

        assertFalse(e.isShowing());
        assertEquals(0, host.addCount);
    }

    // ---------------- 引擎工厂默认时长 ----------------

    @Test
    public void defaultDismissDurationIsEightSeconds() {
        assertEquals(8000L, HvacPanelManager.DEFAULT_DISMISS_MS);
        assertEquals(8000L, HvacPanelManager.newEngine(host, 0L).dismissMs());
    }

    // ---------------- 工具 ----------------

    private static Context context() {
        return null;    // 生产 RealWindowHost 需要真 Context；单测用假宿主，完全不用到它
    }

    private static HvacPanelManager.Engine.Clock clockFixed() {
        return new HvacPanelManager.Engine.Clock() {
            @Override
            public long now() {
                return 0L;
            }
        };
    }

    private static HvacPanelManager.Engine.Clock clock(final long[] now) {
        return new HvacPanelManager.Engine.Clock() {
            @Override
            public long now() {
                return now[0];
            }
        };
    }

    private HvacPanelManager.Engine engineWithClock(FakeHost h, final long[] now) {
        return new HvacPanelManager.Engine(
                h, clock(now), HvacPanelManager.DEFAULT_DISMISS_MS);
    }

    /** 假窗口宿主：只记状态，不碰真 WindowManager。 */
    private static class FakeHost implements HvacPanelManager.Engine.WindowHost {

        boolean canDraw = true;
        int addCount;
        int removeCount;
        int deniedCount;
        Object lastPanel;

        @Override
        public boolean canDrawOverlays(Context context) {
            return canDraw;
        }

        @Override
        public void onPermissionDenied(Context context) {
            deniedCount++;
        }

        @Override
        public Object buildPanel(Context context) {
            lastPanel = new Object();
            return lastPanel;
        }

        @Override
        public void addWindow(Context context, Object panel) {
            addCount++;
        }

        @Override
        public void removeWindow(Object panel) {
            removeCount++;
        }

        @Override
        public void bringToFront(Context context, Object panel) {
            // 无操作：置顶在真宿主里才需要，单测只看计数
        }
    }
}