package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SubsonicCatalog} / {@link EmbyCatalog} 的 JVM 单测：正常 / 空 / 缺字段 / 多字段 /
 * 转义 / 坏 JSON / 超大截断。
 *
 * <p>样本 JSON 按两家文档的字段名手写，不取自任何真实服务器（本轮没有真服务器可连）。
 */
public class CatalogParseTest {

    private static final String LABEL = "家里NAS";

    // ---------------- Subsonic ----------------

    /** getAlbum：album.song[] → 曲目，字段逐项对上。 */
    @Test
    public void subsonicAlbumSongsMapFields() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"version\":\"1.16.1\","
                + "\"album\":{\"id\":\"al1\",\"name\":\"专辑\",\"song\":["
                + "{\"id\":\"s1\",\"title\":\"曲名\",\"artist\":\"歌手\",\"album\":\"专辑\","
                + "\"duration\":245,\"size\":5242880,\"path\":\"music/a.mp3\",\"suffix\":\"mp3\"}"
                + "]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(json, LABEL);
        assertTrue(result.ok());
        assertEquals(1, result.size());
        RemoteTrack track = result.tracks.get(0);
        assertEquals("s1", track.id);
        assertEquals("曲名", track.title);
        assertEquals("歌手", track.artist);
        assertEquals("专辑", track.album);
        assertEquals(245000L, track.durationMs);
        assertEquals(5242880L, track.size);
        assertEquals("music/a.mp3", track.remotePath);
        assertEquals("mp3", track.suffix);
        assertEquals(LABEL, track.sourceLabel);
    }

    /** 缺字段：只有 id 也能造出来，其余走兜底。 */
    @Test
    public void subsonicMissingFieldsUseDefaults() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"song\":[{\"id\":\"s1\"}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(json, LABEL);
        assertEquals(1, result.size());
        RemoteTrack track = result.tracks.get(0);
        assertEquals("未知曲目", track.title);
        assertEquals("", track.artist);
        assertEquals("", track.album);
        assertEquals(0L, track.durationMs);
        assertEquals(0L, track.size);
    }

    /** 缺 id 的那一条被丢掉，其余照收。 */
    @Test
    public void subsonicDropsEntryWithoutId() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"song\":["
                + "{\"title\":\"没有 id\"},{\"id\":\"s2\",\"title\":\"有 id\"}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(json, LABEL);
        assertEquals(1, result.size());
        assertEquals("有 id", result.tracks.get(0).title);
    }

    /** 多字段响应（服务端会多给很多本工程不用的字段）不影响解析。 */
    @Test
    public void subsonicIgnoresExtraFields() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"serverVersion\":\"0.53.3\","
                + "\"album\":{\"id\":\"al1\",\"song\":["
                + "{\"id\":\"s1\",\"title\":\"t\",\"isDir\":false,\"type\":\"music\","
                + "\"albumId\":\"al1\",\"coverArt\":\"al-1\",\"bitRate\":320,\"track\":3,"
                + "\"year\":2021,\"genre\":\"Rock\",\"playCount\":7,\"discNumber\":1}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(json, LABEL);
        assertEquals(1, result.size());
        assertEquals("t", result.tracks.get(0).title);
    }

    /** 空 album（没有 song 数组）→ 空列表且不算错误。 */
    @Test
    public void subsonicEmptyAlbumIsNotError() {
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(
                "{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"id\":\"al1\"}}}", LABEL);
        assertTrue(result.ok());
        assertEquals(0, result.size());
    }

    /** 服务端 status=failed（HTTP 仍是 200）：把 message 与错误码带出去。 */
    @Test
    public void subsonicFailedStatusSurfacesMessage() {
        String json = "{\"subsonic-response\":{\"status\":\"failed\",\"version\":\"1.16.1\","
                + "\"error\":{\"code\":40,\"message\":\"Wrong username or password\"}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumList(json, LABEL);
        assertFalse(result.ok());
        assertTrue(result.error.contains("Wrong username or password"));
        assertTrue(result.error.contains("40"));
        assertEquals(0, result.size());
    }

    /** 坏 JSON → 一句错误，不抛。 */
    @Test
    public void subsonicBrokenJsonReportsError() {
        CatalogResult result = SubsonicCatalog.parseAlbumList("{\"subsonic-response\":{", LABEL);
        assertFalse(result.ok());
        assertFalse(result.error.isEmpty());
    }

    /** 不是 Subsonic 响应（例如重定向到了登录页 HTML）→ 一句错误。 */
    @Test
    public void subsonicHtmlBodyReportsError() {
        CatalogResult result = SubsonicCatalog.parseAlbumList("<html><body>login</body></html>", LABEL);
        assertFalse(result.ok());
        assertTrue(result.error.contains("Subsonic"));
    }

    /** 空响应正文 → 一句错误。 */
    @Test
    public void subsonicEmptyBodyReportsError() {
        assertFalse(SubsonicCatalog.parseAlbumList("", LABEL).ok());
        assertFalse(SubsonicCatalog.parseAlbumList(null, LABEL).ok());
    }

    /** getAlbumList2：专辑里内联了 song[] 时直接取出来。 */
    @Test
    public void subsonicAlbumListWithInlineSongs() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{\"album\":["
                + "{\"id\":\"al1\",\"name\":\"A\",\"song\":[{\"id\":\"s1\",\"title\":\"t1\"}]},"
                + "{\"id\":\"al2\",\"name\":\"B\",\"song\":[{\"id\":\"s2\",\"title\":\"t2\"},"
                + "{\"id\":\"s3\",\"title\":\"t3\"}]}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumList(json, LABEL);
        assertTrue(result.ok());
        assertEquals(3, result.size());
        assertEquals("t1", result.tracks.get(0).title);
        assertEquals("t3", result.tracks.get(2).title);
    }

    /** 专辑里没有内联曲目 → 空列表（由 SourceSync 决定要不要逐个取）。 */
    @Test
    public void subsonicAlbumListWithoutSongsIsEmpty() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{\"album\":["
                + "{\"id\":\"al1\",\"name\":\"A\",\"songCount\":10}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumList(json, LABEL);
        assertTrue(result.ok());
        assertEquals(0, result.size());
        assertEquals(java.util.Arrays.asList("al1"), SubsonicCatalog.albumIds(json));
    }

    /** 空库：albumList2 里没有 album → 空列表。 */
    @Test
    public void subsonicEmptyLibrary() {
        CatalogResult result = SubsonicCatalog.parseAlbumList(
                "{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{}}}", LABEL);
        assertTrue(result.ok());
        assertEquals(0, result.size());
    }

    /** 老版本把列表放在 {@code albumList}（无 2）。 */
    @Test
    public void subsonicLegacyAlbumListKey() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"albumList\":{\"album\":["
                + "{\"id\":\"al1\",\"song\":[{\"id\":\"s1\",\"title\":\"t\"}]}]}}}";
        assertEquals(1, SubsonicCatalog.parseAlbumList(json, LABEL).size());
    }

    /** 歌单接口用 {@code entry} 命名曲目，也认。 */
    @Test
    public void subsonicEntryKeyAccepted() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"entry\":["
                + "{\"id\":\"s1\",\"title\":\"来自歌单\"}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(json, LABEL);
        assertEquals(1, result.size());
        assertEquals("来自歌单", result.tracks.get(0).title);
    }

    /** 转义字符：引号 / 反斜杠 / unicode 都能正确解出来。 */
    @Test
    public void subsonicEscapedStrings() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"song\":["
                + "{\"id\":\"s1\",\"title\":\"a\\\"b\\\\c\",\"artist\":\"\\u5BB6\"}]}}}";
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(json, LABEL);
        assertEquals("a\"b\\c", result.tracks.get(0).title);
        assertEquals("家", result.tracks.get(0).artist);
    }

    /** getSong：单条。 */
    @Test
    public void subsonicSingleSong() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"song\":{\"id\":\"s9\",\"title\":\"单曲\"}}}";
        RemoteTrack track = SubsonicCatalog.parseSong(json, LABEL);
        assertNotNull(track);
        assertEquals("s9", track.id);
        assertEquals("单曲", track.title);
    }

    /** getSong 缺 song 节点 → null。 */
    @Test
    public void subsonicSingleSongMissing() {
        assertNull(SubsonicCatalog.parseSong(
                "{\"subsonic-response\":{\"status\":\"ok\"}}", LABEL));
    }

    /** 超大响应：只解析前 2 MB 内的内容，超出时整体判失败而不是 OOM。 */
    @Test
    public void subsonicOversizedBodyRejected() {
        StringBuilder sb = new StringBuilder(CatalogJson.MAX_BYTES + 64);
        sb.append("{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"song\":[");
        while (sb.length() < CatalogJson.MAX_BYTES + 32) {
            sb.append("{\"id\":\"s\",\"title\":\"xxxxxxxxxxxxxxxxxxxx\"},");
        }
        sb.append("{\"id\":\"last\"}]}}}");
        CatalogResult result = SubsonicCatalog.parseAlbumSongs(sb.toString(), LABEL);
        assertFalse(result.ok());
        assertEquals(0, result.size());
    }

    /** 时长是秒，转成毫秒后 {@code durationText} 正确。 */
    @Test
    public void subsonicDurationText() {
        String json = "{\"subsonic-response\":{\"status\":\"ok\",\"album\":{\"song\":["
                + "{\"id\":\"s1\",\"duration\":185}]}}}";
        RemoteTrack track = SubsonicCatalog.parseAlbumSongs(json, LABEL).tracks.get(0);
        assertEquals(185000L, track.durationMs);
        assertEquals(185, track.durationSec());
        assertEquals("3:05", track.durationText());
    }

    // ---------------- Emby ----------------

    /** /Items → 曲目，字段逐项对上（含 RunTimeTicks 换算）。 */
    @Test
    public void embyItemsMapFields() {
        String json = "{\"Items\":[{\"Id\":\"a1\",\"Name\":\"曲名\",\"Album\":\"专辑\","
                + "\"Artists\":[\"甲\",\"乙\"],\"RunTimeTicks\":1870000000,"
                + "\"MediaSources\":[{\"Size\":5242880,\"Container\":\"flac\"}],"
                + "\"Path\":\"/media/x.flac\",\"Type\":\"Audio\"}],\"TotalRecordCount\":1}";
        CatalogResult result = EmbyCatalog.parse(json, LABEL);
        assertTrue(result.ok());
        assertEquals(1, result.size());
        RemoteTrack track = result.tracks.get(0);
        assertEquals("a1", track.id);
        assertEquals("曲名", track.title);
        assertEquals("甲 / 乙", track.artist);
        assertEquals("专辑", track.album);
        assertEquals(187000L, track.durationMs);
        assertEquals(5242880L, track.size);
        assertEquals("/media/x.flac", track.remotePath);
        assertEquals("flac", track.suffix);
    }

    /** 缺 Artists 时退回 AlbumArtist。 */
    @Test
    public void embyArtistFallsBackToAlbumArtist() {
        String json = "{\"Items\":[{\"Id\":\"a1\",\"AlbumArtist\":\"专辑歌手\",\"Type\":\"Audio\"}]}";
        assertEquals("专辑歌手", EmbyCatalog.parse(json, LABEL).tracks.get(0).artist);
    }

    /** 缺字段：只剩 Id 也能造出来。 */
    @Test
    public void embyMissingFieldsUseDefaults() {
        CatalogResult result = EmbyCatalog.parse("{\"Items\":[{\"Id\":\"a1\"}]}", LABEL);
        assertEquals(1, result.size());
        RemoteTrack track = result.tracks.get(0);
        assertEquals("未知曲目", track.title);
        assertEquals("", track.artist);
        assertEquals(0L, track.durationMs);
        assertEquals(0L, track.size);
    }

    /** 缺 Id 的那一条被丢掉。 */
    @Test
    public void embyDropsEntryWithoutId() {
        CatalogResult result = EmbyCatalog.parse(
                "{\"Items\":[{\"Name\":\"无 id\"},{\"Id\":\"a2\",\"Name\":\"有 id\"}]}", LABEL);
        assertEquals(1, result.size());
        assertEquals("有 id", result.tracks.get(0).title);
    }

    /** Type 不是 Audio 的（服务端忽略了过滤条件）丢掉。 */
    @Test
    public void embyDropsNonAudio() {
        CatalogResult result = EmbyCatalog.parse(
                "{\"Items\":[{\"Id\":\"v1\",\"Type\":\"Video\"},{\"Id\":\"a1\",\"Type\":\"Audio\"}]}",
                LABEL);
        assertEquals(1, result.size());
        assertEquals("a1", result.tracks.get(0).id);
    }

    /** 空 Items → 空列表且不算错误。 */
    @Test
    public void embyEmptyItems() {
        CatalogResult result = EmbyCatalog.parse("{\"Items\":[],\"TotalRecordCount\":0}", LABEL);
        assertTrue(result.ok());
        assertEquals(0, result.size());
    }

    /** 没有 Items 键 → 一句错误。 */
    @Test
    public void embyMissingItemsReportsError() {
        CatalogResult result = EmbyCatalog.parse("{\"TotalRecordCount\":0}", LABEL);
        assertFalse(result.ok());
        assertTrue(result.error.contains("Items"));
    }

    /** 坏 JSON → 一句错误。 */
    @Test
    public void embyBrokenJsonReportsError() {
        assertFalse(EmbyCatalog.parse("{\"Items\":[", LABEL).ok());
        assertFalse(EmbyCatalog.parse(null, LABEL).ok());
    }

    /** 多字段响应不影响解析。 */
    @Test
    public void embyIgnoresExtraFields() {
        String json = "{\"Items\":[{\"Id\":\"a1\",\"Name\":\"t\",\"Type\":\"Audio\","
                + "\"ServerId\":\"s\",\"IsFolder\":false,\"CollectionType\":\"music\","
                + "\"ImageTags\":{\"Primary\":\"abc\"},\"UserData\":{\"PlayCount\":3},"
                + "\"MediaSources\":[{\"Size\":1,\"Container\":\"mp3\",\"Bitrate\":320000}]}]}";
        assertEquals(1, EmbyCatalog.parse(json, LABEL).size());
    }

    /** 转义字符。 */
    @Test
    public void embyEscapedStrings() {
        String json = "{\"Items\":[{\"Id\":\"a1\",\"Name\":\"a\\\"b\",\"Artists\":[\"\\u5BB6\"],"
                + "\"Type\":\"Audio\"}]}";
        CatalogResult result = EmbyCatalog.parse(json, LABEL);
        assertEquals("a\"b", result.tracks.get(0).title);
        assertEquals("家", result.tracks.get(0).artist);
    }

    /** RunTimeTicks 缺失时是 0，不会因为除法抛异常。 */
    @Test
    public void embyZeroTicks() {
        CatalogResult result = EmbyCatalog.parse(
                "{\"Items\":[{\"Id\":\"a1\",\"RunTimeTicks\":0}]}", LABEL);
        assertEquals(0L, result.tracks.get(0).durationMs);
        assertEquals("--:--", result.tracks.get(0).durationText());
    }

    /** 超大响应被拒。 */
    @Test
    public void embyOversizedBodyRejected() {
        StringBuilder sb = new StringBuilder(CatalogJson.MAX_BYTES + 64);
        sb.append("{\"Items\":[");
        while (sb.length() < CatalogJson.MAX_BYTES + 32) {
            sb.append("{\"Id\":\"a\",\"Name\":\"xxxxxxxxxxxxxxxxxxxx\"},");
        }
        sb.append("{\"Id\":\"last\"}]}");
        CatalogResult result = EmbyCatalog.parse(sb.toString(), LABEL);
        assertFalse(result.ok());
    }

    /** ticks 常数口径（每毫秒 10000 个 tick）。 */
    @Test
    public void embyTicksConstant() {
        assertEquals(10000L, EmbyCatalog.TICKS_PER_MS);
        assertTrue(EmbyCatalog.parse("{\"Items\":[{\"Id\":\"a\",\"RunTimeTicks\":10000}]}", LABEL)
                .tracks.get(0).durationMs == 1L);
    }

    /** 同一个远端 id 在不同来源下 key 不同（合流去重靠它）。 */
    @Test
    public void remoteTrackKeyIncludesSource() {
        RemoteTrack a = new RemoteTrack("1", "t", "", "", 0, 0, "", "", "NAS-A");
        RemoteTrack b = new RemoteTrack("1", "t", "", "", 0, 0, "", "", "NAS-B");
        assertFalse(a.key().equals(b.key()));
        assertEquals(a.key(), new RemoteTrack("1", "t", "", "", 0, 0, "", "", "NAS-A").key());
    }

    /** CatalogResult：失败结果没有曲目，成功结果可读。 */
    @Test
    public void catalogResultShape() {
        CatalogResult ok = CatalogResult.of(java.util.Arrays.asList(
                new RemoteTrack("1", "t", "", "", 0, 0, "", "", "x")));
        assertTrue(ok.ok());
        assertEquals(1, ok.size());
        CatalogResult bad = CatalogResult.fail("坏了");
        assertFalse(bad.ok());
        assertEquals(0, bad.size());
        assertEquals("坏了", bad.error);
    }
}
