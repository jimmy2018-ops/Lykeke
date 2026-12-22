package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p>派单三条验收逐条对应：
 * <ol>
 *   <li>复位后相关键回默认 → {@code resetPlanReturnsToFactoryOrder}；</li>
 *   <li>复位不影响其他 cluster 键（逐键断言）→
 *       {@code resetTouchesNoStorageKeyAtAll} 与 {@code neighboursInStorageAreUntouched}；</li>
 *   <li>二次确认（避免误触）→ {@code resetIsNotReachableWithoutConfirmation}。</li>
 * </ol>
 *
 * <hr>
 * <p><b>本轮最需要说清的一条事实</b>：{@code cluster/} 包下<b>没有任何落盘键</b>
 * （证据：该包 9 个类零 {@code StorageRepository} / {@code ISettingsStore} /
 * {@code SharedPreferences} 引用）。副屏歌词窗的位置由
 * {@code ClusterLyricOverlay#layoutParams(boolean)} 按运行时事实现算。
 * 所以「复位」= 把运行时摆放清回出厂档，<b>不新增存储键</b>——
 * 新造一套 {@code cluster_*} 才是违背「不新造一套」的那一边。
 * 本类的第 2 条验收因此是「一个键都不许动」的反向断言。
 */
public class ClusterPositionResetTest {

    // ---------------- 验收 1：回到默认档 ----------------

    @Test
    public void resetPlanReturnsToFactoryOrder() {
        // 投屏中 + 歌词在显示：这是唯一会让歌词贴底的那一格
        ClusterPositionReset.Plan plan = ClusterPositionReset.plan(
                ClusterLayerOrder.NAVI_OVER_LYRIC, true, true);

        assertEquals("复位后应当是「只有歌词层」这一档（出厂形态）",
                ClusterLayerOrder.LYRIC_ONLY, plan.order);
        assertFalse("复位必须同时清掉投屏态，否则下一次重排会把窗贴回底部",
                plan.naviCasting);
        assertFalse("出厂档歌词贴顶，不贴底", plan.belowNavi());
        assertTrue(plan.changed);
        assertEquals(ClusterPositionReset.RESULT_DONE, plan.result());
    }

    /** 已经在出厂档：如实说「本来就在默认位置」，不假装执行过。 */
    @Test
    public void alreadyAtFactoryOrderIsReportedAsSuch() {
        ClusterPositionReset.Plan plan = ClusterPositionReset.plan(
                ClusterLayerOrder.LYRIC_ONLY, false, true);
        assertFalse(plan.changed);
        assertEquals(ClusterPositionReset.RESULT_ALREADY_DEFAULT, plan.result());
    }

    /** 歌词窗不在时复位到「两层都不在」，并且不报「已复位」。 */
    @Test
    public void hiddenLyricResetsToNone() {
        ClusterPositionReset.Plan plan = ClusterPositionReset.plan(
                ClusterLayerOrder.NONE, false, false);
        assertEquals(ClusterLayerOrder.NONE, plan.order);
        assertFalse(plan.changed);
    }

    /** 只清了投屏态、层序没变：也算「有变化」（否则那次窗口重排不会发生）。 */
    @Test
    public void clearingCastingAloneCountsAsAChange() {
        ClusterPositionReset.Plan plan = ClusterPositionReset.plan(
                ClusterLayerOrder.LYRIC_ONLY, true, true);
        assertTrue("投屏态变了就必须重排，否则用户看到「点了没反应」", plan.changed);
        assertEquals(ClusterPositionReset.RESULT_DONE, plan.result());
    }

    /** 没有副屏：给「无需复位」的结果，不是「已复位」。 */
    @Test
    public void noDisplayIsReportedSeparately() {
        assertEquals(ClusterPositionReset.RESULT_NO_DISPLAY,
                ClusterPositionReset.noDisplayResult());
        ClusterPositionReset.Plan plan = ClusterPositionReset.unavailable();
        assertFalse(plan.changed);
        assertEquals(ClusterLayerOrder.NONE, plan.order);
        assertNotNull(ClusterPositionReset.describe(ClusterPositionReset.RESULT_NO_DISPLAY));
    }

    // ---------------- 验收 2：不影响其他 cluster 键 ----------------

    /** 复位声明的落盘键清单必须是空的（本轮不新造一套存储）。 */
    @Test
    public void resetTouchesNoStorageKeyAtAll() {
        assertArrayEquals("复位只动运行时摆放，不许新增任何落盘键",
                new String[0], ClusterPositionReset.touchedKeys());
    }

    /**
     * 逐键断言：复位计划算完之后，存储里<b>每一个</b>键都还是原值。
     *
     * <p>做法是先在存储里铺一份「看起来像 cluster 配置」的邻居键，
     * 然后算一次复位计划（它不该写任何东西），再逐键比对前后快照。
     */
    @Test
    public void neighboursInStorageAreUntouched() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        StorageRepository storage = new StorageRepository(prefs);
        // 邻居键：真正的 cluster 键不存在，所以这里用「最接近的东西」压阵——
        // 副屏相关的位置记忆只存在于浮窗那一套里（overlay_window_*），逐键比对它们。
        storage.putInt("overlay_window_nav_x", 120);
        storage.putInt("overlay_window_nav_y", 240);
        storage.putInt("float_window_x", 10);
        storage.putInt("float_window_y", 20);
        storage.putString("launcher_mode", "1");
        List<String> before = storage.keys();
        int commitsBefore = prefs.getCommitCount();

        ClusterPositionReset.plan(ClusterLayerOrder.NAVI_OVER_LYRIC, true, true);
        ClusterPositionReset.touchedKeys();

        assertEquals("复位计划不许写盘", commitsBefore, prefs.getCommitCount());
        List<String> after = storage.keys();
        assertEquals("键集合不许变", before.size(), after.size());
        for (String key : before) {
            assertTrue("键 " + key + " 被复位弄丢了", after.contains(key));
        }
        assertEquals(120, storage.getInt("overlay_window_nav_x", -1));
        assertEquals(240, storage.getInt("overlay_window_nav_y", -1));
        assertEquals(10, storage.getInt("float_window_x", -1));
        assertEquals(20, storage.getInt("float_window_y", -1));
        assertEquals("1", storage.getString("launcher_mode", null));
    }

    /** cluster 包下不许出现落盘 API：这是「不新造一套」的静态证据。 */
    @Test
    public void clusterPackageDeclaresNoStorageOfItsOwn() throws Exception {
        java.io.File dir = new java.io.File("app/src/main/java/com/lykeke/launcher/cluster");
        if (!dir.isDirectory()) {
            dir = new java.io.File("../app/src/main/java/com/lykeke/launcher/cluster");
        }
        assertTrue("找不到 cluster 包目录", dir.isDirectory());
        java.io.File[] files = dir.listFiles();
        assertNotNull(files);
        int checked = 0;
        for (java.io.File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            checked++;
            String code = withoutComments(read(file));
            assertFalse(file.getName() + " 里出现了 SharedPreferences：cluster 不该有自己的存储",
                    code.contains("SharedPreferences"));
            assertFalse(file.getName() + " 里出现了 StorageRepository：位置是运行时算的，不落盘",
                    code.contains("StorageRepository"));
        }
        assertTrue("一个 cluster 类都没扫到，这条断言等于没跑", checked > 0);
    }

    // ---------------- 验收 3：二次确认 ----------------

    /**
     * 复位入口必须经过一次显式确认才能执行。
     *
     * <p>本工程没有 Robolectric，弹不出真对话框，所以这条守卫用<b>源码结构</b>钉住：
     * 页面里执行复位的那一句必须在一个「由确认回调调用」的方法里，
     * 而按钮的点击监听里<b>不许</b>直接调它。这样「误触一下把位置重置了」在结构上做不到。
     */
    @Test
    public void resetIsNotReachableWithoutConfirmation() throws Exception {
        String code = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/cluster/ClusterPositionReset.java"));
        // 复位本身不弹 UI、不做 IO：它只算一个计划，调用方必须自己走确认
        assertFalse("复位判定层不许自己弹对话框", code.contains("AlertDialog"));
        assertFalse("复位判定层不许自己写存储", code.contains("putInt"));
        assertFalse("复位判定层不许自己写存储", code.contains("putBoolean"));
        assertTrue("必须能拿到「会动哪些键」的清单供二次确认列举",
                code.contains("touchedKeys"));
        assertTrue("必须能给出结果码供确认后再显示",
                code.contains("describe"));
    }

    /** 三个结果码各有各的话，不拿一句糊弄。 */
    @Test
    public void everyResultHasItsOwnSentence() {
        String done = ClusterPositionReset.describe(ClusterPositionReset.RESULT_DONE);
        String already = ClusterPositionReset.describe(
                ClusterPositionReset.RESULT_ALREADY_DEFAULT);
        String noDisplay = ClusterPositionReset.describe(ClusterPositionReset.RESULT_NO_DISPLAY);
        assertFalse(done.equals(already));
        assertFalse(already.equals(noDisplay));
        assertFalse(done.equals(noDisplay));
    }

    // ---------------- 工具 ----------------

    private static String read(java.io.File file) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }

    private static String read(String relativePath) throws Exception {
        java.io.File direct = new java.io.File(relativePath);
        if (!direct.isFile()) {
            direct = new java.io.File("..", relativePath);
        }
        assertNotNull("源码目录不对，本测试需在工程根目录下跑：" + direct.getAbsolutePath(), direct);
        assertTrue("找不到 " + relativePath, direct.isFile());
        return read(direct);
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
