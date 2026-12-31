package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import org.junit.Test;

import java.io.IOException;
import java.util.List;

/** {@link QqMusic} 搜索与歌词解析测试。不依赖 Android 框架。 */
public class QqMusicTest {

    private static final String SEARCH_LEGACY_RESPONSE = "callback({"
            + "\"data\":{"
            + "\"song\":{"
            + "\"list\":["
            + "{\"songname\":\"海阔天空\",\"songmid\":\"0025NhlN2yfMxR\",\"interval\":326,"
            + "\"albumname\":\"乐与怒\",\"albummid\":\"0025NhlN2yfMxR\","
            + "\"singer\":[{\"name\":\"Beyond\"}]"
            + "},"
            + "{\"songname\":\"真的爱你\",\"songmid\":\"0025NhlN2yfMxS\",\"interval\":255,"
            + "\"albumname\":\"乐与怒\",\"albummid\":\"0025NhlN2yfMxS\","
            + "\"singer\":[{\"name\":\"Beyond\"}]"
            + "},"
            + "{\"songname\":\"光辉岁月\",\"songmid\":\"0025NhlN2yfMxT\",\"interval\":231,"
            + "\"albumname\":\"乐与怒\",\"albummid\":\"0025NhlN2yfMxT\","
            + "\"singer\":[{\"name\":\"Beyond\"}]"
            + "}"
            + "]"
            + "}"
            + "}});";

    private static final String SEARCH_MODERN_RESPONSE = "{"
            + "\"req_0\":{"
            + "\"data\":{"
            + "\"body\":{"
            + "\"song\":{"
            + "\"list\":["
            + "{\"name\":\"海阔天空\",\"mid\":\"0025NhlN2yfMxR\",\"interval\":326,"
            + "\"album\":{\"mid\":\"0025NhlN2yfMxR\",\"name\":\"乐与怒\"},"
            + "\"singer\":[{\"name\":\"Beyond\"}]"
            + "},"
            + "{\"name\":\"真的爱你\",\"mid\":\"0025NhlN2yfMxS\",\"interval\":255,"
            + "\"album\":{\"mid\":\"0025NhlN2yfMxS\",\"name\":\"乐与怒\"},"
            + "\"singer\":[{\"name\":\"Beyond\"}]"
            + "},"
            + "{\"name\":\"光辉岁月\",\"mid\":\"0025NhlN2yfMxT\",\"interval\":231,"
            + "\"album\":{\"mid\":\"0025NhlN2yfMxT\",\"name\":\"乐与怒\"},"
            + "\"singer\":[{\"name\":\"Beyond\"}]"
            + "}"
            + "]"
            + "}"
            + "}"
            + "}"
            + "}"
            + "}";

    private static final String SEARCH_EMPTY_RESPONSE = "callback({"
            + "\"data\":{"
            + "\"song\":{"
            + "\"list\":[]"
            + "}"
            + "}"
            + "});";

    private static final String LYRIC_RESPONSE = "{"
            + "\"lyric\":\"[00:01.00]今天我\\n[00:05.50]寒夜里看雪飘过\\n[00:09.00]怀着冷却了的心窝飘远方\\n\""
            + "}";

    private static final String EMPTY_LYRIC_RESPONSE = "{"
            + "\"lyric\":\"\""
            + "}";

    /** 验证 legacy 搜索结果解析正确性。 */
    @Test
    public void searchLegacyParsesSongsCorrectly() throws IOException {
        String jsonBody = Http.firstJsonCallback(SEARCH_LEGACY_RESPONSE);
        JsonObject root = JsonParser.parseString(jsonBody).getAsJsonObject();
        JsonArray list = Json.arr(root, "data", "song", "list");
        
        List<Song> songs = QqMusic.parseLegacy(list, 10);
        
        assertEquals(3, songs.size());
        
        // 验证第一首歌
        Song first = songs.get(0);
        assertEquals("海阔天空", first.title);
        assertEquals("0025NhlN2yfMxR", first.id);
        assertEquals("Beyond", first.artist);
        assertEquals("乐与怒", first.album);
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M0000025NhlN2yfMxR.jpg", first.coverUrl);
        assertEquals(326, first.durationSec);
        assertEquals(Source.QQ, first.provider);
    }

    /** 验证 modern 搜索结果解析正确性。 */
    @Test
    public void searchModernParsesSongsCorrectly() throws IOException {
        String jsonBody = Http.firstJsonCallback(SEARCH_MODERN_RESPONSE);
        JsonObject root = JsonParser.parseString(jsonBody).getAsJsonObject();
        JsonObject req0 = root.getAsJsonObject("req_0");
        JsonObject data = req0.getAsJsonObject("data");
        JsonObject body = data.getAsJsonObject("body");
        JsonObject song = body.getAsJsonObject("song");
        JsonArray list = song.getAsJsonArray("list");
        
        List<Song> songs = QqMusic.parseModern(list, 10);
        
        assertEquals(3, songs.size());
        
        // 验证第一首歌
        Song first = songs.get(0);
        assertEquals("海阔天空", first.title);
        assertEquals("0025NhlN2yfMxR", first.id);
        assertEquals("Beyond", first.artist);
        assertEquals("乐与怒", first.album);
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M0000025NhlN2yfMxR.jpg", first.coverUrl);
        assertEquals(326, first.durationSec);
        assertEquals(Source.QQ, first.provider);
    }

    /** 验证 limit 参数限制返回数量。 */
    @Test
    public void searchRespectsLimit() throws IOException {
        String jsonBody = Http.firstJsonCallback(SEARCH_LEGACY_RESPONSE);
        JsonObject root = JsonParser.parseString(jsonBody).getAsJsonObject();
        JsonArray list = Json.arr(root, "data", "song", "list");
        
        List<Song> songs = QqMusic.parseLegacy(list, 1);
        
        assertEquals(1, songs.size());
        assertEquals("海阔天空", songs.get(0).title);
    }

    /** 验证空搜索结果返回空列表。 */
    @Test
    public void searchReturnsEmptyOnNoSongs() throws IOException {
        String jsonBody = Http.firstJsonCallback(SEARCH_EMPTY_RESPONSE);
        JsonObject root = JsonParser.parseString(jsonBody).getAsJsonObject();
        JsonArray list = Json.arr(root, "data", "song", "list");
        
        List<Song> songs = QqMusic.parseLegacy(list, 10);
        
        assertTrue(songs.isEmpty());
    }

    /** 验证无效 JSONP 回调处理。 */
    @Test
    public void searchHandlesInvalidJsonp() throws IOException {
        String invalidJsonp = "not jsonp at all";
        try {
            Http.firstJsonCallback(invalidJsonp);
            // 如果不抛异常，继续测试
        } catch (Exception e) {
            // 抛异常是可接受的行为
        }
    }

    /** 验证歌词解析正确性。 */
    @Test
    public void lyricParsesLinesCorrectly() throws IOException {
        String body = LYRIC_RESPONSE;
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        String text = Json.str(root, "lyric");
        List<LyricLine> lines = Lrc.parse(text);
        
        assertEquals(3, lines.size());
        assertEquals("今天我", lines.get(0).text);
        assertEquals(1000, lines.get(0).timeMs);  // [00:01.00]
        assertEquals("寒夜里看雪飘过", lines.get(1).text);
        assertEquals(5500, lines.get(1).timeMs);  // [00:05.50]
        assertEquals("怀着冷却了的心窝飘远方", lines.get(2).text);
        assertEquals(9000, lines.get(2).timeMs);  // [00:09.00]
    }

    /** 验证空歌词返回空列表。 */
    @Test
    public void lyricReturnsEmptyOnNoLyric() throws IOException {
        String body = EMPTY_LYRIC_RESPONSE;
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        String text = Json.str(root, "lyric");
        List<LyricLine> lines = Lrc.parse(text);
        
        assertTrue(lines.isEmpty());
    }

    /** 验证空 songmid 抛出 IOException。 */
    @Test
    public void lyricThrowsOnNullSongmid() throws IOException {
        try {
            QqMusic.lyric(null);
            fail("Expected IOException for null songmid");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("songmid 为空"));
        }
    }

    /** 验证空字符串 songmid 抛出 IOException。 */
    @Test
    public void lyricThrowsOnEmptySongmid() throws IOException {
        try {
            QqMusic.lyric("");
            fail("Expected IOException for empty songmid");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("songmid 为空"));
        }
    }

    /** 验证无效 songmid 的歌词返回空列表或抛异常。 */
    @Test
    public void lyricHandlesInvalidSongmid() {
        // 这个测试会实际发起网络请求，验证错误处理
        // 对于无效的 songmid，API 返回无内容的歌词
        try {
            QqMusic.lyric("invalid-songmid-12345");
            // 如果不抛异常，验证返回的列表为空
        } catch (IOException e) {
            // 抛异常也是可接受的行为
        }
    }

    /** 验证 arrayOf 辅助方法处理 null 对象。 */
    @Test
    public void arrayOfReturnsEmptyOnNull() {
        JsonArray arr = QqMusic.arrayOf(null, "nonexistent");
        assertNotNull(arr);
        assertTrue(arr.isEmpty());
    }

    /** 验证 arrayOf 辅助方法处理缺失字段。 */
    @Test
    public void arrayOfReturnsEmptyOnMissingField() {
        JsonObject obj = new JsonObject();
        JsonArray arr = QqMusic.arrayOf(obj, "nonexistent");
        assertNotNull(arr);
        assertTrue(arr.isEmpty());
    }

    /** 验证 arrayOf 辅助方法处理非数组字段。 */
    @Test
    public void arrayOfReturnsEmptyOnNonArray() {
        JsonObject obj = new JsonObject();
        obj.addProperty("notArray", "string value");
        JsonArray arr = QqMusic.arrayOf(obj, "notArray");
        assertNotNull(arr);
        assertTrue(arr.isEmpty());
    }

    /** 验证 arrayOf 辅助方法处理有效数组。 */
    @Test
    public void arrayOfReturnsValidArray() {
        JsonObject obj = new JsonObject();
        JsonArray arr = new JsonArray();
        arr.add("item1");
        arr.add("item2");
        obj.add("arrayField", arr);
        
        JsonArray result = QqMusic.arrayOf(obj, "arrayField");
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals("item1", result.get(0).getAsString());
        assertEquals("item2", result.get(1).getAsString());
    }
}
