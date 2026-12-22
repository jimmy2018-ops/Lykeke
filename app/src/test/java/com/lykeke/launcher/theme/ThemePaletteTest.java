package com.lykeke.launcher.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Test;

/**
 *
 * <p>覆盖派单要求的三条：<b>色板索引落盘</b>、<b>越界兜底</b>、<b>对比度计算</b>；
 * 另外加一条本轮真正的风险点：<b>换色板之后日夜档判定仍然准确</b>
 * （{@code PageNightMode} / {@code PageThemeBinder} 原来靠颜色比对反推档位）。
 */
public class ThemePaletteTest {

    /** 日间卡片底（{@code colors.xml} 的 {@code card_bg_light_alpha} 合成结果）。 */
    private static final int DAY_CARD = 0xFFFFFFFF;

    /** 日间页根。 */
    private static final int DAY_ROOT = 0xFFF2F3F5;

    /** 夜间卡片底（{@code ThemeColors.nightColors().surface()}）。 */
    private static final int NIGHT_CARD = 0xFF141923;

    /** 夜间页根。 */
    private static final int NIGHT_ROOT = 0xFF0A0D14;

    private static ISettingsStore store(InMemorySharedPreferences prefs) {
        return com.lykeke.launcher.domain.SettingsStores.adapt(
                new StorageRepository(prefs));
    }

    // ---------------- 1. 色板规模与出厂档 ----------------

    @Test
    public void paletteHasTenEntries() {
        assertEquals("派单要求 8~12 个，取中间偏少的 10", 10, ThemePalette.size());
    }

    @Test
    public void defaultIndexOfFactoryColorsMatchesThemeColors() {
        ThemeColors day = ThemePalette.apply(ThemeColors.dayColors(),
                ThemePalette.DEFAULT_INDEX, false);
        assertEquals("出厂档必须与 dayColors() 逐字节相同，否则升级后界面会变",
                ThemeColors.dayColors(), day);

        ThemeColors night = ThemePalette.apply(ThemeColors.nightColors(),
                ThemePalette.DEFAULT_INDEX, true);
        assertEquals("出厂档必须与 nightColors() 逐字节相同",
                ThemeColors.nightColors(), night);
    }

    @Test
    public void factoryIndexKeepsPrimaryUnchanged() {
        assertEquals("出厂档的日间强调色就是 ThemeColors.dayColors() 那一个",
                ThemeColors.dayColors().accent(),
                ThemePalette.entry(ThemePalette.DEFAULT_INDEX).day());
        assertEquals("出厂档的夜间强调色就是 ThemeColors.nightColors() 那一个",
                ThemeColors.nightColors().accent(),
                ThemePalette.entry(ThemePalette.DEFAULT_INDEX).night());
    }

    // ---------------- 2. 每支色都过对比度 ----------------

    @Test
    public void everyDayAccentPassesTextContrastOnLightBackgrounds() {
        for (int i = 0; i < ThemePalette.size(); i++) {
            ThemePalette.Entry entry = ThemePalette.entry(i);
            double onCard = ColorContrast.ratio(entry.day(), DAY_CARD);
            double onRoot = ColorContrast.ratio(entry.day(), DAY_ROOT);
            assertTrue("日间第 " + i + " 支「" + entry.name() + "」压白卡只有 "
                    + onCard + ":1，低于 4.5", onCard >= ColorContrast.TEXT_MIN);
            assertTrue("日间第 " + i + " 支「" + entry.name() + "」压页根只有 "
                    + onRoot + ":1，低于 3.0", onRoot >= ColorContrast.STATE_MIN);
        }
    }

    @Test
    public void everyNightAccentPassesTextContrastOnDarkBackgrounds() {
        for (int i = 0; i < ThemePalette.size(); i++) {
            ThemePalette.Entry entry = ThemePalette.entry(i);
            double onCard = ColorContrast.ratio(entry.night(), NIGHT_CARD);
            double onRoot = ColorContrast.ratio(entry.night(), NIGHT_ROOT);
            assertTrue("夜间第 " + i + " 支「" + entry.name() + "」压夜间卡片只有 "
                    + onCard + ":1，低于 4.5", onCard >= ColorContrast.TEXT_MIN);
            assertTrue("夜间第 " + i + " 支「" + entry.name() + "」压夜间页根只有 "
                    + onRoot + ":1，低于 3.0", onRoot >= ColorContrast.STATE_MIN);
        }
    }

    @Test
    public void namesAreDistinctAndNonEmpty() {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (int i = 0; i < ThemePalette.size(); i++) {
            String name = ThemePalette.entry(i).name();
            assertFalse("第 " + i + " 支没有名字", name == null || name.isEmpty());
            assertTrue("色板名字重复：" + name, seen.add(name));
        }
    }

    // ---------------- 3. 越界兜底 ----------------

    @Test
    public void normalizeFallsBackToDefault() {
        assertEquals(ThemePalette.DEFAULT_INDEX, ThemePalette.normalize(-1));
        assertEquals(ThemePalette.DEFAULT_INDEX, ThemePalette.normalize(999));
        assertEquals(ThemePalette.DEFAULT_INDEX, ThemePalette.normalize(
                ThemePalette.size()));
    }

    @Test
    public void entryOfOutOfRangeIndexDoesNotThrow() {
        assertNotNull(ThemePalette.entry(-5));
        assertNotNull(ThemePalette.entry(5000));
        assertEquals(ThemePalette.entry(ThemePalette.DEFAULT_INDEX).name(),
                ThemePalette.entry(5000).name());
    }

    @Test
    public void indexCyclesWrapAround() {
        assertEquals(1, ThemePalette.next(0));
        assertEquals("最后一支之后回到第一支", 0, ThemePalette.next(ThemePalette.size() - 1));
        assertEquals("第一支之前回到最后一支",
                ThemePalette.size() - 1, ThemePalette.previous(0));
        assertEquals(0, ThemePalette.previous(1));
    }

    @Test
    public void cyclesFromInvalidIndexStartAtDefault() {
        assertEquals("越界先归一到出厂档再走一格", 1, ThemePalette.next(999));
        assertEquals("负数同样先归一到出厂档", 1, ThemePalette.next(-1));
        assertEquals("越界先归一到出厂档再退一格（末位环绕）",
                ThemePalette.size() - 1, ThemePalette.previous(999));
        assertEquals(ThemePalette.size() - 1, ThemePalette.previous(-1));
    }

    // ---------------- 4. apply 只换强调色 ----------------

    @Test
    public void applyReplacesAccentButKeepsBackgroundAndText() {
        ThemeColors day = ThemePalette.apply(ThemeColors.dayColors(), 5, false);
        assertEquals("页根不许动", ThemeColors.dayColors().background(), day.background());
        assertEquals("卡底不许动", ThemeColors.dayColors().surface(), day.surface());
        assertEquals("主文字不许动", ThemeColors.dayColors().textPrimary(), day.textPrimary());
        assertEquals("次文字不许动", ThemeColors.dayColors().textSecondary(), day.textSecondary());
        assertEquals("强调色必须换成第 5 支的日间色",
                ThemePalette.entry(5).day(), day.accent());
    }

    @Test
    public void applyUsesTheNightVariantForNightMode() {
        ThemeColors night = ThemePalette.apply(ThemeColors.nightColors(), 3, true);
        assertEquals(TileIndexThreeNight(), night.accent());
        assertNotEquals("日夜两支必须是不同的值，否则深浅色主题就白做了",
                ThemePalette.entry(3).day(), ThemePalette.entry(3).night());
    }

    /** 第 3 支的夜间色（写成方法避免与断言里的下标常量重复读）。 */
    private static int TileIndexThreeNight() {
        return ThemePalette.entry(3).night();
    }

    @Test
    public void applyWithNullBaseFallsBackToStandard() {
        assertEquals(ThemeColors.dayColors().background(),
                ThemePalette.apply(null, 0, false).background());
        assertEquals(ThemeColors.nightColors().background(),
                ThemePalette.apply(null, 0, true).background());
    }

    // ---------------- 5. 对比度公式自证 ----------------

    @Test
    public void identicalColorsHaveRatioOne() {
        assertEquals(1.0, ColorContrast.ratio(0xFF123456, 0xFF123456), 0.0001);
        assertEquals(1.0, ColorContrast.ratio(0xFFFFFFFF, 0xFFFFFFFF), 0.0001);
    }

    @Test
    public void blackOnWhiteIsTwentyOne() {
        assertEquals("WCAG 极值：黑压白 21:1",
                21.0, ColorContrast.ratio(0xFF000000, 0xFFFFFFFF), 0.01);
    }

    @Test
    public void ratioIsSymmetric() {
        double forward = ColorContrast.ratio(0xFF336699, 0xFFFFFFFF);
        double backward = ColorContrast.ratio(0xFFFFFFFF, 0xFF336699);
        assertEquals("前后景对调比值相同", forward, backward, 0.0001);
    }

    @Test
    public void alphaIsCompositedBeforeMeasuring() {
        // 全透明压任意底 = 底色本身，比值 1
        assertEquals(1.0, ColorContrast.ratio(0x00FFFFFF, 0xFF000000), 0.0001);
        // 半透明白压在黑上：比纯白压黑低、比纯黑压黑高
        double half = ColorContrast.ratio(0x80FFFFFF, 0xFF000000);
        assertTrue("半透明白必须被合成进来", half > 1.0 && half < 21.0);
    }

    @Test
    public void thresholdsMatchTheDocumentedValues() {
        assertEquals(4.5, ColorContrast.TEXT_MIN, 0.0001);
        assertEquals(3.0, ColorContrast.STATE_MIN, 0.0001);
        assertTrue(ColorContrast.passesText(0xFF000000, 0xFFFFFFFF));
        assertFalse(ColorContrast.passesText(0xFFFFFFFF, 0xFFFFFFFF));
        assertTrue(ColorContrast.passesState(0xFFFFFFFF, 0xFF888888));
    }

    // ---------------- 6. 落盘 ----------------

    @Test
    public void indexSurvivesSaveAndReload() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        ThemePaletteStore store = new ThemePaletteStore(store(prefs));

        assertTrue(store.saveAndVerify(4));
        assertEquals(4, store.load());
        assertEquals("只写一个整数键，不产生多余配置",
                4, prefs.getInt(ThemePaletteStore.KEY_PALETTE_INDEX, -1));
    }

    @Test
    public void outOfRangeIndexIsNormalizedBeforeWriting() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        ThemePaletteStore store = new ThemePaletteStore(store(prefs));

        assertTrue(store.save(999));
        assertEquals("闪存里不许出现越界值",
                ThemePalette.DEFAULT_INDEX,
                prefs.getInt(ThemePaletteStore.KEY_PALETTE_INDEX, -1));
        assertEquals(ThemePalette.DEFAULT_INDEX, store.load());
    }

    @Test
    public void corruptStoredValueReadsBackDefault() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putInt(ThemePaletteStore.KEY_PALETTE_INDEX, 7777).commit();
        ThemePaletteStore store = new ThemePaletteStore(store(prefs));

        assertEquals(ThemePalette.DEFAULT_INDEX, store.load());
    }

    @Test
    public void nullStorageStillWorksInMemory() {
        ThemePaletteStore store = new ThemePaletteStore(null);
        assertEquals(ThemePalette.DEFAULT_INDEX, store.load());
        assertTrue(store.save(3));
        assertEquals("没有存储源时退化成内存态，读写行为一致", 3, store.load());
    }

    // ---------------- 7. 应用器：换色板之后档位仍然准确 ----------------

    @Test
    public void paletteChangeKeepsNightModeReportedCorrectly() {
        ThemeApplier applier = new ThemeApplier(CapabilityGate.forTest(19));
        applier.onDayNightChanged(com.lykeke.launcher.daynight.DayNightHelper.MODE_NIGHT);

        assertTrue("先确认是夜间档", applier.isNight());
        assertTrue("换一支非出厂色", applier.setPalette(7));

        assertNotEquals("颜色已经不再等于任何一个常量",
                ThemeColors.nightColors(), applier.currentColors());
        assertTrue("但档位必须仍然是夜间——这正是本轮修的根因",
                applier.isNight());
    }

    @Test
    public void paletteChangeEmitsNewColors() {
        ThemeApplier applier = new ThemeApplier(CapabilityGate.forTest(19));
        final ThemeColors[] received = new ThemeColors[1];
        applier.addListener(new IThemeApplier.Listener() {
            @Override
            public void onThemeChanged(ThemeColors colors) {
                received[0] = colors;
            }
        });

        assertTrue(applier.setPalette(2));
        assertNotNull(received[0]);
        assertEquals(ThemePalette.entry(2).day(), received[0].accent());
        assertEquals(2, applier.paletteIndex());
    }

    @Test
    public void settingTheSamePaletteDoesNotRepaint() {
        ThemeApplier applier = new ThemeApplier(CapabilityGate.forTest(19));
        applier.setPalette(2);
        assertFalse("同一档不该再刷一次界面",
                applier.setPalette(2));
    }

    @Test
    public void restorePaletteIsTheStartupPath() {
        ThemeApplier applier = new ThemeApplier(CapabilityGate.forTest(19));
        applier.restorePalette(6);
        assertEquals(6, applier.paletteIndex());
        assertEquals(ThemePalette.entry(6).day(), applier.currentColors().accent());
    }

    @Test
    public void restorePaletteNormalizesDirtyValue() {
        ThemeApplier applier = new ThemeApplier(CapabilityGate.forTest(19));
        applier.restorePalette(999);
        assertEquals(ThemePalette.DEFAULT_INDEX, applier.paletteIndex());
        assertEquals("脏值必须读回出厂档，而不是崩或变出没登记的色",
                ThemeColors.dayColors(), applier.currentColors());
    }

    @Test
    public void dayNightSwitchAppliesTheSamePaletteDifferentVariant() {
        ThemeApplier applier = new ThemeApplier(CapabilityGate.forTest(19));
        applier.setPalette(1);

        applier.onDayNightChanged(com.lykeke.launcher.daynight.DayNightHelper.MODE_NIGHT);
        assertEquals("夜间用同一支色板的浅色版",
                ThemePalette.entry(1).night(), applier.currentColors().accent());
        assertTrue(applier.isNight());

        applier.onDayNightChanged(com.lykeke.launcher.daynight.DayNightHelper.MODE_DAY);
        assertEquals("日间用同一支色板的深色版",
                ThemePalette.entry(1).day(), applier.currentColors().accent());
        assertFalse(applier.isNight());
    }
}
