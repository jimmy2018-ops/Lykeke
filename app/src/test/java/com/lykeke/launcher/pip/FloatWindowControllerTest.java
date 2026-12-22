package com.lykeke.launcher.pip;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 悬浮小窗控制器单测。
 *
 * <p>用假的 {@link FloatWindowController.WindowHost} 把 WindowManager / 屏幕 / 权限
 * 整个挡在外面，因此不需要真窗口、真车机。覆盖三条关键分档：
 * API 19~22 不查悬浮窗权限、API 23+ 无权限报错不崩、API 26+ 用应用覆盖层窗口类型；
 * 外加坐标夹取、落盘与恢复、显隐回调。
 *
 * <p>触摸拖动路径复用 {@link FloatWindowController#setPosition} 的同一套夹取与落盘逻辑
 * （拖动过程只更新坐标，松手才落盘），因此这里通过 setPosition 覆盖坐标语义；
 * MotionEvent 在 JVM 单测里造不出来，不做手势级断言。
 */
public class FloatWindowControllerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private FakeHost host;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        host = new FakeHost();
    }

    private FloatWindowController controllerAt(int sdkInt) {
        return new FloatWindowController(host, storage, CapabilityGate.forTest(sdkInt));
    }

    @Test
    public void api23WithoutPermissionReportsErrorAndDoesNotAddWindow() {
        host.canDrawOverlays = false;
        FloatWindowController controller = controllerAt(23);
        RecordingListener listener = new RecordingListener();

        controller.show(new View(null), listener);

        assertFalse(controller.isShowing());
        assertNull(host.addedContent);
        assertTrue(listener.error != null && listener.error.contains("权限"));
    }

    @Test
    public void api19SkipsPermissionCheckAndUsesSystemAlertWindow() {
        host.canDrawOverlays = false;
        FloatWindowController controller = controllerAt(19);
        RecordingListener listener = new RecordingListener();

        controller.show(new View(null), listener);

        assertTrue(controller.isShowing());
        assertTrue(listener.shown);
        assertFalse("API 19 应走 TYPE_SYSTEM_ALERT", host.applicationOverlay);
    }

    @Test
    public void api26UsesApplicationOverlayWhenPermissionGranted() {
        host.canDrawOverlays = true;
        FloatWindowController controller = controllerAt(26);

        controller.show(new View(null), new RecordingListener());

        assertTrue(controller.isShowing());
        assertTrue("API 26+ 应走 TYPE_APPLICATION_OVERLAY", host.applicationOverlay);
    }

    @Test
    public void duplicateShowDoesNotAddSecondWindow() {
        FloatWindowController controller = controllerAt(19);
        controller.show(new View(null), new RecordingListener());
        controller.show(new View(null), new RecordingListener());

        assertEquals(1, host.addCount);
    }

    @Test
    public void hideRemovesWindowAndNotifies() {
        FloatWindowController controller = controllerAt(19);
        RecordingListener listener = new RecordingListener();
        controller.show(new View(null), listener);

        controller.hide();

        assertFalse(controller.isShowing());
        assertTrue(listener.hidden);
        assertEquals(1, host.removeCount);
    }

    @Test
    public void hideWhenNotShowingIsNoOp() {
        FloatWindowController controller = controllerAt(19);
        RecordingListener listener = new RecordingListener();

        controller.hide();

        assertFalse(listener.hidden);
        assertEquals(0, host.removeCount);
    }

    @Test
    public void setPositionClampsToScreenAndPersists() {
        FloatWindowController controller = controllerAt(19);

        controller.setPosition(99999, 99999);

        assertArrayEquals(new int[]{host.screenW - host.cardW, host.screenH - host.cardH},
                controller.position());
        assertEquals(host.screenW - host.cardW, storage.getInt(FloatWindowController.KEY_X, -1));
        assertEquals(host.screenH - host.cardH, storage.getInt(FloatWindowController.KEY_Y, -1));
    }

    @Test
    public void setPositionRejectsNegativeAndNotifies() {
        FloatWindowController controller = controllerAt(19);
        RecordingListener listener = new RecordingListener();
        controller.show(new View(null), listener);

        controller.setPosition(-50, -80);

        assertArrayEquals(new int[]{0, 0}, controller.position());
        assertArrayEquals(new int[]{0, 0}, listener.lastPosition);
    }

    @Test
    public void restoresPersistedPositionOnStartup() {
        storage.putInt(FloatWindowController.KEY_X, 120);
        storage.putInt(FloatWindowController.KEY_Y, 240);

        FloatWindowController controller = controllerAt(19);

        assertArrayEquals(new int[]{120, 240}, controller.position());
    }

    @Test
    public void moveAfterShowPushesNewLayoutToHost() {
        FloatWindowController controller = controllerAt(19);
        controller.show(new View(null), new RecordingListener());

        controller.setPosition(300, 150);

        assertArrayEquals(new int[]{300, 150}, new int[]{host.lastX, host.lastY});
    }

    @Test
    public void missingGateRefusesToShow() {
        FloatWindowController controller = new FloatWindowController(host, storage, null);
        RecordingListener listener = new RecordingListener();

        controller.show(new View(null), listener);

        assertFalse(controller.isShowing());
        assertTrue(listener.error != null);
    }

    @Test
    public void nullContentReportsErrorInsteadOfCrashing() {
        FloatWindowController controller = controllerAt(19);
        RecordingListener listener = new RecordingListener();

        controller.show(null, listener);

        assertFalse(controller.isShowing());
        assertTrue(listener.error != null);
    }

    /** 记录回调的假监听器；替代 Mockito，避免额外依赖。 */
    private static final class RecordingListener implements IFloatWindowController.Listener {
        boolean shown;
        boolean hidden;
        String error;
        int[] lastPosition;

        @Override
        public void onShown() {
            shown = true;
        }

        @Override
        public void onHidden() {
            hidden = true;
        }

        @Override
        public void onPositionChanged(int x, int y) {
            lastPosition = new int[]{x, y};
        }

        @Override
        public void onError(String reason) {
            error = reason;
        }
    }

    /** 假窗口宿主：只记状态，不碰真 WindowManager。 */
    private static final class FakeHost implements FloatWindowController.WindowHost {
        boolean canDrawOverlays = true;
        int screenW = 1080;
        int screenH = 600;
        int cardW = 300;
        int cardH = 100;
        View addedContent;
        boolean applicationOverlay;
        int addCount;
        int removeCount;
        int lastX;
        int lastY;

        @Override
        public boolean canDrawOverlays() {
            return canDrawOverlays;
        }

        @Override
        public int screenWidth() {
            return screenW;
        }

        @Override
        public int screenHeight() {
            return screenH;
        }

        @Override
        public int cardWidth() {
            return cardW;
        }

        @Override
        public int cardHeight() {
            return cardH;
        }

        @Override
        public void addView(View content, boolean overlay) {
            addedContent = content;
            applicationOverlay = overlay;
            addCount++;
        }

        @Override
        public void moveView(View content, int x, int y) {
            lastX = x;
            lastY = y;
        }

        @Override
        public void removeView(View content) {
            addedContent = null;
            removeCount++;
        }
    }
}
