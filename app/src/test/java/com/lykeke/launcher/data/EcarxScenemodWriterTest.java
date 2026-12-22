package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.drive.DriveSceneWriter;

import org.junit.Test;

/**
 *
 * <p>钉的是四件事：
 * <ol>
 *   <li>车控回 {@code SUCCEED} → 成功；</li>
 *   <li>车控回别的值（{@code FAILED} / {@code PARAM_ERROR} / null）→ 失败 + 人话原因；</li>
 *   <li>桥抛异常 → 失败，不往外抛；</li>
 *   <li>场景值不在驾驶模式四个值内 → 直接拒，不去碰桥（不把非驾驶模式场景假借成驾驶模式）。</li>
 * </ol>
 */
public class EcarxScenemodWriterTest {

    /** 假桥：load 成功；write 回预设的 ApiResult 名字。 */
    private static final class FakeBridge implements EcarxScenemodWriter.SceneBridge {

        private final boolean loaded;
        private final String reply;
        private final boolean throwOnWrite;
        int writeCalls;

        FakeBridge(boolean loaded, String reply) {
            this(loaded, reply, false);
        }

        FakeBridge(boolean loaded, String reply, boolean throwOnWrite) {
            this.loaded = loaded;
            this.reply = reply;
            this.throwOnWrite = throwOnWrite;
        }

        @Override
        public boolean load() {
            return loaded;
        }

        @Override
        public String write(int value) {
            writeCalls++;
            if (throwOnWrite) {
                throw new IllegalStateException("boom");
            }
            return reply;
        }
    }

    @Test
    public void succeedReplyMeansOk() {
        FakeBridge bridge = new FakeBridge(true, "SUCCEED");
        EcarxScenemodWriter writer = new EcarxScenemodWriter(bridge);

        assertTrue("桥 load 成功就该说可用", writer.isAvailable());
        DriveSceneWriter.Result result = writer.writeScene(DriveSceneWriter.SCENE_ECO);
        assertTrue("ApiResult=SUCCEED 算写成", result.isOk());
        assertEquals(DriveSceneWriter.REASON_OK, result.reason());
        assertEquals("确实下发了一次", 1, bridge.writeCalls);
    }

    @Test
    public void nonSucceedReplyIsRejected() {
        FakeBridge bridge = new FakeBridge(true, "FAILED");
        EcarxScenemodWriter writer = new EcarxScenemodWriter(bridge);

        DriveSceneWriter.Result result = writer.writeScene(DriveSceneWriter.SCENE_KING);
        assertFalse("FAILED 不算成功", result.isOk());
        assertEquals(DriveSceneWriter.REASON_REJECTED, result.reason());
    }

    @Test
    public void nullReplyIsRejected() {
        FakeBridge bridge = new FakeBridge(true, null);
        EcarxScenemodWriter writer = new EcarxScenemodWriter(bridge);

        DriveSceneWriter.Result result = writer.writeScene(DriveSceneWriter.SCENE_NONE);
        assertFalse("桥回 null 不算成功", result.isOk());
        assertEquals(DriveSceneWriter.REASON_REJECTED, result.reason());
    }

    @Test
    public void bridgeThrowableIsReportedAsCallFailed() {
        FakeBridge bridge = new FakeBridge(true, null, true);
        EcarxScenemodWriter writer = new EcarxScenemodWriter(bridge);

        DriveSceneWriter.Result result = writer.writeScene(DriveSceneWriter.SCENE_CUSTOM);
        assertFalse("桥抛异常不算成功", result.isOk());
        assertEquals(DriveSceneWriter.REASON_CALL_FAILED, result.reason());
    }

    @Test
    public void unavailableChannelFailsBeforeTouchingBridge() {
        FakeBridge bridge = new FakeBridge(false, "SUCCEED");
        EcarxScenemodWriter writer = new EcarxScenemodWriter(bridge);

        assertFalse("桥 load 失败就说不可用", writer.isAvailable());
        DriveSceneWriter.Result result = writer.writeScene(DriveSceneWriter.SCENE_ECO);
        assertFalse(result.isOk());
        assertEquals(DriveSceneWriter.REASON_CHANNEL_CLOSED, result.reason());
        assertEquals("不可用就不该真去写", 0, bridge.writeCalls);
    }

    @Test
    public void sceneOutsideDriveModeRangeIsRejectedBeforeBridge() {
        FakeBridge bridge = new FakeBridge(true, "SUCCEED");
        EcarxScenemodWriter writer = new EcarxScenemodWriter(bridge);

        // 4=RomanticPatseld（浪漫）、9=CarWashPatseld（洗车）都不是驾驶模式
        DriveSceneWriter.Result romantic = writer.writeScene(4);
        DriveSceneWriter.Result carwash = writer.writeScene(9);
        assertFalse(romantic.isOk());
        assertFalse(carwash.isOk());
        assertEquals(DriveSceneWriter.REASON_BAD_SCENE, romantic.reason());
        assertEquals(DriveSceneWriter.REASON_BAD_SCENE, carwash.reason());
        assertEquals("不在范围内就不碰车控", 0, bridge.writeCalls);
    }

    @Test
    public void allFourDriveScenesAreAccepted() {
        assertTrue(EcarxScenemodWriter.isDriveScene(DriveSceneWriter.SCENE_NONE));
        assertTrue(EcarxScenemodWriter.isDriveScene(DriveSceneWriter.SCENE_ECO));
        assertTrue(EcarxScenemodWriter.isDriveScene(DriveSceneWriter.SCENE_KING));
        assertTrue(EcarxScenemodWriter.isDriveScene(DriveSceneWriter.SCENE_CUSTOM));
        assertFalse(EcarxScenemodWriter.isDriveScene(-1));
    }

    @Test
    public void nullContextProductionCtorDoesNotThrow() {
        // 生产构造延迟反射；对 null Context 做可用性查询不该崩
        EcarxScenemodWriter writer = new EcarxScenemodWriter((android.content.Context) null);
        assertFalse("没有 Context 就拿不到车控", writer.isAvailable());
    }
}
