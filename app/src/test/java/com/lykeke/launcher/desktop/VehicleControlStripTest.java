package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 */
public class VehicleControlStripTest {

    @Test
    public void capsuleUsesMainLiquidGlassContrastAndFocus() throws IOException {
        String capsuleSrc = read(
                "app/src/main/java/com/lykeke/launcher/desktop/VehicleControlCapsuleView.java");
        assertTrue("胶囊必须实现 AdaptiveGlassCard",
                capsuleSrc.contains("implements AdaptiveGlassCard"));
        assertTrue("胶囊必须使用 GlassArea.MAIN 液态玻璃",
                capsuleSrc.contains("GlassArea.MAIN"));
        assertTrue("胶囊前景墨色必须走 BackdropLuminance 局部面亮度采样",
                capsuleSrc.contains("BackdropLuminance.medianStackedSurfaceOf"));
        assertTrue("胶囊必须绑定旋钮呼吸焦点环",
                capsuleSrc.contains("FocusBreathMotion.bind"));
        assertTrue("胶囊必须可获焦以支持旋钮/方向键遍历",
                capsuleSrc.contains("setFocusable(true)"));
        assertFalse("禁止退回 CardChrome 旧写死深底",
                capsuleSrc.contains("card_bg_night_alpha"));
    }

    @Test
    public void stripDefinesAllSixControlsAndRegistersWithBackdropHost() throws IOException {
        String stripSrc = read(
                "app/src/main/java/com/lykeke/launcher/desktop/VehicleControlStripView.java");
        String[] requiredStrings = {
                "vehicle_control_climate",
                "vehicle_control_seat",
                "vehicle_control_drive",
                "vehicle_control_tire",
                "vehicle_control_bt",
                "vehicle_control_360"
        };
        for (String key : requiredStrings) {
            assertTrue("车控条缺少条目: " + key, stripSrc.contains(key));
        }
        assertTrue("车控条必须将每枚胶囊注册给 CardRegistration（自持局部对比度配色）",
                stripSrc.contains("cards.register(item)"));
    }

    @Test
    public void wallpaperLayoutAndHostWiringCoverSixEntries() throws IOException {
        String xmlSrc = read("app/src/main/res/layout/view_mode_wallpaper.xml");
        assertTrue("壁纸模式布局必须挂载 view_vehicle_control_strip",
                xmlSrc.contains("view_vehicle_control_strip"));
        String actionsSrc = read(
                "app/src/main/java/com/lykeke/launcher/desktop/VehicleControlActions.java");
        assertTrue("空调入口须走 HvacPanelManager 或弹层降级",
                actionsSrc.contains("HvacPanelManager.toggle")
                        && actionsSrc.contains("commonSettings.openClimate()"));
        assertTrue("座椅记忆须走 commonSettings.openSeatMemory()",
                actionsSrc.contains("commonSettings.openSeatMemory()"));
        assertTrue("驾驶模式须走 commonSettings.openDriveMode()",
                actionsSrc.contains("commonSettings.openDriveMode()"));
        assertTrue("胎压须走 commonSettings.openTireSettings()",
                actionsSrc.contains("commonSettings.openTireSettings()"));
        assertTrue("蓝牙音频须走 BluetoothMusicSource.launch 并在不可用时提示",
                actionsSrc.contains("BluetoothMusicSource.launch")
                        && actionsSrc.contains("vehicle_control_bt_unavailable"));
        assertTrue("360 全景须走 Camera360Controller.launchAvmCamera 并在不可用时提示",
                actionsSrc.contains("launchAvmCamera")
                        && actionsSrc.contains("vehicle_control_avm_unavailable"));
        String routerSrc = read(
                "app/src/main/java/com/lykeke/launcher/desktop/DockActionRouter.java");
        assertTrue("Dock 首槽 360 全景失败时须统一弹出 vehicle_control_avm_unavailable Toast",
                routerSrc.contains("launchAvmCamera")
                        && routerSrc.contains("vehicle_control_avm_unavailable"));
    }

    private static String read(String relPath) throws IOException {
        File direct = new File(relPath);
        File file = direct.isFile() ? direct : new File("../" + relPath);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
