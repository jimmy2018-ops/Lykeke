package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;

/**
 * 在线取词参数归一化的单测（纯 JVM）。
 *
 * <p>钉住派单 155·B §2.3 的规则：去括号内容、去 {@code feat.}、trim、小写、超长截断，
 * 以及「缺艺人如实返回空串」（不填假值，见 {@link LyricSearchQuery} 类注释）。
 */
public class LyricSearchQueryTest {

    private static LocalSong song(String title, String artist, long durationMs) {
        return new LocalSong(1L, title, artist, "", durationMs, "/m/a.mp3", 1L);
    }

    // ---------------- 括号 ----------------

    /** 半角括号版本尾巴去掉：{@code (Live)} 不属于歌名。 */
    @Test
    public void halfWidthBracketIsRemoved() {
        assertEquals("海阔天空", LyricSearchQuery.normalizeTitle("海阔天空 (Live)"));
    }

    /** 全角括号同样去掉（中文标签工具默认写全角）。 */
    @Test
    public void fullWidthBracketIsRemoved() {
        assertEquals("海阔天空", LyricSearchQuery.normalizeTitle("海阔天空（现场版）"));
    }

    /** 方括号与书名号也去掉。 */
    @Test
    public void squareAndCornerBracketsAreRemoved() {
        assertEquals("十年", LyricSearchQuery.normalizeTitle("十年[伴奏]"));
        assertEquals("十年", LyricSearchQuery.normalizeTitle("十年【伴奏】"));
    }

    /** 嵌套括号整块去掉，不留半截右括号。 */
    @Test
    public void nestedBracketsAreRemovedEntirely() {
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("晴天 (Live (Remastered))"));
    }

    /** 括号在中间时，两侧保留并用单个空格相接。 */
    @Test
    public void bracketInTheMiddleLeavesSingleSpace() {
        assertEquals("ab cd", LyricSearchQuery.normalizeTitle("ab (x) cd"));
    }

    // ---------------- feat. ----------------

    /** {@code feat.} 及其后的嘉宾名砍掉。 */
    @Test
    public void featSuffixIsRemoved() {
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("晴天 feat. 某某"));
    }

    /** {@code ft.} / 不带点的 {@code feat } 同样认。 */
    @Test
    public void ftAndBareFeatAreRemoved() {
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("晴天 ft. 某某"));
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("晴天 feat 某某"));
    }

    /** {@code feat.} 前面的连接符也一起清掉，不留孤立的 {@code -}。 */
    @Test
    public void separatorBeforeFeatIsTrimmed() {
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("晴天 - feat. 某某"));
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("晴天, feat. 某某"));
    }

    /** 词中间的 {@code feat} 不是嘉宾标记（{@code defeat} 不该被腰斩）。 */
    @Test
    public void featInsideAWordIsNotASuffixMark() {
        assertEquals("defeat", LyricSearchQuery.normalizeTitle("defeat"));
    }

    // ---------------- 空白 / 大小写 ----------------

    /** 首尾空白去掉。 */
    @Test
    public void surroundingWhitespaceIsTrimmed() {
        assertEquals("晴天", LyricSearchQuery.normalizeTitle("   晴天   "));
    }

    /** 中间连续空白压成一个空格。 */
    @Test
    public void innerWhitespaceIsCollapsed() {
        assertEquals("a b", LyricSearchQuery.normalizeTitle("a    b"));
    }

    /** 结果是小写（英文标题统一折小写，在线检索对大小写不敏感但日志要对齐）。 */
    @Test
    public void resultIsLowercase() {
        assertEquals("hotel california", LyricSearchQuery.normalizeTitle("Hotel California"));
    }

    /** null / 空串不抛，返回空串。 */
    @Test
    public void nullAndEmptyAreSafe() {
        assertEquals("", LyricSearchQuery.normalizeTitle(null));
        assertEquals("", LyricSearchQuery.normalizeTitle(""));
        assertEquals("", LyricSearchQuery.normalizeTitle("   "));
    }

    // ---------------- 超长截断 ----------------

    /** 超长标题截到上限（在线接口对长度有上限）。 */
    @Test
    public void overlongTitleIsTruncated() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            sb.append('长');
        }
        String got = LyricSearchQuery.normalizeTitle(sb.toString());
        assertEquals(LyricSearchQuery.MAX_TITLE, got.length());
    }

    /** 恰好等于上限时不截断。 */
    @Test
    public void exactlyAtLimitIsKept() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LyricSearchQuery.MAX_TITLE; i++) {
            sb.append('a');
        }
        assertEquals(LyricSearchQuery.MAX_TITLE,
                LyricSearchQuery.normalizeTitle(sb.toString()).length());
    }

    // ---------------- 缺艺人 / 时长 ----------------

    /** 缺艺人如实返回空串，不填「未知歌手」这类假值。 */
    @Test
    public void missingArtistStaysEmpty() {
        assertEquals("", LyricSearchQuery.of(song("晴天", null, 200_000L)).artist);
        assertEquals("", LyricSearchQuery.of(song("晴天", "  ", 200_000L)).artist);
    }

    /** 艺人里的 {@code feat.} 同样砍掉。 */
    @Test
    public void artistFeatIsRemoved() {
        assertEquals("周杰伦", LyricSearchQuery.normalizeArtist("周杰伦 feat. 某某"));
    }

    /** 毫秒折秒（向下取整）；缺时长返回 0。 */
    @Test
    public void durationIsFlooredToSeconds() {
        assertEquals(200, LyricSearchQuery.of(song("晴天", "周杰伦", 200_999L)).durationSec);
        assertEquals(0, LyricSearchQuery.of(song("晴天", "周杰伦", 0L)).durationSec);
        assertEquals(0, LyricSearchQuery.of(song("晴天", "周杰伦", -5L)).durationSec);
    }

    /** 有曲名就可用；null 曲目与空曲名都不可用（调用方据此跳过在线检索）。 */
    @Test
    public void usableFollowsTitle() {
        assertTrue(LyricSearchQuery.of(song("晴天", "周杰伦", 1L)).usable());
        assertFalse(LyricSearchQuery.of(song("", "周杰伦", 1L)).usable());
        assertFalse(LyricSearchQuery.of(song("(Live)", null, 1L)).usable());
        assertFalse(LyricSearchQuery.of(null).usable());
    }

    /** 三段便捷重载与 {@code of(LocalSong)} 结果一致。 */
    @Test
    public void directOverloadMatchesLocalSongOverload() {
        LyricSearchQuery.Query a = LyricSearchQuery.of(song("晴天 (Live)", "周杰伦", 200_500L));
        LyricSearchQuery.Query b = LyricSearchQuery.of("晴天 (Live)", "周杰伦", 200_500L);
        assertEquals(a.title, b.title);
        assertEquals(a.artist, b.artist);
        assertEquals(a.durationSec, b.durationSec);
    }

    // ---------------- 分层守卫 ----------------

    /** 纯函数类不许 import Android。 */
    @Test
    public void lyricSearchQueryImportsNothingFromAndroid() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/music/LyricSearchQuery.java");
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("import ")) {
                assertFalse("LyricSearchQuery 不许 import Android：" + trimmed,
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
