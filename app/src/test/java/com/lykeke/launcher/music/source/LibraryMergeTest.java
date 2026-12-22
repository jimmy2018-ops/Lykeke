package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.LocalSong;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 */
public class LibraryMergeTest {

    private static LocalSong local(String path, String title, String artist) {
        return new LocalSong(1L, title, artist, "专辑", 185000L, path, 1024L);
    }

    private static RemoteTrack remote(String id, String title, String artist, String label) {
        return new RemoteTrack(id, title, artist, "远端专辑", 200000L, 2048L,
                "music/x.mp3", "mp3", label);
    }

    // ---------------- 合流 ----------------

    /** 本机在前、远端在后；两边都保留。 */
    @Test
    public void mergeKeepsLocalFirst() {
        List<MergedSong> merged = LibraryMerge.merge(
                java.util.Arrays.asList(local("/sdcard/a.mp3", "A", "甲")),
                java.util.Arrays.asList(remote("r1", "R", "乙", "NAS")));
        assertEquals(2, merged.size());
        assertTrue(merged.get(0).isLocal());
        assertFalse(merged.get(1).isLocal());
    }

    /** 远端行的曲名 / 歌手 / 时长走 RemoteTrack。 */
    @Test
    public void mergedRemoteRowExposesRemoteFields() {
        MergedSong row = LibraryMerge.merge(null,
                java.util.Arrays.asList(remote("r1", "R", "乙", "NAS"))).get(0);
        assertEquals("R", row.title());
        assertEquals("乙", row.artist());
        assertEquals("远端专辑", row.album());
        assertEquals(200000L, row.durationMs());
        assertEquals("3:20", row.durationText());
        assertEquals("NAS", row.sourceLabel());
        assertNull(row.local);
        assertNotNull(row.remote);
    }

    /** 本机行的来源标签是空串（界面对本地行不加来源）。 */
    @Test
    public void localRowHasNoSourceLabel() {
        MergedSong row = LibraryMerge.merge(
                java.util.Arrays.asList(local("/sdcard/a.mp3", "A", "甲")), null).get(0);
        assertEquals("", row.sourceLabel());
        assertEquals("A", row.title());
        assertEquals("3:05", row.durationText());
        assertNull(row.remote);
    }

    /** 两边都空 → 空列表（不是 null）。 */
    @Test
    public void mergeOfNothingIsEmpty() {
        assertTrue(LibraryMerge.merge(null, null).isEmpty());
        assertTrue(LibraryMerge.merge(new ArrayList<LocalSong>(),
                new ArrayList<RemoteTrack>()).isEmpty());
    }

    /** null 元素被跳过。 */
    @Test
    public void nullEntriesSkipped() {
        List<LocalSong> locals = new ArrayList<LocalSong>();
        locals.add(null);
        locals.add(local("/a.mp3", "A", "甲"));
        List<RemoteTrack> remotes = new ArrayList<RemoteTrack>();
        remotes.add(null);
        assertEquals(1, LibraryMerge.merge(locals, remotes).size());
    }

    /** 重复的本机路径只留一条。 */
    @Test
    public void duplicateLocalPathDeduped() {
        List<MergedSong> merged = LibraryMerge.merge(java.util.Arrays.asList(
                local("/a.mp3", "A", "甲"), local("/a.mp3", "A", "甲")), null);
        assertEquals(1, merged.size());
    }

    /** 同一来源同一 id 的远端曲目只留一条。 */
    @Test
    public void duplicateRemoteIdDeduped() {
        List<MergedSong> merged = LibraryMerge.merge(null, java.util.Arrays.asList(
                remote("r1", "A", "甲", "NAS"), remote("r1", "A", "甲", "NAS")));
        assertEquals(1, merged.size());
    }

    /** 不同来源的同名曲目都保留（家里 NAS 与公司 NAS 各有一份）。 */
    @Test
    public void sameIdDifferentSourceKept() {
        List<MergedSong> merged = LibraryMerge.merge(null, java.util.Arrays.asList(
                remote("1", "A", "甲", "NAS-A"), remote("1", "A", "甲", "NAS-B")));
        assertEquals(2, merged.size());
    }

    /** 本机路径与远端 key 不会撞（key 前缀不同）。 */
    @Test
    public void localAndRemoteKeysNeverCollide() {
        MergedSong a = MergedSong.ofLocal(local("/sdcard/a.mp3", "A", "甲"));
        MergedSong b = MergedSong.ofRemote(remote("/sdcard/a.mp3", "A", "甲", ""));
        assertFalse(a.key().equals(b.key()));
    }

    // ---------------- 排序 ----------------

    /** 按曲名排序（忽略大小写），同名时本机在前。 */
    @Test
    public void sortedByTitleOrdersCaseInsensitively() {
        List<MergedSong> merged = LibraryMerge.merge(
                java.util.Arrays.asList(local("/b.mp3", "beta", "甲")),
                java.util.Arrays.asList(remote("r1", "Alpha", "乙", "NAS")));
        List<MergedSong> sorted = LibraryMerge.sortedByTitle(merged);
        assertEquals("Alpha", sorted.get(0).title());
        assertEquals("beta", sorted.get(1).title());
    }

    /** 同名时本机在前。 */
    @Test
    public void sortedByTitlePutsLocalFirstOnTie() {
        List<MergedSong> merged = LibraryMerge.merge(
                java.util.Arrays.asList(local("/a.mp3", "same", "甲")),
                java.util.Arrays.asList(remote("r1", "same", "甲", "NAS")));
        assertTrue(LibraryMerge.sortedByTitle(merged).get(0).isLocal());
    }

    /** 排序不丢行。 */
    @Test
    public void sortedKeepsAllRows() {
        List<MergedSong> merged = LibraryMerge.merge(
                java.util.Arrays.asList(local("/a.mp3", "c", "甲"), local("/b.mp3", "a", "甲")),
                java.util.Arrays.asList(remote("r1", "b", "乙", "NAS")));
        assertEquals(3, LibraryMerge.sortedByTitle(merged).size());
    }

    /** 空 / null 入参排序返回空表。 */
    @Test
    public void sortedHandlesEmpty() {
        assertTrue(LibraryMerge.sortedByTitle(null).isEmpty());
        assertTrue(LibraryMerge.sortedByTitle(new ArrayList<MergedSong>()).isEmpty());
    }

    // ---------------- 取子集 ----------------

    /** 只取本机（队列 / 收藏 / 最近播放都按路径存，只认这些）。 */
    @Test
    public void localOnlyFiltersLocalRows() {
        List<MergedSong> merged = LibraryMerge.merge(
                java.util.Arrays.asList(local("/a.mp3", "A", "甲")),
                java.util.Arrays.asList(remote("r1", "R", "乙", "NAS")));
        List<LocalSong> locals = LibraryMerge.localOnly(merged);
        assertEquals(1, locals.size());
        assertEquals("/a.mp3", locals.get(0).path);
    }

    /** 只取远端。 */
    @Test
    public void remoteOnlyFiltersRemoteRows() {
        List<MergedSong> merged = LibraryMerge.merge(
                java.util.Arrays.asList(local("/a.mp3", "A", "甲")),
                java.util.Arrays.asList(remote("r1", "R", "乙", "NAS")));
        assertEquals(1, LibraryMerge.remoteOnly(merged).size());
        assertEquals("r1", LibraryMerge.remoteOnly(merged).get(0).id);
    }

    /** 子集过滤对 null 入参安全。 */
    @Test
    public void subsetFiltersNullSafe() {
        assertTrue(LibraryMerge.localOnly(null).isEmpty());
        assertTrue(LibraryMerge.remoteOnly(null).isEmpty());
    }

    // ---------------- 来源种类 ----------------

    /** 三家的落盘 token 与显示名。 */
    @Test
    public void kindsHaveStableTokens() {
        assertEquals("subsonic", SourceKind.SUBSONIC.id());
        assertEquals("navidrome", SourceKind.NAVIDROME.id());
        assertEquals("emby", SourceKind.EMBY.id());
        assertEquals("Subsonic", SourceKind.SUBSONIC.label());
        assertEquals("Navidrome", SourceKind.NAVIDROME.label());
        assertEquals("Emby", SourceKind.EMBY.label());
    }

    /** Navidrome 复用 Subsonic 协议（同一个客户端两条路）。 */
    @Test
    public void navidromeSharesSubsonicProtocol() {
        assertEquals(SourceKind.Protocol.SUBSONIC, SourceKind.NAVIDROME.protocol());
        assertEquals(SourceKind.Protocol.SUBSONIC, SourceKind.SUBSONIC.protocol());
        assertEquals(SourceKind.Protocol.EMBY, SourceKind.EMBY.protocol());
    }

    /** 三家的默认端口。 */
    @Test
    public void defaultPorts() {
        assertEquals(4040, SourceKind.SUBSONIC.defaultPort());
        assertEquals(4533, SourceKind.NAVIDROME.defaultPort());
        assertEquals(8096, SourceKind.EMBY.defaultPort());
    }

    /** 从 token 还原，大小写与空白都容忍。 */
    @Test
    public void parseToleratesCaseAndSpace() {
        assertEquals(SourceKind.EMBY, SourceKind.parse(" EMBY "));
        assertEquals(SourceKind.NAVIDROME, SourceKind.parse("Navidrome"));
        assertNull(SourceKind.parse("plex"));
        assertNull(SourceKind.parse(null));
        assertNull(SourceKind.parse(""));
    }

    /** 三家都在枚举里（防止将来误删）；未登记的 kind 一律 parse 回 null。 */
    @Test
    public void allThreeKindsPresent() {
        assertEquals(3, SourceKind.values().length);
        assertEquals(3, SourceKind.all().size());
        assertNull(SourceKind.parse("samba"));
    }

    // ---------------- 配置对象 ----------------

    /** 空地址不算配好。 */
    @Test
    public void blankConfigNotConfigured() {
        assertFalse(SourceConfig.blank(SourceKind.EMBY).configured());
        assertTrue(new SourceConfig(SourceKind.EMBY, "e", "nas", 0, "", "").configured());
    }

    /** 端口缺省时取类型的默认值。 */
    @Test
    public void effectivePortFallsBack() {
        SourceConfig config = new SourceConfig(SourceKind.NAVIDROME, "n", "nas", 0, "", "");
        assertEquals(0, config.port());
        assertEquals(4533, config.effectivePort());
    }

    /** 名称为空时用类型显示名。 */
    @Test
    public void blankNameUsesKindLabel() {
        assertEquals("Emby", new SourceConfig(SourceKind.EMBY, "  ", "nas", 0, "", "").name());
    }

    /** toString 不含密码（这个字符串会进日志）。 */
    @Test
    public void toStringNeverLeaksPassword() {
        SourceConfig config = new SourceConfig(SourceKind.SUBSONIC, "nas", "nas.local", 4040,
                "me", "TopSecret");
        assertFalse(config.toString().contains("TopSecret"));
        assertTrue(config.toString().contains("nas.local"));
    }

    /** 地址超长被截断到上限。 */
    @Test
    public void overlongAddressClipped() {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < SourceConfig.MAX_ADDRESS + 50; k++) {
            sb.append('a');
        }
        assertEquals(SourceConfig.MAX_ADDRESS,
                new SourceConfig(SourceKind.EMBY, "e", sb.toString(), 0, "", "").address().length());
    }

    /** 身份键：类型 + 地址 + 端口，地址大小写不敏感。 */
    @Test
    public void identityIsCaseInsensitiveOnAddress() {
        SourceConfig upper = new SourceConfig(SourceKind.EMBY, "e", "NAS.LOCAL", 8096, "", "");
        SourceConfig lower = new SourceConfig(SourceKind.EMBY, "e", "nas.local", 8096, "", "");
        assertEquals(upper.identity(), lower.identity());
    }

    /** 换密码得到新对象，原对象不变。 */
    @Test
    public void withPasswordReturnsCopy() {
        SourceConfig original = new SourceConfig(SourceKind.EMBY, "e", "nas", 0, "u", "old");
        SourceConfig changed = original.withPassword("new");
        assertEquals("old", original.password());
        assertEquals("new", changed.password());
        assertEquals(original.address(), changed.address());
    }

    /** 改名得到新对象。 */
    @Test
    public void renamedReturnsCopy() {
        SourceConfig original = new SourceConfig(SourceKind.EMBY, "旧", "nas", 0, "u", "p");
        assertEquals("新", original.renamed("新").name());
        assertEquals("旧", original.name());
    }

    /** 需要凭据的判定。 */
    @Test
    public void needsCredentials() {
        assertTrue(new SourceConfig(SourceKind.EMBY, "e", "nas", 0, "u", "").needsCredentials());
        assertFalse(new SourceConfig(SourceKind.EMBY, "e", "nas", 0, "", "").needsCredentials());
    }

    /** 类型为空直接拒（构造期就报错，而不是后面 NPE）。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullKindRejected() {
        new SourceConfig(null, "n", "nas", 0, "", "");
    }

    /** RemoteTrack：缺标题兜底为「未知曲目」。 */
    @Test
    public void remoteTrackBlankTitleFallsBack() {
        assertEquals("未知曲目", new RemoteTrack("1", "   ", "", "", 0, 0, "", "", "").title);
    }

    /** RemoteTrack：负时长 / 负体积钳到 0。 */
    @Test
    public void remoteTrackClampsNegative() {
        RemoteTrack track = new RemoteTrack("1", "t", "", "", -5, -7, "", "", "");
        assertEquals(0L, track.durationMs);
        assertEquals(0L, track.size);
    }

    /** RemoteTrack.copyOf 过滤 null 且不可变。 */
    @Test
    public void remoteTrackCopyOfFiltersNull() {
        List<RemoteTrack> source = new ArrayList<RemoteTrack>();
        source.add(null);
        source.add(remote("r1", "A", "甲", "NAS"));
        assertEquals(1, RemoteTrack.copyOf(source).size());
        try {
            RemoteTrack.copyOf(source).clear();
            assertTrue("copyOf 应当是只读的", false);
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
    }
}
