package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * <p>派单要求的三条覆盖：①日档与夜档返回<b>不同</b>颜色、且都非 0；
 * ②非法 mode（-1 / 99）按日间处理、不抛异常；③{@code ToolboxGrid.setDayNightMode}
 * 能遍历到全部磁贴。JVM 上拿不到真的 {@code Resources}，也 new 不出 View，
 * 所以拆成三层，逐层逼近真机口径：</p>
 *
 * <ol>
 *   <li><b>映射层</b>：直接断言 {@link ToolboxTileColors} 的「档位 → 颜色资源 id」
 *       纯函数——两档必须不同、必须是不同资源，非法档必须与日间档完全一致；</li>
 *   <li><b>资源层</b>：解析 {@code res/values/colors.xml}，把上一步拿到的资源名
 *       落成真实 ARGB，断言两档色值确实不同、且都没有退回透明（0 / 全透明）；</li>
 *   <li><b>单一来源层</b>：核对源码文本——{@link ToolboxTileView} 里不许出现
 *       {@code if (night) R.color.x else R.color.y} 这种第二份映射，
 *       磁贴布局里不许再写死文字色。</li>
 * </ol>
 *
 * <p>第 3 层是这轮最容易回退的地方：下次有人「顺手在磁贴里 if 一下」，
 * 这条断言会立刻红。</p>
 */
public class ToolboxTileColorsTest {

    private static final String COLORS_XML = "app/src/main/res/values/colors.xml";
    private static final String TILE_VIEW =
            "app/src/main/java/com/lykeke/launcher/ui/ToolboxTileView.java";
    private static final String TILE_LAYOUT = "app/src/main/res/layout/view_toolbox_tile.xml";

    private static final int DAY = DayNightHelper.MODE_DAY;
    private static final int NIGHT = DayNightHelper.MODE_NIGHT;

    /** 非法档：未判定、越界各一个，两者都必须按日间处理。 */
    private static final int[] ILLEGAL_MODES = {
            DayNightHelper.MODE_UNSET, -7, 2, 99, Integer.MIN_VALUE, Integer.MAX_VALUE};

    // ---------------- 1. 映射层：档位 → 颜色资源 ----------------

    @Test
    public void dayAndNightResolveToDifferentFillResources() {
        assertNotEquals("磁贴底两档必须是两个不同资源",
                ToolboxTileColors.fillColorRes(DAY), ToolboxTileColors.fillColorRes(NIGHT));
    }

    @Test
    public void dayAndNightResolveToDifferentStrokeResources() {
        assertNotEquals(ToolboxTileColors.idleStrokeColorRes(DAY),
                ToolboxTileColors.idleStrokeColorRes(NIGHT));
    }

    @Test
    public void dayAndNightResolveToDifferentTitleResources() {
        assertNotEquals(ToolboxTileColors.titleColorRes(DAY),
                ToolboxTileColors.titleColorRes(NIGHT));
    }

    @Test
    public void dayAndNightResolveToDifferentStatusResources() {
        assertNotEquals(ToolboxTileColors.statusColorRes(DAY),
                ToolboxTileColors.statusColorRes(NIGHT));
    }

    @Test
    public void focusStrokeIsNotWeakenedAtNight() {
        // §9 红线 2：焦点描边 2dp（宽度不由本类管），夜间档颜色必须是既有强调色档，
        // 且不许与常态描边同色——同色就等于把焦点框抹掉了
        assertNotEquals("焦点描边不能与常态描边同色",
                ToolboxTileColors.focusStrokeColorRes(NIGHT),
                ToolboxTileColors.idleStrokeColorRes(NIGHT));
        assertEquals(R.color.sg_focus_ring_night, ToolboxTileColors.focusStrokeColorRes(NIGHT));
    }

    /**
     *
     * <p>改前这一支取的是两支蓝（{@code card_stroke_focused_light} / {@code focus_border}）——
     * §6.2 明写「不用旧的 focus_border（#38BDF8 蓝）」，这一条一直没跟上：
     */
    @Test
    public void focusStrokeUsesTheInkRingTokenInBothTiers() {
        assertEquals("日间焦点框必须是纯黑（sg_focus_ring_day）",
                R.color.sg_focus_ring_day, ToolboxTileColors.focusStrokeColorRes(DAY));
        assertEquals("夜间焦点框必须是纯白（sg_focus_ring_night）",
                R.color.sg_focus_ring_night, ToolboxTileColors.focusStrokeColorRes(NIGHT));
        assertNotEquals("焦点框不许再用旧的那支蓝（#38BDF8）",
                R.color.focus_border, ToolboxTileColors.focusStrokeColorRes(NIGHT));
        assertNotEquals("日间焦点框也不许用深青那一支",
                R.color.card_stroke_focused_light, ToolboxTileColors.focusStrokeColorRes(DAY));
    }

    @Test
    public void everyMappingReturnsANonZeroResourceId() {
        int[] modes = {DAY, NIGHT};
        for (int mode : modes) {
            assertNotEquals("fill 资源 id 不许是 0", 0, ToolboxTileColors.fillColorRes(mode));
            assertNotEquals(0, ToolboxTileColors.idleStrokeColorRes(mode));
            assertNotEquals(0, ToolboxTileColors.focusStrokeColorRes(mode));
            assertNotEquals(0, ToolboxTileColors.titleColorRes(mode));
            assertNotEquals(0, ToolboxTileColors.statusColorRes(mode));
            assertNotEquals(0, ToolboxTileColors.contentTextColorRes(mode));
            assertNotEquals(0, ToolboxTileColors.contentMutedTextColorRes(mode));
        }
    }

    // ---------------- 2. 非法档按日间处理，不抛异常 ----------------

    @Test
    public void illegalModesFallBackToDayForEveryMapping() {
        for (int mode : ILLEGAL_MODES) {
            assertEquals("非法档 " + mode + " 的磁贴底必须等于日间档",
                    ToolboxTileColors.fillColorRes(DAY), ToolboxTileColors.fillColorRes(mode));
            assertEquals(ToolboxTileColors.idleStrokeColorRes(DAY),
                    ToolboxTileColors.idleStrokeColorRes(mode));
            assertEquals(ToolboxTileColors.focusStrokeColorRes(DAY),
                    ToolboxTileColors.focusStrokeColorRes(mode));
            assertEquals(ToolboxTileColors.titleColorRes(DAY),
                    ToolboxTileColors.titleColorRes(mode));
            assertEquals(ToolboxTileColors.statusColorRes(DAY),
                    ToolboxTileColors.statusColorRes(mode));
            assertEquals(ToolboxTileColors.contentSurfaceRes(DAY),
                    ToolboxTileColors.contentSurfaceRes(mode));
        }
    }

    @Test
    public void illegalModesNeverThrow() {
        for (int mode : ILLEGAL_MODES) {
            // 无 Resources 的纯 JVM 态：返回 0 而不是抛异常（首帧拿不到资源也不许崩）
            assertEquals(0, ToolboxTileColors.fillColor(null, mode));
            assertEquals(0, ToolboxTileColors.idleStrokeColor(null, mode));
            assertEquals(0, ToolboxTileColors.focusStrokeColor(null, mode));
            assertEquals(0, ToolboxTileColors.titleColor(null, mode));
            assertEquals(0, ToolboxTileColors.statusColor(null, mode));
        }
    }

    @Test
    public void nightContentSurfaceDropsTheInnerPanelAndDayKeepsIt() {
        // 天气与系统设置两块已迁进色板、不再垫。
        //
        // 嵌一块 #27273B 深底，一张卡里黑白混杂——用户说的「颜色不统一」就是这个。
        // 现在两档都垫，但底跟着档走：日间浅灰、夜间深底，两档不再是同一个 drawable。
        assertNotEquals("两档都垫面板，但必须是两个不同的底",
                ToolboxTileColors.contentSurfaceRes(DAY),
                ToolboxTileColors.contentSurfaceRes(NIGHT));
        assertNotEquals("两档都不许返回 0（0 等于撤掉面板，文字会糊在磁贴底上）",
                0, ToolboxTileColors.contentSurfaceRes(DAY));
        assertNotEquals("夜间档也要垫面板",
                0, ToolboxTileColors.contentSurfaceRes(NIGHT));
    }


    @Test
    public void contentTextColorsDifferBetweenDayAndNight() {
        // 内容区文字从「业务侧写死的浅色」迁进色板后，必须真的跟着档位走：
        // 日间深字压浅磁贴、夜间浅字压深磁贴，两档不许同色
        assertNotEquals("内容区正文两档必须是两个颜色",
                ToolboxTileColors.contentTextColorRes(DAY),
                ToolboxTileColors.contentTextColorRes(NIGHT));
        assertNotEquals("内容区次文字两档必须是两个颜色",
                ToolboxTileColors.contentMutedTextColorRes(DAY),
                ToolboxTileColors.contentMutedTextColorRes(NIGHT));
    }

    @Test
    public void contentTextColorsFallBackToDayForIllegalModes() {
        for (int mode : ILLEGAL_MODES) {
            assertEquals(ToolboxTileColors.contentTextColorRes(DAY),
                    ToolboxTileColors.contentTextColorRes(mode));
            assertEquals(ToolboxTileColors.contentMutedTextColorRes(DAY),
                    ToolboxTileColors.contentMutedTextColorRes(mode));
        }
    }

    @Test
    public void contentTextColorsComeFromTheExistingPalette() throws Exception {
        Document colors = parse(COLORS_XML);
        for (int mode : new int[]{DAY, NIGHT}) {
            for (int id : new int[]{
                    ToolboxTileColors.contentTextColorRes(mode),
                    ToolboxTileColors.contentMutedTextColorRes(mode)}) {
                assertTrue("内容区文字色必须复用既有色板，不许新造色值",
                        findArgb(colors, nameOf(id)) != null);
            }
        }
    }

    // ---------------- 3. 资源层：两档真实色值不同且不透明 ----------------

    @Test
    public void dayAndNightFillColorsDifferInTheRealPalette() throws Exception {
        Document colors = parse(COLORS_XML);
        String dayRes = nameOf(ToolboxTileColors.fillColorRes(DAY));
        String nightRes = nameOf(ToolboxTileColors.fillColorRes(NIGHT));
        long day = argb(colors, dayRes);
        long night = argb(colors, nightRes);
        assertNotEquals(dayRes + " 与 " + nightRes + " 必须是两个色值", day, night);
        assertTrue("磁贴底不许是全透明的死色", alphaOf(day) > 0 && alphaOf(night) > 0);
        // §3 半透明红线：不透明度不低于 85%（E6 = 230/255 ≈ 90%）
        assertTrue("日间磁贴底不透明度不足 85%", alphaOf(day) >= 0xE6);
        assertTrue("夜间磁贴底不透明度不足 85%", alphaOf(night) >= 0xE6);
    }

    @Test
    public void everyMappedColorExistsInThePaletteExactlyOnce() throws Exception {
        Document colors = parse(COLORS_XML);
        List<Integer> ids = new ArrayList<Integer>();
        for (int mode : new int[]{DAY, NIGHT}) {
            ids.add(ToolboxTileColors.fillColorRes(mode));
            ids.add(ToolboxTileColors.idleStrokeColorRes(mode));
            ids.add(ToolboxTileColors.focusStrokeColorRes(mode));
            ids.add(ToolboxTileColors.titleColorRes(mode));
            ids.add(ToolboxTileColors.statusColorRes(mode));
        }
        for (int id : ids) {
            NamedValue found = findArgb(colors, nameOf(id));
            assertTrue("色板里找不到映射用到的颜色（或不止一处定义）", found != null);
        }
    }

    @Test
    public void deadSingleTierTileColorsAreGone() throws Exception {
        String colors = read(COLORS_XML);
        assertFalse("toolbox_tile_fill 已是死资源，应当删除",
                colors.contains("name=\"toolbox_tile_fill\""));
        assertFalse("toolbox_tile_stroke 已是死资源，应当删除",
                colors.contains("name=\"toolbox_tile_stroke\""));
    }

    // ---------------- 4. 单一来源：磁贴里不许有第二份映射 ----------------

    @Test
    public void tileViewHasNoInlineDayNightColorBranch() throws Exception {
        // 注释里点名「不许写 if (night) R.color.x else R.color.y」是文档，不是代码；
        // 剥掉注释行再查，避免文档替代码背锅、也避免文档一改测试就绿/红
        String code = stripComments(read(TILE_VIEW));
        assertFalse("ToolboxTileView 里必须走 ToolboxTileColors 一处映射，"
                        + "不许自己写 if (night) R.color.x else R.color.y",
                code.contains("R.color."));
        assertTrue("取色必须经过 ToolboxTileColors",
                code.contains("ToolboxTileColors."));
    }

    @Test
    public void tileViewColorsAreNotFinalFields() throws Exception {
        // final 字段构造后不可变，setDayNightMode 就无从生效
        String source = read(TILE_VIEW);
        assertFalse("colorFill 不许是 final", source.contains("final int colorFill"));
        assertFalse("colorIdleStroke 不许是 final",
                source.contains("final int colorIdleStroke"));
        assertFalse("colorFocus 不许是 final", source.contains("final int colorFocus"));
    }

    @Test
    public void tileLayoutHasNoHardCodedTextColors() throws Exception {
        // 布局写死一个档位的文字色，等于在布局里藏第二份配色真相
        String layout = read(TILE_LAYOUT);
        assertFalse("磁贴布局不许写死文字色（由 setDayNightMode 运行期刷）",
                layout.contains("android:textColor="));
    }

    // ---------------- 工具 ----------------

    private static String read(String path) throws Exception {
        byte[] bytes = java.nio.file.Files.readAllBytes(file(path).toPath());
        return new String(bytes, java.nio.charset.Charset.forName("UTF-8"));
    }

    /** 剥掉行注释与块注释，只留可执行代码。 */
    static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean inBlock = false;
        String[] lines = source.split("\n", -1);
        for (String line : lines) {
            String trimmed = line.trim();
            if (inBlock) {
                int end = trimmed.indexOf("*/");
                if (end < 0) {
                    out.append('\n');
                    continue;
                }
                inBlock = false;
                trimmed = trimmed.substring(end + 2);
            }
            if (trimmed.startsWith("/*")) {
                int end = trimmed.indexOf("*/");
                if (end < 0) {
                    inBlock = true;
                    out.append('\n');
                    continue;
                }
                trimmed = trimmed.substring(end + 2);
            }
            if (trimmed.startsWith("//")) {
                out.append('\n');
                continue;
            }
            int lineComment = trimmed.indexOf("//");
            if (lineComment >= 0) {
                trimmed = trimmed.substring(0, lineComment);
            }
            out.append(trimmed).append('\n');
        }
        return out.toString();
    }

    private static Document parse(String path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        return factory.newDocumentBuilder().parse(file(path));
    }

    /**
     * 相对路径解析：单测的当前目录可能是仓库根，也可能是 {@code app/} 模块根
     * （Gradle 的 workingDir 随调用方式变，实测存在两种）。两处都试一遍，
     * 都找不到直接让断言红——不许静默跳过。
     */
    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        throw new AssertionError("找不到 " + relativePath
                + "，当前目录 " + new File(".").getAbsolutePath());
    }

    /** 资源 id → {@code R.color} 里的字段名；名字变了测试跟着走，不写死字符串。 */
    private static String nameOf(int colorRes) throws Exception {
        java.lang.reflect.Field[] fields = R.color.class.getDeclaredFields();
        for (java.lang.reflect.Field f : fields) {
            if (f.getInt(null) == colorRes) {
                return f.getName();
            }
        }
        throw new AssertionError("R.color 里找不到 id " + colorRes);
    }

    private static NamedValue findArgb(Document colors, String name) {
        NodeList nodes = colors.getElementsByTagName("color");
        NamedValue hit = null;
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            if (!name.equals(e.getAttribute("name"))) {
                continue;
            }
            if (hit != null) {
                return null;      // 定义了两次：也算找不到唯一来源
            }
            hit = new NamedValue(e.getTextContent().trim());
        }
        return hit;
    }

    private static long argb(Document colors, String name) {
        NamedValue found = findArgb(colors, name);
        assertTrue("色板缺少颜色 " + name, found != null);
        return found.argb();
    }

    private static int alphaOf(long argb) {
        return (int) ((argb >> 24) & 0xFF);
    }

    /** 色板里的一条颜色：解析成 ARGB 整数，格式不对直接判失败。 */
    private static final class NamedValue {

        private final String text;

        NamedValue(String text) {
            this.text = text;
        }

        long argb() {
            String hex = text.startsWith("#") ? text.substring(1) : text;
            assertTrue("颜色值必须是 8 位 ARGB 或 6 位 RGB：" + text,
                    hex.length() == 8 || hex.length() == 6);
            long value = Long.parseLong(hex, 16);
            return hex.length() == 6 ? value | 0xFF000000L : value;
        }
    }
}
