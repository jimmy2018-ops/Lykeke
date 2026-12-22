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
 * 本地曲库搜索索引的单测（纯 JVM，零 Android 实例化）。
 *
 * <p>钉住派单 155·B §2.1 的五条口径：
 * <ul>
 *   <li><b>四个字段都搜</b>——曲名 / 歌手 / 专辑 / 文件名，任一命中即命中；</li>
 *   <li><b>大小写不敏感</b>；</li>
 *   <li><b>中文按字匹配</b>（子串包含，不分词）；</li>
 *   <li><b>顺序稳定</b>——输出保持入参顺序，不重排；</li>
 *   <li><b>去重</b>——同一路径只回一条。</li>
 * </ul>
 */
public class MusicSearchIndexTest {

    /** 造一首只有必要字段的曲目。 */
    private static LocalSong song(long id, String title, String artist, String album, String path) {
        return new LocalSong(id, title, artist, album, 200_000L, path, 1024L);
    }

    /** 一份四首歌的小曲库（顺序 = 期望输出顺序）。 */
    private static List<LocalSong> library() {
        return new ArrayList<LocalSong>(Arrays.asList(
                song(1, "晴天", "周杰伦", "叶惠美", "/storage/udisk/Music/qingtian.mp3"),
                song(2, "夜曲", "周杰伦", "十一月的萧邦", "/storage/udisk/Music/yequ.mp3"),
                song(3, "海阔天空", "Beyond", "乐与怒", "/storage/udisk/Music/haikuo.mp3"),
                song(4, "Hotel California", "Eagles", "Hotel California",
                        "/storage/udisk/Music/hotel_california.mp3")));
    }

    private static List<String> titles(List<LocalSong> songs) {
        List<String> out = new ArrayList<String>();
        for (LocalSong s : songs) {
            out.add(s.title);
        }
        return out;
    }

    // ---------------- 空词 / 空库 ----------------

    /** 空词返回全部：搜索框没输入时列表该是「全部曲目」，不是空。 */
    @Test
    public void emptyKeywordReturnsEverything() {
        assertEquals(4, MusicSearchIndex.search(library(), "").size());
    }

    /** null 词等价于空词（调用方不必先判 null）。 */
    @Test
    public void nullKeywordReturnsEverything() {
        assertEquals(4, MusicSearchIndex.search(library(), null).size());
    }

    /** 纯空白词（用户按了几下空格）同样返回全部。 */
    @Test
    public void blankKeywordReturnsEverything() {
        assertEquals(4, MusicSearchIndex.search(library(), "   ").size());
        assertEquals(4, MusicSearchIndex.search(library(), "\t\n ").size());
    }

    /** 空库 / null 库返回空表，不抛。 */
    @Test
    public void emptyLibraryYieldsEmptyResult() {
        assertTrue(MusicSearchIndex.search(null, "晴天").isEmpty());
        assertTrue(MusicSearchIndex.search(new ArrayList<LocalSong>(), "晴天").isEmpty());
    }

    // ---------------- 单字段命中 ----------------

    /** 按曲名搜中文：敲一个字就要能命中（中文按字匹配）。 */
    @Test
    public void chineseTitleMatchesBySingleCharacter() {
        assertEquals(Arrays.asList("晴天"), titles(MusicSearchIndex.search(library(), "晴")));
    }

    /** 按曲名搜英文整词。 */
    @Test
    public void englishTitleMatchesWholeWord() {
        assertEquals(Arrays.asList("Hotel California"),
                titles(MusicSearchIndex.search(library(), "California")));
    }

    /** 按歌手搜：命中两首，且顺序与曲库一致（周杰伦那两首）。 */
    @Test
    public void artistMatchesAllSongsOfThatArtistInLibraryOrder() {
        assertEquals(Arrays.asList("晴天", "夜曲"),
                titles(MusicSearchIndex.search(library(), "周杰伦")));
    }

    /** 按专辑搜：专辑名是独立字段，也要能命中。 */
    @Test
    public void albumMatchesToo() {
        assertEquals(Arrays.asList("夜曲"),
                titles(MusicSearchIndex.search(library(), "十一月的萧邦")));
    }

    /** 按文件名搜（去扩展名）：{@code qingtian} 命中晴天，敲 {@code mp3} 不该命中全部。 */
    @Test
    public void fileNameMatchesWithoutExtension() {
        assertEquals(Arrays.asList("晴天"),
                titles(MusicSearchIndex.search(library(), "qingtian")));
    }

    /** 敲扩展名 {@code mp3} 不许把整个曲库都搜出来（扩展名不是曲目属性）。 */
    @Test
    public void extensionItselfIsNotSearchable() {
        assertTrue("扩展名不该进索引", MusicSearchIndex.search(library(), "mp3").isEmpty());
    }

    // ---------------- 大小写 ----------------

    /** 大小写不敏感：全大写 / 全小写 / 混合都命中同一首。 */
    @Test
    public void matchingIsCaseInsensitive() {
        for (String keyword : Arrays.asList("eagles", "EAGLES", "EaGlEs")) {
            assertEquals("关键词：" + keyword, Arrays.asList("Hotel California"),
                    titles(MusicSearchIndex.search(library(), keyword)));
        }
    }

    // ---------------- 多词（与语义） ----------------

    /** 多词是「与」：歌手 + 曲名同现才命中。 */
    @Test
    public void multipleWordsAreConjunctive() {
        assertEquals(Arrays.asList("晴天"),
                titles(MusicSearchIndex.search(library(), "周杰伦 晴")));
    }

    /** 多词有一个对不上就整条不命中（或语义会让多打一个字反而多出结果）。 */
    @Test
    public void multipleWordsRejectWhenAnyTokenMissing() {
        assertTrue(MusicSearchIndex.search(library(), "周杰伦 海阔天空").isEmpty());
    }

    /** 全角空格也算分隔（中文输入法下敲出来的是 U+3000）。 */
    @Test
    public void fullWidthSpaceAlsoSeparatesTokens() {
        assertEquals(Arrays.asList("晴天"),
                titles(MusicSearchIndex.search(library(), "周杰伦\u3000晴")));
    }

    // ---------------- 无结果 / 特殊字符 ----------------

    /** 无结果返回空表（不是 null）。 */
    @Test
    public void noMatchReturnsEmptyList() {
        List<LocalSong> hit = MusicSearchIndex.search(library(), "完全不存在的歌名xyz");
        assertTrue(hit.isEmpty());
    }

    /** 特殊字符按字面匹配，不当作正则：{@code .*} 不该把全部搜出来。 */
    @Test
    public void specialCharactersAreLiteralNotRegex() {
        assertTrue("`.*` 是字面量，不该当通配符",
                MusicSearchIndex.search(library(), ".*").isEmpty());
        assertTrue("`[` 不该抛异常", MusicSearchIndex.search(library(), "[").isEmpty());
    }

    /** 关键词里的标点与空格不会把命中搞丢（`Hotel California` 带空格照样命中）。 */
    @Test
    public void keywordWithInnerSpaceStillWorks() {
        assertEquals(Arrays.asList("Hotel California"),
                titles(MusicSearchIndex.search(library(), "Hotel California")));
    }

    // ---------------- 顺序 / 去重 ----------------

    /** 顺序稳定：同一份曲库搜两次，结果逐条相同（不因内部结构而抖动）。 */
    @Test
    public void resultOrderIsStableAcrossCalls() {
        List<String> first = titles(MusicSearchIndex.search(library(), "周杰伦"));
        List<String> second = titles(MusicSearchIndex.search(library(), "周杰伦"));
        assertEquals(first, second);
    }

    /** 去重：同一路径在快照里出现两次，结果只留一条。 */
    @Test
    public void samePathIsReturnedOnce() {
        List<LocalSong> dirty = new ArrayList<LocalSong>(library());
        dirty.add(song(99, "晴天", "周杰伦", "叶惠美", "/storage/udisk/Music/qingtian.mp3"));
        assertEquals("同一路径只回一条", 1,
                MusicSearchIndex.search(dirty, "晴天").size());
    }

    /** 曲库里的 null 元素被跳过，不抛。 */
    @Test
    public void nullEntryIsSkipped() {
        List<LocalSong> dirty = new ArrayList<LocalSong>(library());
        dirty.add(null);
        assertEquals(4, MusicSearchIndex.search(dirty, "").size());
    }

    // ---------------- 辅助函数 ----------------

    /** {@code fileName} 去目录、去扩展名；点开头的隐藏文件不去名字。 */
    @Test
    public void fileNameStripsDirectoryAndExtension() {
        assertEquals("晴天", MusicSearchIndex.fileName("/sdcard/Music/晴天.mp3"));
        assertEquals("a", MusicSearchIndex.fileName("dir\\a.flac"));
        assertEquals("noext", MusicSearchIndex.fileName("/m/noext"));
        assertEquals(".mp3", MusicSearchIndex.fileName("/m/.mp3"));
        assertEquals("", MusicSearchIndex.fileName(null));
        assertEquals("", MusicSearchIndex.fileName(""));
    }

    /** {@code matches} 单曲判定与 {@link MusicSearchIndex#search} 口径一致。 */
    @Test
    public void matchesAgreesWithSearch() {
        LocalSong qingtian = library().get(0);
        assertTrue(MusicSearchIndex.matches(qingtian, "周杰伦"));
        assertFalse(MusicSearchIndex.matches(qingtian, "Beyond"));
        assertFalse("null 曲目一律不命中", MusicSearchIndex.matches(null, "晴天"));
        assertTrue("空词对任何曲目都算命中", MusicSearchIndex.matches(qingtian, ""));
    }

    // ---------------- 分层守卫 ----------------

    /** 纯函数类不许 import Android（否则 JVM 单测跑不动）。 */
    @Test
    public void musicSearchIndexImportsNothingFromAndroid() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/music/MusicSearchIndex.java");
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("import ")) {
                assertFalse("MusicSearchIndex 不许 import Android：" + trimmed,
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
