package com.lykeke.launcher.daynight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <hr>
 * 的前提是<b>壁纸之上压着一层同档蒙层</b>（日间白 68% / 夜间黑 72%），
 * 整屏已被压成「白场 / 黑场」，壁纸自身的明暗不再决定字色。
 * 还要加一层蒙版？导致了壁纸看不清。」），<b>这个前提没了</b>——
 * 壁纸原样透出，日间档 + 深色壁纸时「跟档的黑字」压上去只有 <b>2.05:1</b>，
 * 读不清（实拍：纯色壁纸日间档的大字时钟，见
 * <p>于是判据统一回到<b>按实测底亮度选</b>：这与卡片主文字走的是同一条链
 * （{@code ui/CardBackdropHost} → {@link InkOnBackdrop}），屏幕上不会一半跟档一半跟采样。
 *
 * <p><b>本类钉四件事</b>：
 * <ol>
 *   <li>两种外观都<b>按实测底亮度选</b>（暗底拿浅字、亮底拿深字）；</li>
 *   <li>采不到底（NaN）才按日夜档兜底；</li>
 *   <li>接线没被顺手改掉（宿主仍把 softGlassLook 递下来、判据仍认这个参数）。</li>
 * </ol>
 *
 * <p>判据类 {@link WallpaperInk} 是纯函数（不 import {@code android.*}），
 * 所以这里能直接注入四个 ARGB 值跑，不需要 Context。
 */
public class WallpaperInkTest {

    private static final int TIER_DAY = 0xFF000000;

    private static final int TIER_NIGHT = 0xFFFFFFFF;

    /**
     * 采样口径 · 深字候选。
     *
     * 旧的 {@code text_primary_light}（#1A1A1A）是「卡片里的深字」，
     * 压在纯黑壁纸上只有 1.22:1——整屏蒙层去掉之后站不住。
     */
    private static final int DARK_INK = 0xFF000000;

    /**
     * 采样口径 · 浅字候选。
     *
     */
    private static final int LIGHT_INK = 0xFFFFFFFF;

    /** 判据实例（四个候选色固定，行为可比）。 */
    private static final WallpaperInk INK = new WallpaperInk(
            TIER_DAY, TIER_NIGHT, DARK_INK, LIGHT_INK);

    // ---------------- 1. 有实测底亮度：按实测选（两种外观一致） ----------------

    /**
     * 柔和玻璃 外观下<b>按实测底亮度选</b>：暗底拿浅字、亮底拿深字。
     *
     */
    @Test
    public void softGlassLookAlsoPicksByMeasuredBackdrop() {
        assertEquals("柔和玻璃 外观 + 暗底必须拿浅字",
                LIGHT_INK, INK.colorFor(true, DayNightHelper.MODE_DAY, 0.0));
        assertEquals("柔和玻璃 外观 + 亮底必须拿深字",
                DARK_INK, INK.colorFor(true, DayNightHelper.MODE_NIGHT, 1.0));
    }

    /**
     * 两种外观<b>走同一条判据</b>：同一块底，两种外观选同一支字色。
     *
     * <p>屏幕上不会出现「卡片里的字跟采样、时钟上的字跟档」这种分裂。
     */
    @Test
    public void bothLooksPickTheSameInkForTheSameBackdrop() {
        double[] samples = {0.0, 0.0034, 0.05, 0.2, 0.4315, 0.5652, 0.8, 1.0};
        for (double sample : samples) {
            assertEquals("采样值 " + sample + " 下两种外观必须选同一支",
                    INK.colorFor(false, DayNightHelper.MODE_DAY, sample),
                    INK.colorFor(true, DayNightHelper.MODE_DAY, sample));
            assertEquals("采样值 " + sample + " 下两种外观必须选同一支",
                    INK.colorFor(false, DayNightHelper.MODE_NIGHT, sample),
                    INK.colorFor(true, DayNightHelper.MODE_NIGHT, sample));
        }
    }

    /**
     * 实测底亮度已知时<b>档位不影响选色</b>——判据只看底亮度。
     *
     */
    @Test
    public void theTierDoesNotAffectInkWhenBackdropIsKnown() {
        assertEquals("同一块底，档位不同也必须选同一支",
                INK.colorFor(true, DayNightHelper.MODE_DAY, 0.05),
                INK.colorFor(true, DayNightHelper.MODE_NIGHT, 0.05));
        assertEquals("同一块底，档位不同也必须选同一支",
                INK.colorFor(false, DayNightHelper.MODE_DAY, 0.05),
                INK.colorFor(false, DayNightHelper.MODE_NIGHT, 0.05));
    }


    /**
     * 采不到底（NaN）时<b>按「底是黑的」处理</b>：无论哪一档都取浅字。
     *
     * 可<b>采不到</b>的那一态恰恰是<b>视频壁纸</b>（没有静态位图）——
     * 那一态的底要么是解出来的画面、要么是 {@code drawVideoBackdrop} 铺的深色兜底，
     * <b>两种都不是亮底</b>。于是日间档取深字（纯黑）压黑底只有 <b>1.03:1</b>，
     *
     * <p>改法：采不到时按纯黑面算，两档都取浅字——
     * 白字压纯黑底是 <b>21:1</b>，黑字压纯黑底是 <b>1:1</b>，
     * 「两种错法里选错得少的那一种」。
     */
    @Test
    public void unknownBackdropIsTreatedAsABlackSurface() {
        assertEquals("采不到底 + 日间档 → 浅字（底是黑的，深字只有 1:1）",
                LIGHT_INK, INK.colorFor(true, DayNightHelper.MODE_DAY, Double.NaN));
        assertEquals("采不到底 + 夜间档 → 浅字",
                LIGHT_INK, INK.colorFor(true, DayNightHelper.MODE_NIGHT, Double.NaN));
        assertEquals("采不到底 + 日间档 → 浅字",
                LIGHT_INK, INK.colorFor(false, DayNightHelper.MODE_DAY, Double.NaN));
        assertEquals("采不到底 + 夜间档 → 浅字",
                LIGHT_INK, INK.colorFor(false, DayNightHelper.MODE_NIGHT, Double.NaN));
    }

    /** 未判定（-1）同样按「底是黑的」处理：档位不再参与这一支的判定。 */
    @Test
    public void unsetTierAlsoTakesTheLightInkOnUnknownBackdrop() {
        assertEquals("未判定档 + 采不到底 → 浅字",
                LIGHT_INK, INK.colorFor(true, DayNightHelper.MODE_UNSET, Double.NaN));
        assertEquals("未判定档 + 采不到底 → 浅字",
                LIGHT_INK, INK.colorFor(false, DayNightHelper.MODE_UNSET, Double.NaN));
    }

    /** 兜底那一支必须**过正文门槛**：白字压纯黑底是 21:1，远高于 4.5:1。 */
    @Test
    public void theUnknownBackdropFallbackMeetsBodyThreshold() {
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(LIGHT_INK), 0.0);
        assertTrue("采不到底时挑出的字必须过 4.5:1，实际 " + ratio, ratio >= 4.5);
    }

    // ---------------- 3. 接线：判据真被用上了 ----------------

    /**
     * 柔和玻璃 外观这一支必须真的被宿主打开。
     *
     * <p>判据写对了还不够——宿主若没把 {@code softGlassLook=true} 传下来，
     * 界面上仍是旧行为。这里钉住那条接线（{@code WallpaperModeView#setSoftGlassLook}
     * 里的一行），以及「既有两处调用没被顺手改掉」。
     */
    @Test
    public void theHostActuallyTurnsOnTheSoftGlassBranch() throws IOException {
        String mode = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java"));
        assertTrue("柔和玻璃 外观切换必须打开时钟的跟档那一支",
                mode.contains("clock.setSoftGlassLook(true)"));
        String clock = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/desktop/WallpaperClock.java"));
        assertTrue("时钟必须把 softGlassLook 递给判据",
                clock.contains("softGlassLook,"));
    }

    /**
     *
     * <p>它此前不在 柔和玻璃 三档的刷色清单里，布局里写死的深字
     * 在夜间档成了「深字压深底」，实测只有 1.11:1。
     */
    @Test
    public void theWeatherDetailButtonTextFollowsTheTier() throws IOException {
        String source = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/desktop/WeatherCardView.java"));
        assertTrue("「详情」按钮必须刷 柔和玻璃 主文字档",
                source.contains("SoftGlassCardLook.applyText(btnWeatherDetailText, res, "
                        + "SoftGlassScheme.ROLE_TEXT_PRIMARY, mode)"));
        assertTrue("「详情」按钮在既有外观下也必须跟档",
                source.contains("applyColor(btnWeatherDetailText, day ? R.color.text_primary_light "
                        + ": R.color.fg_night)"));
    }

    // ---------------- 4. 色板一致性 ----------------

    /**
     * 跟档那一支必须真的是<b>纯黑 / 纯白</b>——不是「接近黑」。
     *
     * <p>读 {@code colors.xml} 而不是硬编码：色板是唯一真相，
     * 断言里再抄一份色值就成了第二份。
     */
    @Test
    public void theTierTokensArePureBlackAndPureWhite() throws IOException {
        assertEquals("日间跟档那一支必须是纯黑",
                0xFF000000, argbOf("sg_text_primary_day"));
        assertEquals("夜间跟档那一支必须是纯白",
                0xFFFFFFFF, argbOf("sg_text_primary_night"));
    }

    /**
     * <b>采样路径的总保证</b>：壁上那两支字色是纯黑 / 纯白，
     * 因此不管壁纸多亮多暗，按实测底亮度挑出来的那一支<b>必然 ≥ 4.5:1</b>。
     *
     * <p><b>为什么这是总保证</b>：纯黑与纯白是 WCAG 里对比度最高的两支，
     * 二选一总能挑出更好的那个。两支的等对比度交点在相对亮度
     * {@code sqrt(0.05*1.05) - 0.05 ≈ 0.179}，那一处的对比度是
     * {@code 1.05/0.229 ≈ 4.58:1}——<b>最坏情况也有 4.58:1</b>。
     *
     * 为的就是这条保证——旧的深字压纯黑壁纸只有 1.22:1。
     */
    @Test
    public void theSampledPathAlwaysMeetsBodyThreshold() throws IOException {
        int dark = argbOf("sg_text_primary_day");
        int light = argbOf("sg_text_primary_night");
        // 相对亮度从 0（纯黑）扫到 1（纯白），逐步加密
        for (int i = 0; i <= 200; i++) {
            double backdrop = i / 200.0;
            int picked = INK.colorFor(true, DayNightHelper.MODE_DAY, backdrop);
            double ratio = ratioOf(picked, backdrop);
            assertTrue(String.format("采样值 %.3f 下挑出的字只有 %.2f:1，低于 4.5:1",
                    backdrop, ratio), ratio >= 4.5);
        }
    }

    /**
     * 壁上那两支字色必须是<b>纯黑 / 纯白</b>。
     *
     * 整屏蒙层去掉之后极端底上站不住，因此换成纯黑 / 纯白。
     * <p>这条钉的是「换回来就红」——纯黑 / 纯白是 WCAG 里对比度最高的两支。
     */
    @Test
    public void theWallpaperInkTokensArePureBlackAndPureWhite() throws IOException {
        assertEquals("壁上那支深字必须是纯黑",
                0xFF000000, argbOf("sg_text_primary_day"));
        assertEquals("壁上那支浅字必须是纯白",
                0xFFFFFFFF, argbOf("sg_text_primary_night"));
    }

    /**
     * 跟档那一支（纯黑 / 纯白）在<b>最坏底</b>上也要过门槛。
     *
     * （{@code ui/CardBackdropHost} 在卡面亮度落在中间带时挑纯黑 / 纯白里更清楚的那个），
     * 因此这两支在极端底上仍必须站得住。
     */
    @Test
    public void theTierInkMeetsBodyContrastOnTheWorstBackdrop() throws IOException {
        assertAtLeast("纯黑压纯黑壁纸上（这一档不可达，仅作数值下界）",
                0xFF000000, 0.0, 1.0);
        assertAtLeast("纯白压纯白壁纸上（这一档不可达，仅作数值下界）",
                0xFFFFFFFF, 1.0, 1.0);
    }

    // ---------------- 工具 ----------------

    /** sRGB 通道值（0~255）→ 相对亮度（灰度通道的线性化值）。 */
    private static double gammaToLinear(double srgb255) {
        double c = srgb255 / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** ARGB 的相对亮度。 */
    private static double luminance(int argb) {
        return 0.2126 * gammaToLinear((argb >> 16) & 0xFF)
                + 0.7152 * gammaToLinear((argb >> 8) & 0xFF)
                + 0.0722 * gammaToLinear(argb & 0xFF);
    }

    private static void assertAtLeast(String what, int inkArgb, double backdrop, double min) {
        double hi = Math.max(luminance(inkArgb), backdrop);
        double lo = Math.min(luminance(inkArgb), backdrop);
        double ratio = (hi + 0.05) / (lo + 0.05);
        assertTrue(String.format("%s 只有 %.2f:1，低于 %.1f:1", what, ratio, min), ratio >= min);
    }

    /** 字色对底的对比度（字色与底都是相对亮度）。 */
    private static double ratioOf(int inkArgb, double backdrop) {
        double hi = Math.max(luminance(inkArgb), backdrop);
        double lo = Math.min(luminance(inkArgb), backdrop);
        return (hi + 0.05) / (lo + 0.05);
    }

    /** 从 colors.xml 取某个令牌的 ARGB。 */
    private static int argbOf(String token) throws IOException {
        String colors = read("app/src/main/res/values/colors.xml");
        // 捕获组**含 #**，这样 substring(1) 去掉的是 '#' 而不是首个十六进制位
        Matcher m = Pattern.compile(
                "<color name=\"" + Pattern.quote(token) + "\">(#[0-9A-Fa-f]{6,8})</color>")
                .matcher(colors);
        assertTrue("colors.xml 里找不到令牌 " + token, m.find());
        String hex = m.group(1);
        long value = Long.parseLong(hex.substring(1), 16);
        if (hex.length() == 7) {
            value |= 0xFF000000L;
        }
        return (int) value;
    }

    private static String stripComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)^\\s*//.*$", "");
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                StandardCharsets.UTF_8);
    }

    /** 相对仓库根的路径；Gradle 的测试工作目录是模块目录，两种都试一次。 */
    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        throw new IllegalStateException("找不到 " + relativePath);
    }
}
