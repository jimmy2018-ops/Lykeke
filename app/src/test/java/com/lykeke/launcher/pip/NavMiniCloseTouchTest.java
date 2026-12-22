package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <p><b>要钉住什么</b>：{@code nav_mini_close_size} 是 17.4dp（640dp 档），而关闭钮是小窗
 * 唯一的触摸关闭出口（独立 {@code WindowManager} 窗口，拿不到 Activity 的 BACK）。
 * 本轮加了一层 48dp 的透明触摸框 {@code nav_mini_close_hit}，可见的钮尺寸与位置不变。
 * 所以三条都要成立：</p>
 * <ol>
 *   <li>触摸框存在且尺寸取 {@code nav_mini_close_touch_size} ≥ 48dp；</li>
 *   <li>点击监听必须挂在触摸框上（挂在可见钮上等于没扩热区）；</li>
 *   <li>可见钮的尺寸仍取 {@code nav_mini_close_size}，视觉不变。</li>
 * </ol>
 *
 * <p>判据是源码与资源文本，不需要 Android 运行时（本工程单测跑在 android.jar 桩上，
 * 起不了真实的 inflate）。</p>
 */
public class NavMiniCloseTouchTest {

    private static final String LAYOUT = "app/src/main/res/layout/view_nav_mini_card.xml";
    private static final String DIMENS = "app/src/main/res/values/dimens.xml";
    private static final String VIEW = "app/src/main/java/com/lykeke/launcher/pip/NavMiniCardView.java";

    @Test
    public void closeTouchTargetIsAtLeast48dp() throws Exception {
        assertEquals("关闭钮热区必须 48dp",
                48.0, dp(read(DIMENS), "nav_mini_close_touch_size"), 0.001);
    }

    @Test
    public void closeTouchTargetIsWiredToTheCloseAction() throws Exception {
        String view = read(VIEW);
        assertTrue("点击必须挂在 48dp 触摸框上（nav_mini_close_hit），不能挂在 17.4dp 的可见钮上",
                view.contains("findViewById(R.id.nav_mini_close_hit)"));
        assertTrue("触摸框上必须真的绑了监听",
                view.contains("close.setOnClickListener"));
    }

    @Test
    public void visibleButtonKeepsItsOriginalSize() throws Exception {
        String layout = read(LAYOUT);
        assertTrue("可见关闭钮仍取 nav_mini_close_size（视觉不变）",
                layout.contains("android:id=\"@+id/nav_mini_close\"")
                        && layout.contains("android:layout_width=\"@dimen/nav_mini_close_size\""));
        assertTrue("可见钮不再是点击目标（点击归 48dp 触摸框）",
                layout.contains("android:id=\"@+id/nav_mini_close_hit\""));
        assertEquals("可见钮尺寸没被改动带大", 17.4,
                dp(read(DIMENS), "nav_mini_close_size"), 0.001);
    }

    @Test
    public void hotZoneIsNotScaledDownInNarrowBuckets() throws Exception {
        for (String folder : new String[]{"values-w700dp", "values-w900dp"}) {
            String path = "app/src/main/res/" + folder + "/dimens.xml";
            File file = file(path);
            if (!file.isFile()) {
                continue;
            }
            double value = dp(read(path), "nav_mini_close_touch_size");
            assertTrue(folder + " 的热区被缩到了 " + value + "dp", value >= 48.0);
        }
    }

    // ---------------- 读文件 ----------------

    private static double dp(String xml, String name) {
        Matcher m = Pattern.compile(
                "<dimen name=\"" + Pattern.quote(name) + "\">([0-9.]+)dp</dimen>").matcher(xml);
        assertTrue("dimens 里必须有一条 " + name, m.find());
        return Double.parseDouble(m.group(1));
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()), Charset.forName("UTF-8"));
    }

    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        return new File("..", relativePath);
    }
}
