package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 本地曲库分组 / 排序 / 搜索（纯 JVM，零 Android 依赖）。
 *
 * <p>覆盖派单选定的八类边界：空表 / null / 未知歌手 / 未知专辑 / 文件夹分组 /
 * 大小写归并 / 排序稳定 / 搜索空串与命中。
 */
public class LocalGroupingTest {

    private static LocalSong song(String title, String artist, String album, String path) {
        return new LocalSong(1L, title, artist, album, 200_000L, path, 4_000_000L);
    }

    private static List<String> names(List<LocalGrouping.Group> groups) {
        List<String> out = new ArrayList<String>();
        for (LocalGrouping.Group g : groups) {
            out.add(g.name);
        }
        return out;
    }

    private static LocalGrouping.Group find(List<LocalGrouping.Group> groups, String name) {
        for (LocalGrouping.Group g : groups) {
            if (g.name.equals(name)) {
                return g;
            }
        }
        return null;
    }

    private static List<String> titles(List<LocalSong> songs) {
        List<String> out = new ArrayList<String>();
        for (LocalSong s : songs) {
            out.add(s.title);
        }
        return out;
    }

    // ---------------- 空 / null ----------------

    /** 空表：三种分组 + 排序 + 搜索都返回空列表，不抛异常。 */
    @Test
    public void emptyListYieldsEmptyGroups() {
        List<LocalSong> empty = new ArrayList<LocalSong>();
        assertTrue(LocalGrouping.byArtist(empty).isEmpty());
        assertTrue(LocalGrouping.byAlbum(empty).isEmpty());
        assertTrue(LocalGrouping.byFolder(empty).isEmpty());
        assertTrue(LocalGrouping.sorted(empty, LocalGrouping.SORT_TITLE).isEmpty());
        assertTrue(LocalGrouping.search(empty, "周").isEmpty());
    }

    /** null 入参一律当空表，不抛 NPE（曲库首扫未完成时界面拿的就是空表）。 */
    @Test
    public void nullInputYieldsEmptyList() {
        assertTrue(LocalGrouping.byArtist(null).isEmpty());
        assertTrue(LocalGrouping.byAlbum(null).isEmpty());
        assertTrue(LocalGrouping.byFolder(null).isEmpty());
        assertTrue(LocalGrouping.sorted(null, LocalGrouping.SORT_ARTIST).isEmpty());
        assertTrue(LocalGrouping.search(null, "x").isEmpty());
        // 有歌、但关键字是 null：等于不过滤
        List<LocalSong> one = Arrays.asList(song("a", "b", "c", "/s/Music/a.mp3"));
        assertEquals(1, LocalGrouping.search(one, null).size());
    }

    /** 结果一律新列表：改返回值不影响入参，也不影响曲库快照。 */
    @Test
    public void resultsAreFreshLists() {
        List<LocalSong> input = new ArrayList<LocalSong>(Arrays.asList(
                song("b", "X", "", "/s/Music/b.mp3"),
                song("a", "Y", "", "/s/Music/a.mp3")));
        List<LocalSong> sorted = LocalGrouping.sorted(input, LocalGrouping.SORT_TITLE);
        assertNotSame(input, sorted);
        assertEquals("b", input.get(0).title);
        assertEquals("a", sorted.get(0).title);

        List<LocalSong> searched = LocalGrouping.search(input, "");
        assertNotSame(input, searched);
        searched.clear();
        assertEquals(2, input.size());
    }

    // ---------------- 未知歌手 / 未知专辑 / 未知文件夹 ----------------

    /** 歌手为空串 / null / 全空白的歌落到「未知歌手」，三种写法只占一组。 */
    @Test
    public void artistlessSongsGoToUnknownArtist() {
        List<LocalSong> songs = Arrays.asList(
                song("t1", "", "A", "/s/Music/t1.mp3"),
                song("t2", null, "A", "/s/Music/t2.mp3"),
                song("t3", "  ", "A", "/s/Music/t3.mp3"),
                song("t4", "周杰伦", "A", "/s/Music/t4.mp3"));
        List<LocalGrouping.Group> groups = LocalGrouping.byArtist(songs);
        assertEquals(2, groups.size());
        LocalGrouping.Group unknown = find(groups, "未知歌手");
        assertNotNull(unknown);
        assertEquals(3, unknown.size());
        assertNotNull(find(groups, "周杰伦"));
    }

    /** 专辑为空串 / null 的歌落到「未知专辑」一组。 */
    @Test
    public void albumlessSongsGoToUnknownAlbum() {
        List<LocalSong> songs = Arrays.asList(
                song("t1", "x", "", "/s/Music/t1.mp3"),
                song("t2", "y", null, "/s/Music/t2.mp3"),
                song("t3", "z", "叶惠美", "/s/Music/t3.mp3"));
        List<LocalGrouping.Group> groups = LocalGrouping.byAlbum(songs);
        assertEquals(2, groups.size());
        assertEquals(2, find(groups, "未知专辑").size());
        assertEquals(1, find(groups, "叶惠美").size());
    }

    // ---------------- 文件夹 ----------------

    /** 文件夹分组取 path 的父目录名，不取全路径；两种分隔符都认。 */
    @Test
    public void folderGroupUsesParentDirectoryName() {
        List<LocalSong> songs = Arrays.asList(
                song("t1", "x", "", "/storage/1A2B-3C4D/Music/a.mp3"),
                song("t2", "x", "", "/storage/1A2B-3C4D/Music/b.mp3"),
                song("t3", "x", "", "C:\\Users\\LI\\Music\\c.mp3"));
        List<LocalGrouping.Group> groups = LocalGrouping.byFolder(songs);
        assertTrue(names(groups).contains("Music"));
        assertEquals(3, find(groups, "Music").size());
        // 全路径不进组名
        assertNull(find(groups, "/storage/1A2B-3C4D/Music"));
    }

    /** 取不到父目录名（裸文件名 / 根分隔符 / null）的歌落到「未知文件夹」。 */
    @Test
    public void folderlessSongsGoToUnknownFolder() {
        List<LocalSong> songs = Arrays.asList(
                song("t1", "x", "", "a.mp3"),
                song("t2", "x", "", "/"),
                song("t3", "x", "", null),
                song("t4", "x", "", "/storage/udisk/b.mp3"));
        List<LocalGrouping.Group> groups = LocalGrouping.byFolder(songs);
        assertEquals(3, find(groups, "未知文件夹").size());
        assertEquals(1, find(groups, "udisk").size());
        // 末尾斜杠不影响取父目录名
        assertEquals("", LocalGrouping.folderKey(null));
        assertEquals("", LocalGrouping.folderKey(""));
        assertEquals("Music", LocalGrouping.folderKey("/storage/x/Music/"));
    }

    // ---------------- 大小写归并 ----------------

    /** 组名不区分大小写归并成一组，显示名取固定写法（两次扫描间不跳字）。 */
    @Test
    public void groupsMergeCaseInsensitively() {
        List<LocalSong> songs = Arrays.asList(
                song("t1", "Adele", "19", "/s/Music/1.mp3"),
                song("t2", "adele", "19", "/s/Music/2.mp3"),
                song("t3", "ADELE", "19", "/s/Music/3.mp3"),
                song("t4", "Bruno Mars", "24K", "/s/Music/4.mp3"));
        List<LocalGrouping.Group> groups = LocalGrouping.byArtist(songs);
        assertEquals(2, groups.size());
        LocalGrouping.Group adele = find(groups, "ADELE");
        assertNotNull(adele);
        assertEquals(3, adele.size());
        // 入参顺序反过来，显示名不变
        List<LocalGrouping.Group> reversed = LocalGrouping.byArtist(Arrays.asList(
                song("t3", "ADELE", "19", "/s/Music/3.mp3"),
                song("t2", "adele", "19", "/s/Music/2.mp3"),
                song("t1", "Adele", "19", "/s/Music/1.mp3")));
        assertEquals("ADELE", reversed.get(0).name);
    }

    /** 归并只忽略大小写：拼音相同的不同汉字仍是两组，不许误并。 */
    @Test
    public void similarlyPronouncedNamesStaySeparate() {
        List<LocalGrouping.Group> groups = LocalGrouping.byArtist(Arrays.asList(
                song("t1", "阿杜", "", "/s/Music/1.mp3"),
                song("t2", "阿度", "", "/s/Music/2.mp3")));
        assertEquals(2, groups.size());
        assertNotNull(find(groups, "阿杜"));
        assertNotNull(find(groups, "阿度"));
    }

    // ---------------- 排序 ----------------

    /** 排序稳定可复现：同一批曲目两种入参顺序，排完结果一致；空标题排最后。 */
    @Test
    public void sortIsTotalOrderAndUnknownTitleLast() {
        LocalSong a = song("apple", "Z", "m", "/s/Music/a.mp3");
        LocalSong b = song("Banana", "Y", "m", "/s/Music/b.mp3");
        LocalSong c = song("cherry", "X", "m", "/s/Music/c.mp3");
        LocalSong blank = song("", "W", "m", "/s/Music/d.mp3");

        List<LocalSong> first = LocalGrouping.sorted(
                Arrays.asList(b, c, a, blank), LocalGrouping.SORT_TITLE);
        List<LocalSong> second = LocalGrouping.sorted(
                Arrays.asList(blank, a, c, b), LocalGrouping.SORT_TITLE);
        assertEquals(titles(first), titles(second));
        assertEquals(Arrays.asList("apple", "Banana", "cherry", ""), titles(first));
    }

    /** 按歌手 / 专辑排序以主键为准，空值排最后；未知顺序值不抛异常。 */
    @Test
    public void sortByArtistAndAlbum() {
        List<LocalSong> songs = Arrays.asList(
                song("t1", "周杰伦", "叶惠美", "/s/Music/1.mp3"),
                song("t2", "", "七里香", "/s/Music/2.mp3"),
                song("t3", "Adele", "", "/s/Music/3.mp3"));
        List<LocalSong> byArtist = LocalGrouping.sorted(songs, LocalGrouping.SORT_ARTIST);
        assertEquals("t3", byArtist.get(0).title);
        assertEquals("t1", byArtist.get(1).title);
        assertEquals("t2", byArtist.get(2).title);

        List<LocalSong> byAlbum = LocalGrouping.sorted(songs, LocalGrouping.SORT_ALBUM);
        assertEquals("t3", byAlbum.get(2).title);
        assertEquals(3, LocalGrouping.sorted(songs, 99).size());
    }

    /** 组内曲目自身也排好序，组的曲目列表只读。 */
    @Test
    public void groupSongsAreSortedAndReadOnly() {
        List<LocalSong> songs = Arrays.asList(
                song("c", "X", "", "/s/Music/c.mp3"),
                song("a", "X", "", "/s/Music/a.mp3"),
                song("b", "X", "", "/s/Music/b.mp3"));
        LocalGrouping.Group group = LocalGrouping.byArtist(songs).get(0);
        assertEquals(Arrays.asList("a", "b", "c"), titles(group.songs));
        boolean threw = false;
        try {
            group.songs.add(songs.get(0));
        } catch (UnsupportedOperationException expected) {
            threw = true;
        }
        assertTrue(threw);
        assertEquals(3, group.size());
    }

    // ---------------- 搜索 ----------------

    /** 空串 / 全空白 / null 关键字原样返回（顺序不变），供没有搜索框的曲库页统一走一条路径。 */
    @Test
    public void blankQueryReturnsAllInOriginalOrder() {
        List<LocalSong> songs = Arrays.asList(
                song("b", "X", "", "/s/Music/b.mp3"),
                song("a", "Y", "", "/s/Music/a.mp3"));
        for (String q : new String[]{null, "", "   ", "\t"}) {
            assertEquals(Arrays.asList("b", "a"), titles(LocalGrouping.search(songs, q)));
        }
    }

    /** 命中曲名 / 歌手 / 专辑任一字段，不区分大小写。 */
    @Test
    public void searchMatchesAnyFieldIgnoringCase() {
        List<LocalSong> songs = Arrays.asList(
                song("晴天", "周杰伦", "叶惠美", "/s/Music/1.mp3"),
                song("Rolling in the Deep", "Adele", "21", "/s/Music/2.mp3"),
                song("七里香", "周杰伦", "七里香", "/s/Music/3.mp3"));
        assertEquals(Arrays.asList("晴天", "七里香"), titles(LocalGrouping.search(songs, "周杰伦")));
        assertEquals(Arrays.asList("Rolling in the Deep"), titles(LocalGrouping.search(songs, "adele")));
        assertEquals(Arrays.asList("晴天"), titles(LocalGrouping.search(songs, "叶惠")));
        assertTrue(LocalGrouping.search(songs, "不存在的歌手").isEmpty());
    }

    /** 入参里的 null 元素被跳过，不参与分组 / 排序 / 搜索。 */
    @Test
    public void nullElementsAreSkipped() {
        List<LocalSong> songs = new ArrayList<LocalSong>();
        songs.add(song("a", "X", "", "/s/Music/a.mp3"));
        songs.add(null);
        assertEquals(1, LocalGrouping.byArtist(songs).size());
        assertEquals(1, LocalGrouping.sorted(songs, LocalGrouping.SORT_TITLE).size());
        assertEquals(1, LocalGrouping.search(songs, "a").size());
        assertFalse(LocalGrouping.byArtist(songs).isEmpty());
    }
}
