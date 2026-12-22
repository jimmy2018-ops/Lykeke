package com.lykeke.launcher.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>这一轮修的是什么</b>：{@code DriveModeController} 之前「一行都没碰车控」——
 * 点一下只翻本机 boolean、只关动画，用户以为改了车。现在经
 * {@link DriveSceneWriter} 往车机上真写场景模式，本文件钉住三条底线：
 * <ol>
 *   <li><b>写成了</b>：车控回 SUCCEED 才算数，本地态才翻、盘才写；</li>
 *   <li><b>写不成不假装</b>：有通路但回 FAILED → 本地态<b>不翻</b>、盘<b>不写</b>、监听<b>不派发</b>，
 *       原因留在 {@code lastError()}；</li>
 *   <li><b>没有通路不退化</b>：非 820A（{@link DriveSceneWriter#UNAVAILABLE}）走原有
 *       纯本地语义，照旧工作。</li>
 * </ol>
 */
public class DriveModeSceneWiringTest {

    /** 假写通路：记录每次写的场景号，回预设结果。 */
    private static final class FakeWriter implements DriveSceneWriter {

        private final boolean available;
        private final boolean ok;
        private final boolean throwOnWrite;
        final List<Integer> scenes = new ArrayList<Integer>();

        FakeWriter(boolean available, boolean ok) {
            this(available, ok, false);
        }

        FakeWriter(boolean available, boolean ok, boolean throwOnWrite) {
            this.available = available;
            this.ok = ok;
            this.throwOnWrite = throwOnWrite;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public Result writeScene(int scene) {
            scenes.add(Integer.valueOf(scene));
            if (throwOnWrite) {
                throw new IllegalStateException("boom");
            }
            return ok ? Result.ok() : Result.fail(REASON_REJECTED);
        }
    }

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DriveModeController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new DriveModeController(storage);
    }

    // ---------------- 一、写成了：本地态才翻 ----------------

    @Test
    public void enableWritesEcoSceneAndTurnsOn() {
        FakeWriter writer = new FakeWriter(true, true);
        controller.setSceneWriter(writer);

        assertTrue("车控回 SUCCEED 就该翻本地态", controller.enable());
        assertEquals("开 → 经济场景", 1, writer.scenes.size());
        assertEquals(Integer.valueOf(DriveSceneWriter.SCENE_ECO), writer.scenes.get(0));
        assertTrue(controller.isEnabled());
        assertTrue(prefs.getBoolean(DriveModeController.KEY_DRIVE_MODE, false));
        assertNull("成功不该留失败原因", controller.lastError());
    }

    @Test
    public void disableWritesNoneSceneAndTurnsOff() {
        FakeWriter writer = new FakeWriter(true, true);
        controller.setSceneWriter(writer);
        controller.enable();
        writer.scenes.clear();

        assertTrue(controller.disable());
        assertEquals("关 → 无场景", 1, writer.scenes.size());
        assertEquals(Integer.valueOf(DriveSceneWriter.SCENE_NONE), writer.scenes.get(0));
        assertFalse(controller.isEnabled());
    }

    // ---------------- 二、写不成：不伪装成功 ----------------

    /**
     * 车控回 FAILED：本地态<b>不翻</b>、盘<b>不写</b>、监听<b>不派发</b>，
     * 原因留在 {@code lastError()}（界面据此回滚开关）。
     */
    @Test
    public void rejectedSceneDoesNotFlipLocalStateAndRecordsReason() {
        FakeWriter writer = new FakeWriter(true, false);
        controller.setSceneWriter(writer);
        int commitsBefore = prefs.getCommitCount();
        List<Boolean> heard = new ArrayList<Boolean>();
        controller.addListener(new DriveModeController.DriveModeListener() {
            @Override
            public void onDriveModeChanged(boolean driveMode) {
                heard.add(Boolean.valueOf(driveMode));
            }
        });
        int heardBefore = heard.size();

        assertFalse("写车控失败不能算变化", controller.enable());
        assertFalse("本地态还是关的", controller.isEnabled());
        assertEquals("不许落盘", commitsBefore, prefs.getCommitCount());
        assertEquals("不许派发", heardBefore, heard.size());
        assertEquals("失败原因要留给人话提示",
                DriveSceneWriter.REASON_REJECTED, controller.lastError());
        assertEquals("确实试过一次", 1, writer.scenes.size());
    }

    @Test
    public void writerThrowableIsReportedAsCallFailed() {
        FakeWriter writer = new FakeWriter(true, false, true);
        controller.setSceneWriter(writer);

        assertFalse(controller.enable());
        assertEquals(DriveSceneWriter.REASON_CALL_FAILED, controller.lastError());
    }

    /** 一次成功要能把上一次的失败原因清掉。 */
    @Test
    public void successClearsPreviousError() {
        FakeWriter bad = new FakeWriter(true, false);
        controller.setSceneWriter(bad);
        controller.enable();
        assertEquals(DriveSceneWriter.REASON_REJECTED, controller.lastError());

        controller.setSceneWriter(new FakeWriter(true, true));
        assertTrue(controller.enable());
        assertNull("成功一次之后旧原因该清掉", controller.lastError());
    }

    // ---------------- 三、没有通路：不退化 ----------------

    /**
     * 非 820A：拿到 {@link DriveSceneWriter#UNAVAILABLE}，走原有纯本地语义——
     * 开关照旧能翻、照旧落盘、不该报错（{@code lastError()} 保持 null）。
     */
    @Test
    public void unavailableWriterFallsBackToLocalSemantics() {
        controller.setSceneWriter(DriveSceneWriter.UNAVAILABLE);

        assertTrue("无通路时照旧能开", controller.enable());
        assertTrue(controller.isEnabled());
        assertTrue(prefs.getBoolean(DriveModeController.KEY_DRIVE_MODE, false));
        assertNull("无通路不算失败", controller.lastError());

        assertTrue(controller.disable());
        assertFalse(controller.isEnabled());
    }

    /** 构造默认（没注入）：同 UNAVAILABLE，覆盖所有既有单测依赖的旧语义。 */
    @Test
    public void defaultWriterIsUnavailableAndBehaviorIsUnchanged() {
        assertEquals(DriveSceneWriter.UNAVAILABLE, controller.sceneWriter());
        assertTrue(controller.enable());
        assertNull(controller.lastError());
    }

    /** setSceneWriter(null) 等价 UNAVAILABLE，不假装有通路。 */
    @Test
    public void nullWriterFallsBackToUnavailable() {
        controller.setSceneWriter(null);
        assertEquals(DriveSceneWriter.UNAVAILABLE, controller.sceneWriter());

        assertTrue(controller.enable());
        assertNull(controller.lastError());
    }

    // ---------------- 四、幂等仍然成立 ----------------

    /** 已开再开：连车控都不该去写一次（本来就是那个档）。 */
    @Test
    public void repeatedEnableDoesNotWriteVehicleAgain() {
        FakeWriter writer = new FakeWriter(true, true);
        controller.setSceneWriter(writer);
        controller.enable();
        int afterFirst = writer.scenes.size();

        assertFalse(controller.enable());
        assertEquals("已开再开不该再去写车控", afterFirst, writer.scenes.size());
    }
}
