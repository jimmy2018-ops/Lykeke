package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>测什么</b>：{@code ThemedSpinner} 的行视图要真画出来得靠 Android 资源，
 * 但它的一半是纯数据（「一组文字 → 一组 {@link ThemedSpinner.Item}」与「一条数据的
 * 单行读数」）。这两件事错起来很实在：null 被拼成字符串 {@code "null"}、
 * 顺序被打乱、说明行丢了分隔符——全是能在这里断言的东西。
 */
public class ThemedSpinnerTest {

    // ---------------- 1. 组装 ----------------

    /** 一组文字按原顺序变成数据项，且都没有第二行。 */
    @Test
    public void labelsBecomeItemsInOrder() {
        ThemedSpinner.Item[] items = ThemedSpinner.ofLabels(
                Arrays.asList("壁纸", "车辆", "地图"));
        assertEquals(3, items.length);
        assertEquals("壁纸", items[0].label());
        assertEquals("车辆", items[1].label());
        assertEquals("地图", items[2].label());
        assertFalse(items[0].hasCaption());
    }

    /** 数组重载与列表重载结果一致。 */
    @Test
    public void arrayOverloadMatchesListOverload() {
        ThemedSpinner.Item[] fromArray = ThemedSpinner.ofLabels(new String[]{"甲", "乙"});
        ThemedSpinner.Item[] fromList = ThemedSpinner.ofLabels(Arrays.asList("甲", "乙"));
        assertEquals(fromList.length, fromArray.length);
        for (int i = 0; i < fromArray.length; i++) {
            assertEquals(fromList[i].label(), fromArray[i].label());
        }
    }

    /** null 与空表返回空数组（不崩、不产生一项空文字）。 */
    @Test
    public void nullAndEmptyYieldEmptyArray() {
        assertEquals(0, ThemedSpinner.ofLabels((List<String>) null).length);
        assertEquals(0, ThemedSpinner.ofLabels(new ArrayList<String>()).length);
        assertEquals(0, ThemedSpinner.ofLabels((String[]) null).length);
        assertEquals(0, ThemedSpinner.ofLabels(new String[0]).length);
    }

    /** 单项为 null 时变成空串，不会把 "null" 画到界面上。 */
    @Test
    public void nullLabelBecomesEmptyString() {
        ThemedSpinner.Item item = new ThemedSpinner.Item(null, null);
        assertEquals("", item.label());
        assertEquals("", item.caption());
        assertFalse(item.hasCaption());
    }

    // ---------------- 2. 两行形态 ----------------

    /** 有说明时 {@code hasCaption} 为真。 */
    @Test
    public void captionIsDetected() {
        ThemedSpinner.Item item = new ThemedSpinner.Item("HUD 设备", "已配对 2 台");
        assertTrue(item.hasCaption());
        assertEquals("已配对 2 台", item.caption());
    }

    /** 空串说明等价于没有说明。 */
    @Test
    public void blankCaptionIsNoCaption() {
        assertFalse(new ThemedSpinner.Item("标题", "").hasCaption());
        assertFalse(new ThemedSpinner.Item("标题", null).hasCaption());
    }

    // ---------------- 3. 单行读数 ----------------

    /** 有说明时拼接符把两段连起来（无障碍朗读与单测断言用同一份）。 */
    @Test
    public void describeJoinsLabelAndCaption() {
        ThemedSpinner.Item item = new ThemedSpinner.Item("延迟", "5 秒");
        assertEquals("延迟 · 5 秒", ThemedSpinner.describe(item));
    }

    /** 没有说明时就是标签本身，不留一个悬空的分隔符。 */
    @Test
    public void describeWithoutCaptionHasNoSeparator() {
        assertEquals("壁纸", ThemedSpinner.describe(new ThemedSpinner.Item("壁纸", null)));
    }

    /** null 项返回空串。 */
    @Test
    public void describeNullIsEmpty() {
        assertEquals("", ThemedSpinner.describe(null));
    }

    // ---------------- 4. 与既有令牌的一致性 ----------------

    /** 四个调用点都要换成主题化 adapter：这里钉住「类本身没 import ArrayAdapter」。 */
    @Test
    public void themedSpinnerDoesNotUsePlatformArrayAdapter() throws Exception {
        String source = readSource("app/src/main/java/com/lykeke/launcher/ui/ThemedSpinner.java");
        // 注释里会提到 ArrayAdapter（解释为什么不用它），只扫代码行的 import 与 new
        assertFalse("ThemedSpinner 不许 import 平台 ArrayAdapter",
                source.contains("import android.widget.ArrayAdapter;"));
        assertFalse("ThemedSpinner 不许 new 平台 ArrayAdapter",
                source.contains("new ArrayAdapter"));
        assertTrue("必须继承 BaseAdapter 才能自己建行",
                source.contains("extends BaseAdapter"));
    }

    /**
     * 四处 spinner 装配点都改成了主题化适配器（静态扫描，防回归）。
     *
     * {@code MainActivity}（进 {@code page_music_search.xml} / {@code music/MusicSearchPage}），
     * 装配点因此落在 {@link com.lykeke.launcher.MusicSearchHelper#bindSourcePicker}。
     * 主页面自己不再建任何 Spinner 适配器，这条清单也跟着搬——
     * 清单是对「这一处用了什么」的事实记录，不是一成不变的白名单。
     */
    @Test
    public void everySpinnerSiteUsesThemedAdapter() throws Exception {
        String[] sites = {
                "app/src/main/java/com/lykeke/launcher/DefaultModeHelper.java",
                "app/src/main/java/com/lykeke/launcher/MusicSearchHelper.java",
                "app/src/main/java/com/lykeke/launcher/hud/HudHelper.java",
                "app/src/main/java/com/lykeke/launcher/ui/Camera360SettingsPage.java"};
        for (String site : sites) {
            String source = withoutComments(readSource(site));
            assertTrue(site + " 必须用 ThemedSpinner.adapter", source.contains("ThemedSpinner.adapter("));
            assertFalse(site + " 不许再 new 平台 ArrayAdapter",
                    source.contains("new ArrayAdapter"));
            assertFalse(site + " 不许再用平台行布局",
                    source.contains("simple_spinner_item"));
        }
    }

    /** 去掉注释行：类文档里会提到「原来用的是 ArrayAdapter」，那不是在用它。 */
    private static String withoutComments(String source) {
        StringBuilder sb = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                continue;
            }
            int comment = line.indexOf("//");
            sb.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return sb.toString();
    }

    /** 读源码文本（相对工程根）。 */
    private static String readSource(String path) throws Exception {
        java.io.File file = new java.io.File(repoRoot(), path);
        if (!file.isFile()) {
            file = new java.io.File(path);
        }
        assertTrue("找不到文件：" + path + "，当前目录 "
                + new java.io.File(".").getAbsolutePath(), file.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        assertNotNull(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 工程根：从当前目录往上找 {@code settings.gradle}。 */
    private static java.io.File repoRoot() {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new java.io.File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new java.io.File(".").getAbsoluteFile();
    }
}
