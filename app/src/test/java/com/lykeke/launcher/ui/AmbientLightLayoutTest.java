package com.lykeke.launcher.ui;

import static org.junit.Assert.assertArrayEquals;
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
import java.nio.file.Paths;

/**
 * 1) 真实分栏测量（左 34% 且 ≥ 180dp、右取余、右内容区 &lt; 360dp 堆叠）；
 * 2) 左栏未选中/选中导航行玻璃与焦点/按压选择器及 ≥ 48dp 热区。
 */
public class AmbientLightLayoutTest {

    @Test
    public void computeSplitWidthsHonors34PercentAnd180DpMinimum() {
        assertArrayEquals(new int[]{340, 660},
                AmbientLightLayout.computeSplitWidths(1000, 180));
        assertArrayEquals(new int[]{180, 260},
                AmbientLightLayout.computeSplitWidths(440, 180));
        assertArrayEquals(new int[]{360, 520},
                AmbientLightLayout.computeSplitWidths(880, 360));
        assertArrayEquals(new int[]{180, 350},
                AmbientLightLayout.computeSplitWidths(530, 180));
        assertArrayEquals(new int[]{181, 350},
                AmbientLightLayout.computeSplitWidths(531, 180));
    }

    @Test
    public void computeSplitWidthsClampsTinyAndNonPositiveContainers() {
        assertArrayEquals(new int[]{120, 0},
                AmbientLightLayout.computeSplitWidths(120, 180));
        assertArrayEquals(new int[]{0, 0},
                AmbientLightLayout.computeSplitWidths(0, 180));
        assertArrayEquals(new int[]{0, 0},
                AmbientLightLayout.computeSplitWidths(-50, 180));
    }

    @Test
    public void minLeftPxPrefersViewMinimumAndFallsBackTo180Dp() {
        assertEquals(270, AmbientLightLayout.minLeftPx(270, 1.0f));
        assertEquals(360, AmbientLightLayout.minLeftPx(0, 2.0f));
        assertEquals(270, AmbientLightLayout.minLeftPx(0, 1.5f));
        assertEquals(0, AmbientLightLayout.minLeftPx(0, 0f));
    }

    @Test
    public void rightContentStackingSubtractsPaddingBefore360DpCheck() {
        assertEquals(360, AmbientLightLayout.rightContentWidthPx(392, 16, 16));
        assertFalse(AmbientLightLayout.shouldStackRightContent(392, 16, 16, 1.0f));
        assertTrue(AmbientLightLayout.shouldStackRightContent(391, 16, 16, 1.0f));

        // 1280x720@320dpi (640dp)：可用 568dp -> 左 193dp、右外宽 375dp；扣 16.2dp 内边距后内容区 358.8dp < 360dp
        assertTrue(AmbientLightLayout.shouldStackRightContent(750, 16, 16, 2.0f));
        // 1024x600@240dpi (682.7dp)：右外宽 403dp、扣内边距后内容区 ≥ 360dp
        assertFalse(AmbientLightLayout.shouldStackRightContent(605, 12, 12, 1.5f));
    }

    @Test
    public void navRowBackgroundSelectsGlassFocusSelectorsForAllStates() throws IOException {
        assertEquals(R.drawable.bg_music_library_row_day,
                AmbientLightChrome.navRowBackgroundRes(false, false));
        assertEquals(R.drawable.bg_music_library_row_night,
                AmbientLightChrome.navRowBackgroundRes(false, true));
        assertEquals(R.drawable.bg_music_sources_selected_day,
                AmbientLightChrome.navRowBackgroundRes(true, false));
        assertEquals(R.drawable.bg_music_sources_selected_night,
                AmbientLightChrome.navRowBackgroundRes(true, true));

        verifySelectorHasFocusAndPress(
                "app/src/main/res/drawable/bg_music_library_row_day.xml",
                "bg_music_library_focus_day", "bg_music_library_chip_day");
        verifySelectorHasFocusAndPress(
                "app/src/main/res/drawable/bg_music_library_row_night.xml",
                "bg_music_library_focus_night", "bg_music_library_chip_night");
        verifySelectorHasFocusAndPress(
                "app/src/main/res/drawable/bg_music_sources_selected_day.xml",
                "bg_music_sources_selected_focus_day", "bg_music_library_selected_day");
        verifySelectorHasFocusAndPress(
                "app/src/main/res/drawable/bg_music_sources_selected_night.xml",
                "bg_music_sources_selected_focus_night", "bg_music_library_selected_night");
    }

    @Test
    public void layoutAndChromeSourcesEnforceRealMeasureAnd48DpHotZone() throws IOException {
        String pageXml = read("app/src/main/res/layout/page_ambient_light.xml");
        String layoutSrc = read("app/src/main/java/com/lykeke/launcher/ui/AmbientLightLayout.java");
        String chromeSrc = read("app/src/main/java/com/lykeke/launcher/ui/AmbientLightChrome.java");
        String pageSrc = read("app/src/main/java/com/lykeke/launcher/ui/AmbientLightPage.java");

        assertTrue(pageXml.contains("<com.lykeke.launcher.ui.AmbientLightLayout"));
        assertTrue(pageXml.contains("android:minWidth=\"180dp\""));
        assertTrue(pageXml.contains("android:minHeight=\"@dimen/page_row_height\""));
        assertTrue(layoutSrc.contains("protected void onMeasure("));
        assertTrue(layoutSrc.contains("rightContentMeasuredListener.onRightContentMeasured("));
        assertTrue(pageSrc.contains("setOnRightContentMeasuredListener("));
        assertTrue(pageSrc.contains("AmbientLightLayout.rightContentWidthPx("));

        assertFalse("未选中导航行不得使用透明死底",
                chromeSrc.contains("row.setBackgroundColor(Color.TRANSPARENT)"));
        assertTrue(chromeSrc.contains("row.setBackgroundResource(navRowBackgroundRes(selected, night))"));
        assertTrue(chromeSrc.contains("row.setMinimumHeight("));
        assertTrue(read("app/src/main/res/values/dimens.xml")
                .contains("<dimen name=\"page_row_height\">48dp</dimen>"));
    }

    private static void verifySelectorHasFocusAndPress(String path, String focusDrawable,
                                                       String defaultDrawable) throws IOException {
        String xml = read(path);
        assertTrue(path + " 须声明 state_focused",
                xml.contains("android:state_focused=\"true\"") && xml.contains(focusDrawable));
        assertTrue(path + " 须声明 state_pressed",
                xml.contains("android:state_pressed=\"true\"") && xml.contains(focusDrawable));
        assertTrue(path + " 须有默认玻璃底 " + defaultDrawable, xml.contains(defaultDrawable));
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return new String(Files.readAllBytes(fromModule.toPath()), Charset.forName("UTF-8"));
        }
        fail("找不到 " + relativePath + "，当前目录 " + Paths.get("").toAbsolutePath());
        return "";
    }
}
