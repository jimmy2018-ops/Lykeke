package com.lykeke.launcher.navi;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>{@link TrafficLightTest} 钉的是判据本身（{@link TrafficLightSource#shouldShow}），
 * 这里钉的是**判据真的被接到了视图上**——只有判据对、视图没接，界面上照样会留一个空壳。
 * 三条都要成立：
 * <ol>
 *   <li>视图构造完就是 {@code GONE}：还没收到任何灯态时不许先闪一块空白；</li>
 *   <li>{@code render()} 在判据为假时 {@code setVisibility(GONE)}，为真才 {@code VISIBLE}；</li>
 *   <li>布局里没有任何「无信号时显示 --」的兜底文本，读秒只在有灯态时被写入。</li>
 * </ol>
 *
 * <p>判据是源码与资源文本：本工程单测跑在 android.jar 桩上，inflate 起不来。
 */
public class TrafficLightGoneTest {

    private static final String VIEW = "app/src/main/java/com/lykeke/launcher/navi/TrafficLightView.java";
    private static final String LAYOUT = "app/src/main/res/layout/view_traffic_light.xml";

    @Test
    public void viewStartsGone() throws Exception {
        String view = read(VIEW);
        assertTrue("构造完必须立刻 GONE，不许先闪一块空白",
                view.contains("setVisibility(GONE);"));
    }

    @Test
    public void renderHidesOnFalseAndShowsOnTrue() throws Exception {
        String view = read(VIEW);
        assertTrue("render 必须用 shouldShow 这一条判据，不许各处自己再判一次",
                view.contains("TrafficLightSource.shouldShow(source)"));
        assertTrue("判据为假时要 GONE", view.contains("setVisibility(GONE);"));
        assertTrue("判据为真时才 VISIBLE", view.contains("setVisibility(VISIBLE);"));
    }

    @Test
    public void noPlaceholderTextWhenSignalIsMissing() throws Exception {
        String layout = read(LAYOUT);
        // 只认 android:text 属性：注释里的 <!-- --> 分隔符不是占位文本
        assertFalse("无信号时不许留「--」这类占位文本",
                layout.contains("android:text=\"--"));
        assertFalse("也不许先把 0 写死在布局里",
                layout.contains("android:text=\"0\""));
        assertFalse("同样不许写死一个空白读数占位",
                layout.contains("android:text=\" \""));
    }

    @Test
    public void layoutHasNoRootPaddingThatWouldStillOccupyHeight() throws Exception {
        String layout = read(LAYOUT);
        // <merge> 是唯一的根：外框尺寸由使用方的标签给，视图自己 GONE 时整块不参与测量
        assertTrue("布局根必须是 <merge>", layout.contains("<merge"));
        assertFalse("merge 根不许带 padding", layout.contains("<merge xmlns")
                && layout.contains("android:padding"));
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        return new File("..", relativePath);
    }
}
