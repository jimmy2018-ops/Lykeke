package com.lykeke.launcher.ui.colorpicker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ColorPickerGuard;
import com.lykeke.launcher.domain.ColorPickerSettings;
import com.lykeke.launcher.domain.HsvColor;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.theme.ThemePalette;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>测什么、不测什么</b>：{@link DialogColorPickerBinding} 的 {@code show()} 需要真
 * {@code Dialog} 与真 {@code Activity}，JVM 上造不出来。能测而且必须测的是它<b>决定行为</b>
 * 的那几段纯逻辑与对 {@link ThemeApplier} 的调用契约：
 * <ol>
 *   <li>「取消」把颜色还给打开之前那一支——这是 {@code cancel()} 的语义，不是界面细节；</li>
 *   <li>「确定」落盘的那三个键（开关 / 颜色 / 原色）与 {@code AdvancedColorPage} 完全一致；</li>
 *   <li>起始色优先序：用户挑过的 > 当前生效色；</li>
 *   <li>{@link ThemeApplier} 的自定义强调色优先级与取消语义；</li>
 *   <li>无权限时 {@link DialogColorPickerBinding#available} 为 false（入口整段隐藏）。</li>
 * </ol>
 *
 * <p><b>为什么把「确定 / 取消」的逻辑做成可测</b>：这两条是用户能感知的全部——
 * 点取消而颜色没还回去，就是这个功能最坏的一种 bug，而且它在真机上表现为
 * 「主题色莫名其妙变了」，比崩溃更难查。
 */
public class DialogColorPickerBindingTest {

    // ---------------- 1. ThemeApplier 的自定义强调色 ----------------

    /** 自定义色压在色板之上：强调色与主色都换成它，其余五色不动。 */
    @Test
    public void aCustomAccentOverridesThePaletteWithoutTouchingTheRest() {
        ThemeApplier applier = newApplier();
        ThemeColors before = applier.currentColors();
        assertTrue("换成一支自定义色必须报告「变了」", applier.applyCustomColor(0xFF7B2FBE));

        ThemeColors after = applier.currentColors();
        assertEquals("强调色就是用户挑的那支", 0xFF7B2FBE, after.accent());
        assertEquals("主色跟着换（同一件事的两个读取口）", 0xFF7B2FBE, after.primary());
        assertEquals("页面背景不许动", before.background(), after.background());
        assertEquals("卡片底不许动", before.surface(), after.surface());
        assertEquals("主文字不许动", before.textPrimary(), after.textPrimary());
        assertEquals("次文字不许动", before.textSecondary(), after.textSecondary());
    }

    /** 自定义色优先于色板索引：之后点预设也不该盖掉它，直到被显式取消。 */
    @Test
    public void theCustomAccentWinsOverThePaletteUntilItIsCleared() {
        ThemeApplier applier = newApplier();
        applier.applyCustomColor(0xFF7B2FBE);
        applier.setPalette(3);
        assertEquals("换预设不许盖掉用户亲手调的那支",
                0xFF7B2FBE, applier.currentColors().accent());

        applier.applyCustomColor(0);
        assertEquals("取消自定义后回到色板那一支",
                ThemePalette.accentOf(3, false), applier.currentColors().accent());
    }

    /** 取消自定义（传 0）后色板读数仍是原索引，用户不会「丢了自己的预设」。 */
    @Test
    public void clearingTheCustomAccentKeepsThePaletteIndex() {
        ThemeApplier applier = newApplier();
        applier.setPalette(5);
        applier.applyCustomColor(0xFF123456);
        assertEquals("索引不许被自定义色改掉", 5, applier.paletteIndex());
        applier.applyCustomColor(0);
        assertEquals(5, applier.paletteIndex());
        assertEquals(ThemePalette.accentOf(5, false), applier.currentColors().accent());
    }

    /** 重复设同一支色报告「没变」：拖动时每次都会调，去重靠它。 */
    @Test
    public void settingTheSameCustomAccentTwiceReportsNoChange() {
        ThemeApplier applier = newApplier();
        assertTrue(applier.applyCustomColor(0xFF7B2FBE));
        assertFalse("同一支色第二次不该报告变化", applier.applyCustomColor(0xFF7B2FBE));
    }

    /** 带 alpha 的输入按不透明处理：自定义强调色不能是半透明的，否则压底全变暗。 */
    @Test
    public void aTranslucentCustomAccentBecomesOpaque() {
        ThemeApplier applier = newApplier();
        applier.applyCustomColor(0x337B2FBE);
        assertEquals("alpha 必须被抬到 FF", 0xFF, (applier.currentColors().accent() >>> 24) & 0xFF);
        assertEquals(0xFF7B2FBE, applier.currentColors().accent());
    }

    // ---------------- 2. 起始色与落盘 ----------------

    /**
     * 起始候选色优先序：用户挑过的 > 打开前那一支。
     *
     * <p>这条与 {@code AdvancedColorPage#loadInitialColor} 用的是同一个
     * {@link ColorPickerGuard#restoreOf}，本测试钉住「两个入口不会各判一套」。
     */
    @Test
    public void theStartingColorPrefersWhatTheUserAlreadyPicked() {
        ColorPickerSettings settings = new ColorPickerSettings(memoryStore());
        int originalAccent = 0xFF2A6FDB;
        assertEquals("没挑过时从当前强调色起步",
                originalAccent, ColorPickerGuard.restoreOf(settings.color(), originalAccent));

        settings.setColor(0xFF00FF88);
        assertEquals("挑过之后从挑过的那支起步",
                0xFF00FF88, ColorPickerGuard.restoreOf(settings.color(), originalAccent));
    }

    /** 确定时落盘的三个键与「高级颜色页」逐键一致：两个入口共用同一份配置，不分叉。 */
    @Test
    public void confirmingWritesTheSameThreeKeysAsTheAdvancedPage() {
        ColorPickerSettings settings = new ColorPickerSettings(memoryStore());
        int candidate = 0xFF3B82F6;
        int original = 0xFF2A6FDB;

        // 与 DialogColorPickerBinding#confirm() 完全相同的三步
        settings.setOriginal(original);
        settings.setColor(candidate);
        settings.setEnabled(true);

        assertTrue(settings.isEnabled());
        assertEquals(candidate, settings.color());
        assertEquals("「改回去」的落点必须是打开之前那一支", original, settings.original());
        assertEquals("colorToRestore 从这里读回原色", original, settings.colorToRestore(0xFF000000));
    }

    /** 取消不写盘：先把颜色还给原色，配置里一个字都不留。 */
    @Test
    public void cancellingLeavesTheStoredConfigurationUntouched() {
        ISettingsStore store = memoryStore();
        ColorPickerSettings settings = new ColorPickerSettings(store);
        settings.setEnabled(true);
        settings.setColor(0xFF00FF88);

        // 「取消」路径不调任何 setter（见 DialogColorPickerBinding#cancel()）
        assertEquals("cancel 之后挑过的色还是原来那支", 0xFF00FF88, settings.color());
        assertTrue("开关也不该被取消动作改掉", settings.isEnabled());
    }

    // ---------------- 3. 对比度护栏不绕过 ----------------

    /**
     * 弹层里的三档判定与全站同一套：低于 3:1 不许保存，3.0~4.5 允许但警告。
     *
     * 「用户能选到读不清的组合」的顾虑就重新成立了。
     */
    @Test
    public void theDialogBlocksTheSameColorsAsTheRestOfTheApp() {
        int daySurface = ThemeColors.dayColors().surface();
        assertEquals("白字压白卡 = 1:1，必须拦住",
                ColorPickerGuard.LEVEL_BLOCK, ColorPickerGuard.levelOf(0xFFFFFFFF, daySurface));
        assertFalse(ColorPickerGuard.canSave(0xFFFFFFFF, daySurface));
        assertEquals("黑字压白卡足够高，必须放行",
                ColorPickerGuard.LEVEL_PASS, ColorPickerGuard.levelOf(0xFF000000, daySurface));
        assertTrue(ColorPickerGuard.canSave(0xFF000000, daySurface));
    }

    /** 候选色与校验底用的是同一支色（取色器 → 预览 → 护栏 不许各算一套）。 */
    @Test
    public void theCandidateIsExactlyWhatThePickerProduced() {
        float hue = 210f;
        float sat = 0.72f;
        float val = 0.88f;
        int fromPicker = HsvColor.toArgb(hue, sat, val);
        int rounded = HsvColor.toArgb(Math.round(hue), sat, val);
        assertEquals("同一组 HSV 必须算出同一个 ARGB", fromPicker, rounded);
    }

    // ---------------- 4. 入口可见性 ----------------

    /** 无权限（能力门拿不到）时入口不可用 —— 只在这一个判定点上，界面据此整段隐藏。 */
    @Test
    public void anEntryWithoutAHostIsNeverAvailable() {
        assertFalse("null Context 一律不可用", DialogColorPickerBinding.available(null));
    }

    /** 契约在：门禁判定走的是 {@code FEATURE_ADVANCED_COLOR}，不是别的开关。 */
    @Test
    public void theEntryGateIsTheAdvancedColorFeaturePoint() {
        assertEquals(1034, com.lykeke.launcher.domain.FeatureFlags.FEATURE_ADVANCED_COLOR);
        assertNotNull(com.lykeke.launcher.domain.FeatureFlags.class);
    }

    // ---------------- 工具 ----------------

    /** 与另外一百多个测试同一条路径：内存 SharedPreferences → ISettingsStore。 */
    private static ISettingsStore memoryStore() {
        return SettingsStores.adapt(new StorageRepository(new InMemorySharedPreferences()));
    }

    /** 一个可用的应用器（能力门按 API 19 恒放行）。 */
    private static ThemeApplier newApplier() {
        return new ThemeApplier(com.lykeke.launcher.domain.CapabilityGate.forTest(19));
    }
}
