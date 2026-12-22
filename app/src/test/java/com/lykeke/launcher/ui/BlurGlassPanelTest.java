package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 */
public class BlurGlassPanelTest {

    private static String read(String relPath) throws IOException {
        File file = new File(relPath);
        if (!file.exists()) {
            file = new File("..", relPath);
        }
        byte[] bytes = Files.readAllBytes(file.toPath());
        return new String(bytes, Charset.forName("UTF-8"));
    }

    @Test
    public void nullViewsAreSafeNoOps() {
        BlurGlassPanel.apply(null, false, false);
        BlurGlassPanel.apply(null, true, true, null);
        BlurGlassPanel.scheduleInk(null, false, null);
        BlurGlassPanel.adaptText(null, false);
        BlurGlassPanel.adaptText(null, true, 0);
        BlurGlassPanel.ensureWallpaperBlur(null, false, null);
        LocalTextBackdrop.applyBlurGlass(null, false, false);
        LocalTextBackdrop.applyBlurGlass(null, true, true, null);
    }

    @Test
    public void coordinatesUseScreenLocationAndMainLooper() throws IOException {
        String backdrop = read("app/src/main/java/com/lykeke/launcher/ui/BackdropLuminance.java");
        String glassInk = read("app/src/main/java/com/lykeke/launcher/ui/GlassTextInk.java");
        String blurPanel = read("app/src/main/java/com/lykeke/launcher/ui/BlurGlassPanel.java");

        assertTrue("BackdropLuminance 须使用整屏坐标，居中弹层才对齐模糊壁纸",
                backdrop.contains("view.getLocationOnScreen(origin)"));
        assertTrue("GlassTextInk 须使用整屏坐标，居中弹层文字采样才对齐",
                glassInk.contains("view.getLocationOnScreen(origin)"));
        assertTrue("冷启动异步解壁纸必须切回主线程 Looper 派发，避免未挂载 View.post 丢回调",
                blurPanel.contains("Looper.getMainLooper()"));
    }

    @Test
    public void promotedThreeScreensUseBlurGlassWithoutBlackCapsules() throws IOException {
        String[] promoted = {
                "app/src/main/java/com/lykeke/launcher/desktop/DesignerPickerPanel.java",
                "app/src/main/java/com/lykeke/launcher/ui/colorpicker/DialogColorPickerBinding.java",
                "app/src/main/java/com/lykeke/launcher/ui/GlassDialog.java",
        };
        for (String path : promoted) {
            String code = read(path);
            assertTrue(path + " 必须走 LocalTextBackdrop.applyBlurGlass(",
                    code.contains("LocalTextBackdrop.applyBlurGlass("));
            assertFalse(path + " 不得保留逐行黑底胶囊 applyTextPill",
                    code.contains("LocalTextBackdrop.applyTextPill("));
            assertFalse(path + " 不得保留逐行黑底 applyFocusableRow",
                    code.contains("LocalTextBackdrop.applyFocusableRow("));
            assertFalse(path + " 不得保留子树胶囊 applyToTree",
                    code.contains("LocalTextBackdrop.applyToTree("));
        }
        String pickerBinding = read(promoted[1]);
        assertTrue("取色器自绘面板不得再启用局部黑底胶囊",
                pickerBinding.contains("picker.setLocalTextBackdrop(false)"));
    }
}
