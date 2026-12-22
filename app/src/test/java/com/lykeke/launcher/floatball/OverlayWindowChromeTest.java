package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <ol>
 *   <li><b>小部件不许被拉伸</b>：{@link OverlayWindowChrome#fitInside} 只允许
 *       「按原尺寸放」或「等比缩小」，绝不横向纵向各拉一次；</li>
 *   <li><b>四周不留死黑边</b>：窗宽高按「内容 + 外壳」算，
 *       于是小部件四周只剩台面内边距；</li>
 *   <li><b>三段式的高度与间距</b>：标题栏 / 台面 / 操作区三段的高度与间距全部落
 *       4dp 栅格（{@code 界面规范} §3），且都在 {@code 项目约定} §2 的尺寸门槛之内。</li>
 * </ol>
 */
public class OverlayWindowChromeTest {

    /**
     * 小部件比可用空间小：<b>按原尺寸放</b>，不许放大。
     *
     */
    @Test
    public void widgetSmallerThanStageKeepsItsNaturalSize() {
        int[] fitted = OverlayWindowChrome.fitInside(200, 100, 400, 300);

        assertEquals("小部件不许被放大", 200, fitted[0]);
        assertEquals("小部件不许被放大", 100, fitted[1]);
    }

    /**
     * 小部件比可用空间大：<b>等比缩小</b>，宽高比例保持不变。
     *
     * <p>这是「不许拉伸」的核心：缩小是等比的，两个方向的缩放系数必须一致。
     */
    @Test
    public void widgetLargerThanStageIsScaledDownProportionally() {
        int[] fitted = OverlayWindowChrome.fitInside(400, 200, 200, 300);

        assertEquals("宽应缩到可用宽", 200, fitted[0]);
        assertEquals("高应按同一比例缩", 100, fitted[1]);
    }

    /** 只在一侧超限时，仍按等比缩（取两个方向的较小缩放比）。 */
    @Test
    public void oneSideOverflowStillScalesProportionally() {
        int[] fitted = OverlayWindowChrome.fitInside(400, 100, 200, 300);

        assertEquals("宽被夹到可用宽", 200, fitted[0]);
        assertEquals("高按同一比例缩", 50, fitted[1]);
    }

    /** 不知道自然尺寸（0）时原样返回，不许自己编一个尺寸。 */
    @Test
    public void unknownNaturalSizeIsPassedThrough() {
        int[] fitted = OverlayWindowChrome.fitInside(0, 0, 400, 300);

        assertEquals(0, fitted[0]);
        assertEquals(0, fitted[1]);
    }

    /** 还没量出可用空间时不缩（量出来再说）。 */
    @Test
    public void unknownAvailableSizeDoesNotScale() {
        int[] fitted = OverlayWindowChrome.fitInside(400, 200, 0, 0);

        assertEquals(400, fitted[0]);
        assertEquals(200, fitted[1]);
    }

    /** 缩放后至少 1px，不许出现 0 宽的视图。 */
    @Test
    public void scaledSizeNeverCollapsesToZero() {
        int[] fitted = OverlayWindowChrome.fitInside(4000, 4000, 10, 10);

        assertTrue("宽至少 1px", fitted[0] >= 1);
        assertTrue("高至少 1px", fitted[1] >= 1);
    }

    /**
     * 三段式的高度与间距全部落在 4dp 栅格上（{@code 界面规范} §3）。
     *
     * <p><b>焦点框描边是唯一的例外</b>：它是 2dp（§6 写死「焦点框 2dp 描边」），
     * 而 {@code 仓库校验闸门} 本身就豁免「名字里带 stroke 的条目」
     * ——描边是线条，不是留白，不该被 4dp 栅格管。所以这里把它单列。
     */
    @Test
    public void everySectionMetricIsOnTheFourDpGrid() {
        int[] metrics = {
                OverlayWindowChrome.TITLE_BAR_HEIGHT_DP,
                OverlayWindowChrome.ACTION_BAR_HEIGHT_DP,
                OverlayWindowChrome.STAGE_PADDING_DP,
                OverlayWindowChrome.SHELL_PADDING_DP,
                OverlayWindowChrome.SECTION_GAP_DP,
                OverlayWindowChrome.CLOSE_ICON_DP,
                OverlayWindowChrome.CLOSE_GLYPH_DP,
                OverlayWindowChrome.EMPTY_MARK_DP,
                OverlayWindowChrome.EMPTY_STAGE_MIN_WIDTH_DP,
                OverlayWindowChrome.EMPTY_STAGE_MIN_HEIGHT_DP,
        };
        for (int metric : metrics) {
            assertTrue("尺寸 " + metric + "dp 不在 4dp 栅格上", metric % 4 == 0);
        }
    }

    /** 焦点框 2dp（{@code 界面规范} §6「焦点框 2dp 描边 + 12%/20% 同色内侧底」）。 */
    @Test
    public void focusStrokeIsTwoDp() {
        assertEquals(2, OverlayWindowChrome.FOCUS_STROKE_DP);
    }

    /**
     * 标题栏与操作区都要达到 §5 的 48dp 可聚焦行 / 按钮下限。
     */
    @Test
    public void interactiveRowsMeetTheMinimumHeight() {
        assertTrue("标题栏至少 48dp", OverlayWindowChrome.TITLE_BAR_HEIGHT_DP >= 48);
        assertTrue("操作区至少 48dp", OverlayWindowChrome.ACTION_BAR_HEIGHT_DP >= 48);
    }

    /**
     * 描边是 dp，{@code setStroke} 吃 px：必须按 density 换算，否则 2dp 在 2x 屏上只画 1dp。
     *
     * 就是这条换算漏了。这里按三档常见车机密度逐条钉住。
     */
    @Test
    public void strokeWidthConvertsDpToPx() {
        assertEquals("mdpi 2dp = 2px", 2, OverlayWindowChrome.strokePx(2, 1.0f));
        assertEquals("2x 屏 2dp = 4px", 4, OverlayWindowChrome.strokePx(2, 2.0f));
        assertEquals("3x 屏 2dp = 6px", 6, OverlayWindowChrome.strokePx(2, 3.0f));
        assertEquals("1.5x 屏 2dp 四舍五入到 3px", 3, OverlayWindowChrome.strokePx(2, 1.5f));
    }

    /** 描边下限是 1px：0px 等于没画，任何密度下都不能出现。 */
    @Test
    public void strokeWidthNeverCollapsesToZero() {
        assertEquals("极低密度也得留 1px", 1, OverlayWindowChrome.strokePx(1, 0.5f));
        assertEquals("0dp 也留 1px", 1, OverlayWindowChrome.strokePx(0, 2.0f));
    }
}
