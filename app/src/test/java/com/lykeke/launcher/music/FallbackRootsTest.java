package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 兜底卷挑选（纯 JVM）：媒体库索引到的卷不再直扫，没索引的才走文件系统。
 */
public class FallbackRootsTest {

    private static LocalSong song(String path) {
        return new LocalSong(1L, "t", "a", "", 60_000L, path, 1024L);
    }

    /** 媒体库一首都没有：全部根都要直扫。 */
    @Test
    public void picksEveryRootWhenLibraryEmpty() {
        List<String> roots = Arrays.asList("/storage/emulated/0", "/storage/1A2B-3C4D");
        List<String> picked = FallbackRoots.pick(roots, new ArrayList<LocalSong>());
        assertEquals(2, picked.size());
        assertEquals("/storage/emulated/0", picked.get(0));
        assertEquals("/storage/1A2B-3C4D", picked.get(1));
    }

    /** 某个根下已有索引行：该根不直扫，其它根照扫。 */
    @Test
    public void skipsIndexedRootOnly() {
        List<String> roots = Arrays.asList("/storage/emulated/0", "/storage/1A2B-3C4D");
        List<LocalSong> indexed = Arrays.asList(song("/storage/emulated/0/Music/a.mp3"));
        List<String> picked = FallbackRoots.pick(roots, indexed);
        assertEquals(1, picked.size());
        assertEquals("/storage/1A2B-3C4D", picked.get(0));
    }

    /** 两个根都被索引：一个都不直扫（媒体库有货时结果与本轮之前一致）。 */
    @Test
    public void picksNothingWhenAllIndexed() {
        List<String> roots = Arrays.asList("/storage/emulated/0", "/storage/1A2B-3C4D");
        List<LocalSong> indexed = Arrays.asList(
                song("/storage/emulated/0/Music/a.mp3"),
                song("/storage/1A2B-3C4D/b.flac"));
        assertTrue(FallbackRoots.pick(roots, indexed).isEmpty());
    }

    /** 只判整段目录：{@code /storage/udisk} 不该被 {@code /storage/udisk2} 的行认领。 */
    @Test
    public void rootPrefixMatchIsSegmentExact() {
        List<LocalSong> indexed = Arrays.asList(song("/storage/udisk2/a.mp3"));
        assertFalse(FallbackRoots.isIndexed("/storage/udisk", indexed));
        assertTrue(FallbackRoots.isIndexed("/storage/udisk2", indexed));
    }

    /** 末尾斜杠不影响判定。 */
    @Test
    public void trailingSlashIgnored() {
        List<LocalSong> indexed = Arrays.asList(song("/storage/udisk/a.mp3"));
        assertTrue(FallbackRoots.isIndexed("/storage/udisk/", indexed));
    }

    /** 卷名识别：挂载点与索引路径写法不同的同一个卷，不重复直扫。 */
    @Test
    public void matchesSameVolumeByItsUuidName() {
        List<LocalSong> indexed = Arrays.asList(song("/storage/1A2B-3C4D/Music/a.mp3"));
        assertTrue(FallbackRoots.isIndexed("/mnt/media_rw/1A2B-3C4D", indexed));
    }

    /** 卷名太短（{@code /storage/emulated/0} 的 {@code 0}）不用名字匹配，避免误判。 */
    @Test
    public void ignoresTooShortVolumeNames() {
        List<LocalSong> indexed = Arrays.asList(song("/storage/9/Music/a.mp3"));
        assertFalse(FallbackRoots.isIndexed("/mnt/0", indexed));
    }

    /** null / 空入参的兜底。 */
    @Test
    public void handlesNullInputs() {
        assertTrue(FallbackRoots.pick(null, null).isEmpty());
        assertTrue(FallbackRoots.pick(new ArrayList<String>(), null).isEmpty());
        assertFalse(FallbackRoots.isIndexed("/storage/udisk", null));
        assertEquals("", FallbackRoots.nameOf(null));
        assertEquals("udisk", FallbackRoots.nameOf("/storage/udisk/"));
    }
}
