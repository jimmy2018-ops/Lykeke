package com.lykeke.launcher.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 音乐页 / 波形 / 音乐卡片静态守卫：构造期对齐 {@code SoftGlassScheme.ROLE_ACCENT}，
 * 封面保持静态 {@code AppCompatImageView}，不留彩绿初值。
 */
public class MusicInitialInkTest {

    @Test
    public void musicPageAndWaveUseSoftGlassRoleAccentInInit() throws IOException {
        String page = codeOnly(read("app/src/main/java/com/lykeke/launcher/music/MusicPageView.java"));
        assertTrue("MusicPageView 构造期须按 SoftGlassScheme.ROLE_ACCENT 与 PageNightMode.mode() 取初值",
                page.contains("SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_ACCENT")
                        && page.contains("PageNightMode.mode()"));
        assertFalse("MusicPageView 代码中不得再出现 R.color.accent",
                page.contains("R.color.accent"));

        String wave = codeOnly(read("app/src/main/java/com/lykeke/launcher/music/MusicWaveView.java"));
        assertTrue("MusicWaveView init() 须按 SoftGlassScheme.ROLE_ACCENT 与 PageNightMode.mode() 取初值",
                wave.contains("SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_ACCENT")
                        && wave.contains("PageNightMode.mode()"));
        assertFalse("MusicWaveView 代码中不得再出现 R.color.accent",
                wave.contains("R.color.accent"));

        String card = codeOnly(read("app/src/main/java/com/lykeke/launcher/desktop/MusicCardView.java"));
        assertFalse("MusicCardView 代码中不得再出现 R.color.accent",
                card.contains("R.color.accent"));
    }

    @Test
    public void musicCoverLayoutsUseStaticAppCompatImageView() throws IOException {
        String pageXml = read("app/src/main/res/layout/page_music_full.xml");
        assertTrue("page_music_full 封面须为静态 AppCompatImageView",
                pageXml.contains("<androidx.appcompat.widget.AppCompatImageView")
                        && pageXml.contains("iv_music_page_art"));

        String cardXml = read("app/src/main/res/layout/view_music_card.xml");
        assertTrue("view_music_card 封面须为静态 AppCompatImageView",
                cardXml.contains("<androidx.appcompat.widget.AppCompatImageView")
                        && cardXml.contains("iv_music_cover"));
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

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        File file = direct.isFile() ? direct : new File("../" + relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
