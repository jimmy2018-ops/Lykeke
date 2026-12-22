package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 */
public class DockOverlayGlassTest {

    private static final String PACKAGE_DIR =
            "app/src/main/java/com/lykeke/launcher/dockoverlay";

    @Test
    public void plateUsesDockLiquidGlassWithoutDarkBlock() throws IOException {
        String source = read("DockOverlayPlate.java");
        assertTrue("DockOverlayPlate 必须走 GlassArea.DOCK",
                source.contains("GlassArea.DOCK"));
        assertTrue("DockOverlayPlate 必须带方向性发丝边",
                source.contains("CardGlassBackdrop.directionalEdge"));
        assertTrue("DockOverlayPlate 必须带边缘折射高光",
                source.contains("GlassSpecularDrawable"));
        assertFalse("不许退回旧的 card_bg_night_alpha 深黑块",
                source.contains("card_bg_night_alpha"));
    }

    @Test
    public void homeButtonNeverTakesFocusAndRowWiresIt() throws IOException {
        String homeSource = read("DockOverlayHomeButton.java");
        assertTrue("回桌面按钮必须禁用焦点", homeSource.contains("setFocusable(false)"));
        assertTrue("回桌面按钮必须禁用 touchMode 焦点",
                homeSource.contains("setFocusableInTouchMode(false)"));
        assertTrue("回桌面按钮须提供按压态与禁用态透明度反馈",
                homeSource.contains("ALPHA_PRESSED")
                        && homeSource.contains("ALPHA_DISABLED")
                        && homeSource.contains("dispatchSetPressed"));
        String rowSource = read("DockOverlayRow.java");
        assertTrue("DockOverlayRow 必须挂载 DockOverlayHomeButton",
                rowSource.contains("DockOverlayHomeButton"));
        assertTrue("DockOverlayRow 必须触发 onHomeRequested",
                rowSource.contains("host.onHomeRequested()"));
    }

    private static String read(String fileName) throws IOException {
        File direct = new File(PACKAGE_DIR + "/" + fileName);
        File file = direct.isFile() ? direct : new File("../" + PACKAGE_DIR + "/" + fileName);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
