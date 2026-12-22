package com.lykeke.launcher.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * 音乐页来源切换器单行指引与旋钮可达焦点环。
 */
public class MusicUnifiedSourcesTest {

    private static final String SOURCE_BAR =
            "app/src/main/java/com/lykeke/launcher/music/MusicSourceBar.java";
    private static final String SOURCE_CHIP =
            "app/src/main/java/com/lykeke/launcher/music/SourceChip.java";
    private static final String MUSIC_PAGE =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageView.java";
    private static final String MUSIC_INK =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageInk.java";
    private static final String MUSIC_LAYOUT =
            "app/src/main/res/layout/page_music_full.xml";
    private static final String STRINGS =
            "app/src/main/res/values/strings.xml";
    private static final String VEHICLE_ACTIONS =
            "app/src/main/java/com/lykeke/launcher/desktop/VehicleControlActions.java";
    private static final String VEHICLE_STRIP =
            "app/src/main/java/com/lykeke/launcher/desktop/VehicleControlStripView.java";

    @Test
    public void sourceBarIncludesBluetoothAndWiresFocusChain() throws Exception {
        String code = codeOnly(read(SOURCE_BAR));
        assertTrue("来源切换器必须包含蓝牙音乐片",
                code.contains("R.string.music_source_bluetooth"));
        assertTrue("蓝牙音乐片必须触发 actions.useBluetooth()",
                code.contains("actions.useBluetooth()"));
        assertTrue("来源片必须显式串接左右焦点与封住下沿，并接上控制区下移入口",
                code.contains("linkChipFocus()")
                        && code.contains("linkDownIntoChips(")
                        && code.contains("setNextFocusLeftId")
                        && code.contains("setNextFocusRightId")
                        && code.contains("setNextFocusDownId"));
    }

    @Test
    public void musicPageAndDesktopCapsuleShareBluetoothLaunchAndUnavailableCopy()
            throws Exception {
        String page = codeOnly(read(MUSIC_PAGE));
        assertTrue("音乐页蓝牙动作必须走 BluetoothMusicSource.launch",
                page.contains("BluetoothMusicSource.launch("));
        assertTrue("音乐页不可用必须用 vehicle_control_bt_unavailable 如实提示",
                page.contains("R.string.vehicle_control_bt_unavailable"));

        String actions = codeOnly(read(VEHICLE_ACTIONS));
        assertTrue("桌面胶囊蓝牙动作须与音乐页同口径",
                actions.contains("BluetoothMusicSource.launch(")
                        && actions.contains("R.string.vehicle_control_bt_unavailable"));

        String strip = codeOnly(read(VEHICLE_STRIP));
        assertTrue("桌面 6 胶囊须使用 vehicle_control_bt",
                strip.contains("R.string.vehicle_control_bt"));

        String strings = read(STRINGS);
        assertTrue("音乐页蓝牙芯片与桌面胶囊文案必须同为「蓝牙音乐」",
                strings.contains("<string name=\"music_source_bluetooth\">蓝牙音乐</string>")
                        && strings.contains("<string name=\"vehicle_control_bt\">蓝牙音乐</string>"));
        assertTrue("不可用文案必须为「未检测到蓝牙音乐应用或设备未连接」",
                strings.contains("<string name=\"vehicle_control_bt_unavailable\">"
                        + "未检测到蓝牙音乐应用或设备未连接</string>"));
        assertTrue("必须提供单行简短指引文案",
                strings.contains("<string name=\"music_source_bluetooth_hint\">"
                        + "蓝牙音乐点此打开车机蓝牙应用</string>"));
    }

    @Test
    public void musicPageLayoutAndInkExposeSingleLineGuidanceAndFocusRing() throws Exception {
        String layout = read(MUSIC_LAYOUT);
        assertTrue("来源切换位必须摆放单行指引控件",
                layout.contains("tv_music_page_source_hint")
                        && layout.contains("@string/music_source_bluetooth_hint")
                        && layout.contains("android:singleLine=\"true\""));

        String ink = codeOnly(read(MUSIC_INK));
        assertTrue("指引文字必须纳入局部玻璃自适应墨色",
                ink.contains("R.id.tv_music_page_source_hint"));

        String chip = codeOnly(read(SOURCE_CHIP));
        assertTrue("来源片必须使用 StateListDrawable 与 ROLE_FOCUS_RING 提供可见焦点环",
                chip.contains("StateListDrawable")
                        && chip.contains("android.R.attr.state_focused")
                        && chip.contains("ROLE_FOCUS_RING"));
        assertFalse("来源片不许设 focusableInTouchMode 以免吞掉首点击",
                chip.contains("setFocusableInTouchMode(true)"));
    }

    private static String codeOnly(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? source.length() : end + 2;
                continue;
            }
            if (source.startsWith("//", i)) {
                int end = source.indexOf('\n', i);
                i = end < 0 ? source.length() : end;
                continue;
            }
            out.append(source.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static String read(String relativePath) throws Exception {
        File direct = new File(relativePath);
        File file = direct.isFile() ? direct : new File("../" + relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
