package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 收藏 / 歌单 / 队列三页的 UI 层静态守卫（纯 JVM，零 Android 实例化）。
 *
 * <p><b>为什么用「读源码」而不是反射</b>：反射看不出 import，也看不出
 * 「注释里被误写成代码」；这一组守卫的价值是「下次谁给 UI 页加一行
 * {@code new JsonParser()}，测试当场就红」——而不是等真机上 JSON 解析
 * 抛异常、或者更糟：UI 自己解析出一份与 Store 不同的状态。
 *
 * <p>四道守卫：
 * <ol>
 *   <li><b>UI 不许解析 JSON</b>（派单 §3.2 硬要求）；</li>
 *   <li><b>UI 不许自己算收藏状态</b>（不许出现 {@code isFavorite} 的手写判断）；</li>
 *   <li><b>UI 不许自己算队列下标</b>（顺序 / 当前项一律问 {@link PlayQueue}）；</li>
 *   <li><b>UI 不许 import data / net / domain</b>（分层红线）。</li>
 * </ol>
 */
public class MusicCollectionUiGuardTest {

    /** 本轮 UI 层新增 / 改动的文件。 */
    private static final List<String> UI_FILES = Arrays.asList(
            "MusicCollectionPageView.java",
            "MusicCollectionRows.java",
            "MusicCollectionTabs.java",
            "MusicFavoritesPageView.java",
            "MusicPlaylistsPageView.java",
            "MusicQueuePageView.java",
            "MusicLibraryPageView.java",
            "MusicLibraryRows.java");

    /** 禁止出现在 UI 层的包（分层红线：UI 只碰 {@code android.*} 与本包）。 */
    private static final String[] FORBIDDEN_IMPORTS = {
            "com.lykeke.launcher.data.",
            "com.lykeke.launcher.net.",
            "com.lykeke.launcher.domain.",
            "com.lykeke.launcher.storage.",
    };

    /** UI 里出现就说明「自己解析 JSON 了」的标志。 */
    private static final String[] JSON_MARKS = {
            "JsonParser", "JsonArray", "JsonObject", "JsonElement", "fromJson", "toJson",
    };

    // ---------------- 守卫 1：UI 不许解析 JSON ----------------

    /**
     * UI 层零 JSON 代码。
     *
     * <p>理由：解析出来的那份状态与 Store 里的那份迟早会对不上——用户点一次「收藏」，
     * 界面显示收藏了，落盘的那份没有（或反过来）。数据层解析一次，UI 只读结果。
     */
    @Test
    public void uiLayerNeverParsesJson() throws IOException {
        for (String name : UI_FILES) {
            String source = read(name);
            for (String mark : JSON_MARKS) {
                assertFalse(name + " 不许自己解析 JSON（出现 " + mark + "）",
                        containsCode(source, mark));
            }
        }
    }

    // ---------------- 守卫 2：UI 不许自己算收藏状态 ----------------

    /**
     * 收藏状态一律问 {@link FavoriteStore}，UI 不许自己判。
     *
     * <p>「这一首是不是收藏了」的真值只有一处（{@code FavoriteStore#isFavorite}）。
     * UI 自己判一遍（比如按文件名猜、按行号记），用户点一次「收藏」后
     * 两处判断不一致，界面显示的就是错的。
     */
    @Test
    public void uiLayerNeverDecidesFavoriteStateItself() throws IOException {
        for (String name : UI_FILES) {
            String source = read(name);
            // 允许「调用」isFavorite / toggle / favorites / setFavorite（那是问 Store）；
            // 不允许「自己算」——即出现 isFavorite 时必须是在调用 Store 的方法上。
            if (containsCode(source, "isFavorite")) {
                assertTrue(name + " 调 isFavorite 必须是在问 FavoriteStore",
                        source.contains("FavoriteStore") || source.contains("favorites()")
                                || source.contains("toggle(") || source.contains("setFavorite("));
            }
        }
    }

    // ---------------- 守卫 3：UI 不许自己算队列下标 ----------------

    /**
     * 队列的顺序与当前项一律问 {@link PlayQueue}。
     *
     * <p>UI 自己维护一份「当前第几首」与 {@code PlayQueue#index()} 就会漂：
     * 移除当前曲后 {@code PlayQueue} 会把游标指到后一首，UI 那份不知道，
     * 高亮就停在已经不在队列里的那一行。
     */
    @Test
    public void uiLayerNeverKeepsItsOwnQueueCursor() throws IOException {
        String source = read("MusicQueuePageView.java");
        // 队列页不许自己存一个「当前下标」字段。
        //
        // 匹配用**正则**而不是子串：子串 `private int index` 会把
        // `private int indexOf(String path)` 这类**方法名**误判成字段（假红）。
        // 而字段声明的真实形态有很多种：
        //   private int index;            private int index = 0;
        //   private final int index;      private static int index;
        //   private int   index;          （多个空格）
        // 所以按「可见性/修饰符 + int + 名字 + 不是方法调用」来匹配。
        Pattern cursorField = Pattern.compile(
                "\\bprivate\\s+(?:static\\s+|final\\s+|volatile\\s+|transient\\s+)*"
                        + "int\\s+(?:index|currentIndex|cursor|queueIndex|nowIndex)\\b\\s*(?:[;=,)])");
        for (String line : codeLines(source)) {
            assertFalse("队列页不许自己记当前下标（队列的真值是 PlayQueue#index）：" + line.trim(),
                    cursorField.matcher(line).find());
        }
        // 读当前项只能问 PlayQueue。
        assertTrue("队列页当前项必须问 PlayQueue#index / #current",
                source.contains("queue.index()") || source.contains("queue.current()"));
    }

    // ---------------- 守卫 4：分层 ----------------

    /**
     * UI 层不许 import {@code data} / {@code net} / {@code domain} / {@code storage}。
     *
     * <p>UI 要读收藏 / 歌单 / 队列，走的是 {@code music} 包里的 Store 工厂
     * （{@code MusicStores}），不是数据层的落盘源。直连 {@code storage} 等于
     * UI 自己管落盘，绕开了「一份数据一个出处」。
     */
    @Test
    public void uiLayerImportsNothingForbidden() throws IOException {
        for (String name : UI_FILES) {
            String source = read(name);
            for (String line : source.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("import ")) {
                    continue;
                }
                for (String forbidden : FORBIDDEN_IMPORTS) {
                    assertFalse(name + " 不许 import " + forbidden + "：" + trimmed,
                            trimmed.contains(forbidden));
                }
            }
        }
    }

    // ---------------- 工具 ----------------

    /** 读一个源文件（相对工程根）。 */
    private static String read(String name) throws IOException {
        File file = new File(repoRoot(),
                "app/src/main/java/com/lykeke/launcher/music/" + name);
        assertTrue("找不到被检查的源文件：" + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 工程根（从本类的位置往上找 {@code app} 目录）。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir"));
        for (int i = 0; i < 6 && dir != null; i++) {
            if (new File(dir, "app/src/main/java").isDirectory()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(System.getProperty("user.dir"));
    }

    /**
     * 源码里有没有这段标志（<b>忽略注释</b>）。
     *
     * <p>为什么忽略注释：类注释里写「本页不解析 JSON」也算命中就成了假阳性。
     */
    private static boolean containsCode(String source, String mark) {
        for (String line : codeLines(source)) {
            if (line.contains(mark)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把源码拆成行，**去掉注释行与注释块**。
     *
     * <p>为什么单独拆出来：好几处守卫都要「只看代码、不看注释」，
     * 各写一遍就会各漏一遍。
     */
    private static List<String> codeLines(String source) {
        List<String> out = new ArrayList<String>();
        boolean inBlock = false;
        for (String raw : source.split("\n")) {
            String trimmed = raw.trim();
            if (inBlock) {
                if (trimmed.contains("*/")) {
                    inBlock = false;
                }
                continue;
            }
            if (trimmed.startsWith("/*")) {
                if (!trimmed.contains("*/")) {
                    inBlock = true;
                }
                continue;
            }
            if (trimmed.startsWith("//") || trimmed.startsWith("*")) {
                continue;
            }
            out.add(raw);
        }
        return out;
    }

    /** 供其它测试复用：UI 文件清单。 */
    static List<String> uiFiles() {
        return new ArrayList<String>(UI_FILES);
    }
}
