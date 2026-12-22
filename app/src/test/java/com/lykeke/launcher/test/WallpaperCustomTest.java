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
 * 用户自选本地图片做壁纸（P1-4）单元测试。
 *
 * <p>覆盖派单 §4 要求的四类断言：
 * <ol>
 *   <li>{@code setCustomWallpaper} 合法路径生效并落盘；</li>
 *   <li>非法路径（空 / 不存在 / 扩展名不符 / 是目录）一律返回 false 且状态一个字段都不动；</li>
 *   <li>{@code clearCustomWallpaper} 回到内置第 0 张；</li>
 *   <li>{@link WallpaperKind#fromToken(String)} 对 "custom" 往返、对未知值仍回落 STATIC。</li>
 * </ol>
 */
public class WallpaperCustomTest {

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
                "wallpaper-custom-test-" + System.nanoTime());
        assertTrue(tempDir.mkdir() || tempDir.isDirectory());
    }

    @After
    public void tearDown() {
        deleteRecursively(tempDir);
    }

    // ---------------- 1. 合法路径生效 ----------------

    @Test
    public void validImageSwitchesToCustom() throws IOException {
        File image = touch("photo.jpg");

        assertTrue(controller.setCustomWallpaper(image.getAbsolutePath()));

        assertEquals(WallpaperKind.CUSTOM, controller.getCurrentKind());
        assertEquals(image.getAbsolutePath(), controller.getCustomPath());
        assertNull("CUSTOM 态不该有视频路径", controller.getVideoPath());
        assertEquals("CUSTOM 态索引归零，不占用内置 0~11 的语义",
                0, controller.getCurrentIndex());
    }

    @Test
    public void customPathIsPersistedImmediately() throws IOException {
        File image = touch("photo.png");
        int before = prefs.getCommitCount();

        controller.setCustomWallpaper(image.getAbsolutePath());

        assertTrue("切换必须 commit() 落盘（熄火断电防护）", prefs.getCommitCount() > before);
        assertEquals(WallpaperKind.CUSTOM.token(),
                prefs.getString(WallpaperController.KEY_KIND, null));
        assertEquals(image.getAbsolutePath(),
                prefs.getString(WallpaperController.KEY_CUSTOM_PATH, null));
        assertEquals("", prefs.getString(WallpaperController.KEY_VIDEO_PATH, "x"));
    }

    @Test
    public void allWhitelistedImageExtensionsAreAccepted() throws IOException {
        String[] names = {"a.jpg", "b.jpeg", "c.png", "d.webp", "E.JPG", "F.JpEg", "G.PNG"};
        for (String name : names) {
            File image = touch(name);
            assertTrue("应接受 " + name, controller.setCustomWallpaper(image.getAbsolutePath()));
            assertEquals(WallpaperKind.CUSTOM, controller.getCurrentKind());
        }
    }

    @Test
    public void customStateSurvivesRestore() throws IOException {
        File image = touch("photo.jpg");
        controller.setCustomWallpaper(image.getAbsolutePath());

        WallpaperController restored = new WallpaperController(storage);

        assertEquals(WallpaperKind.CUSTOM, restored.getCurrentKind());
        assertEquals(image.getAbsolutePath(), restored.getCustomPath());
        assertNull(restored.getVideoPath());
    }

    @Test
    public void customStateSurvivesSerializeRoundTrip() throws IOException {
        File image = touch("photo.jpg");
        controller.setCustomWallpaper(image.getAbsolutePath());

        WallpaperController restored = new WallpaperController(
                new StorageRepository(new InMemorySharedPreferences()));
        restored.deserialize(controller.serialize());

        assertEquals(WallpaperKind.CUSTOM, restored.getCurrentKind());
        assertEquals(image.getAbsolutePath(), restored.getCustomPath());
    }

    // ---------------- 2. 非法路径整体忽略 ----------------

    @Test
    public void nullAndEmptyPathAreIgnoredWithoutTouchingState() {
        controller.setStaticWallpaper(4);

        assertFalse(controller.setCustomWallpaper(null));
        assertFalse(controller.setCustomWallpaper(""));

        assertEquals("非法路径不许改状态", WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(4, controller.getCurrentIndex());
        assertNull(controller.getCustomPath());
    }

    @Test
    public void missingFileIsIgnoredWithoutFallingBackToBuiltin() throws IOException {
        File image = touch("photo.jpg");
        controller.setCustomWallpaper(image.getAbsolutePath());

        File ghost = new File(tempDir, "ghost.jpg");
        assertFalse(controller.setCustomWallpaper(ghost.getAbsolutePath()));

        assertEquals("非法路径不许静默回落内置图", WallpaperKind.CUSTOM, controller.getCurrentKind());
        assertEquals("原自选图必须原样保留", image.getAbsolutePath(), controller.getCustomPath());
    }

    @Test
    public void wrongExtensionIsIgnored() throws IOException {
        File text = touch("notes.txt");
        File video = touch("clip.mp4");

        assertFalse(controller.setCustomWallpaper(text.getAbsolutePath()));
        assertFalse(controller.setCustomWallpaper(video.getAbsolutePath()));

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
    }

    @Test
    public void directoryWithImageSuffixIsIgnored() throws IOException {
        File dir = new File(tempDir, "folder.jpg");
        assertTrue(dir.mkdir() || dir.isDirectory());

        assertFalse("目录即使带 .jpg 后缀也不算图片",
                controller.setCustomWallpaper(dir.getAbsolutePath()));
        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
    }

    @Test
    public void doubleExtensionIsNotAnImage() throws IOException {
        File decoy = touch("photo.jpg.txt");
        assertFalse(controller.setCustomWallpaper(decoy.getAbsolutePath()));
        assertFalse(WallpaperController.hasImageExtension(decoy.getAbsolutePath()));
    }

    @Test
    public void illegalPathDoesNotCommitAnything() {
        int before = prefs.getCommitCount();

        assertFalse(controller.setCustomWallpaper(null));
        assertFalse(controller.setCustomWallpaper("/does/not/exist.jpg"));

        assertEquals("整体忽略：一次 commit 都不该发生", before, prefs.getCommitCount());
    }

    @Test
    public void illegalPathDoesNotNotifyListeners() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);   // 注册即回调 1 次
        int before = listener.events.size();

        controller.setCustomWallpaper("/does/not/exist.png");

        assertEquals("状态没变就不该回调", before, listener.events.size());
    }

    // ---------------- 3. 清回内置第 0 张 ----------------

    @Test
    public void clearCustomReturnsToBuiltinFirstImage() throws IOException {
        File image = touch("photo.jpg");
        controller.setCustomWallpaper(image.getAbsolutePath());

        controller.clearCustomWallpaper();

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
        assertNull(controller.getCustomPath());
        assertEquals("", prefs.getString(WallpaperController.KEY_CUSTOM_PATH, "x"));
    }

    @Test
    public void clearCustomWorksEvenWithoutACustomWallpaper() {
        controller.setLiveWallpaper(5);

        controller.clearCustomWallpaper();

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertEquals(0, controller.getCurrentIndex());
    }

    @Test
    public void switchingAwayHidesTheCustomPath() throws IOException {
        File image = touch("photo.jpg");
        controller.setCustomWallpaper(image.getAbsolutePath());

        controller.setStaticWallpaper(3);

        assertEquals(WallpaperKind.STATIC, controller.getCurrentKind());
        assertNull("非 CUSTOM 态必须返回 null", controller.getCustomPath());
    }

    // ---------------- 4. 枚举与监听 ----------------

    @Test
    public void customTokenRoundTrips() {
        assertEquals(WallpaperKind.CUSTOM, WallpaperKind.fromToken("custom"));
        assertEquals(WallpaperKind.CUSTOM, WallpaperKind.fromCode(3));
        assertEquals("custom", WallpaperKind.CUSTOM.token());
        assertEquals(3, WallpaperKind.CUSTOM.code());
    }

    @Test
    public void legacyKindTokensStillWork() {
        assertEquals(WallpaperKind.STATIC, WallpaperKind.fromToken("static"));
        assertEquals(WallpaperKind.VIDEO, WallpaperKind.fromToken("video"));
        assertEquals(WallpaperKind.LIVE, WallpaperKind.fromToken("live"));
        assertEquals("未知值仍回落 STATIC", WallpaperKind.STATIC,
                WallpaperKind.fromToken("live-wallpaper-2"));
    }

    @Test
    public void listenerReceivesCustomPayload() throws IOException {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        File image = touch("photo.jpg");

        controller.setCustomWallpaper(image.getAbsolutePath());

        RecordingListener.Event last = listener.events.get(listener.events.size() - 1);
        assertEquals(WallpaperKind.CUSTOM, last.kind);
        assertEquals(image.getAbsolutePath(), last.payload);
    }

    @Test
    public void restoringWithADeletedCustomFileFallsBackToBuiltin() throws IOException {
        File image = touch("photo.jpg");
        controller.setCustomWallpaper(image.getAbsolutePath());
        assertTrue(image.delete());

        WallpaperController restored = new WallpaperController(storage);

        assertEquals("文件被删：回落内置第 0 张，不留失效态",
                WallpaperKind.STATIC, restored.getCurrentKind());
        assertEquals(0, restored.getCurrentIndex());
        assertNull(restored.getCustomPath());
    }

    @Test
    public void customDoesNotDisturbBuiltinIndexSemantics() {
        assertEquals(11, IWallpaperController.STATIC_MAX_INDEX);
        assertEquals(12, IWallpaperController.STATIC_COUNT);
        assertEquals(4, WallpaperKind.values().length);
        assertNotNull(WallpaperKind.CUSTOM);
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
