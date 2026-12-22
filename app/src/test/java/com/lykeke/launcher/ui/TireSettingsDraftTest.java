package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.tire.TireSettings;

import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：{@code TireSettings} 的 {@code setObdAddress} / {@code setThresholds}
 * 早就写好但全仓零 UI 调用方，本轮补上设置页。页面本身要 {@code Context} 才能建，
 * 所以「四个数字怎么算合法」「显示单位和 bar 之间怎么换」全部抽在
 * {@link TireSettingsDraft} 里——本类直接测它，不 new 任何 View（本工程没有 Robolectric）。
 *
 * <p><b>合法性只有一处</b>：判据永远是 {@link TireSettings.Thresholds#isValid()}。
 * 本类同时钉住「草稿说行 = isValid 说行」，防止有人在草稿里另写一套更松或更严的规则。
 */
public class TireSettingsDraftTest {

    private static final float EPS = 0.0001f;

    // ---------------- 1. isValid 的非法组合全部被拒 ----------------

    /** 乱序（危险下限高于警告下限）：{@code isValid()} 为假，校验必须失败。 */
    @Test
    public void outOfOrderThresholdsAreRejected() {
        assertFalse("乱序必须非法", new TireSettings.Thresholds(2.6f, 2.4f, 2.8f, 3.0f).isValid());

        TireSettingsDraft.Check check = TireSettingsDraft.check(
                CardStateMapper.UNIT_BAR, "2.6", "2.4", "2.8", "3.0");
        assertFalse("乱序不许通过校验", check.ok());
        assertEquals(TireSettingsDraft.ERROR_ORDER, check.code);
        assertEquals(TireSettingsDraft.FIELD_DANGER_LOW, check.field);
        assertNull("校验失败时不许带一份可落盘的值", check.thresholds);
    }

    /** 负数与 0：{@code isValid()} 要求四条都大于 0。 */
    @Test
    public void nonPositiveThresholdsAreRejected() {
        assertFalse("负值必须非法", new TireSettings.Thresholds(-0.5f, 2.0f, 2.8f, 3.0f).isValid());
        assertFalse("0 必须非法", new TireSettings.Thresholds(0f, 2.0f, 2.8f, 3.0f).isValid());

        TireSettingsDraft.Check negative = TireSettingsDraft.check(
                CardStateMapper.UNIT_BAR, "-0.5", "2.0", "2.8", "3.0");
        assertFalse(negative.ok());
        assertEquals(TireSettingsDraft.ERROR_NOT_POSITIVE, negative.code);
        assertEquals(TireSettingsDraft.FIELD_DANGER_LOW, negative.field);

        TireSettingsDraft.Check zero = TireSettingsDraft.check(
                CardStateMapper.UNIT_BAR, "0", "2.0", "2.8", "3.0");
        assertFalse(zero.ok());
        assertEquals(TireSettingsDraft.ERROR_NOT_POSITIVE, zero.code);
    }

    /** NaN（含输入框里直接打出来的 "NaN"）：必须被挡在「不是数字」这一档，不许走到比较逻辑里。 */
    @Test
    public void notANumberIsRejectedBeforeComparing() {
        assertFalse("NaN 必须非法",
                new TireSettings.Thresholds(Float.NaN, 2.0f, 2.8f, 3.0f).isValid());

        String[] texts = {"NaN", "Infinity", "-Infinity", "", "  ", "abc", "2.4bar"};
        for (String text : texts) {
            TireSettingsDraft.Check check = TireSettingsDraft.check(
                    CardStateMapper.UNIT_BAR, text, "2.4", "2.8", "3.0");
            assertFalse("「" + text + "」不该被当成数字", check.ok());
            assertEquals("「" + text + "」应落到「不是数字」这一档",
                    TireSettingsDraft.ERROR_NOT_NUMBER, check.code);
        }
    }

    /** 相等（不严格递增）：{@code isValid()} 为假，校验必须失败并指出是哪一对。 */
    @Test
    public void equalNeighboursAreRejected() {
        assertFalse("相等必须非法", new TireSettings.Thresholds(2.0f, 2.0f, 2.8f, 3.0f).isValid());

        TireSettingsDraft.Check check = TireSettingsDraft.check(
                CardStateMapper.UNIT_BAR, "2.0", "2.0", "2.8", "3.0");
        assertFalse(check.ok());
        assertEquals(TireSettingsDraft.ERROR_ORDER, check.code);
        assertEquals(TireSettingsDraft.FIELD_DANGER_LOW, check.field);
        assertEquals(TireSettingsDraft.FIELD_WARN_LOW, check.otherField);
    }

    // ---------------- 2. 合法值真的能存 ----------------

    /** 出厂那四条（1.8 / 2.0 / 2.8 / 3.0）必须一次通过，且折算回来一位不差。 */
    @Test
    public void defaultThresholdsPassAndRoundTripExactly() {
        TireSettings.Thresholds defaults = TireSettings.Thresholds.defaults();
        TireSettingsDraft.Check check = TireSettingsDraft.check(CardStateMapper.UNIT_BAR,
                "1.8", "2.0", "2.8", "3.0");
        assertTrue("出厂值必须能存", check.ok());
        assertEquals(defaults.dangerLowBar, check.thresholds.dangerLowBar, EPS);
        assertEquals(defaults.warnLowBar, check.thresholds.warnLowBar, EPS);
        assertEquals(defaults.normalHighBar, check.thresholds.normalHighBar, EPS);
        assertEquals(defaults.warnHighBar, check.thresholds.warnHighBar, EPS);
    }

    /**
     * 显示单位是 psi 时：输入框里填的是 psi，落盘的必须是 bar。
     *
     * <p>这一条守的是「界面说 psi、盘上存 psi」这种最隐蔽的错——它能存进去、
     * 也不报错，只是分档从此全错。
     */
    @Test
    public void psiInputIsConvertedToBarBeforeStorage() {
        // 26.1 psi ≈ 1.8 bar，29.0 psi ≈ 2.0 bar，40.6 psi ≈ 2.8 bar，43.5 psi ≈ 3.0 bar
        TireSettingsDraft.Check check = TireSettingsDraft.check(CardStateMapper.UNIT_PSI,
                "26.1", "29.0", "40.6", "43.5");
        assertTrue("psi 换算后必须仍然合法：" + check.code, check.ok());

        TireSettings.Thresholds bar = check.thresholds;
        assertEquals(1.8f, bar.dangerLowBar, 0.02f);
        assertEquals(2.0f, bar.warnLowBar, 0.02f);
        assertEquals(2.8f, bar.normalHighBar, 0.02f);
        assertEquals(3.0f, bar.warnHighBar, 0.02f);
        // 落盘值恒为 bar：换算后再按 bar 读，四条线仍然严格递增
        assertTrue("换算出 bar 之后必须仍然严格递增", bar.isValid());
    }

    // ---------------- 3. 草稿与 isValid 同口径 ----------------

    /**
     * <b>核心不变式</b>：草稿说 ok，等价于「折算成 bar 之后 isValid 为真」。
     *
     * <p>抽一批边界组合逐一比对。两处若哪天分叉（例如草稿放宽成「允许相等」），
     * 这条会立刻变红——而不是等到用户存进一组自相矛盾的阈值。
     */
    @Test
    public void draftVerdictMatchesIsValidOnEverySample() {
        String[][] samples = {
                {"1.8", "2.0", "2.8", "3.0"},   // 出厂：合法
                {"1.0", "2.0", "2.8", "3.0"},   // 合法，更宽
                {"2.0", "2.0", "2.8", "3.0"},   // 相等：非法
                {"1.8", "2.0", "2.8", "2.8"},   // 上端相等：非法
                {"3.0", "2.0", "2.8", "3.2"},   // 乱序：非法
                {"1.8", "2.9", "2.8", "3.0"},   // 中间乱序：非法
                {"1.8", "2.0", "3.1", "3.0"},   // 上限高于警告上限：非法
                {"-1.0", "2.0", "2.8", "3.0"},  // 负值：非法
        };
        for (String[] sample : samples) {
            TireSettings.Thresholds direct = new TireSettings.Thresholds(
                    Float.parseFloat(sample[0]), Float.parseFloat(sample[1]),
                    Float.parseFloat(sample[2]), Float.parseFloat(sample[3]));
            TireSettingsDraft.Check check = TireSettingsDraft.check(
                    CardStateMapper.UNIT_BAR, sample[0], sample[1], sample[2], sample[3]);
            assertEquals("草稿与 isValid 对 " + describe(sample) + " 的结论必须一致",
                    direct.isValid(), check.ok());
        }
    }

    // ---------------- 4. 草稿的读写与回填 ----------------

    /** 打开页面时填进去的必须是盘上那份，不是出厂默认（否则「改了没生效」会从这里开始）。 */
    @Test
    public void draftIsFilledFromStoredThresholds() {
        TireSettings.Thresholds stored = new TireSettings.Thresholds(2.1f, 2.3f, 2.9f, 3.3f);
        TireSettingsDraft draft = new TireSettingsDraft(CardStateMapper.UNIT_BAR,
                "AA:BB:CC:DD:EE:FF", stored);
        assertEquals("AA:BB:CC:DD:EE:FF", draft.address());
        assertEquals(CardStateMapper.UNIT_BAR, draft.unit());
        assertEquals("bar", draft.unitLabel());
        assertEquals("2.1", draft.fieldText(TireSettingsDraft.FIELD_DANGER_LOW));
        assertEquals("2.3", draft.fieldText(TireSettingsDraft.FIELD_WARN_LOW));
        assertEquals("2.9", draft.fieldText(TireSettingsDraft.FIELD_NORMAL_HIGH));
        assertEquals("3.3", draft.fieldText(TireSettingsDraft.FIELD_WARN_HIGH));
    }

    /** 「恢复默认」只改草稿，回填的就是出厂那四条。 */
    @Test
    public void restoreDefaultsFillsTheFactoryFour() {
        TireSettingsDraft draft = new TireSettingsDraft(CardStateMapper.UNIT_BAR, "",
                new TireSettings.Thresholds(2.1f, 2.3f, 2.9f, 3.3f));
        draft.restoreDefaults();
        TireSettings.Thresholds defaults = TireSettings.Thresholds.defaults();
        assertEquals(format(defaults.dangerLowBar),
                draft.fieldText(TireSettingsDraft.FIELD_DANGER_LOW));
        assertEquals(format(defaults.warnHighBar),
                draft.fieldText(TireSettingsDraft.FIELD_WARN_HIGH));
        assertTrue("出厂值必须通过校验", draft.validate().ok());
    }

    /** 非法单位 / null 配置不许让页面崩，也不能算出「第四档单位」。 */
    @Test
    public void illegalUnitAndNullsFallBackToBar() {
        TireSettingsDraft draft = new TireSettingsDraft(99, null, null);
        assertEquals("非法单位按 bar 处理（与 TireSettings#unit 同口径）",
                CardStateMapper.UNIT_BAR, draft.unit());
        assertEquals("bar", draft.unitLabel());
        assertEquals("null 地址按空串", "", draft.address());
        assertEquals("null 配置按出厂阈值", "1.8",
                draft.fieldText(TireSettingsDraft.FIELD_DANGER_LOW));
    }

    /** 越界字段下标不许抛：读回来是空串，写进去被忽略。 */
    @Test
    public void outOfRangeFieldIndexIsIgnored() {
        TireSettingsDraft draft = new TireSettingsDraft(CardStateMapper.UNIT_BAR, "",
                TireSettings.Thresholds.defaults());
        assertEquals("", draft.fieldText(-1));
        assertEquals("", draft.fieldText(TireSettingsDraft.FIELD_COUNT));
        draft.setFieldText(-1, "9.9");
        draft.setFieldText(TireSettingsDraft.FIELD_COUNT, "9.9");
        assertEquals("越界写入不该改变任何真实字段", "1.8",
                draft.fieldText(TireSettingsDraft.FIELD_DANGER_LOW));
    }

    // ---------------- 5. 页面结构与接线（源码事实，不建 View） ----------------

    /**
     * 页面里的三个动作与两个写口在源码里真的被调用了。
     *
     * <p><b>这条是本轮的验收标准之一</b>：{@code setObdAddress} / {@code setThresholds}
     * 曾在全仓零调用，靠的就是「没有 UI」。这里把「页面调了它们」钉成可自动核对的事实，
     * 而不是只写在交付报告里。读源码而不是反射调方法：本工程没有 Robolectric，
     * 而这两句的存在性用文本比对已经足够精确（类名 + 方法名同时出现）。
     */
    @Test
    public void pageCallsBothWritersAndHasThreeActions() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/TireSettingsPage.java");
        assertTrue("页面必须真的调 TireSettings.setObdAddress",
                source.contains("TireSettings.setObdAddress("));
        assertTrue("页面必须真的调 TireSettings.setThresholds",
                source.contains("TireSettings.setThresholds("));
        assertTrue("地址保存后要问一句要不要重连（否则改了地址不生效）",
                source.contains("onAddressSaved()"));
        assertTrue("阈值保存后要把新线推给正在用的模型",
                source.contains("onThresholdsSaved()"));
        assertEquals("三个动作：保存地址 / 恢复默认 / 保存阈值",
                3, TireSettingsPage.actionIds().length);
        // 版面里三个按钮 id 各不相同，否则两个动作会抢同一个控件
        int[] ids = TireSettingsPage.actionIds();
        assertTrue(ids[0] != ids[1] && ids[1] != ids[2] && ids[0] != ids[2]);
        assertNotNull(TireSettingsPage.class);
    }

    /**
     * 组合根把两个写口的「生效」接到了 {@code TireHost} 的既有入口，且没有另 new 信号源。
     *
     * <p>守两件事：①保存后真的会重连 / 重算；②没有第二条建源的路径
     * ——{@code PageEntries} 里不许出现 {@code new ObdTireSignalSource} 之类。
     */
    @Test
    public void wiringUsesTireHostInsteadOfBuildingASource() throws Exception {
        String entries = read("app/src/main/java/com/lykeke/launcher/PageEntries.java");
        assertTrue("入口必须登记 btnTireSettings", entries.contains("R.id.btnTireSettings"));
        assertTrue("入口必须过能力门", entries.contains("FeatureFlags.FEATURE_TIRE_SETTINGS"));
        assertTrue("地址生效要走既有 TireHost 入口",
                entries.contains("TireHost.get(activity).restartForNewAddress()"));
        assertTrue("阈值生效要走既有 TireHost 入口",
                entries.contains("TireHost.get(activity).applyThresholds()"));
        assertFalse("不许在组合根里自己 new 信号源",
                entries.contains("new ObdTireSignalSource")
                        || entries.contains("new EcarxTireSignalSource"));
    }

    // ---------------- 工具 ----------------

    /** 与 {@link TireSettingsDraft} 里显示格式一致的一位小数。 */
    private static String format(float value) {
        return String.format(java.util.Locale.US, "%.1f", value);
    }

    private static String describe(String[] sample) {
        return sample[0] + "/" + sample[1] + "/" + sample[2] + "/" + sample[3];
    }

    /** 读工程内文件；找不到就失败（说明目录结构变了，本守卫需要跟着改）。 */
    private static String read(String relativePath) throws Exception {
        java.io.File file = new java.io.File(repoRoot(), relativePath);
        assertTrue("找不到文件（本测试需在工程根目录下跑）: " + file.getAbsolutePath(),
                file.isFile());
        return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }

    /** 从当前工作目录往上找含 {@code settings.gradle} 的那一层，兼容 IDE 与 CI。 */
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
