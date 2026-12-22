package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.IntentFilter;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>会话逻辑（问不问、交给谁、拔了怎么停）由 {@code domain/UsbStickSessionTest} 逐条钉住；
 * 这里补的是<b>只有平台层能验</b>的那几条：
 * <ol>
 *   <li>过滤器真的订阅了插入与拔出那四条 action；</li>
 *   <li>API 24 起必须带 {@code file} scheme——漏了就是「一条广播都收不到」的静默失败；</li>
 *   <li>探卷在主线程<b>之外</b>（代码事实：{@code onReceive} 里不许直接调 {@code UsbMountProbe}）；</li>
 *   <li>卷根解析与可读判定这两个纯函数的行为。</li>
 * </ol>
 */
public class UsbAttachWatcherTest {

    private static final String WATCHER =
            "app/src/main/java/com/lykeke/launcher/data/UsbAttachWatcher.java";
    private static final String PROBE =
            "app/src/main/java/com/lykeke/launcher/data/UsbMountProbe.java";
    private static final String HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/UsbStickHost.java";

    // ---------------- 1. 过滤器 ----------------

    @Test
    public void filterWatchesBothAttachAndDetach() {
        String[] actions = UsbAttachWatcher.actions();
        assertEquals("只订阅四条插拔 action", 4, actions.length);
        assertTrue("插入要接", contains(actions, Intent.ACTION_MEDIA_MOUNTED));
        assertTrue("弹出要接", contains(actions, Intent.ACTION_MEDIA_EJECT));
        assertTrue("普通拔出要接", contains(actions, Intent.ACTION_MEDIA_REMOVED));
        assertTrue("非正常拔出要接", contains(actions, Intent.ACTION_MEDIA_BAD_REMOVAL));
    }

    /** 不接 UNMOUNTED / SHARED：那是「正要拔」的中间态，此刻发停止信号会让正在播的歌白停。 */
    @Test
    public void filterDoesNotWatchTheIntermediateStates() {
        String[] actions = UsbAttachWatcher.actions();
        assertFalse(contains(actions, Intent.ACTION_MEDIA_UNMOUNTED));
        assertFalse(contains(actions, Intent.ACTION_MEDIA_SHARED));
        assertFalse(contains(actions, Intent.ACTION_MEDIA_SCANNER_STARTED));
        assertFalse(contains(actions, Intent.ACTION_MEDIA_SCANNER_FINISHED));
    }

    /**
     * API 24 起必须带 {@code file} scheme。
     *
     * <p>这条与 {@code StorageEvents} 踩过的坑完全一样：7.0 起存储广播的 data 恒为
     * {@code file://}，过滤器不写 scheme 就一条都收不到，而且<b>没有任何报错</b>。
     */
    @Test
    public void api24AndAboveNeedTheFileScheme() {
        assertEquals("低版本不该带 scheme", 0, UsbAttachWatcher.dataSchemes(19).length);
        assertEquals(0, UsbAttachWatcher.dataSchemes(23).length);
        assertEquals("API 24 起必须带 file", 1, UsbAttachWatcher.dataSchemes(24).length);
        assertEquals("file", UsbAttachWatcher.dataSchemes(24)[0]);
        assertEquals(1, UsbAttachWatcher.dataSchemes(34).length);
    }

    // ---------------- 2. 不阻塞主线程（代码事实） ----------------

    /**
     * {@code onReceive} 里不许直接调 {@link UsbMountProbe#resolve}：
     * 探卷要问 {@code StorageManager} 并做 {@code File} 探测，部分固件上要几百毫秒。
     * 这里断言「探卷只出现在后台任务里」——即源码里 {@code resolve} 的调用点
     * 所在的方法体含有 {@code worker.execute} 或{@code Runnable}。
     */
    @Test
    public void probeRunsOnTheWorkerNotOnTheBroadcastThread() throws IOException {
        String source = read(WATCHER);
        int probeCall = source.indexOf("UsbMountProbe.resolve");
        assertTrue("监听器必须真的去探卷", probeCall > 0);
        String before = source.substring(0, probeCall);
        assertTrue("探卷必须在 probeLater 的后台任务里（找不到 probeLater 说明结构改了）",
                before.contains("private static void probeLater"));
        assertTrue("探卷必须经 worker.execute 投递", source.contains("worker.execute(task)"));
    }

    /** 探完必须回主线程回调：界面（弹框 / Toast）只能在主线程碰。 */
    @Test
    public void resultIsPostedBackToTheMainThread() throws IOException {
        String source = read(WATCHER);
        assertTrue("要用主线程 Handler", source.contains("new Handler(Looper.getMainLooper())"));
        assertTrue("探完要 post 回主线程", source.contains("main.post(new Runnable()"));
    }

    // ---------------- 3. 纯函数：卷根与可读判定 ----------------

    @Test
    public void rootIsTakenFromTheBroadcastData() {
        assertEquals("/storage/1A2B-3C4D", UsbMountProbe.rootOfPath("/storage/1A2B-3C4D"));
        assertEquals("/storage/1A2B-3C4D", UsbMountProbe.rootOfPath("/storage/1A2B-3C4D/"));
        assertEquals("/storage/1A2B-3C4D", UsbMountProbe.rootOfPath("  /storage/1A2B-3C4D  "));
        assertNull("没有 data 就是不知道根", UsbMountProbe.rootOfPath(null));
        assertNull("空路径", UsbMountProbe.rootOfPath(""));
        assertNull("根目录本身不是一块 U 盘", UsbMountProbe.rootOfPath("/"));
        assertNull("相对路径不是卷根", UsbMountProbe.rootOfPath("storage/udisk"));
        assertNull("没有 data 的广播", UsbMountProbe.rootOf(null));
    }

    @Test
    public void missingRootIsNotReadable() {
        assertFalse(UsbMountProbe.readable(null));
        assertFalse("不存在的目录按读不了处理，不猜",
                UsbMountProbe.readable("/definitely/not/here/" + System.nanoTime()));
    }

    /** 卷标签缺失时给用户看的是「U 盘」，不是空串（空标题的弹框很吓人）。 */
    @Test
    public void resolveFallsBackToAReadableName() {
        com.lykeke.launcher.domain.UsbStickSession.Stick stick =
                UsbMountProbe.resolve(null, 19, null);
        assertNotNull(stick);
        assertFalse("取不到根就按读不了处理", stick.readable);
        assertTrue("名字不能是空的", stick.displayName != null && !stick.displayName.isEmpty());
    }

    // ---------------- 4. 宿主接线 ----------------

    /**
     * 宿主只做「交给既有能力」：音乐档调既有的 {@code rescanLocalLibrary}，
     * 并且<b>没有任何自己遍历文件的代码</b>（那是 {@code StorageRoots} 与扫盘器的地盘）。
     */
    @Test
    public void hostHandsOverToTheExistingScanner() throws IOException {
        String source = withoutComments(read(HOST));
        assertTrue("音乐档要走既有控制器入口", source.contains("rescanLocalLibrary()"));
        assertTrue("要经 Port 契约", source.contains("implements UsbStickSession.Port"));
        for (String banned : new String[]{"listFiles(", "FileInputStream", "MediaStore",
                "FileOutputStream"}) {
            assertFalse("宿主不许自己读写 U 盘：" + banned, source.contains(banned));
        }
    }

    /** 拔出要优雅停且不崩：停止路径必须包异常。 */
    @Test
    public void stopPathIsGuarded() throws IOException {
        String source = read(HOST);
        assertTrue("拔出提示要有", source.contains("usb_detached_stopped"));
        assertTrue("停止路径要兜异常", source.contains("catch (RuntimeException"));
    }

    /** 读不了要有提示，不许静默。 */
    @Test
    public void unsupportedIsReported() throws IOException {
        assertTrue("要提示不支持", read(HOST).contains("usb_unsupported"));
        assertTrue("探针也认为缺根就不可读", read(PROBE).contains("readable(root)"));
    }

    // ---------------- 工具 ----------------

    private static boolean contains(String[] values, String target) {
        for (String value : values) {
            if (value != null && value.equals(target)) {
                return true;
            }
        }
        return false;
    }

    /** 去掉注释行，避免「注释里提到某个词」被当成违规。 */
    private static String withoutComments(String source) {
        StringBuilder sb = new StringBuilder(source.length());
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("*") || trimmed.startsWith("//")
                    || trimmed.startsWith("/*")) {
                continue;
            }
            int comment = line.indexOf("//");
            sb.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return sb.toString();
    }

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
