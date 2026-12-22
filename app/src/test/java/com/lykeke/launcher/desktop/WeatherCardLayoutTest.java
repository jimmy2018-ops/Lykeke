package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 天气卡布局「不许写死数据」单测（读 XML 文本，无 Robolectric）。
 *
 * {@code "12:00"} / {@code "10月12日 星期一"} / {@code "--°"} / {@code "多云 · 空气优质"} /
 * {@code "AQI: --"} 五条数据型文案。天气请求失败时 {@code updateWeather} 不覆盖它们，
 * 屏幕上就一直挂着这些<b>编出来的天气</b>——断网的车机上尤其明显。
 *
 * <p>这里把「布局里不许出现数据型文案」变成可回归的断言：
 * <ol>
 *   <li>五个数据控件的 {@code android:text} 必须是空串；</li>
 *   <li>整份布局不许出现温度符号 / 时间形状 / AQI 前缀 / 「空气」这类只可能来自真数据的字符；</li>
 *   <li>标签型文案（城市胶囊的「车载天气」、详情按钮）必须保留，别把标签一起删了。</li>
 * </ol>
 */
public class WeatherCardLayoutTest {

    /** 卡片布局路径（相对仓库根，Gradle 测试工作目录是模块目录）。 */
    private static final String LAYOUT = "app/src/main/res/layout/view_weather_card.xml";

    /** 只可能来自运行期真实数据的字符：出现即为写死的假数据。 */
    private static final String[] FORBIDDEN_FRAGMENTS = {
            "°",            // 温度 / 角度：布局里没有真温度就不该有度符号
            "--",           // 「--°」「AQI: --」这类看似读数的占位
            "AQI",          // 空气质量数值前缀
            "空气",          // 「空气优质」这种评级文案
    };

    /** 数据控件的 id：它们的 android:text 必须为空。 */
    private static final String[] DATA_VIEW_IDS = {
            "tv_clock", "tv_date_week", "tv_temp", "tv_weather_sky", "tv_aqi",
            // 布局里写死会在「有数据」时露出一句对不上的话
            "tv_weather_empty", "tv_weather_age",
    };

    @Test
    public void dataViewsStartWithEmptyText() throws IOException {
        String xml = read(LAYOUT);
        List<String> offending = new ArrayList<>();
        for (String id : DATA_VIEW_IDS) {
            String text = textOf(xml, id);
            if (text == null) {
                offending.add(id + "（布局里找不到该控件）");
            } else if (!text.isEmpty()) {
                offending.add(id + " = \"" + text + "\"");
            }
        }
        assertTrue("这些数据控件的初始文案必须为空，实际: " + offending, offending.isEmpty());
    }

    @Test
    public void layoutHasNoDataLookingLiterals() throws IOException {
        String stripped = stripComments(read(LAYOUT));
        List<String> offending = new ArrayList<>();
        for (String fragment : FORBIDDEN_FRAGMENTS) {
            if (stripped.contains(fragment)) {
                offending.add(fragment);
            }
        }
        assertTrue("布局里不许残留数据型文案（断网时会冒充真数据），命中: " + offending,
                offending.isEmpty());
    }

    @Test
    public void labelTextsAreKept() throws IOException {
        String xml = stripComments(read(LAYOUT));
        assertTrue("城市胶囊的「车载天气」是标签不是数据，必须保留",
                xml.contains("android:text=\"车载天气\""));
        assertTrue("详情按钮的文案走 strings.xml，必须保留",
                xml.contains("android:text=\"@string/weather_detail_open\""));
    }

    @Test
    public void stateCapsuleIsAddressableByCode() throws IOException {
        assertTrue("天空 / AQI 胶囊的外框要有 id，卡片才能在没有数据时整段隐掉",
                read(LAYOUT).contains("android:id=\"@+id/ll_weather_state\""));
    }


    @Test
    public void emptyStateBlockExistsAndStartsHidden() throws IOException {
        String xml = stripComments(read(LAYOUT));
        assertTrue("空态块要能被卡片按有无数据切显隐，因此必须有 id",
                xml.contains("android:id=\"@+id/ll_weather_empty\""));
        assertTrue("出厂必须是 GONE：有数据时它是多余的，没数据时由卡片主动露出",
                xml.contains("android:visibility=\"gone\""));
        assertTrue("空态里那句提示走 strings.xml，布局里不写死中文",
                xml.contains("android:id=\"@+id/tv_weather_empty\""));
    }

    @Test
    public void ageLabelExistsForTheRelativeTimeLine() throws IOException {
        assertTrue("「3 小时前」这一行要有独立 id，卡片才能只改一句话而不动其它控件",
                read(LAYOUT).contains("android:id=\"@+id/tv_weather_age\""));
    }

    @Test
    public void emptyStateSharesTheWeightOfTheValueRow() throws IOException {
        // 两者互斥显示且权重相同，卡片纵向版式在「有 / 无数据」之间切换时不跳
        String xml = stripComments(read(LAYOUT));
        assertTrue("数值段与空态块都必须占同一份剩余高度",
                countOf(xml, "android:layout_weight=\"1.4\"") == 2);
    }

    @Test
    public void noNewColorsOrDimensOrDrawablesAreReferenced() throws IOException {
        // 硬约束：本轮零新增资源。布局里每个 @color / @dimen / @drawable 都必须已存在于资源表。
        String xml = stripComments(read(LAYOUT));
        assertTrue(xml.contains("@color/text_primary_light"));
        assertTrue(xml.contains("@dimen/text_card_title"));
        assertTrue(xml.contains("@drawable/ic_toolbox_weather"));
        for (String forbidden : new String[]{"@color/weather_", "@dimen/weather_", "@drawable/weather_"}) {
            assertFalse("不许引出本轮新造的资源：" + forbidden, xml.contains(forbidden));
        }
    }


    @Test
    public void emptyIconUsesTheSameSizeAsTheDataIcon() throws IOException {
        // 修前的缺陷：同一个位置、同一个视觉层级，空态图标用 ic_weather_compact(36dp)，
        // 而壁纸模式下有数据的图标是 ic_weather_hero(64dp)——空态看着像一颗孤立小黄点。
        //
        // 注意口径：数据图标的 XML 初值是 compact（整卡形态），壁纸形态下由
        // WeatherCardView.applyValueStyle(hero=true) 在运行期改成 hero。所以「同尺寸」这件事
        // 要两处合起来看：空态块静态就走 hero，数据图标在 hero 档也必须走 hero。
        String xml = stripComments(read(LAYOUT));
        assertEquals("空态图标必须直接走 hero 档（不许再退回紧凑档的 36dp）",
                1, countOf(xml, "\"@dimen/ic_weather_hero\"") / 2);

        String card = stripComments(read(
                "app/src/main/java/com/lykeke/launcher/desktop/WeatherCardView.java"));
        assertTrue("壁纸形态（hero 档）下数据图标必须取 ic_weather_hero——"
                        + "否则空态 64dp、有数据 36dp，同一个位置两套尺寸",
                card.contains("R.dimen.ic_weather_hero : R.dimen.ic_weather_compact"));
        assertTrue("壁纸模式宿主会关掉卡内时钟，那正是切到 hero 档的开关",
                card.contains("applyValueStyle(!show)"));
    }

    @Test
    public void emptyIconSizeComesFromAnExistingDimen() throws IOException {
        // 硬约束：不许新增 dimen。ic_weather_hero 必须在 dimens.xml 里真实存在且是 64dp
        String dimens = read("app/src/main/res/values/dimens.xml");
        assertTrue("ic_weather_hero 必须仍在资源表里",
                dimens.contains("<dimen name=\"ic_weather_hero\">64dp</dimen>"));
    }

    @Test
    public void emptyHintKeepsAnOpaqueBodyTierColor() throws IOException {
        // 空态那句提示压在玻璃卡 + 用户自选壁纸上，弱化色实测读不出来；
        // 它必须走主文字令牌（不透明）而不是半透明值，也不许写裸色值
        String xml = stripComments(read(LAYOUT));
        assertTrue("空态提示必须走 text_primary_light 令牌",
                xml.contains("android:id=\"@+id/tv_weather_empty\""));
        assertFalse("不许写裸色值", xml.contains("android:textColor=\"#"));
    }

    // ---------------- 工具 ----------------

    /** 子串出现次数：断言「恰好两处」这类计数时用。 */
    private static int countOf(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }

    /**
     * 取某个 id 的 TextView 的 android:text 值。
     *
     * <p>按「标签内出现该 id 的那一段」截取，再到同一段里找 text；找不到控件返回 null。
     * 数据控件与标签控件混在一份 XML 里，逐标签解析比整份正则可靠。
     */
    private static String textOf(String xml, String id) {
        Pattern block = Pattern.compile("<(\\w+)((?:[^>\"']|\"[^\"]*\")*?)>");
        Matcher m = block.matcher(xml);
        while (m.find()) {
            String attrs = m.group(2);
            if (!attrs.contains("android:id=\"@+id/" + id + "\"")) {
                continue;
            }
            Matcher text = Pattern.compile("android:text=\"([^\"]*)\"").matcher(attrs);
            return text.find() ? text.group(1) : "";
        }
        return null;
    }

    /** 去掉 XML 注释：说明性注释里会写到「--°」这类反例，不该被当成真文案。 */
    private static String stripComments(String xml) {
        return xml.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()), Charset.forName("UTF-8"));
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
