package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 歌词分享文本的单测（纯 JVM）。
 *
 * <p>钉住派单 155·B §2.4 的规则：歌名 - 艺人 + 歌词 + 来源标注「本地曲库」，
 * 总长 ≤ {@link LyricShareText#MAX_LENGTH}，超出截断并补省略号。
 */
public class LyricShareTextTest {

    private static final String TITLE = "海阔天空";
    private static final String ARTIST = "Beyond";

    private static LocalSong song(String title, String artist) {
        return new LocalSong(1L, title, artist, "乐与怒", 326_000L, "/m/a.mp3", 1L);
    }

    // ---------------- 正常 ----------------

    /** 有歌名、艺人、两句歌词：头 / 空行 / 歌词 / 空行 / 来源，五段齐全。 */
    @Test
    public void normalShareTextHasAllParts() {
        String got = LyricShareText.of(TITLE, ARTIST,
                Arrays.asList("今天我", "寒夜里看雪飘过"));
        assertTrue("有歌名", got.contains("海阔天空"));
        assertTrue("有艺人", got.contains("Beyond"));
        assertTrue("有歌词一行", got.contains("今天我"));
        assertTrue("有歌词二行", got.contains("寒夜里看雪飘过"));
        assertTrue("有来源标注", got.contains(LyricShareText.SOURCE_LINE));
        assertTrue("歌名与艺人之间有连接符", got.contains("海阔天空 - Beyond"));
    }

    /** 输出形状逐字钉死：头一行、空行、歌词、空行、来源。 */
    @Test
    public void shareTextShapeIsExact() {
        String got = LyricShareText.of("晴天", "周杰伦", Arrays.asList("故事的小黄花", "从出生那年就飘着"));
        assertEquals("晴天 - 周杰伦\n\n故事的小黄花\n从出生那年就飘着\n\n"
                + LyricShareText.SOURCE_LINE, got);
    }

    /** 直接给 {@link LocalSong} 的重载与三段重载结果一致。 */
    @Test
    public void localSongOverloadMatchesStringOverload() {
        List<String> lyrics = Arrays.asList("今天我");
        assertEquals(LyricShareText.of(TITLE, ARTIST, lyrics),
                LyricShareText.of(song(TITLE, ARTIST), lyrics));
    }

    // ---------------- 无歌词 / 空值 ----------------

    /** 没歌词：不留两个连续空行，只发「歌名 - 艺人 + 来源」。 */
    @Test
    public void noLyricsLeavesNoBlankBlock() {
        String got = LyricShareText.of(TITLE, ARTIST, null);
        assertEquals("海阔天空 - Beyond\n\n" + LyricShareText.SOURCE_LINE, got);
        assertFalse("不该出现连续两个换行两次", got.contains("\n\n\n"));
    }

    /** 空歌词表 / 全空白行等价于没歌词。 */
    @Test
    public void emptyLyricListIsTreatedAsNoLyrics() {
        String expected = LyricShareText.of(TITLE, ARTIST, null);
        assertEquals(expected,
                LyricShareText.of(TITLE, ARTIST, new ArrayList<String>()));
        assertEquals(expected, LyricShareText.of(TITLE, ARTIST, Arrays.asList("", "  ", "\t")));
    }

    /** 缺艺人：不拼孤立的连接符。 */
    @Test
    public void missingArtistLeavesNoDanglingDash() {
        String got = LyricShareText.of("晴天", null, Arrays.asList("故事的小黄花"));
        assertTrue(got.startsWith("晴天\n\n"));
        assertFalse("不该有孤立的连接符", got.contains(" - "));
    }

    /** 空歌名退成「未知曲目」，不拼出以连接符开头的串。 */
    @Test
    public void emptyTitleFallsBackToUnknown() {
        String got = LyricShareText.of("   ", "周杰伦", null);
        assertTrue("兜底曲名要出现", got.contains(LyricShareText.UNKNOWN_TITLE));
        assertFalse("不该以连接符开头", got.startsWith(" -"));
    }

    /** null 曲目也不抛。 */
    @Test
    public void nullSongIsSafe() {
        String got = LyricShareText.of((LocalSong) null, null);
        assertTrue(got.contains(LyricShareText.UNKNOWN_TITLE));
        assertTrue(got.contains(LyricShareText.SOURCE_LINE));
    }

    // ---------------- 超长截断 ----------------

    /** 超长歌词被截到上限以内，并补省略号。 */
    @Test
    public void overlongTextIsTruncatedWithEllipsis() {
        List<String> many = new ArrayList<String>();
        for (int i = 0; i < 200; i++) {
            many.add("这一行歌词足够长以便把总长度撑过上限的第" + i + "句");
        }
        String got = LyricShareText.of(TITLE, ARTIST, many);
        assertTrue("不许超过上限：" + got.length(),
                got.length() <= LyricShareText.MAX_LENGTH);
        assertEquals("末尾补省略号", LyricShareText.ELLIPSIS,
                got.charAt(got.length() - 1));
    }

    /** 单行本身就超长时也按字符硬切，不整段丢。 */
    @Test
    public void singleOverlongLineIsHardCut() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            sb.append('长');
        }
        String got = LyricShareText.of(TITLE, ARTIST, Arrays.asList(sb.toString()));
        assertTrue(got.length() <= LyricShareText.MAX_LENGTH);
        assertEquals(LyricShareText.ELLIPSIS, got.charAt(got.length() - 1));
        assertTrue("至少要留下些内容", got.length() > 50);
    }

    /** 恰好等于上限时不动它（不补省略号）。 */
    @Test
    public void exactlyAtLimitIsNotTruncated() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LyricShareText.MAX_LENGTH; i++) {
            sb.append('a');
        }
        String text = sb.toString();
        assertEquals(text, LyricShareText.truncate(text, LyricShareText.MAX_LENGTH));
    }

    /** 截断边界（max ≤ 0）返回空串，不抛。 */
    @Test
    public void truncateWithNonPositiveMaxReturnsEmpty() {
        assertEquals("", LyricShareText.truncate("abc", 0));
        assertEquals("", LyricShareText.truncate("abc", -3));
        assertEquals("", LyricShareText.truncate(null, 10));
    }

    /** 短文本原样返回（含换行与标点）。 */
    @Test
    public void shortTextPassesThroughUnchanged() {
        assertEquals("a\nb", LyricShareText.truncate("a\nb", 100));
    }

    // ---------------- 特殊字符 ----------------

    /** 歌词里的引号、尖括号原样保留（分享的是纯文本，不转义）。 */
    @Test
    public void specialCharactersArePreserved() {
        String line = "他说\"走吧\" <然后> & 离开";
        String got = LyricShareText.of(TITLE, ARTIST, Arrays.asList(line));
        assertTrue(got.contains(line));
    }

    /** 歌词首尾空白逐行去掉，空行不留。 */
    @Test
    public void lyricLinesAreTrimmedAndBlankDropped() {
        String got = LyricShareText.of("晴天", "周杰伦",
                Arrays.asList("  第一句  ", "", "    ", "第二句"));
        assertEquals("晴天 - 周杰伦\n\n第一句\n第二句\n\n" + LyricShareText.SOURCE_LINE, got);
    }

    // ---------------- LyricLine 折叠 ----------------

    /** {@link LyricLine} 折成纯文本时丢掉时间轴、跳过空行。 */
    @Test
    public void lyricLinesFoldToPlainTextWithoutTimestamps() {
        List<LyricLine> lines = new ArrayList<LyricLine>();
        lines.add(new LyricLine(1000L, "第一句"));
        lines.add(new LyricLine(2000L, "   "));
        lines.add(new LyricLine(3000L, "第二句"));
        lines.add(null);
        assertEquals(Arrays.asList("第一句", "第二句"), LyricShareText.textsOf(lines));
        assertTrue(LyricShareText.textsOf(null).isEmpty());
    }

    /** 折叠后接进分享文本：不带 {@code [00:01.00]} 这种标记。 */
    @Test
    public void foldedLinesHaveNoTimestampMarkers() {
        List<LyricLine> lines = Arrays.asList(new LyricLine(1000L, "今天我"));
        String got = LyricShareText.of("海阔天空", "Beyond", LyricShareText.textsOf(lines));
        assertFalse("不该出现时间轴标记", got.contains("[00:"));
        assertTrue(got.contains("今天我"));
    }

    // ---------------- 分层守卫 ----------------

    /** 纯函数类不许 import Android。 */
    @Test
    public void lyricShareTextImportsNothingFromAndroid() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/music/LyricShareText.java");
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("import ")) {
                assertFalse("LyricShareText 不许 import Android：" + trimmed,
                        trimmed.startsWith("import android."));
            }
        }
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到被检查的源文件：" + file.getAbsolutePath(), file.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        return new String(bytes, "UTF-8");
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        for (int i = 0; i < 6 && dir != null; i++) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
