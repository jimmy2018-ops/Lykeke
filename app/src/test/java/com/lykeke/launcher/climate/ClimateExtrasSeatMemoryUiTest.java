package com.lykeke.launcher.climate;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 */
public class ClimateExtrasSeatMemoryUiTest {

    @Test
    public void extrasLayoutPlacesSeatReasonUnderSeatTitle() throws IOException {
        String xml = read("app/src/main/res/layout/view_climate_extras.xml");
        int titlePos = xml.indexOf("tvSeatMemoryTitle");
        int reasonPos = xml.indexOf("tvSeatMemoryReason");
        int slotPos = xml.indexOf("llSeatSlot0");
        assertTrue("缺少座椅记忆就地原因控件 tvSeatMemoryReason", reasonPos > 0);
        assertTrue("tvSeatMemoryReason 必须紧跟在 tvSeatMemoryTitle 下方、槽位按钮上方",
                titlePos < reasonPos && reasonPos < slotPos);
    }

    @Test
    public void extrasViewDimsDisabledButtonsAndShowsUnsupportedCopy() throws IOException {
        String javaSrc = read(
                "app/src/main/java/com/lykeke/launcher/climate/ClimateExtrasView.java");
        assertTrue("禁用按钮必须设置降低透明度区分可用态",
                javaSrc.contains("setAlpha(") && javaSrc.contains("DISABLED_BUTTON_ALPHA"));
        assertTrue("座椅记忆不可用时须使用 hvac_seat_memory_unsupported 文案",
                javaSrc.contains("hvac_seat_memory_unsupported"));
        assertTrue("setTheme 须同步刷新 tvSeatMemoryReason 字色",
                javaSrc.contains("seatMemoryReason.setTextColor"));

        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue("strings.xml 须定义 hvac_seat_memory_unsupported",
                strings.contains("name=\"hvac_seat_memory_unsupported\""));
    }

    private static String read(String relPath) throws IOException {
        File direct = new File(relPath);
        File file = direct.isFile() ? direct : new File("../" + relPath);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
