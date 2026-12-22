package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么要单独测夹取</b>：落盘值可能是旧版本写的、也可能是手改的。
 * 越界样式直接喂给绘制代码就是「什么都不画」，越界时长直接喂给 {@code postDelayed}
 * 就是「展开后立刻被收掉」。夹取规则因此只允许有一处实现（{@link DockOverlayStyle}），
 * 这条测试就是它的守卫。
 */
public class DockOverlayStyleTest {

    // ---------------- 样式三档 ----------------

    @Test
    public void clampKeepsEveryLegalStyle() {
        assertEquals(DockOverlayStyle.STYLE_TRANSPARENT,
                DockOverlayStyle.clampStyle(DockOverlayStyle.STYLE_TRANSPARENT));
        assertEquals(DockOverlayStyle.STYLE_SEMI,
                DockOverlayStyle.clampStyle(DockOverlayStyle.STYLE_SEMI));
        assertEquals(DockOverlayStyle.STYLE_GRADIENT,
                DockOverlayStyle.clampStyle(DockOverlayStyle.STYLE_GRADIENT));
    }

    @Test
    public void clampFallsBackToDefaultForOverflow() {
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, DockOverlayStyle.clampStyle(-1));
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, DockOverlayStyle.clampStyle(-99));
        assertEquals(DockOverlayStyle.DEFAULT_STYLE,
                DockOverlayStyle.clampStyle(DockOverlayStyle.STYLE_COUNT));
        assertEquals(DockOverlayStyle.DEFAULT_STYLE, DockOverlayStyle.clampStyle(99));
    }

    /** 三档的「有多实」必须是严格递增：透明 < 半透明 < 渐变。 */
    @Test
    public void baseAlphaIncreasesWithStyle() {
        float transparent = DockOverlayStyle.baseAlpha(DockOverlayStyle.STYLE_TRANSPARENT);
        float semi = DockOverlayStyle.baseAlpha(DockOverlayStyle.STYLE_SEMI);
        float gradient = DockOverlayStyle.baseAlpha(DockOverlayStyle.STYLE_GRADIENT);

        assertTrue("透明档必须最淡", transparent < semi);
        assertTrue("渐变档必须最实", semi < gradient);
        assertTrue("不透明度必须落在 0~1", transparent >= 0f && gradient <= 1f);
    }

    /** 越界样式的不透明度按默认档算，绝不出现「越界 → 0」把底画成完全透明。 */
    @Test
    public void baseAlphaOfOverflowUsesDefaultStyle() {
        assertEquals(DockOverlayStyle.baseAlpha(DockOverlayStyle.DEFAULT_STYLE),
                DockOverlayStyle.baseAlpha(-7), 0f);
        assertEquals(DockOverlayStyle.baseAlpha(DockOverlayStyle.DEFAULT_STYLE),
                DockOverlayStyle.baseAlpha(7), 0f);
    }

    @Test
    public void onlyGradientStyleIsGradient() {
        assertTrue(DockOverlayStyle.isGradient(DockOverlayStyle.STYLE_GRADIENT));
        assertFalse(DockOverlayStyle.isGradient(DockOverlayStyle.STYLE_TRANSPARENT));
        assertFalse(DockOverlayStyle.isGradient(DockOverlayStyle.STYLE_SEMI));
        assertFalse("越界按默认档，默认档不是渐变",
                DockOverlayStyle.isGradient(DockOverlayStyle.DEFAULT_STYLE + 99));
    }

    // ---------------- 自动收回时长 ----------------

    @Test
    public void defaultAutoCollapseIsFiveSeconds() {
        assertEquals("派单写死 5 秒", 5000L, DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS);
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS,
                DockOverlayStyle.clampAutoCollapseMs(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS));
    }

    @Test
    public void zeroAndNegativeFallBackToDefault() {
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS,
                DockOverlayStyle.clampAutoCollapseMs(0L));
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS,
                DockOverlayStyle.clampAutoCollapseMs(-1L));
    }

    @Test
    public void tooShortFallsBackToDefault() {
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_DEFAULT_MS,
                DockOverlayStyle.clampAutoCollapseMs(DockOverlayStyle.AUTO_COLLAPSE_MIN_MS - 1));
    }

    @Test
    public void tooLongIsClampedToTheUpperBound() {
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_MAX_MS,
                DockOverlayStyle.clampAutoCollapseMs(Long.MAX_VALUE));
    }

    @Test
    public void legalRangeIsKeptAsIs() {
        long legal = DockOverlayStyle.AUTO_COLLAPSE_MIN_MS;
        assertEquals(legal, DockOverlayStyle.clampAutoCollapseMs(legal));
        assertEquals(DockOverlayStyle.AUTO_COLLAPSE_MAX_MS,
                DockOverlayStyle.clampAutoCollapseMs(DockOverlayStyle.AUTO_COLLAPSE_MAX_MS));
    }

    // ---------------- 槽位上限 ----------------

    @Test
    public void slotCountIsCappedAtFour() {
        assertEquals("与底栏应用槽位同一个上限", 4, DockOverlayStyle.MAX_APP_SLOTS);
        assertEquals(0, DockOverlayStyle.slotCount(0));
        assertEquals(3, DockOverlayStyle.slotCount(3));
        assertEquals(4, DockOverlayStyle.slotCount(4));
        assertEquals("多出来的丢掉，不挤爆一行", 4, DockOverlayStyle.slotCount(9));
    }

    @Test
    public void negativeSlotCountIsZero() {
        assertEquals(0, DockOverlayStyle.slotCount(-3));
    }

    /** 三档标签必须齐全、互不相同——少一档界面上就会有两个按钮一个意思。 */
    @Test
    public void everyStyleHasLabel() {
        int transparent = DockOverlaySettingsPage.styleLabelOf(DockOverlayStyle.STYLE_TRANSPARENT);
        int semi = DockOverlaySettingsPage.styleLabelOf(DockOverlayStyle.STYLE_SEMI);
        int gradient = DockOverlaySettingsPage.styleLabelOf(DockOverlayStyle.STYLE_GRADIENT);
        assertTrue(transparent != 0 && semi != 0 && gradient != 0);
        assertTrue(transparent != semi);
        assertTrue(semi != gradient);
        assertTrue(transparent != gradient);
    }
}
