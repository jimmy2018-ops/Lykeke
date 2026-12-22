package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Random;

/**
 * 自选图片的判定与解码单测（P1-4）。
 *
 * <p>覆盖派单 §4 点名的三条：
 * <ul>
 *   <li>{@link WallpaperBitmaps#decodeFile(File, int, int)} 的失败路径（文件不存在 / 空文件 → null，不抛）；</li>
 *   <li>扩展名白名单判定（大小写混写 / 无扩展名 / 伪装成 .jpg 的目录）；</li>
 *   <li>落盘仓库的流式复制上限（超 8MB 走降采样，不把整张图读进堆）。</li>
 * </ul>
 *
 * <p>JVM 上 {@code BitmapFactory} 是空桩（返回 null），所以这里只能断言「失败一律 null、绝不抛」，
 * 真实解码能力由真机 / 模拟器验证——这也正是「解码失败要回落」这条契约的入口。
 */
public class WallpaperBitmapsTest {

    private File tempDir;

    @Before
    public void setUp() {
        tempDir = new File(System.getProperty("java.io.tmpdir"),
                "wallpaper-bitmaps-test-" + System.nanoTime());
        assertTrue(tempDir.mkdir() || tempDir.isDirectory());
    }

    @After
    public void tearDown() {
        deleteRecursively(tempDir);
    }

    // ---------------- 1. decodeFile 失败路径 ----------------

    @Test
    public void decodeFileReturnsNullForNullFile() {
        assertNull(WallpaperBitmaps.decodeFile(null, 1080, 600));
    }

    @Test
    public void decodeFileReturnsNullForMissingFile() {
        File missing = new File(tempDir, "ghost.jpg");
        assertNull(WallpaperBitmaps.decodeFile(missing, 1080, 600));
    }

    @Test
    public void decodeFileReturnsNullForEmptyFile() throws IOException {
        File empty = write("empty.jpg", 0);
        assertEquals(0L, empty.length());
        assertNull("0 字节文件不该进解码器", WallpaperBitmaps.decodeFile(empty, 1080, 600));
    }

    @Test
    public void decodeFileReturnsNullForDirectory() throws IOException {
        File dir = new File(tempDir, "folder.png");
        assertTrue(dir.mkdir() || dir.isDirectory());
        assertNull(WallpaperBitmaps.decodeFile(dir, 1080, 600));
    }

    @Test
    public void decodeFileReturnsNullForGarbageContent() throws IOException {
        File junk = write("junk.jpg", 4096);
        // 内容不是图片：解码器读不到宽高，必须返回 null 而不是抛异常
        assertNull(WallpaperBitmaps.decodeFile(junk, 1080, 600));
    }

    @Test
    public void decodeFileNeverThrowsOnAnySizeRequest() throws IOException {
        File junk = write("junk.png", 128);
        int[] sizes = {0, -1, 1, 1080, Integer.MAX_VALUE};
        for (int w : sizes) {
            for (int h : sizes) {
                assertNull("req=" + w + "x" + h, WallpaperBitmaps.decodeFile(junk, w, h));
            }
        }
    }

    // ---------------- 2. 扩展名白名单 ----------------

    @Test
    public void whitelistAcceptsFourFormats() {
        String[] accepted = {"a.jpg", "b.jpeg", "c.png", "d.webp"};
        for (String name : accepted) {
            assertTrue("应接受 " + name, WallpaperController.hasImageExtension(name));
        }
    }

    @Test
    public void whitelistIsCaseInsensitive() {
        assertTrue(WallpaperController.hasImageExtension("PHOTO.JPG"));
        assertTrue(WallpaperController.hasImageExtension("Photo.JpEg"));
        assertTrue(WallpaperController.hasImageExtension("SCENE.PNG"));
        assertTrue(WallpaperController.hasImageExtension("LOOP.WEBP"));
    }

    @Test
    public void whitelistRejectsOtherFormats() {
        String[] rejected = {"a.gif", "b.bmp", "c.svg", "d.heic", "e.txt", "f.mp4"};
        for (String name : rejected) {
            assertFalse("不该接受 " + name, WallpaperController.hasImageExtension(name));
        }
    }

    @Test
    public void whitelistRejectsMissingExtension() {
        assertFalse(WallpaperController.hasImageExtension("photo"));
        assertFalse(WallpaperController.hasImageExtension("photo."));
        assertFalse(WallpaperController.hasImageExtension(""));
        assertFalse(WallpaperController.hasImageExtension(null));
    }

    @Test
    public void whitelistRequiresTheFinalSegment() {
        assertFalse("伪装：jpg 不是最后一段",
                WallpaperController.hasImageExtension("photo.jpg.txt"));
        assertFalse(WallpaperController.hasImageExtension("photo.jpg.zip"));
        assertTrue(WallpaperController.hasImageExtension("/sdcard/DCIM/photo.jpg"));
    }

    @Test
    public void directoryWithImageSuffixIsNotAnImageFile() throws IOException {
        File dir = new File(tempDir, "fake.jpg");
        assertTrue(dir.mkdir() || dir.isDirectory());

        assertFalse("伪装成 .jpg 的目录不是图片",
                WallpaperController.isImageFile(dir.getAbsolutePath()));
        assertFalse(WallpaperController.isImageFile(tempDir.getAbsolutePath()));
    }

    @Test
    public void imageExtensionReturnsLowercaseToken() {
        assertEquals(".jpg", WallpaperController.imageExtension("A.JPG"));
        assertEquals(".png", WallpaperController.imageExtension("B.PNG"));
        assertNull(WallpaperController.imageExtension("C.GIF"));
        assertNull(WallpaperController.imageExtension(null));
    }

    // ---------------- 3. 落盘仓库的复制上限 ----------------

    @Test
    public void copyLimitedStopsAtLimitPlusOne() throws IOException {
        File dest = new File(tempDir, "copy.bin");
        byte[] payload = new byte[1000];

        long copied = CustomWallpaperStore.copyLimited(
                new java.io.ByteArrayInputStream(payload), dest, 100L);

        assertEquals("最多写 limit+1 字节，绝不为判断大小读完整张图", 101L, copied);
        assertEquals(101L, dest.length());
    }

    @Test
    public void copyLimitedReturnsExactSizeUnderLimit() throws IOException {
        File dest = new File(tempDir, "small.bin");
        byte[] payload = new byte[42];

        assertEquals(42L, CustomWallpaperStore.copyLimited(
                new java.io.ByteArrayInputStream(payload), dest, CustomWallpaperStore.MAX_BYTES));
    }

    @Test
    public void copyLimitedRejectsNullInput() {
        assertEquals(-1L, CustomWallpaperStore.copyLimited(null, new File(tempDir, "x.bin"), 10L));
        assertEquals(-1L, CustomWallpaperStore.copyLimited(
                new java.io.ByteArrayInputStream(new byte[1]), null, 10L));
    }

    // ---------------- 4. 类型归一 ----------------

    @Test
    public void mimeTypeWinsOverFileName() {
        assertEquals(".png", CustomWallpaperStore.resolveExtension("image/png", "photo.jpg"));
        assertEquals(".jpg", CustomWallpaperStore.resolveExtension("image/jpeg", "photo.png"));
        assertEquals(".webp", CustomWallpaperStore.resolveExtension("image/webp", "photo.png"));
    }

    @Test
    public void fileNameIsUsedWhenMimeIsUnknown() {
        assertEquals(".png", CustomWallpaperStore.resolveExtension(null, "photo.png"));
        assertEquals(".jpg", CustomWallpaperStore.resolveExtension("application/octet-stream", "a.JPG"));
    }

    @Test
    public void unsupportedTypesAreRejected() {
        assertNull(CustomWallpaperStore.resolveExtension("image/gif", "a.gif"));
        assertNull(CustomWallpaperStore.resolveExtension("image/svg+xml", "a.svg"));
        assertNull(CustomWallpaperStore.resolveExtension(null, null));
        assertNull(CustomWallpaperStore.resolveExtension("", ""));
    }

    // ---------------- 5. store() 的原子替换（回归：曾把待改名的临时文件删掉） ----------------

    /**
     * 回归用例：{@code store()} 必须真的产出 {@code custom.jpg}。
     *
     * <p>历史缺陷：{@code clearSiblings} 只按前缀 {@code custom.} 判断旧副本，
     * 把正在等待改名的 {@code custom.tmp} 一起删掉，{@code renameTo} 因源不存在返回 false，
     * 于是每次选图都失败——而 {@code copyLimited} 的单测全绿，缺陷只在真机上暴露。
     */
    @Test
    public void storeProducesTargetFileInsteadOfDeletingTheTempFile() throws IOException {
        File dir = new File(tempDir, "wallpaper");
        byte[] payload = "fake-image-bytes".getBytes("UTF-8");

        String path = CustomWallpaperStore.store(
                new java.io.ByteArrayInputStream(payload), ".jpg", dir, 0, 0);

        assertNotNull("store() 必须成功返回副本路径", path);
        File target = new File(path);
        assertTrue("目标文件必须真的存在", target.isFile());
        assertEquals("内容必须完整落盘", payload.length, target.length());
        assertFalse("临时文件改名后不该残留",
                new File(dir, "custom.tmp").exists());
    }

    /** 换扩展名时必须清掉上一张的旧副本，且不影响新写入的文件。 */
    @Test
    public void storeReplacesPreviousCopyWithDifferentExtension() throws IOException {
        File dir = new File(tempDir, "wallpaper");
        assertNotNull(CustomWallpaperStore.store(new java.io.ByteArrayInputStream("aaa".getBytes("UTF-8")),
                ".png", dir, 0, 0));

        String path = CustomWallpaperStore.store(new java.io.ByteArrayInputStream("bbb".getBytes("UTF-8")),
                ".jpg", dir, 0, 0);

        assertNotNull(path);
        assertTrue(path.endsWith("custom.jpg"));
        assertFalse("上一张 .png 副本必须被清掉",
                new File(dir, "custom.png").exists());
        assertEquals(3L, new File(path).length());
    }

    /**
     * 空输入流必须当失败处理，且不留残留文件。
     *
     * <p>为什么不许存 0 字节 {@code custom.png}：{@code setCustomWallpaper} 只校验
     * 「文件存在 + 扩展名合法」，0 字节文件能通过校验，界面会提示「已设为壁纸」，
     * 到渲染时才解码失败回落——用户看到的是「选了没用」，而且状态里还挂着一个坏路径。
     */
    @Test
    public void storeRejectsEmptyStreamInsteadOfWritingZeroByteFile() throws IOException {
        File dir = new File(tempDir, "wallpaper");

        String path = CustomWallpaperStore.store(
                new java.io.ByteArrayInputStream(new byte[0]), ".png", dir, 0, 0);

        assertNull("空流不许当成功", path);
        assertFalse("不许留下 0 字节副本", new File(dir, "custom.png").exists());
        assertFalse("不许留下临时文件", new File(dir, "custom.tmp").exists());
    }

    /** 原样复制要保住源格式后缀：webp 不许被命名成 jpg。 */
    @Test
    public void storeKeepsWebpExtensionOnRawCopy() throws IOException {
        File dir = new File(tempDir, "wallpaper");

        String path = CustomWallpaperStore.store(
                new java.io.ByteArrayInputStream("webpbytes".getBytes("UTF-8")),
                ".webp", dir, 0, 0);

        assertNotNull(path);
        assertTrue("webp 原样复制必须保留 .webp 后缀", path.endsWith("custom.webp"));
    }

    /** 换格式导入时，上一个不同扩展名的副本必须被清掉（不许在闪存里越积越多）。 */
    @Test
    public void storeClearsPreviousCopyOfAnotherExtension() throws IOException {
        File dir = new File(tempDir, "wallpaper");
        assertNotNull(CustomWallpaperStore.store(
                new java.io.ByteArrayInputStream("1111".getBytes("UTF-8")), ".webp", dir, 0, 0));
        assertTrue(new File(dir, "custom.webp").exists());

        String path = CustomWallpaperStore.store(
                new java.io.ByteArrayInputStream("2222".getBytes("UTF-8")), ".jpg", dir, 0, 0);

        assertNotNull(path);
        assertTrue(path.endsWith("custom.jpg"));
        assertFalse("上一个 .webp 必须被清掉", new File(dir, "custom.webp").exists());
    }

    // ---------------- 测试辅助 ----------------

    /** 写一个指定字节数的文件（内容随机，不保证是可解码图片）。 */
    private File write(String name, int size) throws IOException {
        File f = new File(tempDir, name);
        byte[] data = new byte[size];
        new Random(42L).nextBytes(data);
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(data);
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
}
