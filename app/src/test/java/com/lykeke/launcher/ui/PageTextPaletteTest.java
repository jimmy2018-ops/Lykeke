package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>三组断言：<b>角色反查</b>（令牌色 / 日间色 / 夜间色三行命中同一角色）、
 * <b>幂等与往返</b>（刷两次不漂移，日→夜能回到原令牌色）、
 * <b>布局不再写死根底</b>（九个弹层页根节点不许再出现 {@code @color/bg}——
 * 内层根底盖住外层主题色，就是本轮「改了没反应」的那个根因）。
 *
 * <p>JVM 上没有 {@code View} 实体（无 Robolectric），所以只测纯函数 {@code Palette}
 * 与静态源码；真实像素由 PM 在车机上按日夜两档实拍。
 */
public class PageTextPaletteTest {

    /** 布局里写的四个深底浅字令牌（与 {@code colors.xml} 同值）。 */
    private static final int XML_FG = 0xFFF8FAFC;
    private static final int XML_SECONDARY = 0xFFB9BED0;
    /**
     * （夜间玻璃上 3.23:1 → 4.56:1）。这里必须跟着改——反查表是「按色值认角色」的，
     * 常量还停在旧值就等于测了一个已经不存在的令牌。
     */
    private static final int XML_MUTED = 0xFFB4C0CE;
    private static final int XML_ACCENT = 0xFF22C55E;
    private static final int XML_WARN = 0xFFF59E0B;

    /** 日间档目标色（主 / 次文字取 {@code ThemeColors.dayColors()}，另两个是新增令牌）。 */
    private static final int DAY_FG = 0xFF1A1A1A;
    private static final int DAY_SECONDARY = 0xFF374151;
    private static final int DAY_MUTED = 0xFF4B5563;
    private static final int DAY_ACCENT = 0xFF14532D;
    private static final int DAY_WARN = 0xFF92400E;

    private static final int ROLE_PRIMARY = 0;
    private static final int ROLE_SECONDARY = 1;
    private static final int ROLE_MUTED = 2;
    private static final int ROLE_ACCENT = 3;
    private static final int ROLE_WARN = 4;

    private static PageTextPalette.Palette palette() {
        int[] xml = {XML_FG, XML_SECONDARY, XML_MUTED, XML_ACCENT, XML_WARN};
        int[] day = {DAY_FG, DAY_SECONDARY, DAY_MUTED, DAY_ACCENT, DAY_WARN};
        return new PageTextPalette.Palette(xml, day, xml);
    }

    @Test
    public void tokenColoursResolveToTheirRole() {
        PageTextPalette.Palette p = palette();
        assertEquals(ROLE_PRIMARY, p.roleOf(XML_FG));
        assertEquals(ROLE_SECONDARY, p.roleOf(XML_SECONDARY));
        assertEquals(ROLE_MUTED, p.roleOf(XML_MUTED));
        assertEquals(ROLE_ACCENT, p.roleOf(XML_ACCENT));
        assertEquals(ROLE_WARN, p.roleOf(XML_WARN));
    }

    @Test
    public void nightKeepsTheOriginalTokenColour() {
        PageTextPalette.Palette p = palette();
        assertEquals(XML_FG, p.pick(XML_FG, true));
        assertEquals(XML_MUTED, p.pick(XML_MUTED, true));
    }

    @Test
    public void dayFlipsToDarkText() {
        PageTextPalette.Palette p = palette();
        assertEquals(DAY_FG, p.pick(XML_FG, false));
        assertEquals(DAY_SECONDARY, p.pick(XML_SECONDARY, false));
        assertEquals(DAY_MUTED, p.pick(XML_MUTED, false));
        assertEquals(DAY_WARN, p.pick(XML_WARN, false));
    }

    @Test
    public void paintingTwiceDoesNotDrift() {
        PageTextPalette.Palette p = palette();
        int once = p.pick(XML_FG, false);
        assertEquals(once, p.pick(once, false));
        // 日间刷完再切夜间，必须回到原令牌色（反查表认得日间值）
        assertEquals(XML_FG, p.pick(once, true));
    }

    @Test
    public void unknownColourIsLeftAlone() {
        PageTextPalette.Palette p = palette();
        int nearAccent = DAY_ACCENT ^ 0x000001;   // 与日间强调色只差一位，仍不该被改
        assertEquals(-1, p.roleOf(nearAccent));
        assertEquals(nearAccent, p.pick(nearAccent, false));
    }

    /**
     *
     * <p>{@link PageTextPalette.Palette#roleOf(int)} 是靠「色值命中哪一列」反查角色的：
     * 两个角色取同一个值，先命中的那个会吞掉另一个——刷出来的字色看着对，层级已经塌了，
     * 而且再刷一次还可能换到别的档。这里把「不许重值」钉成断言。
     */
    @Test
    public void everyDayRoleHasItsOwnColour() {
        int[] day = {DAY_FG, DAY_SECONDARY, DAY_MUTED, DAY_ACCENT, DAY_WARN};
        for (int i = 0; i < day.length; i++) {
            for (int j = i + 1; j < day.length; j++) {
                assertFalse("日间第 " + i + " 与第 " + j + " 个角色取了同一个色值 0x"
                        + Integer.toHexString(day[i]), day[i] == day[j]);
            }
        }
    }

    @Test
    public void popupLayoutsNoLongerHardcodeTheDarkRoot() throws IOException {
        String[] names = {
                "page_about", "page_app_rename", "page_camera360_settings", "page_daynight",
                "page_hud_settings", "page_key_capture", "page_probe", "page_recent_tasks",
                "page_lan_transfer", "page_weather_detail",
        };
        List<String> offending = new ArrayList<>();
        for (String name : names) {
            File layout = file("app/src/main/res/layout/" + name + ".xml");
            String text = new String(Files.readAllBytes(layout.toPath()), Charset.forName("UTF-8"));
            if (text.contains("android:background=\"@color/bg\"")
                    || text.contains("android:background=\"@drawable/bg_page_panel_day\"")) {
                offending.add(name);
            }
        }
        assertTrue("这些页面把根底写成固定深色/固定日间，内层会盖住外层主题色: " + offending,
                offending.isEmpty());
    }

    @Test
    public void pageInsetWiresThePalette() throws IOException {
        String style = read("app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java");
        assertTrue("applyPageInset 必须同时刷字色，否则浅底配浅字",
                style.contains("PageTextPalette.apply(root, night)"));
        assertFalse("弹层页不该自己写颜色值", style.contains("0xFF1A1A1A"));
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
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), fromModule.isFile());
        return fromModule;
    }
}
