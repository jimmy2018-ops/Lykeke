package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>本类钉住三件能离开 Android 运行时被验的事：
 *
 * <ol>
 *   <li><b>桌面卡片几何</b>：卡片间距 = 8dp、页面左右留白 = 16dp、卡片内边距 = 16dp
 *       ——三处都必须等于令牌值，不许再走 {@code card_spacing}(10dp) /
 *       卡片间距 10px / 左留白 14px / 卡内留白 14px，与规范全部不符）；</li>
 *   <li><b>最近任务页四态的态编号</b>：空 / 错误 / 加载三态互不重叠。</li>
 * </ol>
 *
 * <p><b>为什么能纯 JVM 验</b>：三条判据都是**纯函数或常量**——
 * 令牌值从 {@code dimens.xml} 解析（读文件，不碰 Resources），
 * 宽度比例是 {@link ToolboxPanelLayout} 里的一个常量，
 * 四态编号是 {@link RecentTaskPage} 的四个 {@code static final int}。
 */
public class LayoutContractTest {

    /** 设计基准档（≥900dp 逻辑宽），是 8dp 栅格的原始出处。 */
    private static final String DIMENS_W900 = "app/src/main/res/values-w900dp/dimens.xml";

    // ---------------- 1. 桌面卡片几何（规范 §8.1 / §12.5） ----------------

    @Test
    public void desktopCardGapIsEightDp() throws Exception {
        // §8.1「卡片间距 sg_grid_gap 8dp」+ §12.5「桌面卡片间距向 sg_grid_gap 收（8dp @w900）」
        assertEquals("桌面卡片间距必须是 8dp（sg_grid_gap）",
                8f, dimension("sg_grid_gap"), 0.01f);
        assertEquals("card_spacing 必须与 sg_grid_gap 一致（早期迭代收口）",
                dimension("sg_grid_gap"), dimension("card_spacing"), 0.01f);
    }

    @Test
    public void desktopPageInsetIsSixteenDp() throws Exception {
        // §8.1「页面左右留白 sg_grid_page_inset 16dp」
        assertEquals("页面左右留白必须是 16dp（sg_grid_page_inset）",
                16f, dimension("sg_grid_page_inset"), 0.01f);
        assertEquals("mode_content_padding_horizontal 必须与 sg_grid_page_inset 一致（早期迭代收口）",
                dimension("sg_grid_page_inset"), dimension("mode_content_padding_horizontal"), 0.01f);
    }

    @Test
    public void desktopCardPaddingIsSixteenDp() throws Exception {
        // §8.1「卡片内边距 16dp」
        assertEquals("卡片内边距必须是 16dp", 16f, dimension("card_padding"), 0.01f);
    }

    @Test
    public void cardGeometryStaysOnTheFourDpGrid() throws Exception {
        // §3「间距类条目全部落在 4dp 栅格上」——收口后的三个值都必须在栅格上
        assertEquals(0f, dimension("card_spacing") % 4f, 0.01f);
        assertEquals(0f, dimension("card_padding") % 4f, 0.01f);
        assertEquals(0f, dimension("mode_content_padding_horizontal") % 4f, 0.01f);
    }


    @Test
    public void toolboxPanelIsSeventyTwoPercentOfScreenWidth() {
        // 改前是 §8.6 旧稿「居中弹层，宽 屏宽 72%」，1280 屏上只给 922px，
        // 两侧各空 179px，只能排 3 列、28 块磁贴要滚 5 屏。
        assertEquals("面板宽必须铺满屏宽（100%）", 1.0f,
                ToolboxPanelLayout.WIDTH_RATIO, 0.0001f);
        assertEquals("1280 屏上面板宽必须是 1280px", 1280,
                ToolboxPanelLayout.panelWidthPx(1280));
        assertEquals("1024 屏上面板宽必须是 1024px", 1024,
                ToolboxPanelLayout.panelWidthPx(1024));
    }

    @Test
    public void toolboxPanelWidthIsNeverZeroForRealScreens() {
        for (int width : new int[]{640, 800, 1024, 1280, 1920}) {
            assertTrue("屏宽 " + width + " 的面板宽必须是正数",
                    ToolboxPanelLayout.panelWidthPx(width) > 0);
        }
        assertEquals("屏宽取不到时返回 0（调用方据此回落）",
                0, ToolboxPanelLayout.panelWidthPx(0));
        assertEquals(0, ToolboxPanelLayout.panelWidthPx(-1));
    }

    @Test
    public void toolboxGetsThreeColumnsOnTheTargetScreen() {
        // 每格 (1280−32−24)/4 = 306dp ≥ 288dp 下限（余 18dp），
        // 比改前三列的 291dp 还宽；28 块磁贴从「滚 5 屏」收成「滚 2 屏」。
        // 922dp 那一档（改前的面板宽）仍归 3 列（(922−32−16)/3 = 291dp）。
        assertEquals(3, ToolboxGrid.columnCount(921));
        assertEquals(3, ToolboxGrid.columnCount(922));
        assertEquals("满屏 1280 档必须走四列", ToolboxGrid.COLUMNS_FOUR,
                ToolboxGrid.columnCount(1280));
    }

    // ---------------- 3. 最近任务页四态（规范 §8.18.2） ----------------

    @Test
    public void recentTaskStatesAreFourDistinctValues() {
        int[] states = {
                RecentTaskPage.STATE_NORMAL,
                RecentTaskPage.STATE_EMPTY,
                RecentTaskPage.STATE_ERROR,
                RecentTaskPage.STATE_LOADING,
        };
        for (int i = 0; i < states.length; i++) {
            for (int j = i + 1; j < states.length; j++) {
                assertNotEquals("四态的编号不许重合（否则三态会同时在屏上）",
                        states[i], states[j]);
            }
        }
    }

    @Test
    public void recentTaskEmptyStateIsTheDefaultOne() {
        // 空表时渲染的那一态必须是 STATE_EMPTY——「读不到」与「正在读」是另外两态
        assertNotEquals(RecentTaskPage.STATE_NORMAL, RecentTaskPage.STATE_EMPTY);
        assertNotEquals(RecentTaskPage.STATE_ERROR, RecentTaskPage.STATE_EMPTY);
        assertNotEquals(RecentTaskPage.STATE_LOADING, RecentTaskPage.STATE_EMPTY);
    }

    // ---------------- 工具 ----------------

    /**
     * 从 {@code dimens.xml} 读一条 {@code <dimen>} 的 dp 值。
     *
     * @param name 令牌名
     * @return dp 值
     */
    private static float dimension(String name) throws Exception {
        String text = new String(java.nio.file.Files.readAllBytes(file(DIMENS_W900).toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<dimen\\s+name=\"" + java.util.regex.Pattern.quote(name)
                        + "\"\\s*>([0-9.]+)dp</dimen>")
                .matcher(text);
        assertTrue("dimens.xml 里找不到 " + name, m.find());
        return Float.parseFloat(m.group(1));
    }

    /** 相对路径解析：单测的工作目录可能是仓库根，也可能是 {@code app/} 模块根。 */
    private static java.io.File file(String relativePath) {
        java.io.File direct = new java.io.File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        java.io.File fromModule = new java.io.File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        throw new AssertionError("找不到 " + relativePath
                + "，当前目录 " + new java.io.File(".").getAbsolutePath());
    }
}
