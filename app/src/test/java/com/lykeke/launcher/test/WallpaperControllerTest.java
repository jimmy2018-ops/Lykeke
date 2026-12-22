package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.wallpaper.IWallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperKind;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 壁纸三态控制器单元测试。
 *
 * <p>覆盖：默认索引、索引越界钳制、视频扩展名白名单判定（大写 / 无扩展名 / 目录路径）、
 * 序列化往返、listener 注册即回调、非法路径回落静态，以及每次切换都 commit() 落盘。
 */
public class WallpaperControllerTest {

    private static final String VIDEO_MP4 = "sample.mp4";
    private static final String VIDEO_UPPER = "SAMPLE.MP4";
    private static final String VIDEO_MKV = "clip.mkv";
    private static final String VIDEO_WEBM = "loop.webm";
    private static final String VIDEO_3GP = "old.3gp";
    private static final String NOT_VIDEO = "song.mp3";
    private static final String NO_EXT = "videoclip";
    private static final String DIR_MP4 = "fake.mp4";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private WallpaperController controller;
    private File tempDir;

    @Before
    public void setUp() throws IOException {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new WallpaperController(storage);
        tempDir = new File(System.getProperty("java.io.tmpdir"),
                "wallpaper-test-" + System.nanoTime());
        assertTrue(tempDir.mkdir() || tempDir.isDirectory());
    }

    @After
    public void tearDown() {
        deleteRecursively(tempDir);
    }

    // ---------------- 1. 默认索引 ----------------

    @Test
    public void defaultStateIsStaticIndexZero() {
        // 内存态必须是静态 + 索引 0（restore 未命中任何已存配置时的默认态）
        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
        assertNull(controller.getVideoPath());
    }

    @Test
    public void defaultStateIsPersistedOnFirstSwitch() {
        // 首次切换后立即落盘（老车机断电防护）
        controller.setStaticWallpaper(0);
        assertEquals("static", prefs.getString(WallpaperController.KEY_KIND, null));
        assertEquals(0, prefs.getInt(WallpaperController.KEY_INDEX, -1));
    }

    // ---------------- 2. 索引越界钳制 ----------------

    @Test
    public void staticIndexIsClampedToRange() {
        controller.setStaticWallpaper(-5);
        assertEquals(0, controller.getCurrentIndex());

        controller.setStaticWallpaper(3);
        assertEquals(3, controller.getCurrentIndex());

        controller.setStaticWallpaper(99);
        assertEquals(IWallpaperController.STATIC_MAX_INDEX, controller.getCurrentIndex());
    }

    @Test
    public void liveIndexIsClampedToRange() {
        controller.setLiveWallpaper(100);
        assertEquals(WallpaperKind.LIVE, controller.getCurrentKind());
        assertEquals(IWallpaperController.STATIC_MAX_INDEX, controller.getCurrentIndex());

        controller.setLiveWallpaper(-1);
        assertEquals(WallpaperKind.LIVE, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
    }

    @Test
    public void clampHelperCoversBoundaries() {
        assertEquals(0, WallpaperController.clamp(-1));
        assertEquals(0, WallpaperController.clamp(0));
        assertEquals(4, WallpaperController.clamp(4));
        assertEquals(IWallpaperController.STATIC_MAX_INDEX,
                WallpaperController.clamp(IWallpaperController.STATIC_MAX_INDEX));
        assertEquals(IWallpaperController.STATIC_MAX_INDEX,
                WallpaperController.clamp(IWallpaperController.STATIC_MAX_INDEX + 1));
        assertEquals(IWallpaperController.STATIC_MAX_INDEX,
                WallpaperController.clamp(Integer.MAX_VALUE));
    }

    // ---------------- 3. 视频扩展名白名单 ----------------

    @Test
    public void videoExtensionWhitelistAcceptsKnownFormats() throws IOException {
        String[] names = {VIDEO_MP4, VIDEO_UPPER, VIDEO_MKV, VIDEO_WEBM, VIDEO_3GP};
        for (int i = 0; i < names.length; i++) {
            File f = touch(names[i]);
            assertTrue("应接受 " + names[i], WallpaperController.isVideoFile(f.getAbsolutePath()));
        }
    }

    @Test
    public void videoExtensionIsCaseInsensitive() throws IOException {
        File upper = touch("MOVIE.MP4");
        assertTrue(WallpaperController.isVideoFile(upper.getAbsolutePath()));

        File mixed = touch("Mixed.Mk");
        assertFalse(WallpaperController.isVideoFile(mixed.getAbsolutePath()));
    }

    @Test
    public void videoExtensionRejectsUnknownAndMissingExtension() throws IOException {
        assertFalse(WallpaperController.isVideoFile(touch(NOT_VIDEO).getAbsolutePath()));
        assertFalse(WallpaperController.isVideoFile(touch(NO_EXT).getAbsolutePath()));
        assertFalse(WallpaperController.isVideoFile(null));
        assertFalse(WallpaperController.isVideoFile(""));
    }

    @Test
    public void directoryPathIsNotAVideoFile() throws IOException {
        File dir = new File(tempDir, DIR_MP4);
        assertTrue(dir.mkdir() || dir.isDirectory());
        assertFalse("目录即使带 .mp4 后缀也不算视频文件",
                WallpaperController.isVideoFile(dir.getAbsolutePath()));

        assertFalse("空目录也不合法", WallpaperController.isVideoFile(tempDir.getAbsolutePath()));
    }

    @Test
    public void missingFileIsNotAVideoFile() {
        File missing = new File(tempDir, "ghost.mp4");
        assertFalse(WallpaperController.isVideoFile(missing.getAbsolutePath()));
    }

    @Test
    public void mp4MustBeTheFinalExtension() throws IOException {
        File decoy = touch("notvideo.mp4.txt");
        assertFalse(WallpaperController.isVideoFile(decoy.getAbsolutePath()));
    }

    // ---------------- 4. 非法路径回落静态 ----------------

    @Test
    public void invalidVideoPathFallsBackToStatic() {
        controller.setStaticWallpaper(5);
        controller.setVideoWallpaper(null);

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
        assertNull(controller.getVideoPath());
    }

    @Test
    public void nonVideoFileFallsBackToStatic() throws IOException {
        File audio = touch(NOT_VIDEO);
        controller.setVideoWallpaper(audio.getAbsolutePath());

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
        assertNull(controller.getVideoPath());
    }

    @Test
    public void validVideoPathSwitchesToVideo() throws IOException {
        File video = touch(VIDEO_MP4);
        controller.setVideoWallpaper(video.getAbsolutePath());

        assertEquals(WallpaperKind.VIDEO, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
        assertEquals(video.getAbsolutePath(), controller.getVideoPath());
        assertEquals(video.getAbsolutePath(), prefs.getString(WallpaperController.KEY_VIDEO_PATH, null));
    }

    // ---------------- 5. 序列化往返 ----------------

    @Test
    public void serializationRoundTripStatic() {
        controller.setStaticWallpaper(6);
        String raw = controller.serialize();

        WallpaperController restored = new WallpaperController(new StorageRepository(new InMemorySharedPreferences()));
        restored.deserialize(raw);

        assertEquals(WallpaperKind.STATIC, restored.getCurrentKind());
        assertEquals(6, restored.getCurrentIndex());
        assertNull(restored.getVideoPath());
    }

    @Test
    public void serializationRoundTripLive() {
        controller.setLiveWallpaper(2);
        String raw = controller.serialize();

        WallpaperController restored = new WallpaperController(new StorageRepository(new InMemorySharedPreferences()));
        restored.deserialize(raw);

        assertEquals(WallpaperKind.LIVE, restored.getCurrentKind());
        assertEquals(2, restored.getCurrentIndex());
    }

    @Test
    public void serializationRoundTripVideo() throws IOException {
        File video = touch(VIDEO_MP4);
        controller.setVideoWallpaper(video.getAbsolutePath());
        String raw = controller.serialize();

        WallpaperController restored = new WallpaperController(new StorageRepository(new InMemorySharedPreferences()));
        restored.deserialize(raw);

        assertEquals(WallpaperKind.VIDEO, restored.getCurrentKind());
        assertEquals(0, restored.getCurrentIndex());
        assertEquals(video.getAbsolutePath(), restored.getVideoPath());
    }

    @Test
    public void deserializeGarbageFallsBackSafely() {
        WallpaperController target = new WallpaperController(new StorageRepository(new InMemorySharedPreferences()));
        target.setStaticWallpaper(7);

        target.deserialize(null);
        target.deserialize("");
        target.deserialize("garbage");
        target.deserialize("unknown|3|/x");
        target.deserialize("static|notanumber");

        // 非法输入不得破坏既有合法状态
        assertEquals(WallpaperKind.STATIC, target.getCurrentKind());
        assertEquals(7, target.getCurrentIndex());
    }

    @Test
    public void deserializeVideoWithInvalidPathFallsBackToStatic() {
        controller.setStaticWallpaper(4);
        controller.deserialize("video|0|" + new File(tempDir, "missing.mp4").getAbsolutePath());

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertNull(controller.getVideoPath());
    }

    // ---------------- 6. listener 注册即回调 ----------------

    @Test
    public void listenerIsCalledImmediatelyOnRegister() {
        controller.setStaticWallpaper(3);

        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);

        assertEquals(1, listener.events.size());
        RecordingListener.Event event = listener.events.get(0);
        assertEquals(WallpaperKind.STATIC, event.kind);
        assertEquals(3, event.index);
        assertEquals("3", event.payload);
    }

    @Test
    public void listenerReceivesEveryChange() throws IOException {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);   // 注册即回调 1 次

        controller.setStaticWallpaper(1);
        controller.setLiveWallpaper(7);
        File video = touch(VIDEO_MP4);
        controller.setVideoWallpaper(video.getAbsolutePath());
        controller.setStaticWallpaper(0);

        // 1 次注册回调 + 4 次切换回调
        assertEquals(5, listener.events.size());
        assertEquals(WallpaperKind.STATIC, listener.events.get(0).kind);
        assertEquals(WallpaperKind.STATIC, listener.events.get(1).kind);
        assertEquals(1, listener.events.get(1).index);
        assertEquals(WallpaperKind.LIVE, listener.events.get(2).kind);
        assertEquals(7, listener.events.get(2).index);
        assertEquals(WallpaperKind.VIDEO, listener.events.get(3).kind);
        assertEquals(video.getAbsolutePath(), listener.events.get(3).payload);
        assertEquals(WallpaperKind.STATIC, listener.events.get(4).kind);
        assertEquals(0, listener.events.get(4).index);
    }

    @Test
    public void removedListenerStopsReceivingEvents() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);   // 注册即回调 1 次
        controller.removeListener(listener);
        controller.setStaticWallpaper(2);

        // 注销后不再收到任何切换回调，只剩注册时那一帧
        assertEquals(1, listener.events.size());
    }

    @Test
    public void nullListenerIsIgnored() {
        controller.addListener(null);
        controller.removeListener(null);
        controller.setStaticWallpaper(2);
    }

    @Test
    public void duplicateListenerIsRegisteredOnce() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);   // 第 1 次注册即回调
        controller.addListener(listener);   // 重复注册：入表去重，但仍回调
        controller.setStaticWallpaper(2);   // 1 次切换回调

        // 去重后监听列表里只有一份，切换只回调一次
        assertEquals(3, listener.events.size());
    }

    @Test
    public void duplicateListenerReceivesSingleChangeCallback() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        controller.addListener(listener);
        int before = listener.events.size();

        controller.setStaticWallpaper(5);

        // 关键：去重生效，一次切换只触发一次回调（而不是两次）
        assertEquals(before + 1, listener.events.size());
        assertEquals(5, listener.events.get(before).index);
    }

    // ---------------- 7. 即时落盘（老车机断电防护） ----------------

    @Test
    public void everySwitchCommitsImmediately() throws IOException {
        int before = prefs.getCommitCount();

        controller.setStaticWallpaper(2);
        assertTrue(prefs.getCommitCount() > before);
        before = prefs.getCommitCount();

        controller.setLiveWallpaper(3);
        assertTrue(prefs.getCommitCount() > before);
        before = prefs.getCommitCount();

        File video = touch(VIDEO_MP4);
        controller.setVideoWallpaper(video.getAbsolutePath());
        assertTrue(prefs.getCommitCount() > before);

        assertEquals(WallpaperKind.VIDEO.token(),
                prefs.getString(WallpaperController.KEY_KIND, null));
    }

    @Test
    public void stateIsRestoredFromStorage() throws IOException {
        File video = touch(VIDEO_MP4);
        prefs.edit()
                .putString(WallpaperController.KEY_KIND, WallpaperKind.VIDEO.token())
                .putInt(WallpaperController.KEY_INDEX, 0)
                .putString(WallpaperController.KEY_VIDEO_PATH, video.getAbsolutePath())
                .commit();

        WallpaperController restored = new WallpaperController(storage);
        assertEquals(WallpaperKind.VIDEO, restored.getCurrentKind());
        assertEquals(video.getAbsolutePath(), restored.getVideoPath());
    }

    @Test
    public void corruptedVideoStateRestoresToStatic() {
        prefs.edit()
                .putString(WallpaperController.KEY_KIND, WallpaperKind.VIDEO.token())
                .putString(WallpaperController.KEY_VIDEO_PATH, "/does/not/exist.mp4")
                .commit();

        WallpaperController restored = new WallpaperController(storage);
        assertEquals(WallpaperKind.STATIC, restored.getCurrentKind());
        assertNull(restored.getVideoPath());
    }

    // ---------------- WallpaperKind 序列化 ----------------

    @Test
    public void kindTokenRoundTrip() {
        for (WallpaperKind kind : WallpaperKind.values()) {
            assertEquals(kind, WallpaperKind.fromToken(kind.token()));
            assertEquals(kind, WallpaperKind.fromCode(kind.code()));
        }
    }

    @Test
    public void unknownKindTokenFallsBackToStatic() {
        assertEquals(WallpaperKind.STATIC, WallpaperKind.fromToken("nope"));
        assertEquals(WallpaperKind.STATIC, WallpaperKind.fromToken(null));
        assertEquals(WallpaperKind.STATIC, WallpaperKind.fromCode(99));
        assertEquals(WallpaperKind.STATIC, WallpaperKind.fromCode(-1));
    }

    @Test
    public void kindCodesAreDistinct() {
        List<Integer> codes = new ArrayList<Integer>();
        for (WallpaperKind kind : WallpaperKind.values()) {
            codes.add(Integer.valueOf(kind.code()));
        }
        assertEquals(WallpaperKind.values().length, codes.size());
        for (int i = 0; i < codes.size(); i++) {
            for (int j = i + 1; j < codes.size(); j++) {
                assertFalse("编码必须唯一", codes.get(i).equals(codes.get(j)));
            }
        }
    }

    @Test
    public void staticCountIsTwelve() {
        assertEquals(12, IWallpaperController.STATIC_COUNT);
        assertEquals(11, IWallpaperController.STATIC_MAX_INDEX);
        assertNotNull(WallpaperKind.STATIC);
    }

    // ---------------- 测试辅助 ----------------

    private File touch(String name) throws IOException {
        File f = new File(tempDir, name);
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(new byte[]{0x00, 0x01, 0x02, 0x03});
        } finally {
            fos.close();
        }
        return f;
    }

    private void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (int i = 0; i < children.length; i++) {
                deleteRecursively(children[i]);
            }
        }
        if (!file.delete()) {
            fail("测试临时目录清理失败: " + file.getAbsolutePath());
        }
    }

    /** 记录回调事件的测试监听器。 */
    static class RecordingListener implements IWallpaperController.WallpaperListener {

        static class Event {
            final WallpaperKind kind;
            final int index;
            final String payload;

            Event(WallpaperKind kind, int index, String payload) {
                this.kind = kind;
                this.index = index;
                this.payload = payload;
            }
        }

        final List<Event> events = new ArrayList<Event>();

        @Override
        public void onWallpaperChanged(WallpaperKind kind, int index, String payload) {
            events.add(new Event(kind, index, payload));
        }
    }
}
