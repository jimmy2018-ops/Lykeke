package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.theme.ColorContrast;

import org.junit.Test;

/**
 *
 * 「无级取色必然出现读不清的组合」。因此每一套预设的每一支色都必须压在自己那套底上
 * 过对比度——正文 / 标题 ≥ 4.5:1，次要 / 强调 / 警示 ≥ 3.0:1。
 *
 * <p>对比度用 {@link ColorContrast}（与 {@code 仓库校验闸门}
 * 逐行一致的 WCAG 2.x 公式），因此脚本算出的数与本测试算出的数不会互相打架。
 */
public class DesignerPaletteTest {

    // ---------------- 1. 预设结构 ----------------

    @Test
    public void everyPresetHasNameAndTwoTracks() {
        assertTrue("至少要有出厂档", DesignerPalette.size() >= 4);
        for (int i = 0; i < DesignerPalette.size(); i++) {
            DesignerPalette.Roles roles = DesignerPalette.roles(i);
            assertTrue("第 " + i + " 套预设必须有名字", roles.name().length() > 0);
            // 日夜两套底色必须不同，否则「日夜各一支」是假的
            assertTrue("第 " + i + " 套的日夜底色不该相同",
                    roles.background(false) != roles.background(true));
            for (DesignerPalette.Role role : DesignerPalette.Role.values()) {
                assertTrue("第 " + i + " 套的 " + role + " 日间色必须不透明",
                        (DesignerPalette.colorOf(role, i, false) >>> 24) == 0xFF);
                assertTrue("第 " + i + " 套的 " + role + " 夜间色必须不透明",
                        (DesignerPalette.colorOf(role, i, true) >>> 24) == 0xFF);
            }
        }
    }

    // ---------------- 2. 对比度：每一个预设的每一支色 ----------------

    @Test
    public void everyDayColorPassesContrastOnItsOwnBackground() {
        for (int i = 0; i < DesignerPalette.size(); i++) {
            DesignerPalette.Roles roles = DesignerPalette.roles(i);
            int bg = roles.background(false);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）标题",
                    roles.title(false), bg, ColorContrast.TEXT_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）正文",
                    roles.body(false), bg, ColorContrast.TEXT_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）次要",
                    roles.muted(false), bg, ColorContrast.STATE_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）强调",
                    roles.accent(false), bg, ColorContrast.STATE_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）警示",
                    roles.alert(false), bg, ColorContrast.STATE_MIN);
        }
    }

    @Test
    public void everyNightColorPassesContrastOnItsOwnBackground() {
        for (int i = 0; i < DesignerPalette.size(); i++) {
            DesignerPalette.Roles roles = DesignerPalette.roles(i);
            int bg = roles.background(true);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）夜间标题",
                    roles.title(true), bg, ColorContrast.TEXT_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）夜间正文",
                    roles.body(true), bg, ColorContrast.TEXT_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）夜间次要",
                    roles.muted(true), bg, ColorContrast.STATE_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）夜间强调",
                    roles.accent(true), bg, ColorContrast.STATE_MIN);
            assertRatioAtLeast("第 " + i + " 套（" + roles.name() + "）夜间警示",
                    roles.alert(true), bg, ColorContrast.STATE_MIN);
        }
    }

    @Test
    public void negativeAndPositiveTracksStayApart() {
        // 日夜两套必须真的分开：同一角色在两档下的亮度差要够大，否则「切档」看不出变化
        for (int i = 0; i < DesignerPalette.size(); i++) {
            DesignerPalette.Roles roles = DesignerPalette.roles(i);
            double dayBody = ColorContrast.luminance(roles.body(false));
            double nightBody = ColorContrast.luminance(roles.body(true));
            assertTrue("第 " + i + " 套的正文日夜亮度必须拉开",
                    Math.abs(dayBody - nightBody) > 0.2);
        }
    }

    // ---------------- 3. 索引与环绕 ----------------

    @Test
    public void invalidIndexFallsBackToDefault() {
        assertEquals(DesignerPalette.DEFAULT_INDEX, DesignerPalette.normalize(-1));
        assertEquals(DesignerPalette.DEFAULT_INDEX, DesignerPalette.normalize(999));
        // 越界索引用出来的就是出厂档那一套（不是抛异常、也不是某一套没登记的色）
        assertEquals(DesignerPalette.roles(DesignerPalette.DEFAULT_INDEX).name(),
                DesignerPalette.roles(999).name());
        assertFalse(DesignerPalette.isValid(-1));
        assertFalse(DesignerPalette.isValid(DesignerPalette.size()));
        assertTrue(DesignerPalette.isValid(0));
        assertTrue(DesignerPalette.isValid(DesignerPalette.size() - 1));
    }

    @Test
    public void nextAndPreviousWrapAround() {
        int size = DesignerPalette.size();
        assertEquals(1, DesignerPalette.next(0));
        assertEquals(0, DesignerPalette.next(size - 1));
        assertEquals(size - 1, DesignerPalette.previous(0));
        assertEquals(size - 2, DesignerPalette.previous(size - 1));
        // 非法值从出厂档起步再走一档：next → 1、previous → 最后一档
        assertEquals(1, DesignerPalette.next(999));
        assertEquals(size - 1, DesignerPalette.previous(-3));
    }

    @Test
    public void colorOfRoutesEveryRoleToItsAccessor() {
        for (int i = 0; i < DesignerPalette.size(); i++) {
            DesignerPalette.Roles roles = DesignerPalette.roles(i);
            boolean[] tracks = {false, true};
            for (boolean night : tracks) {
                assertEquals(roles.title(night),
                        DesignerPalette.colorOf(DesignerPalette.Role.TITLE, i, night));
                assertEquals(roles.body(night),
                        DesignerPalette.colorOf(DesignerPalette.Role.BODY, i, night));
                assertEquals(roles.muted(night),
                        DesignerPalette.colorOf(DesignerPalette.Role.MUTED, i, night));
                assertEquals(roles.accent(night),
                        DesignerPalette.colorOf(DesignerPalette.Role.ACCENT, i, night));
                assertEquals(roles.alert(night),
                        DesignerPalette.colorOf(DesignerPalette.Role.ALERT, i, night));
                assertEquals(roles.background(night),
                        DesignerPalette.colorOf(DesignerPalette.Role.BACKGROUND, i, night));
            }
        }
    }

    /** 断言对比度达标；不达标时把实测值写进消息里，方便一眼看出差多少。 */
    private static void assertRatioAtLeast(String what, int foreground, int background,
                                           double threshold) {
        double ratio = ColorContrast.ratio(foreground, background);
        assertTrue(what + " 只有 " + String.format(java.util.Locale.US, "%.2f", ratio)
                        + ":1，低于门槛 " + threshold,
                ratio >= threshold);
    }
}
