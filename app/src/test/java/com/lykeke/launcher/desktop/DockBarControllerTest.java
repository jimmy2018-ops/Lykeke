package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 * Dock 系统栏沉浸式控制器单测。
 *
 * <p>覆盖：能力门放行 / 拦截、窗口实现返回失败时的状态一致性、
 * clearImmersive 的幂等性、Activity 为 null 与依赖缺失时不崩。
 * 全部用假 {@link DockBarController.WindowApplier}，不碰真实窗口。
 *
 * <p>Activity 在本控制器里只是往下传的句柄，不会被解引用，因此这里用
 * 桩化 android.jar 造一个空实例即可（单测开了 returnDefaultValues）。
 */
public class DockBarControllerTest {

    /** 记录调用次数并可按需返回失败的假窗口实现。 */
    private static final class FakeApplier implements DockBarController.WindowApplier {
        boolean hideResult = true;
        int hideCount;
        int showCount;

        @Override
        public boolean hideSystemBars(Activity activity) {
            hideCount++;
            return hideResult;
        }

        @Override
        public void showSystemBars(Activity activity) {
            showCount++;
        }
    }

    /** API 19 起沉浸式属 FEATURE_BASE，恒可用。 */
    private static ICapabilityGate baseAvailable() {
        return CapabilityGate.forTest(19);
    }

    private static Activity activity() {
        return new Activity();
    }

    @Test
    public void applyMarksAppliedWhenWindowAccepts() {
        FakeApplier applier = new FakeApplier();
        DockBarController controller = new DockBarController(baseAvailable(), applier);

        assertFalse(controller.isApplied());
        controller.applyImmersive(activity());

        assertTrue(controller.isApplied());
        assertEquals(1, applier.hideCount);
    }

    @Test
    public void applyKeepsClearStateWhenWindowRejects() {
        FakeApplier applier = new FakeApplier();
        applier.hideResult = false;
        DockBarController controller = new DockBarController(baseAvailable(), applier);

        controller.applyImmersive(activity());

        assertFalse(controller.isApplied());
    }

    @Test
    public void clearResetsStateAndIsIdempotent() {
        FakeApplier applier = new FakeApplier();
        DockBarController controller = new DockBarController(baseAvailable(), applier);

        controller.applyImmersive(activity());
        controller.clearImmersive(activity());
        assertFalse(controller.isApplied());

        controller.clearImmersive(activity());
        assertFalse(controller.isApplied());
        assertEquals(2, applier.showCount);
    }

    @Test
    public void nullActivityIsIgnoredOnBothPaths() {
        FakeApplier applier = new FakeApplier();
        DockBarController controller = new DockBarController(baseAvailable(), applier);

        controller.applyImmersive(null);
        controller.clearImmersive(null);

        assertFalse(controller.isApplied());
        assertEquals(0, applier.hideCount);
        assertEquals(0, applier.showCount);
    }

    @Test
    public void missingGateBlocksImmersive() {
        FakeApplier applier = new FakeApplier();
        DockBarController controller = new DockBarController(null, applier);

        controller.applyImmersive(activity());

        assertFalse(controller.isApplied());
        assertEquals(0, applier.hideCount);
    }

    @Test
    public void missingApplierDoesNotCrash() {
        DockBarController controller = new DockBarController(baseAvailable(), null);

        controller.applyImmersive(activity());
        controller.clearImmersive(activity());

        assertFalse(controller.isApplied());
    }
}
