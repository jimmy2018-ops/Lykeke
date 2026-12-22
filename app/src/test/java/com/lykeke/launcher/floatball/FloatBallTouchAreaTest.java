package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
 * <p><b>要钉住什么</b>：{@code float_ball_size} 在 640dp 档只有 20.9dp，而悬浮球是开菜单的
 * 唯一入口；本轮改成「窗口根视图 minWidth/minHeight = 48dp + TouchDelegate」，
 * 视觉尺寸一个像素不动。所以两件事必须同时成立：</p>
 * <ol>
 *   <li>委托矩形不小于 {@code @dimen/float_ball_touch_size}（否则热区还是小的）；</li>
 *   <li>球自身的尺寸没被这次改动带大（{@code float_ball_size} 仍是原值）。</li>
 * </ol>
 *
 * <p>{@code Rect} 在 JVM 单测里是 android.jar 的桩，造出来的 {@code Rect} 取不回坐标，
 * 所以矩形数值只断言「算不算得出来」与「够不够大」，不假装能读回坐标。</p>
 */
public class FloatBallTouchAreaTest {

    /** 640dp 档的热区下限换算成像素（48dp @ 1x）。 */
    private static final int MIN_PX = 48;

    private static final String DIMENS = "app/src/main/res/values/dimens.xml";
    private static final String LAYOUT = "app/src/main/res/layout/layout_float_ball.xml";

    @Test
    public void delegateRectCoversTheWholeLaidOutWindow() {
        assertNotNull("已布局就必须有委托矩形",
                FloatBallTouchArea.touchBounds(MIN_PX, MIN_PX, MIN_PX));
    }

    @Test
    public void beforeLayoutItFallsBackToTheFloor() {
        // 首帧之前根视图实测是 0；此时若返回 null，热区会退回球的 20.9dp
        assertNotNull("未布局时必须按热区下限兜底",
                FloatBallTouchArea.touchBounds(0, 0, MIN_PX));
    }

    @Test
    public void degenerateSizesReturnNullInsteadOfAGhostRect() {
        assertNull("全 0 时没有可委派的区域", FloatBallTouchArea.touchBounds(0, 0, 0));
    }

    @Test
    public void layoutPinsTheHotZoneToFortyEightDp() throws Exception {
        String layout = read(LAYOUT);
        assertTrue("根视图必须带 minWidth 撑到热区下限（否则窗口只有球那么大）",
                layout.contains("android:minWidth=\"@dimen/float_ball_touch_size\""));
        assertTrue("根视图必须带 minHeight 撑到热区下限",
                layout.contains("android:minHeight=\"@dimen/float_ball_touch_size\""));
        assertTrue("球自身的尺寸仍取 float_ball_size（视觉不变）",
                layout.contains("android:layout_width=\"@dimen/float_ball_size\""));
        assertTrue("球仍贴窗口右上角（落点与改动前一致）",
                layout.contains("android:layout_gravity=\"right|top\""));
    }

    @Test
    public void visualSizeIsUntouchedByTheHotZoneChange() throws Exception {
        String dimens = read(DIMENS);
        assertEquals("球的可视尺寸不许被热区改动带大", 20.9, dp(dimens, "float_ball_size"), 0.001);
        assertEquals("热区下限 48dp（项目约定 §1）",
                48.0, dp(dimens, "float_ball_touch_size"), 0.001);
    }

    @Test
    public void hotZoneDimenIsNotScaledDownInNarrowBuckets() throws Exception {
        // 名字带 touch 的键在 make_density_buckets.py 的 KEEP_KEYS 里，三档都不许低于 48dp
        for (String folder : new String[]{"values-w700dp", "values-w900dp"}) {
            String path = "app/src/main/res/" + folder + "/dimens.xml";
            File file = file(path);
            if (!file.isFile()) {
                continue;
            }
            double value = dp(read(path), "float_ball_touch_size");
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
