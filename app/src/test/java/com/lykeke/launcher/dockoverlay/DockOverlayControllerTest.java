package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>用假窗口 + 假定时器跑完整条生命周期</b>：开关 → 退到后台 → 挂窗 →
 * 点开一行 → 无操作 5 秒收回 → 桌面回前台 → 摘窗。控制器零
 * {@code android.view} / {@code android.content} / {@code android.app} import，
 * 所以这一段不必上真机，也不必等真的 5 秒。
 *
 * <p>重点守四条最容易被改坏的行为：
 * ① 收起态不挂倒计时；② 倒计时到点只收起、不摘窗；
 * ③ 展开态里有人操作要重新起算，且<b>不会并存两个</b>倒计时；
 * ④ 摘窗之后到点的那一次回调不能把已经扔掉的窗口再操作一遍。
 */
public class DockOverlayControllerTest {

    /** 假窗口：记录被调用了几次、加了没加。 */
    private static final class FakeWindow implements DockOverlayController.DockWindow {
        int attachCount;
        int detachCount;
        int renderCount;
        boolean lastExpanded;
        boolean attached;
        boolean attachFails;

        @Override
        public boolean attach() {
            attachCount++;
            if (attachFails) {
                return false;
            }
            attached = true;
            return true;
        }

        @Override
        public void detach() {
            detachCount++;
            attached = false;
        }

        @Override
        public void render(boolean expanded) {
            renderCount++;
            lastExpanded = expanded;
        }
    }

    /** 假定时器：只记住「该在多久之后跑哪个任务」，单测手动喊 {@link #fire()}。 */
    private static final class FakeScheduler implements DockOverlayController.Scheduler {
        long delayMs = -1L;
        Runnable pending;
        int postCount;
        int cancelCount;

        @Override
        public void postDelayed(long delayMs, Runnable task) {
            this.delayMs = delayMs;
            this.pending = task;
            postCount++;
        }

        @Override
        public void cancel() {
            cancelCount++;
            pending = null;
        }

        /** 让挂着的任务真的跑一次（模拟 5 秒到点）。 */
        void fire() {
            Runnable task = pending;
            pending = null;
            if (task != null) {
                task.run();
            }
        }

        boolean pending() {
            return pending != null;
        }
    }

    private FakeWindow window;
    private FakeScheduler scheduler;
    private DockOverlayController controller;

    @Before
    public void setUp() {
        window = new FakeWindow();
        scheduler = new FakeScheduler();
        controller = new DockOverlayController(window, scheduler,
                DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS);
    }

    // ---------------- 基本生命周期 ----------------

    @Test
    public void hidingDoesNotAttachAWindow() {
        assertFalse("默认关：一个窗口都不该挂", window.attached);
        assertEquals(0, window.attachCount);
        assertEquals(0, window.detachCount);
    }

    @Test
    public void leavingForegroundAttachesCollapsedStrip() {
        controller.setEnabled(true);

        assertTrue("开了就该挂一条细横条", window.attached);
        assertEquals(1, window.attachCount);
        assertTrue(controller.isShowing());
        assertFalse("收起态", controller.isExpanded());
        assertFalse("展开态 lastExpanded", window.lastExpanded);
        assertFalse("收起态不该挂着自动收回倒计时", scheduler.pending());
    }

    @Test
    public void expandingSchedulesTheAutoCollapse() {
        controller.setEnabled(true);

        assertTrue(controller.handleTap());

        assertTrue(controller.isExpanded());
        assertTrue(window.lastExpanded);
        assertTrue("展开后必须挂上倒计时", scheduler.pending());
        assertEquals("倒计时用的是控制器拿到的时长",
                DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS, scheduler.delayMs);
    }

    @Test
    public void autoCollapseCollapsesButKeepsWindow() {
        controller.setEnabled(true);
        controller.handleTap();

        assertTrue(controller.onAutoCollapse());

        assertFalse("到点只收起", controller.isExpanded());
        assertTrue("窗口还在，留的是细横条", controller.isShowing());
        assertTrue(window.attached);
        assertEquals("不能因为收回就把窗口摘了", 0, window.detachCount);
        assertFalse(window.lastExpanded);
    }

    @Test
    public void returningForegroundDetachesTheWindow() {
        controller.setEnabled(true);
        controller.handleTap();

        assertTrue(controller.setSelfForeground(true));

        assertFalse(controller.isShowing());
        assertFalse("桌面回前台必须摘窗", window.attached);
        assertEquals(1, window.detachCount);
        assertFalse("摘窗就要停表", scheduler.pending());
    }

    @Test
    public void comingBackFromForegroundRemountsACollapsedStrip() {
        controller.setEnabled(true);
        controller.handleTap();
        controller.setSelfForeground(true);

        assertTrue(controller.setSelfForeground(false));

        assertTrue(window.attached);
        assertEquals("重挂一次窗口", 2, window.attachCount);
        assertFalse("重挂时必须先是收起态", controller.isExpanded());
    }

    @Test
    public void disablingDetachesAndStopsTimer() {
        controller.setEnabled(true);
        controller.handleTap();

        assertTrue(controller.setEnabled(false));

        assertFalse(controller.isShowing());
        assertFalse(window.attached);
        assertEquals(1, window.detachCount);
        assertFalse(scheduler.pending());
    }

    // ---------------- 倒计时细节 ----------------

    /** 展开态里再操作一次：重新起算，且旧的那一个要被撤掉（不能并存两个）。 */
    @Test
    public void interactionReschedulesWithoutStackingTimers() {
        controller.setEnabled(true);
        controller.handleTap();
        int postsAfterExpand = scheduler.postCount;

        controller.onInteraction();

        assertEquals("重新起算 = 再 post 一次", postsAfterExpand + 1, scheduler.postCount);
        assertTrue("撤掉旧的才算真的重新起算", scheduler.cancelCount >= 1);
        assertTrue(scheduler.pending());
    }

    /** 收起态里的「操作」不该凭空起一个倒计时。 */
    @Test
    public void interactionWhileCollapsedDoesNothing() {
        controller.setEnabled(true);

        controller.onInteraction();

        assertFalse(scheduler.pending());
        assertEquals(0, scheduler.postCount);
    }

    /** 到点之后状态没变化时不该被当成「真的收起了」——已收起时再收到点返回 false。 */
    @Test
    public void autoCollapseIsIdempotent() {
        controller.setEnabled(true);

        assertFalse(controller.onAutoCollapse());
    }

    /** 摘窗之后再收到点：窗口已经扔掉，绝不能再画一次。 */
    @Test
    public void lateTimerAfterDetachDoesNotTouchTheWindow() {
        controller.setEnabled(true);
        controller.handleTap();
        Runnable stale = scheduler.pending;
        controller.setSelfForeground(true);
        int rendersBefore = window.renderCount;

        assertTrue("任务已经被撤掉，但万一它还是跑到了，这一句也得是安全的", stale != null);
        stale.run();

        assertEquals("不能在摘窗之后再渲染", rendersBefore, window.renderCount);
        assertFalse(controller.isExpanded());
    }

    /** 窗口挂不上（没授权）：状态照常迁移，不崩、不留假的 attached。 */
    @Test
    public void attachFailureLeavesNothingAttached() {
        FakeWindow failing = new FakeWindow();
        failing.attachFails = true;
        DockOverlayController broken = new DockOverlayController(failing, scheduler,
                DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS);

        broken.setEnabled(true);

        assertFalse(broken.isAttached());
        assertFalse(broken.isExpanded());
        assertTrue("状态机仍然认为该显示", broken.isShowing());
    }

    /** 没有窗口 / 没有定时器：一切都要能跑，不许 NPE。 */
    @Test
    public void missingCollaboratorsNeverCrash() {
        DockOverlayController bare = new DockOverlayController(null, null,
                DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS);

        bare.setEnabled(true);
        bare.handleTap();
        bare.onInteraction();
        bare.onAutoCollapse();
        bare.setSelfForeground(true);
        bare.release();

        assertFalse(bare.isAttached());
        assertFalse(bare.isShowing());
    }

    @Test
    public void releaseDetachesAndStopsEverything() {
        controller.setEnabled(true);
        controller.handleTap();

        controller.release();

        assertFalse(controller.isAttached());
        assertFalse(window.attached);
        assertEquals(1, window.detachCount);
        assertFalse("销毁后不许留着还活着的倒计时", scheduler.pending());
    }

    @Test
    public void releaseIsIdempotent() {
        controller.setEnabled(true);

        controller.release();
        controller.release();

        assertEquals("摘一次就够，重复销毁不该再调", 1, window.detachCount);
    }

    @Test
    public void setEnabledReportsWhetherAnythingChanged() {
        assertTrue(controller.setEnabled(true));
        assertFalse("同值重复设置不报变化", controller.setEnabled(true));
        assertTrue(controller.setEnabled(false));
    }
}
