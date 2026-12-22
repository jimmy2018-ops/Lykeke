package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 守卫 debug 取证页的壁纸资源解码入口，防止再把 {@code R.drawable.*} 传给 {@code openRawResource}
 * 触发 {@code ResourceType} 静态错误，并钉住 {@code nodpi} 原尺寸解码与 640x384 缩放/回收链路。
 */
public class ProbeWallpaperDecodeGuardTest {

    private static final String[] PROBE_FILES = {
            "app/src/debug/java/com/lykeke/launcher/cluster/ClusterLyricPanelProbeActivity.java",
            "app/src/debug/java/com/lykeke/launcher/desktop/GlassRefractionProbeActivity.java",
            "app/src/debug/java/com/lykeke/launcher/desktop/WidgetTileProbeActivity.java",
    };

    private static final String NODPI_WALLPAPER =
            "app/src/main/res/drawable-nodpi/wallpaper_preset_0.jpg";

    @Test
    public void debugProbesDecodeDrawableViaDecodeResourceNotOpenRawResource() throws IOException {
        File root = repoRoot();
        assertTrue("壁纸资源必须在 drawable-nodpi 下以保证 decodeResource 不受密度缩放",
                new File(root, NODPI_WALLPAPER).isFile());
        for (String rel : PROBE_FILES) {
            String code = stripComments(readUtf8(new File(root, rel)));
            assertFalse(rel + " 不得再对 drawable 使用 openRawResource",
                    code.contains("openRawResource"));
            assertTrue(rel + " 必须通过 BitmapFactory.decodeResource 解码 wallpaper_preset_0",
                    code.contains("BitmapFactory.decodeResource(")
                            && code.contains("R.drawable.wallpaper_preset_0"));
            assertTrue(rel + " 必须保持 640x384 缩放与原图回收行为",
                    code.contains("Bitmap.createScaledBitmap(bitmap, 640, 384, true)")
                            && code.contains("bitmap.recycle()"));
        }
    }

    private static String readUtf8(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String stripComments(String source) {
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

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
