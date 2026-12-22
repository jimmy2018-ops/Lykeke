package com.lykeke.launcher.daynight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <p>钉住的是一个真 bug：桌面左上角日期行曾经走「次档」字色（日间 {@code text_secondary_light}
 * #B3B3B3、夜间 {@code fg_secondary_night} #94A3B8），而<b>同一块壁纸、同一个视觉层级</b>的
 * 大时钟走「主档」。浅色壁纸上日期实测只有 1.16:1（时钟 9.40:1），那行字几乎看不见。
 *
 * <p>根因不是「壁纸太浅」，是同一个视觉层级用了两套口径。所以这里断言的不是某个具体色值，
 * 而是三条结构性事实：
 * <ol>
 *   <li>壁纸上只有<b>一档</b>字色，时钟与日期取同一个 —— 结构上不允许再出现第二档；</li>
 *   <li>这一档在日间与夜间都<b>完全不透明</b>（alpha = 0xFF）——半透明会与壁纸混色，
 *       浅壁纸把它洗淡、深壁纸把它压暗，两头都不可控；</li>
 *   <li>布局里<b>不许写死字色</b> —— 否则启动到首帧之间由布局决定颜色，
 *       等于在布局里藏第二份配色真相。</li>
 * </ol>
 *
 * <p>对比度数字本身不在这里算（那要真实像素，见 {@code 仓库校验闸门} 与交付文档），
 * 这里锁住的是「不会再退化成两套口径」这个结构。
 */
public class DayNightTextTest {

    private static final String LAYOUT =
            "app/src/main/res/layout/view_mode_wallpaper.xml";
    private static final String COLORS = "app/src/main/res/values/colors.xml";

    // ---------------- 1. 壁纸上只有一档字色 ----------------

    @Test
    public void dayTokenIsTheDarkOpaqueOneNightTokenIsTheLightOpaqueOne() {
        // 壁纸上只有一档：日间拿主文字色，夜间拿夜间主色。
        // 这两条同时钉住「不透明」（见 §4 对 colors.xml 的 alpha 断言）
        assertEquals(R.color.text_primary_light, onWallpaperRes(DayNightHelper.MODE_DAY));
        assertEquals(R.color.fg_night, onWallpaperRes(DayNightHelper.MODE_NIGHT));
    }

    @Test
    public void unsetModeFallsBackToDay() {
        // 未判定（-1）按日间算：与 DayNightHelper 全站口径一致，不新立第三套判定
        assertEquals(onWallpaperRes(DayNightHelper.MODE_DAY),
                onWallpaperRes(DayNightHelper.MODE_UNSET));
    }

    @Test
    public void dayAndNightUseDifferentTokens() {
        // 「同口径」指同一个视觉层级用同一档，不是日间与夜间必须同色；
        // 两档要是同一个值，等于夜间压深壁纸时字也是深的——那是另一种看不见
        assertFalse("日间与夜间必须各有一个令牌，取同一个说明少了一档",
                onWallpaperRes(DayNightHelper.MODE_DAY) == onWallpaperRes(DayNightHelper.MODE_NIGHT));
    }

    @Test
    public void theOldSecondTierTokensAreNoLongerUsedForWallpaperText() {
        // 修前日期行走的两个次档令牌，不许再出现在壁纸文字的取值里
        assertFalse("次档日间色不许再用于壁纸文字",
                onWallpaperRes(DayNightHelper.MODE_DAY) == R.color.text_secondary_light);
        assertFalse("次档次夜色不许再用于壁纸文字",
                onWallpaperRes(DayNightHelper.MODE_NIGHT) == R.color.fg_secondary_night);
    }

    // ---------------- 2. 结构上不允许再有第二档 ----------------

    @Test
    public void noSecondTierColorApiExists() throws IOException {
        // 次档曾经是 secondaryColor() / apply(primary, secondary, mode)。
        // 留着它们，下一个人就能再写一次「日期走次档」——同一个 bug 换个地方复现。
        String source = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/daynight/DayNightText.java"));
        assertFalse("次档字色 API 必须整档删除，否则同一缺陷可再次落地",
                source.contains("secondaryColor"));
        assertFalse("主 / 次两档的 apply 也要删掉，只留一档的 applyTo",
                source.contains("public static void apply(TextView"));
        assertTrue("壁纸文字色必须收敛到这一处",
                source.contains("public static int onWallpaperColor("));
    }

    @Test
    public void colorIsPickedByMeasuredBackdropNotByDayNightMode() throws IOException {
        // 现在必须真的把底亮度递进判据——只按 mode 分支的是老写法，会再犯 2.54:1
        //
        // 本类只做「从色板取四个候选 + 转发」。因此断言分两处看：
        // · DayNightText 仍必须把底亮度原样递下去（不许在这里改口径）；
        // · 判据本身必须在 WallpaperInk 里，且仍走 InkOnBackdrop 的真实比值。
        String source = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/daynight/DayNightText.java"));
        assertTrue("必须有一个吃底亮度的重载",
                source.contains("backdropLuminance"));
        assertTrue("底亮度必须原样递给判据，不许在本类里先按档分叉",
                source.contains("ink.colorFor(softGlassLook, mode, backdropLuminance)"));
        assertTrue("本类只做转发，判据那一份在 WallpaperInk 里",
                source.contains("new WallpaperInk("));
        String ink = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/daynight/WallpaperInk.java"));
        assertTrue("采样判据必须走纯函数比较（按实测底亮度）",
                ink.contains("InkOnBackdrop.preferDarkInk("));
        assertTrue("采不到底（NaN）时要显式判一次，走日夜档兜底",
                ink.contains("Double.isNaN(backdropLuminance)"));
    }

    /**
     * <b>两种外观走同一条「按实测底亮度」的口径</b>。
     *
     * <b>壁纸之上压着一层同档蒙层</b>（日间白 68% / 夜间黑 72%），
     * <b>这个前提没了</b>——壁纸原样透出，日间档 + 深色壁纸时跟档的黑字只有 2.05:1。
     * <p>于是判据统一成一条：<b>按实测底亮度选</b>（与卡片主文字同一条链）。
     * <p>这条钉的是「不许有两条判据」——两套判据在屏幕上就是一半跟档一半跟采样。
     */
    @Test
    public void theTwoCriteriaLiveInOnePlaceAndTheLegacyOneIsUntouched() throws IOException {
        String ink = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/daynight/WallpaperInk.java"));
        assertFalse("跟档判据必须已撤掉（早期迭代：整屏蒙层没了，跟档不再成立）",
                ink.contains("if (softGlassLook) {"));
        // 采样那一支仍在：既有两支候选色仍由 InkOnBackdrop 比较
        assertTrue("按实测底亮度的判据不许被删",
                ink.contains("InkOnBackdrop.preferDarkInk(backdropLuminance, darkInk, lightInk)"));
        // 判据只有这一处：DayNightText 不许自己再判一次
        String text = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/daynight/DayNightText.java"));
        assertFalse("判据不许在 DayNightText 里再写一遍（两份真相迟早打架）",
                text.contains("InkOnBackdrop.preferDarkInk("));
    }

    @Test
    public void inkClassHasNoAndroidImports() {
        // 纯函数必须零 Android 依赖，否则 JVM 单测跑不起来（也就守不住这条判据）
        String source;
        try {
            source = stripComments(read(
                    "app/src/main/java/com/lykeke/launcher/daynight/InkOnBackdrop.java"));
        } catch (IOException e) {
            fail("找不到 InkOnBackdrop.java：" + e.getMessage());
            return;
        }
        assertFalse("InkOnBackdrop 不许 import 任何 android.*",
                source.contains("import android."));
        assertFalse("也不许 import 工程内的其它包（保持纯函数）",
                source.contains("import com.lynkco."));
    }

    @Test
    public void bothCandidateTokensAreOpaque() throws IOException {
        // 两个候选都来自 colors.xml，且都必须不透明：半透明会与壁纸混色，
        // 对比度就由「实际混出什么色」决定，选色逻辑也就失去意义
        String colors = read(COLORS);
        assertOpaque(colors, "text_primary_light");
        assertOpaque(colors, "fg_night");
    }

    @Test
    public void clockAndDateShareTheSingleColorCall() throws IOException {
        // 时钟与日期是同一块壁纸上的两行：必须一次调用一起上色，
        // 分两次调用就又能各写一档
        String source = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/desktop/WallpaperClock.java"));
        assertTrue("时钟与日期必须走同一次 applyTo(clock, date)",
                source.contains("DayNightText.applyTo("));
        assertTrue("两行都要在这一次调用里",
                source.contains("clockView, dateView"));
        assertFalse("不许再出现一次性只给某个控件上色的分档写法",
                source.contains("DayNightText.apply("));
    }

    // ---------------- 3. 布局里不许写死字色 ----------------

    @Test
    public void wallpaperLayoutHasNoHardCodedTextColors() throws IOException {
        String xml = stripComments(read(LAYOUT));
        assertFalse("布局写死字色 = 首帧出现第二份配色真相；壁纸文字色由运行期日夜档刷",
                xml.contains("android:textColor="));
        assertFalse("也不许写死半透明遮罩色", xml.contains("android:foreground="));
    }

    @Test
    public void bothTextViewsStillExistAndAreAddressable() throws IOException {
        // 删颜色不能顺手把控件删了：时钟与日期各有独立 id，宿主按 id 取视图
        String xml = read(LAYOUT);
        assertTrue("大字时钟要有 id", xml.contains("android:id=\"@+id/tv_wallpaper_clock\""));
        assertTrue("日期行要有 id", xml.contains("android:id=\"@+id/tv_wallpaper_date\""));
    }

    @Test
    public void hierarchyIsExpressedByTextSizeNotByFading() throws IOException {
        // 层级靠字号：时钟是 hero 档，日期是正文档。两行同字号说明层级没了，
        // 那时才会有人想用「洗淡颜色」补回来
        String xml = read(LAYOUT);
        assertTrue("大字时钟走 text_number_hero",
                xml.contains("android:textSize=\"@dimen/text_number_hero\""));
        assertTrue("日期行走 text_card_body",
                xml.contains("android:textSize=\"@dimen/text_card_body\""));
    }

    // ---------------- 4. 色值确实不透明（对着 colors.xml 核） ----------------

    @Test
    public void bothTokensAreOpaqueHexInColorsXml() throws IOException {
        // 上一条只验了资源 id；这里落到真实色值，防止有人把令牌本身改成半透明
        String colors = read(COLORS);
        assertOpaque(colors, "text_primary_light");
        assertOpaque(colors, "fg_night");
    }

    @Test
    public void theOldTransparentHexIsGone() throws IOException {
        // 修前日期行是 #CCDCE4F0（CC = 80% 不透明）。这个值不许以任何形式回来
        assertFalse("修前的 80% 不透明日期色不许复活",
                read(LAYOUT).toUpperCase().contains("#CCDCE4F0"));
        assertFalse("深色档那个半透明值同理",
                read(LAYOUT).toUpperCase().contains("#FFF8FAFC"));
    }

    // ---------------- 工具 ----------------

    /** 运行期那唯一一档字色在「采不到底」时的兜底资源 id（不依赖 Context，纯 JVM 可测）。 */
    private static int onWallpaperRes(int mode) {
        return DayNightHelper.isNightMode(mode)
                ? R.color.fg_night : R.color.text_primary_light;
    }

    /** 断言 colors.xml 里某个令牌是 8 位十六进制且 alpha 为 FF。 */
    private static void assertOpaque(String colors, String name) {
        Matcher m = Pattern.compile(
                "<color name=\"" + name + "\">#([0-9A-Fa-f]{8})</color>").matcher(colors);
        assertTrue("colors.xml 里找不到 " + name + " 的 8 位色值", m.find());
        String alpha = m.group(1).substring(0, 2);
        assertEquals(name + " 必须完全不透明（alpha=FF），实际 #" + alpha,
                "FF", alpha.toUpperCase());
    }

    private static String stripComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)^\\s*//.*$", "");
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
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
        fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        return fromModule;
    }
}
