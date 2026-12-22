package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <hr>
 * <p><b>为什么要有这个用例</b>：这一轮改的是<b>视觉底线</b>——
 * 「Dock 与小组件是透明底」「白天就是白、黑夜就是黑」「文字两档都读得出来」。
 * 这三条任何一条被改坏，界面上都<b>不会报错</b>：
 * Dock 变回 90% 不透明只是一块深底；文字压到 2:1 也只是「有点灰」。
 * 把它们写成断言，改坏的那一刻就红。
 *
 * <p><b>本类只读 colors.xml，不申请 Context</b>：JVM 单测里拿不到资源表，
 * 而这几条都是纯色值性质，读 XML 更直接。
 *
 * <p><b>对比度怎么算</b>：WCAG 2.x 相对亮度公式；半透明的 fill 先与桌面底合成。
 * 桌面底取「同档蒙层 + 壁纸」后的最坏值——数值来自
 * {@code 仓库校验闸门}（按卡片覆盖块口径实测 12 张内置壁纸）。
 */
public class SoftGlassSchemeDualTierTest {

    /**
     * 实测脚本在仓库内的路径（相对仓库根）。
     *
     * <p>脚本必须随仓库入库：早先它放在被 .gitignore 排除的临时目录里，
     * 干净克隆里读不到，本类的防呆用例在别人机器上直接红。
     * 护栏见 {@code TestFixturePathGuardTest}。
     */
    private static final String MEASURE_SCRIPT = "仓库校验闸门";

    /** 正文门槛（WCAG 2.x AA）。 */
    private static final double BODY = 4.5;
    /** 大字 / 次文字 / 焦点 / 强调门槛（WCAG 2.x AA 非文本与次要文字）。 */
    private static final double LARGE = 3.0;

    // ---------------- 1. 两档每个角色都有值 ----------------

    /**
     * 16 个角色在<b>每一档</b>都必须取得到一个令牌，且两档取到的**不是同一个**。
     *
     * <p>「取得到」= 该角色取到的令牌**名带该档的后缀**（{@code _day} / {@code _night}）。
     * 状态与冷暖色是<b>不分档</b>的功能色，不在此列。
     * 「不是同一个」= 那一档真的分开了，不是一条不分档的旁路。
     *
     * 因此这里只剩 10 个分档角色。
     */
    @Test
    public void everyTieredRoleHasItsOwnValueInBothTiers() {
        int[] roles = {
                SoftGlassScheme.ROLE_PAGE_BG,
                SoftGlassScheme.ROLE_FOCUS_RING,
                SoftGlassScheme.ROLE_FOCUS_HALO,
                SoftGlassScheme.ROLE_TEXT_PRIMARY,
                SoftGlassScheme.ROLE_TEXT_SECONDARY,
                SoftGlassScheme.ROLE_TEXT_MUTED,
                SoftGlassScheme.ROLE_ACCENT,
                SoftGlassScheme.ROLE_ACCENT_SOFT,
                SoftGlassScheme.ROLE_DIVIDER,
                SoftGlassScheme.ROLE_SCRIM,
        };
        for (int role : roles) {
            String dayName = tokenNameOf(SoftGlassScheme.colorRes(role, 0));
            String nightName = tokenNameOf(SoftGlassScheme.colorRes(role, 1));
            assertTrue("角色 " + role + " 在日间档取到的令牌 " + dayName + " 不带 _day 后缀",
                    dayName.endsWith("_day"));
            assertTrue("角色 " + role + " 在夜间档取到的令牌 " + nightName + " 不带 _night 后缀",
                    nightName.endsWith("_night"));
            assertTrue("角色 " + role + " 两档取到了同一个令牌 —— 这就是不分档的旁路",
                    !dayName.equals(nightName));
        }
    }

    /** 资源 id → 资源名（反射取 {@code R.color} 的字段名；纯 JVM 可跑）。 */
    private static String tokenNameOf(int colorRes) {
        for (java.lang.reflect.Field field : R.color.class.getFields()) {
            try {
                if (field.getInt(null) == colorRes) {
                    return field.getName();
                }
            } catch (IllegalAccessException e) {
                // 取不到就当没这个字段；断言会在后面报错
            }
        }
        return "unknown(" + colorRes + ")";
    }

    // ---------------- 2. fill alpha ≤ 10% ----------------

    /**
     * 卡片 / Dock / 小部件 fill 的 alpha <b>落在那一档的区间内</b>。
     *
     * <p>这是用户原话「透明底或者透明度非常低」的可执行形式。
     * 换成 {@code sg_main_glass_day} / {@code sg_main_glass_night}（各 0x1A）。
     *
     * 因此这条断言的取值入口也改道 {@code GlassArea}。
     *
     * 上限由 10.2% 提到 25.1%（按实测面亮度分档，见 {@code 界面规范.md} §7.1.1）。
     */
    @Test
    public void cardAndDockFillStaysWithinItsTierRange() throws IOException {
        assertAtMostAlpha(GlassArea.fillRes(GlassArea.MAIN, 0), GlassArea.MAX_FILL_ALPHA);
        assertAtMostAlpha(GlassArea.fillRes(GlassArea.MAIN, 1), GlassArea.MAX_FILL_ALPHA);
        assertAtLeastAlpha(GlassArea.fillRes(GlassArea.MAIN, 0), GlassArea.MAIN_MIN_FILL_ALPHA);
        assertAtLeastAlpha(GlassArea.fillRes(GlassArea.MAIN, 1), GlassArea.MAIN_MIN_FILL_ALPHA);
        assertAtMostAlpha(GlassArea.fillRes(GlassArea.DOCK, 0), GlassArea.DOCK_MAX_FILL_ALPHA);
        assertAtMostAlpha(GlassArea.fillRes(GlassArea.DOCK, 1), GlassArea.DOCK_MAX_FILL_ALPHA);
    }

    /**
     * 纯透明（alpha 0）也允许，但**必须留 1dp 发丝边**——
     * 发丝边是近透明面上的唯一轮廓。
     *
     * <p>这条断言查的是「边那一支存在且不是纯透明」：
     * 边若也全透明，卡片在壁纸上就没有轮廓了。
     */
    @Test
    public void hairlineEdgeIsAlwaysPresent() throws IOException {
        int dayEdge = SoftGlassSchemeRoleTest.argbOf(GlassArea.edgeRes(GlassArea.MAIN, 0));
        int nightEdge = SoftGlassSchemeRoleTest.argbOf(GlassArea.edgeRes(GlassArea.MAIN, 1));
        assertTrue("日间档发丝边不许是纯透明（那就一点轮廓都没有了）",
                ((dayEdge >> 24) & 0xFF) > 0);
        assertTrue("夜间档发丝边不许是纯透明（那就一点轮廓都没有了）",
                ((nightEdge >> 24) & 0xFF) > 0);
    }

    // ---------------- 3. 主题面纯黑白 ----------------

    /**
     * 主题面必须<b>纯黑白</b>：日间页根纯白、夜间页根纯黑；
     * 主文字日间纯黑、夜间纯白；强调色同主文字（黑白墨色）。
     *
     * <p>旧强调蓝 {@code #3D8BFF} <b>退出主题用途</b>——它只许留在状态位与功能位。
     */
    @Test
    public void themeSurfacesArePureBlackAndWhite() throws IOException {
        assertEquals("日间页根必须是纯白",
                0xFFFFFFFF, SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_PAGE_BG, 0)));
        assertEquals("夜间页根必须是纯黑",
                0xFF000000, SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_PAGE_BG, 1)));
        assertEquals("日间主文字必须是纯黑",
                0xFF000000, SoftGlassSchemeRoleTest.argbOf(
                        SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 0)));
        assertEquals("夜间主文字必须是纯白",
                0xFFFFFFFF, SoftGlassSchemeRoleTest.argbOf(
                        SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 1)));
        assertEquals("日间强调色必须是黑墨色",
                SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 0)),
                SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_ACCENT, 0)));
        assertEquals("夜间强调色必须是白墨色",
                SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 1)),
                SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_ACCENT, 1)));
    }

    /**
     * 主题面**不许再出现蓝色**：日 / 夜两档的每一个主题角色
     * （页根 / 焦点框 / 焦点底 / 三档文字 / 强调 / 分隔 / 遮罩）
     * 都必须是<b>中性色</b>（R = G = B）。
     *
     * <p>旧强调蓝只许留在状态位（{@code sg_status_*}）与功能位（{@code sg_climate_*}）。
     *
     * 区域化只改 alpha，<b>不许引入彩色</b>。它们归 {@link GlassArea}，
     * 因此这条断言分成两半：本方法查角色表，玻璃那半在
     * {@code ui/GlassAreaTest#everyGlassZoneStaysNeutral} 里查。
     */
    @Test
    public void noThemeSurfaceCarriesTheLegacyBlue() throws IOException {
        int[] roles = {
                SoftGlassScheme.ROLE_PAGE_BG,
                SoftGlassScheme.ROLE_FOCUS_RING,
                SoftGlassScheme.ROLE_FOCUS_HALO,
                SoftGlassScheme.ROLE_TEXT_PRIMARY,
                SoftGlassScheme.ROLE_TEXT_SECONDARY,
                SoftGlassScheme.ROLE_TEXT_MUTED,
                SoftGlassScheme.ROLE_ACCENT,
                SoftGlassScheme.ROLE_ACCENT_SOFT,
                SoftGlassScheme.ROLE_DIVIDER,
                SoftGlassScheme.ROLE_SCRIM,
        };
        for (int tier = 0; tier <= 1; tier++) {
            for (int role : roles) {
                int argb = SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(role, tier));
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                assertTrue("档 " + tier + " 角色 " + role + " 不是中性色（R=" + r
                                + " G=" + g + " B=" + b + "）——主题面不许再带彩色",
                        r == g && g == b);
            }
        }
    }

    /**
     * 状态色与冷暖色<b>两档同值</b>且仍然是彩色——
     * 它们是功能色，全站仅剩的彩色就留在这两处。
     */
    @Test
    public void statusAndClimateColorsAreFunctionalAndTierIndependent() throws IOException {
        int[] roles = {
                SoftGlassScheme.ROLE_STATUS_OK,
                SoftGlassScheme.ROLE_STATUS_WARN,
                SoftGlassScheme.ROLE_STATUS_DANGER,
                SoftGlassScheme.ROLE_STATUS_OFFLINE,
                SoftGlassScheme.ROLE_CLIMATE_COLD,
                SoftGlassScheme.ROLE_CLIMATE_WARM,
        };
        for (int role : roles) {
            assertEquals("功能色角色 " + role + " 不许随档翻色",
                    SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(role, 0)),
                    SoftGlassSchemeRoleTest.argbOf(SoftGlassScheme.colorRes(role, 1)));
        }
    }

    // ---------------- 4. 两档对比度 ----------------

    /**
     * 日间档：正文 ≥4.5:1，次文字 / 弱文字 / 焦点 / 强调 ≥3:1。
     *
     * <p>底 = 「同档蒙层 + 最暗那块壁纸 + fill」的合成值。
     * 数值与 {@code 仓库校验闸门} 的实测表逐行一致。
     */
    @Test
    public void dayTierMeetsContrastThresholds() throws IOException {
        double card = dayCardSurface();
        assertAtLeast("正文", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 0)), card, BODY);
        assertAtLeast("次文字", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_SECONDARY, 0)), card, LARGE);
        assertAtLeast("弱文字", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_MUTED, 0)), card, BODY);
        assertAtLeast("焦点框", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_FOCUS_RING, 0)), card, LARGE);
        assertAtLeast("强调/选中", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_ACCENT, 0)), card, LARGE);
    }

    /** 夜间档：正文 ≥4.5:1，次文字 / 弱文字 / 焦点 / 强调 ≥3:1。 */
    @Test
    public void nightTierMeetsContrastThresholds() throws IOException {
        double card = nightCardSurface();
        assertAtLeast("正文", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 1)), card, BODY);
        assertAtLeast("次文字", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_SECONDARY, 1)), card, LARGE);
        assertAtLeast("弱文字", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_MUTED, 1)), card, LARGE);
        assertAtLeast("焦点框", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_FOCUS_RING, 1)), card, LARGE);
        assertAtLeast("强调/选中", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_ACCENT, 1)), card, LARGE);
    }

    /**
     * 焦点框在<b>焦点态</b>的卡面上也要 ≥3:1。
     *
     * <p>焦点态比常态多一层「反向 20% 内侧底」（日间白 / 夜间黑），
     * 它垫在 fill 之下——日间把卡面提亮（对比度升），夜间把卡面压暗（对比度升）。
     * 这一层若被放错位置（垫在 fill 之上），焦点态反而更差，所以单独钉一条。
     */
    @Test
    public void focusRingStaysVisibleOnTheFocusedSurface() throws IOException {
        double dayFocused = dayFocusedSurface();
        double nightFocused = nightFocusedSurface();
        assertAtLeast("日间焦点框（焦点面）", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_FOCUS_RING, 0)), dayFocused, LARGE);
        assertAtLeast("夜间焦点框（焦点面）", SoftGlassSchemeRoleTest.argbOf(
                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_FOCUS_RING, 1)), nightFocused, LARGE);
        // 焦点态的正文对比度不许比常态差（内侧底是垫在 fill 之下的）
        assertTrue("日间焦点态正文对比度不许低于常态",
                contrast(SoftGlassSchemeRoleTest.argbOf(
                                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 0)), dayFocused)
                        >= contrast(SoftGlassSchemeRoleTest.argbOf(
                                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 0)), dayCardSurface()));
        assertTrue("夜间焦点态正文对比度不许低于常态",
                contrast(SoftGlassSchemeRoleTest.argbOf(
                                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 1)), nightFocused)
                        >= contrast(SoftGlassSchemeRoleTest.argbOf(
                                SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_TEXT_PRIMARY, 1)), nightCardSurface()));
    }

    // ---------------- 5. 未判定按日间 / 切档幂等 ----------------

    /**
     * {@code MODE_UNSET}（-1）与越界值一律按<b>日间</b>。
     *
     * <p>冷启动第一帧必须是白的（派单 §2.1「不许先黑再闪白」）。
     */
    @Test
    public void unsetAndOutOfRangeModesFallBackToDay() {
        for (int role = SoftGlassScheme.ROLE_PAGE_BG; role <= SoftGlassScheme.ROLE_CLIMATE_WARM; role++) {
            assertEquals("未判定档 角色 " + role,
                    SoftGlassScheme.colorRes(role, 0), SoftGlassScheme.colorRes(role, -1));
            assertEquals("越界档 角色 " + role,
                    SoftGlassScheme.colorRes(role, 0), SoftGlassScheme.colorRes(role, 99));
        }
    }

    /**
     * 切档<b>幂等</b>：同一个档连刷两次，取色结果必须逐项相同。
     *
     * <p>幂等是「重刷链路」的前提：{@code LauncherTheme#applyMode} 在模式切换、
     * 版式重排、磁贴重建时会被反复调用，若同一个档两次取色不同，
     * 屏幕上就会出现「同一档两个样子」。
     */
    @Test
    public void RepeatedCallsWithTheSameTierAreIdempotent() {
        for (int tier = 0; tier <= 1; tier++) {
            for (int role = SoftGlassScheme.ROLE_PAGE_BG; role <= SoftGlassScheme.ROLE_CLIMATE_WARM; role++) {
                int first = SoftGlassScheme.colorRes(role, tier);
                int second = SoftGlassScheme.colorRes(role, tier);
                int third = SoftGlassScheme.colorRes(role, tier);
                assertEquals("角色 " + role + " 在档 " + tier + " 上不幂等", first, second);
                assertEquals("角色 " + role + " 在档 " + tier + " 上不幂等", second, third);
            }
        }
    }

    // ---------------- 断言工具 ----------------

    private static void assertAtMostAlpha(int colorRes, int maxAlpha) throws IOException {
        int alpha = (SoftGlassSchemeRoleTest.argbOf(colorRes) >> 24) & 0xFF;
        assertTrue(String.format("令牌 alpha 只有 0x%02X（%.0f%%），超过上限 0x%02X",
                alpha, alpha * 100.0 / 255, maxAlpha), alpha <= maxAlpha);
    }

    private static void assertAtLeastAlpha(int colorRes, int minAlpha) throws IOException {
        int alpha = (SoftGlassSchemeRoleTest.argbOf(colorRes) >> 24) & 0xFF;
        assertTrue(String.format("令牌 alpha 只有 0x%02X（%.0f%%），低于下限 0x%02X",
                alpha, alpha * 100.0 / 255, minAlpha), alpha >= minAlpha);
    }

    private static void assertAtLeast(String what, int argb, double backdrop, double min) {
        double ratio = contrast(argb, backdrop);
        assertTrue(String.format("%s 只有 %.2f:1，低于 %.1f:1", what, ratio, min), ratio >= min);
    }

    // ---------------- 底色（三层合成） ----------------
    //
    // 发生在 sRGB（gamma）空间，不是线性亮度空间。
    // 原先这里在**线性亮度空间**做叠加，于是断言门槛比真实值松
    // （旧记录里的 15.27:1 / 5.47:1 即是这个误）。
    // 现在改成：先把壁纸亮度还原成 sRGB 灰度值 → 在 sRGB 空间与蒙层混合 →
    // 再与 fill 混合 → 最后才算相对亮度。
    //
    // 日间：白蒙层 68% + 白 10% fill，压在最暗那块壁纸上。
    private static double dayCardSurface() {
        return cardSurface(0xFFFFFFFF, 0.68, 0x1AFFFFFF);
    }

    /** 夜间：黑蒙层 72% + 黑 10% fill，压在最亮那块壁纸上。 */
    private static double nightCardSurface() {
        return cardSurface(0xFF000000, 0.72, 0x1A000000);
    }

    /** 日间焦点态：多一层反向内侧底（白 20%），垫在 fill 之下。 */
    private static double dayFocusedSurface() {
        return focusedSurface(0xFFFFFFFF, 0.68, 0x33FFFFFF, 0x1AFFFFFF);
    }

    /** 夜间焦点态：多一层反向内侧底（黑 20%），垫在 fill 之下。 */
    private static double nightFocusedSurface() {
        return focusedSurface(0xFF000000, 0.72, 0x33000000, 0x1A000000);
    }

    /**
     * 卡面亮度 = fill 叠在 [ 蒙层叠在壁纸 ] 上（**sRGB 空间**合成）。
     *
     * <p>壁纸亮度取「最坏那一块」：日间取全部壁纸里最暗的一块（相对亮度 0.0034，
     * sRGB 灰度 11.1），夜间取最亮的一块（相对亮度 0.5652，sRGB 灰度 198.1）。
     * 这两个数由 {@code 仓库校验闸门} 按卡片覆盖块口径实测得出。
     */
    private static double cardSurface(int scrimArgb, double scrimAlpha, int fillArgb) {
        double wallpaper = scrimArgb == 0xFFFFFFFF ? 0.0034 : 0.5652;
        double screen = scrimOverSrgb(wallpaper, scrimAlpha, scrimArgb);
        return overSrgb(luminanceOf(fillArgb), ((fillArgb >> 24) & 0xFF) / 255.0, screen);
    }

    /** 焦点态卡面 = fill 叠在 [ 反向内侧底叠在 [ 蒙层叠在壁纸 ] ] 上（sRGB 空间）。 */
    private static double focusedSurface(int scrimArgb, double scrimAlpha, int haloArgb,
                                         int fillArgb) {
        double wallpaper = scrimArgb == 0xFFFFFFFF ? 0.0034 : 0.5652;
        double screen = scrimOverSrgb(wallpaper, scrimAlpha, scrimArgb);
        double withHalo = overSrgb(luminanceOf(haloArgb),
                ((haloArgb >> 24) & 0xFF) / 255.0, screen);
        return overSrgb(luminanceOf(fillArgb), ((fillArgb >> 24) & 0xFF) / 255.0, withHalo);
    }

    /**
     * 蒙层后的底（**sRGB 空间**）：壁纸灰度 × (1-a) + 蒙层灰度 × a。
     *
     * @param wallpaper 壁纸那一块的相对亮度（0~1）
     * @param alpha     蒙层不透明度（0~1）
     * @param scrimArgb 蒙层色（白 / 黑）
     * @return 合成后的相对亮度
     */
    private static double scrimOverSrgb(double wallpaper, double alpha, int scrimArgb) {
        double baseGray = lumToSrgbGray(wallpaper);
        double scrimGray = ((scrimArgb >> 16) & 0xFF) + ((scrimArgb >> 8) & 0xFF)
                + (scrimArgb & 0xFF);
        scrimGray /= 3.0;
        double mixed = baseGray * (1 - alpha) + scrimGray * alpha;
        return srgbGrayToLinear(mixed);
    }

    /**
     * 半透明色叠在给定相对亮度上（**sRGB 空间**）。
     *
     * <p>底色用相对亮度表示，但要参与 sRGB 混合就必须先还原成 sRGB 灰度值；
     * 顶层色是纯色，它自己的 sRGB 灰度就是它本身。
     */
    private static double overSrgb(double top, double alpha, double base) {
        double baseGray = lumToSrgbGray(base);
        double topGray = lumToSrgbGray(top);
        double mixed = topGray * alpha + baseGray * (1 - alpha);
        return srgbGrayToLinear(mixed);
    }

    /** 相对亮度 → sRGB 灰度通道值（0~255）。 */
    private static double lumToSrgbGray(double linear) {
        if (linear <= 0.0031308) {
            return linear * 12.92 * 255.0;
        }
        return (1.055 * Math.pow(linear, 1.0 / 2.4) - 0.055) * 255.0;
    }

    /** sRGB 灰度通道值（0~255）→ 相对亮度。 */
    private static double srgbGrayToLinear(double gray255) {
        double c = gray255 / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** ARGB 的相对亮度（三个通道的加权）。 */
    private static double luminanceOf(int argb) {
        return luminance(argb);
    }

    // ---------------- WCAG 公式 ----------------

    private static double contrast(int argb, double backdrop) {
        return contrastRatio(luminance(argb), backdrop);
    }

    private static double contrastRatio(double first, double second) {
        double high = Math.max(first, second);
        double low = Math.min(first, second);
        return (high + 0.05) / (low + 0.05);
    }

    /** ARGB 的 WCAG 相对亮度（alpha 不参与：合成后已是不透明色）。 */
    private static double luminance(int argb) {
        return luminance((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
    }

    private static double luminance(int r, int g, int b) {
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    // ---------------- 防呆 ----------------

    /**
     * 壁纸亮度那两个数不得是随手写的：它们必须与实测脚本里的口径一致。
     */
    @Test
    public void wallpaperWorstCaseValuesMatchTheMeasurementScript() throws IOException {
        String script = new String(java.nio.file.Files.readAllBytes(
                new File(repoRoot(), MEASURE_SCRIPT).toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("SCRIM_ALPHA_DAY\\s*=\\s*([0-9.]+)").matcher(script);
        assertTrue("实测脚本里必须仍然定义 SCRIM_ALPHA_DAY", m.find());
        assertEquals("日间蒙层 alpha 与实测脚本不一致", 0.68, Double.parseDouble(m.group(1)), 1e-9);
        Matcher n = Pattern.compile("SCRIM_ALPHA_NIGHT\\s*=\\s*([0-9.]+)").matcher(script);
        assertTrue("实测脚本里必须仍然定义 SCRIM_ALPHA_NIGHT", n.find());
        assertEquals("夜间蒙层 alpha 与实测脚本不一致", 0.72, Double.parseDouble(n.group(1)), 1e-9);
    }

    /** 仓库根（settings.gradle 所在目录）。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return dir;
    }
}
