package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.camera360.AvmEntryResolver;
import com.lykeke.launcher.camera360.AvmTestContext;
import com.lykeke.launcher.camera360.Camera360Controller;
import com.lykeke.launcher.camera360.FakeAvmEnv;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * 360 环视联动控制器单元测试。
 * 验证 R 挡自动拉起、防抖调度与切出 R 挡恢复桌面逻辑。
 *
 * 真判据必然判「打不开」。改之前能过是因为执行侧无条件 {@code return true} 并把
 * {@code isCameraOpen} 置真——那条路正是本轮要拆掉的假成功。现在每个需要「真能开」的
 * 用例先在 {@link #setUp()} 里装一份假环境（{@link FakeAvmEnv}），
 * 「装不了」的用例则显式断言<b>不会</b>假装开了。
 */
public class Camera360ControllerTest {

    private static class TestScheduler implements Camera360Controller.DebounceScheduler {
        Runnable pending;
        long delay;

        @Override
        public void postDelayed(Runnable r, long delayMs) {
            this.pending = r;
            this.delay = delayMs;
        }

        @Override
        public void cancel(Runnable r) {
            if (this.pending == r) {
                this.pending = null;
            }
        }

        void trigger() {
            if (pending != null) {
                Runnable r = pending;
                pending = null;
                r.run();
            }
        }
    }

    private TestScheduler scheduler;
    private StorageRepository storage;
    private Camera360Controller controller;

    @Before
    public void setUp() {
        // 本机「有环视」：只声明了协议接收方，候选包一个都没装（与真车机最常见的形态一致）
        new FakeAvmEnv().withExternalReceiver("com.somevendor.roundview").install();
        scheduler = new TestScheduler();
        storage = new StorageRepository(new InMemorySharedPreferences());
        controller = new Camera360Controller(new AvmTestContext(), storage, scheduler);
        controller.setDebounceMs(300L);
    }

    @After
    public void tearDown() {
        AvmEntryResolver.resetForTest();
    }

    @Test
    public void testShiftToReverseWithDebounceLaunchesCamera() {
        assertFalse(controller.isCameraOpen());
        assertEquals(Camera360Controller.GEAR_P, controller.getCurrentGear());

        controller.onGearChanged(Camera360Controller.GEAR_R);

        // 防抖时间内尚未生效
        assertEquals(Camera360Controller.GEAR_P, controller.getCurrentGear());
        assertFalse(controller.isCameraOpen());

        // 防抖触发
        scheduler.trigger();

        assertEquals(Camera360Controller.GEAR_R, controller.getCurrentGear());
        assertTrue(controller.isCameraOpen());
    }

    @Test
    public void testTransientGearChangePreventsCameraFlutter() {
        // 快速拨档：P -> R -> D，停留时间不足 300ms
        controller.onGearChanged(Camera360Controller.GEAR_R);
        controller.onGearChanged(Camera360Controller.GEAR_D);

        // 防抖触发后，最终档位应稳定为 D，中途 R 挡被取消，360 影像从未打开
        scheduler.trigger();

        assertEquals(Camera360Controller.GEAR_D, controller.getCurrentGear());
        assertFalse(controller.isCameraOpen());
    }

    @Test
    public void testShiftOutOfReverseRestoresDesktop() {
        // 挂入 R 挡并稳定触发
        controller.onGearChanged(Camera360Controller.GEAR_R);
        scheduler.trigger();
        assertTrue(controller.isCameraOpen());

        // 挂出 R 挡至 D 挡
        controller.onGearChanged(Camera360Controller.GEAR_D);
        scheduler.trigger();

        assertEquals(Camera360Controller.GEAR_D, controller.getCurrentGear());
        assertFalse(controller.isCameraOpen());
    }

    @Test
    public void testAutoTriggerDisabledDoesNotLaunch() {
        controller.setAutoTriggerEnabled(false);
        assertFalse(controller.isAutoTriggerEnabled());

        controller.onGearChanged(Camera360Controller.GEAR_R);
        scheduler.trigger();

        assertEquals(Camera360Controller.GEAR_R, controller.getCurrentGear());
        assertFalse(controller.isCameraOpen());
    }


    @Test
    public void nothingAvailableMeansTheGearStillTracksButTheCameraNeverClaimsOpen() {
        // 换成一台「什么都没有」的机器（模拟器 / 没装环视的车机就是这个形态）
        AvmEntryResolver.resetForTest();
        new FakeAvmEnv().install();

        controller.onGearChanged(Camera360Controller.GEAR_R);
        scheduler.trigger();

        assertEquals("档位状态照常推进", Camera360Controller.GEAR_R,
                controller.getCurrentGear());
        assertFalse("一条路都不通时，不许把「已打开」标成 true", controller.isCameraOpen());
    }
}
