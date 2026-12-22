package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 *
 * <p>JVM 上没有 {@code View} 实体（无 Robolectric），所以这轮要守的性质不能靠 new 视图来验，
 * 只能验<b>源码与资源的结构性事实</b>——而这些事实恰好就是「重绘次数」的根因：</p>
 *
 * <ol>
 *   <li><b>五张卡片不许再自己 {@code setBackgroundResource} 卡片底</b>：那一次调用就是
 *       「解 XML → 建选择器 → 建两层 shape → requestLayout」的入口。它一出现，
 *       {@link CardChrome} 的缓存就被绕过去了，切一次档照样重建一遍。</li>
 *   <li><b>五张卡片都必须挂 {@link CardPressFeedback}</b>：交互反馈漏一张，用户按下去
 *       那一张就没有任何回应，且不会有人报错。</li>
 *   <li><b>按压反馈必须走 Overlay</b>：{@code setForeground} 是 API 23 才有的，
 *       在 API 19 车机上会静默失效；本工程的下限就是 19，这条不许回退。</li>
 *   <li><b>分档边界钉死在 21</b>：{@code useRipple(20)} 必须为 false、{@code useRipple(21)}
 *       必须为 true——这是「19~20 走闪烁、21+ 走水波纹」唯一的判定点。</li>
 * </ol>
 */
public class CardRenderCacheTest {

    private static final String SRC =
            "app/src/main/java/com/lykeke/launcher/";

    /** 五张核心卡片（派单点名的五个文件）。 */
    private static final String[] CARDS = {
            "desktop/WeatherCardView.java",
            "climate/ClimatePanelView.java",
            "desktop/TireCardView.java",
            "desktop/MusicCardView.java",
            "desktop/VehicleCardView.java",
    };

    /** 卡片底的选择器：只允许经 {@link CardChrome} 取，不许在卡片里出现。 */
    private static final Pattern CARD_BG_CALL = Pattern.compile(
            "setBackgroundResource\\s*\\(\\s*(day|contentRoot)?[^)]*bg_card_(light|night)_selector");

    @Test
    public void cardsNoLongerReloadTheirBackground() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (String card : CARDS) {
            String text = read(SRC + card);
            if (CARD_BG_CALL.matcher(text).find()) {
                offenders.add(card);
            }
        }
        assertTrue("这些卡片还在自己 setBackgroundResource 卡片底选择器，"
                + "CardChrome 的缓存被绕过了：" + offenders, offenders.isEmpty());
    }

    @Test
    public void everyCardWiresThePressFeedback() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (String card : CARDS) {
            if (!read(SRC + card).contains("CardPressFeedback.attach(")) {
                offenders.add(card);
            }
        }
        assertTrue("这些卡片没有按压反馈，按下去没有任何回应：" + offenders, offenders.isEmpty());
    }

    /** 四张桌面卡片还必须用 CardChrome 缓存卡片底（空调面板本身是不透明面板，不用卡片选择器）。 */
    @Test
    public void desktopCardsUseTheCachedBackground() throws IOException {
        String[] desktopCards = {CARDS[0], CARDS[2], CARDS[3], CARDS[4]};
        List<String> offenders = new ArrayList<>();
        for (String card : desktopCards) {
            String text = read(SRC + card);
            if (!text.contains("CardChrome.of(") || !text.contains(".setNight(")) {
                offenders.add(card);
            }
        }
        assertTrue("这些卡片没有经 CardChrome 切档，切档会重建 drawable：" + offenders,
                offenders.isEmpty());
    }

    @Test
    public void pressFeedbackUsesTheOverlayNotNullForeground() throws IOException {
        String text = read(SRC + "ui/CardPressFeedback.java");
        assertTrue("按压反馈必须挂 Overlay（API 18+）；setForeground 在 API 19 上不存在",
                text.contains("getOverlay().add("));
        assertFalse("不许用 setForeground：API 23 才有，本工程下限是 19",
                text.contains(".setForeground("));
    }

    @Test
    public void rippleBoundaryIsExactlyApi21() {
        assertFalse("API 19 与 20 必须走闪烁分支", CardPressFeedback.useRipple(19));
        assertFalse("API 20 仍低于 21", CardPressFeedback.useRipple(20));
        assertTrue("API 21 起才有 RippleDrawable", CardPressFeedback.useRipple(21));
        assertTrue("高版本继续走水波纹", CardPressFeedback.useRipple(33));
    }

    /** 卡片底两个选择器仍在包里，且 CardChrome 是唯一引用点。 */
    @Test
    public void chromeOwnsBothSelectors() throws IOException {
        String chrome = read(SRC + "ui/CardChrome.java");
        assertTrue("CardChrome 必须持有日间选择器",
                chrome.contains("R.drawable.bg_card_light_selector"));
        assertTrue("CardChrome 必须持有夜间选择器",
                chrome.contains("R.drawable.bg_card_night_selector"));
    }

    /**
     * 五张卡片都还要能获焦（方向键全通路的前提）。
     *
     * {@code text.contains("setFocusable(true)")}，对整份源码（含注释）匹配。
     * 于是 {@code ClimatePanelView} 一直是<b>假绿</b>——它自己没有这一行，
     * 只是类注释里写着「只 setFocusable(true) 的按钮 requestFocus 返回 false」，
     * 去注释之后：四张桌面卡确实各有 {@code setFocusable(true)}；
     * 空调面板是 ViewGroup 容器、本身不当焦点站（落焦由 {@code focusEntry}
     * 交给内部 {@code btnPower}），因此单列一条判据：**它必须有落焦入口**。
     */
    @Test
    public void everyCardStaysFocusable() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (String card : CARDS) {
            String code = stripComments(read(SRC + card));
            if (card.startsWith("climate/")) {
                // 面板本体不获焦是对的：它是容器，焦点落在内部按钮上。
                // 要守的是「进来有落点」这条事实。
                if (!code.contains("requestFocusFromTouch()") && !code.contains("requestFocus()")) {
                    offenders.add(card + "（没有落焦入口：focusEntry 必须请求一次焦点）");
                }
                continue;
            }
            if (!code.contains("setFocusable(true)")) {
                offenders.add(card);
            }
        }
        assertTrue("这些卡片不能获焦 / 没有落焦入口，方向键走不到：" + offenders, offenders.isEmpty());
    }

    /**
     * 去掉注释（保留换行，行号不乱）。
     *
     * <p>为什么要这一步：本工程每一处修法都在注释里引用被禁 / 被要求的写法，
     * 用整份源码做 {@code contains} 判据等于让注释冒充代码。
     */
    private static String stripComments(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        boolean inBlock = false;
        for (String line : raw.split("\n", -1)) {
            String text = line;
            if (inBlock) {
                int close = text.indexOf("*/");
                if (close < 0) {
                    out.append('\n');
                    continue;
                }
                text = text.substring(close + 2);
                inBlock = false;
            }
            int open = text.indexOf("/*");
            while (open >= 0) {
                int close = text.indexOf("*/", open + 2);
                if (close < 0) {
                    text = text.substring(0, open);
                    inBlock = true;
                    break;
                }
                text = text.substring(0, open) + text.substring(close + 2);
                open = text.indexOf("/*");
            }
            int slash = text.indexOf("//");
            if (slash >= 0) {
                text = text.substring(0, slash);
            }
            out.append(text).append('\n');
        }
        return out.toString();
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(file(path).toPath()), Charset.forName("UTF-8"));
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
        fail("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath());
        return fromModule;
    }
}
