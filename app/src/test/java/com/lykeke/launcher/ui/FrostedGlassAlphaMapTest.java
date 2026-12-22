package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.InkOnBackdrop;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 */
public class FrostedGlassAlphaMapTest {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int BLACK = 0xFF000000;
    private static final int BASE_ALPHA = 0x1A;

    @Test
    public void dayBrightPixelsStayAtBaseTranslucencyWhileDarkPixelsThicken() {
        int alphaOnWhite = FrostedGlassAlphaMap.requiredAlpha(
                WHITE, WHITE, false, BASE_ALPHA,
                FrostedGlassAlphaMap.DAY_MIN_SURFACE_LUMINANCE);
        int alphaOnBlack = FrostedGlassAlphaMap.requiredAlpha(
                BLACK, WHITE, false, BASE_ALPHA,
                FrostedGlassAlphaMap.DAY_MIN_SURFACE_LUMINANCE);
        assertEquals("够亮区域应维持下限半透，不把整面糊成白板", BASE_ALPHA, alphaOnWhite);
        assertTrue("纯黑区域需要显著加厚但仍保持半透",
                alphaOnBlack > 120 && alphaOnBlack < 150);
        int blended = FrostedGlassAlphaMap.blendSrgb(BLACK, WHITE, alphaOnBlack);
        double cr = InkOnBackdrop.contrastRatio(0.0, InkOnBackdrop.relativeLuminance(blended));
        assertTrue("纯黑底叠加后纯黑字对比度必须 ≥ 6.0:1，实际 " + cr, cr >= 6.0);
    }

    @Test
    public void nightDarkPixelsStayAtBaseTranslucencyWhileBrightPixelsThicken() {
        int alphaOnBlack = FrostedGlassAlphaMap.requiredAlpha(
                BLACK, BLACK, true, BASE_ALPHA,
                FrostedGlassAlphaMap.NIGHT_MAX_SURFACE_LUMINANCE);
        int alphaOnWhite = FrostedGlassAlphaMap.requiredAlpha(
                WHITE, BLACK, true, BASE_ALPHA,
                FrostedGlassAlphaMap.NIGHT_MAX_SURFACE_LUMINANCE);
        assertEquals("够暗区域应维持下限半透", BASE_ALPHA, alphaOnBlack);
        assertTrue("纯白区域需要压暗至安全上限以内但仍保持半透",
                alphaOnWhite > 140 && alphaOnWhite < 180);
        int blended = FrostedGlassAlphaMap.blendSrgb(WHITE, BLACK, alphaOnWhite);
        double cr = InkOnBackdrop.contrastRatio(1.0, InkOnBackdrop.relativeLuminance(blended));
        assertTrue("纯白底叠加后纯白字对比度必须 ≥ 6.3:1，实际 " + cr, cr >= 6.3);
    }

    @Test
    public void adversarialCheckerboardGuaranteesContrastAtEveryPixelInBothModes() {
        int w = 64;
        int h = 48;
        int[] palette = {BLACK, WHITE, 0xFF00FFFF, 0xFFFF4500, 0xFF0000CC, 0xFF22C55E};
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = palette[((x / 3) + (y / 3)) % palette.length];
            }
        }
        assertGridContrastHolds(pixels, w, h, WHITE, false, 0.0, 6.0);
        assertGridContrastHolds(pixels, w, h, BLACK, true, 1.0, 6.3);
    }

    @Test
    public void invalidInputsAreSafe() {
        FrostedGlassAlphaMap.Grid grid = FrostedGlassAlphaMap.buildAlphaGrid(
                null, 0, 0, 8, WHITE, false, BASE_ALPHA);
        assertEquals(BASE_ALPHA, grid.alphaAt(0, 0));
        assertTrue(Double.isNaN(FrostedGlassAlphaMap.worstSurfaceLuminance(
                null, 0, 0, grid, WHITE, false, 0, 0, 10, 10)));
        BlurGlassPanel.applyFrosted(null, false, false, null);
        BlurGlassPanel.applyFrostedInk(null, false);
        LocalTextBackdrop.applyFrostedGlass(null, false, false, null);
    }

    @Test
    public void slotReorderDialogUsesFrostedGlassWithoutBlackCapsulesOrAlphaDimming()
            throws IOException {
        File file = new File("app/src/main/java/com/lykeke/launcher/desktop/SlotReorderDialog.java");
        if (!file.exists()) {
            file = new File("..", "app/src/main/java/com/lykeke/launcher/desktop/SlotReorderDialog.java");
        }
        String code = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertTrue("必须走 LocalTextBackdrop.applyFrostedGlass",
                code.contains("LocalTextBackdrop.applyFrostedGlass("));
        assertFalse("不得保留逐行黑底胶囊 applyFocusableRow",
                code.contains("LocalTextBackdrop.applyFocusableRow("));
        assertFalse("不得保留逐行黑底胶囊 applyTextPill",
                code.contains("LocalTextBackdrop.applyTextPill("));
        assertFalse("不得用 0.72f 降文字透明度破坏对比度", code.contains("0.72f"));
    }

    @Test
    public void promotedThreeScreensUseFrostedGlassWithoutBlackCapsules() throws IOException {
        String[] paths = {
                "app/src/main/java/com/lykeke/launcher/volume/VolumePanelView.java",
                "app/src/main/java/com/lykeke/launcher/ui/SettingsDirectPage.java",
                "app/src/main/java/com/lykeke/launcher/ui/ToolboxPanelLayout.java",
        };
        for (String path : paths) {
            String code = readText(path);
            assertTrue(path + " 必须走 LocalTextBackdrop.applyFrostedGlass",
                    code.contains("LocalTextBackdrop.applyFrostedGlass("));
            assertFalse(path + " 不得保留逐行黑底胶囊 applyTextPill",
                    code.contains("LocalTextBackdrop.applyTextPill("));
            assertFalse(path + " 不得保留逐行黑底 carve",
                    code.contains("LocalTextBackdrop.carve("));
        }
        String blurCode = readText("app/src/main/java/com/lykeke/launcher/ui/BlurGlassPanel.java");
        assertTrue("BlurGlassPanel 必须跳过自带实底的子容器",
                blurCode.contains("LocalTextBackdrop.hasOpaqueOwnSurface("));
        assertTrue("BlurGlassPanel 必须为 ROLE_WARN 兜底对比度",
                blurCode.contains("PageTextPalette.ROLE_WARN"));
    }

    @Test
    public void round323RolledOutScreensUseFrostedGlassWithoutBlackCapsules() throws IOException {
        String[] frostedPaths = {
                "app/src/main/java/com/lykeke/launcher/desktop/AppDrawerView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/QuickMenuView.java",
                "app/src/main/java/com/lykeke/launcher/ui/RecentTaskPage.java",
                "app/src/main/java/com/lykeke/launcher/ui/WeatherDetailPage.java",
                "app/src/main/java/com/lykeke/launcher/climate/ClimatePanelView.java",
        };
        for (String path : frostedPaths) {
            String code = readText(path);
            assertTrue(path + " 必须走 LocalTextBackdrop.applyFrostedGlass",
                    code.contains("LocalTextBackdrop.applyFrostedGlass("));
            assertFalse(path + " 不得保留逐行黑底胶囊 applyTextPill",
                    code.contains("LocalTextBackdrop.applyTextPill("));
            assertFalse(path + " 不得保留黑底胶囊 applyButtonContainer",
                    code.contains("LocalTextBackdrop.applyButtonContainer("));
            assertFalse(path + " 不得保留逐行黑底 carve",
                    code.contains("LocalTextBackdrop.carve("));
        }
        String hvacHost = readText("app/src/main/java/com/lykeke/launcher/climate/HvacPanelManager.java");
        assertTrue("HvacPanelManager 必须经 ClimatePanelView.applyPanelSurface",
                hvacHost.contains("boundPanel.applyPanelSurface("));
        assertFalse("HvacPanelManager 不得保留 PagePanelStyle.applyOpaqueGlassPanel",
                hvacHost.contains("PagePanelStyle.applyOpaqueGlassPanel("));
        String parkExit = readText("app/src/main/java/com/lykeke/launcher/climate/ClimatePanelParkExitSection.java");
        assertFalse("ClimatePanelParkExitSection 不得保留 applyFocusableRow",
                parkExit.contains("LocalTextBackdrop.applyFocusableRow("));
        String emptyInk = readText("app/src/main/java/com/lykeke/launcher/ui/EmptyStateInk.java");
        assertTrue("EmptyStateInk 必须走 BlurGlassPanel.applyFrostedBackground",
                emptyInk.contains("BlurGlassPanel.applyFrostedBackground("));
    }

    private static String readText(String relPath) throws IOException {
        File file = new File(relPath);
        if (!file.exists()) {
            file = new File("..", relPath);
        }
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void assertGridContrastHolds(int[] pixels, int w, int h, int tintRgb,
                                                boolean night, double inkLum, double minCr) {
        FrostedGlassAlphaMap.Grid grid = FrostedGlassAlphaMap.buildAlphaGrid(
                pixels, w, h, 8, tintRgb, night, BASE_ALPHA);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int blended = FrostedGlassAlphaMap.blendSrgb(
                        pixels[y * w + x], tintRgb, grid.alphaAtPixel(x, y));
                double cr = InkOnBackdrop.contrastRatio(
                        inkLum, InkOnBackdrop.relativeLuminance(blended));
                assertTrue("pixel (" + x + "," + y + ") night=" + night + " CR=" + cr,
                        cr >= minCr);
            }
        }
    }
}
