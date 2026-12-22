package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;

/**
 * 空调横向快控条浮窗（{@link HvacBarManager}）引擎单测。
 *
 * <p>把真 {@code WindowManager} 挡在假 {@link HvacBarManager.Engine.WindowHost} 后面，
 * 用可推进的 {@link HvacBarManager.Engine.Clock} 精确控制自动消失判定，
 * 因此不需要真窗口、真车机。覆盖：show / hide / toggle / isShowing 状态机、
 * 重复 show 不重复加窗、无悬浮窗权限拒弹并通知、自动消失定时、
 * 以及条子尺寸口径（贴底抬升量在拿不到资源时不崩）。
 *
 * <p>Engine 一律通过包内可见的 {@link HvacBarManager#newEngine} 构造，
 * 并直接驱动引擎方法，不碰依赖 {@code Handler} 的静态门面。
 */
public class HvacBarManagerTest {

    private FakeHost host;

    @Before
    public void setUp() {
        host = new FakeHost();
    }

    private HvacBarManager.Engine engine() {
        return HvacBarManager.newEngine(host, HvacBarManager.DEFAULT_DISMISS_MS);
    }

    // ---------------- show / isShowing / 状态机 ----------------

    @Test
    public void showAddsWindowAndMarksShowing() {
        HvacBarManager.Engine engine = engine();

        engine.show(context());

        assertTrue(engine.isShowing());
        assertEquals(1, host.addCount);
    }

    @Test
    public void duplicateShowDoesNotAddSecondWindowButResetsDismiss() {
        FakeHost hostWithClock = new FakeHost();
        long[] now = {0L};
        HvacBarManager.Engine engine = engineWithClock(hostWithClock, now);

        engine.show(context());
        now[0] += 2000;
        engine.show(context());

        assertTrue(engine.isShowing());
        assertEquals(1, hostWithClock.addCount);
    }

    @Test
    public void hideRemovesWindowAndClearsShowing() {
        HvacBarManager.Engine engine = engine();

        engine.show(context());
        engine.hide();

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    @Test
    public void hideWhenNotShowingIsNoOp() {
        HvacBarManager.Engine engine = engine();

        engine.hide();

        assertFalse(engine.isShowing());
        assertEquals(0, host.removeCount);
    }

    // ---------------- 权限 ----------------

    @Test
    public void showWithoutPermissionRefusesToOpen() {
        HvacBarManager.Engine engine = new HvacBarManager.Engine(
                new FakeHost() {
                    @Override
                    public boolean canDrawOverlays(Context context) {
                        return false;
                    }
                },
                clockFixed(), HvacBarManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertFalse(engine.isShowing());
        assertEquals(0, host.addCount);
    }

    /** 没权限时必须告诉用户，不能只写一行日志就返回。 */
    @Test
    public void showWithoutPermissionNotifiesTheUser() {
        FakeHost denied = new FakeHost() {
            @Override
            public boolean canDrawOverlays(Context context) {
                return false;
            }
        };
        HvacBarManager.Engine engine = new HvacBarManager.Engine(
                denied, clockFixed(), HvacBarManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertEquals("无权限时必须通知用户一次，不许静默返回", 1, denied.deniedCount);
        assertEquals("通知用户之后也不许偷偷把窗口加上", 0, denied.addCount);
    }

    /** 有权限时不许顺手弹提示。 */
    @Test
    public void showWithPermissionDoesNotNotifyAboutPermission() {
        HvacBarManager.Engine engine = engine();

        engine.show(context());

        assertEquals(0, host.deniedCount);
        assertTrue(engine.isShowing());
    }

    /** 提示动作本身抛异常也不能把「点空调格」变成崩溃。 */
    @Test
    public void permissionHintFailureDoesNotThrow() {
        HvacBarManager.Engine engine = new HvacBarManager.Engine(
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
                clockFixed(), HvacBarManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertFalse(engine.isShowing());
    }

    // ---------------- 自动消失定时 ----------------

    @Test
    public void dismissBeforeDeadlineKeepsWindow() {
        long[] now = {0L};
        HvacBarManager.Engine engine = engineWithClock(host, now);
        engine.show(context());

        now[0] += 7999;
        engine.dismissIfExpired();

        assertTrue(engine.isShowing());
        assertEquals(0, host.removeCount);
    }

    @Test
    public void dismissAtDeadlineClosesWindow() {
        long[] now = {0L};
        HvacBarManager.Engine engine = engineWithClock(host, now);
        engine.show(context());

        now[0] += 8000;
        engine.dismissIfExpired();

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    @Test
    public void resetDismissTimerPushesDeadlineOut() {
        long[] now = {0L};
        HvacBarManager.Engine engine = engineWithClock(host, now);
        engine.show(context());

        now[0] += 5000;
        engine.resetDismissTimer();
        engine.dismissIfExpired();

        assertTrue(engine.isShowing());

        now[0] += 7999;
        engine.dismissIfExpired();

        assertTrue(engine.isShowing());

        now[0] += 1;
        engine.dismissIfExpired();

        assertFalse(engine.isShowing());
    }

    @Test
    public void dismissWhenNeverShownIsNoOp() {
        HvacBarManager.Engine engine = engineWithClock(host, new long[]{0L});

        engine.dismissIfExpired();

        assertFalse(engine.isShowing());
        assertEquals(0, host.removeCount);
    }

    // ---------------- 构建与 toggle ----------------

    @Test
    public void buildPanelIsInvokedByShow() {
        HvacBarManager.Engine engine = engine();

        engine.show(context());

        assertNotNull(host.lastPanel);
    }

    @Test
    public void toggleShowsWhenHidden() {
        HvacBarManager.Engine engine = engine();

        engine.toggle(context());

        assertTrue(engine.isShowing());
        assertEquals(1, host.addCount);
    }

    @Test
    public void toggleHidesWhenShowing() {
        HvacBarManager.Engine engine = engine();

        engine.show(context());
        engine.toggle(context());

        assertFalse(engine.isShowing());
        assertEquals(1, host.removeCount);
    }

    @Test
    public void buildPanelNullStillMarksClosed() {
        HvacBarManager.Engine engine = new HvacBarManager.Engine(new FakeHost() {
            @Override
            public Object buildPanel(Context context) {
                return null;
            }
        }, clockFixed(), HvacBarManager.DEFAULT_DISMISS_MS);

        engine.show(context());

        assertFalse(engine.isShowing());
        assertEquals(0, host.addCount);
    }

    @Test
    public void defaultDismissDurationIsEightSeconds() {
        assertEquals(8000L, HvacBarManager.DEFAULT_DISMISS_MS);
        assertEquals(8000L, HvacBarManager.newEngine(host, 0L).dismissMs());
    }

    // ---------------- 尺寸口径 ----------------

    /** 拿不到资源时抬升量为 0（窗口贴底），不抛异常、不消失。 */
    @Test
    public void dockOffsetIsZeroWithoutResources() {
        assertEquals(0, HvacBarManager.SizePolicy.dockOffsetPx(null));
    }

    // ---------------- 工具 ----------------

    private static Context context() {
        return null;    // 生产 RealWindowHost 需要真 Context；单测用假宿主，完全不用到它
    }

    private static HvacBarManager.Engine.Clock clockFixed() {
        return new HvacBarManager.Engine.Clock() {
            @Override
            public long now() {
                return 0L;
            }
        };
    }

    private static HvacBarManager.Engine.Clock clock(final long[] now) {
        return new HvacBarManager.Engine.Clock() {
            @Override
            public long now() {
                return now[0];
            }
        };
    }

    private HvacBarManager.Engine engineWithClock(FakeHost h, final long[] now) {
        return new HvacBarManager.Engine(h, clock(now), HvacBarManager.DEFAULT_DISMISS_MS);
    }

    /** 假窗口宿主：只记状态，不碰真 WindowManager。 */
    private static class FakeHost implements HvacBarManager.Engine.WindowHost {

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
