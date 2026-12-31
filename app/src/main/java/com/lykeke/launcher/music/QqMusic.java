package com.lykeke.launcher.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * QQ 音乐搜索与歌词。
 *
 * <p>搜索走两条路：先试 {@code client_search_cp}，被风控或返回空时回退官方
 * {@code musicu.fcg} 入口 —— 后者在部分网络环境下是唯一可用的。
 * 响应可能是 JSONP 包裹，也可能是 GBK 编码（中文查询），两者都需处理。
 */
public final class QqMusic {

    private static final String SEARCH_LEGACY =
            "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=10&w=";
    private static final String SEARCH_MODERN = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String LYRIC_URL =
            "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=";
    private static final String COVER_TPL =
            "https://y.gtimg.cn/music/photo_new/T002R500x500M000%s.jpg";
    private static final String REFERER = "https://y.qq.com/";

    private QqMusic() {
    }

    public static List<Song> search(String keyword, int limit) throws IOException {
        try {
            String body = Http.get(SEARCH_LEGACY + Http.urlencode(keyword), REFERER);
            JsonObject root = Json.obj(Http.firstJsonCallback(body));
            if (root != null) {
                JsonArray list = Json.arr(root, "data", "song", "list");
                List<Song> out = parseLegacy(list, limit);
                if (!out.isEmpty()) {
                    return out;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // legacy 失败是预期内的，回退现代接口
        }
        return searchModern(keyword, limit);
    }

    private static List<Song> searchModern(String keyword, int limit) throws IOException {
        JsonObject param = new JsonObject();
        param.addProperty("grp", 1);
        param.addProperty("num_per_page", limit);
        param.addProperty("page_num", 1);
        param.addProperty("query", keyword);
        param.addProperty("search_type", 0);

        JsonObject req = new JsonObject();
        req.addProperty("module", "music.search.SearchCgiService");
        req.addProperty("method", "DoSearchForQQMusicDesktop");
        req.add("param", param);

        JsonObject comm = new JsonObject();
        comm.addProperty("uin", 0);
        comm.addProperty("format", "json");
        comm.addProperty("ct", 23);
        comm.addProperty("cv", 0);

        JsonObject payload = new JsonObject();
        payload.add("comm", comm);
        payload.add("req_0", req);

        String url = SEARCH_MODERN + "?data=" + Http.urlencode(payload.toString());
        String body = Http.get(url, REFERER);
        JsonObject root = Json.obj(Http.firstJsonCallback(body));
        if (root == null) {
            throw new IOException("QQ 搜索返回非法 JSON");
        }
        return parseModern(Json.arr(root, "req_0", "data", "body", "song", "list"), limit);
    }

    static List<Song> parseLegacy(JsonArray list, int limit) {
        List<Song> out = new ArrayList<Song>();
        for (int i = 0; i < list.size() && out.size() < limit; i++) {
            JsonObject s = list.get(i).getAsJsonObject();
            String title = Json.str(s, "songname");
            String id = Json.str(s, "songmid");
            if (title.isEmpty() || id.isEmpty()) {
                continue;
            }
            Song song = new Song(Source.QQ);
            song.title = title;
            song.id = id;
            song.artist = Json.joinNames(arrayOf(s, "singer"), "name");
            song.album = Json.str(s, "albumname");
            song.durationSec = Json.i(s, "interval");
            String albummid = Json.str(s, "albummid");
            song.coverUrl = albummid.isEmpty() ? "" : String.format(COVER_TPL, albummid);
            out.add(song);
        }
        return out;
    }

    static List<Song> parseModern(JsonArray list, int limit) {
        List<Song> out = new ArrayList<Song>();
        for (int i = 0; i < list.size() && out.size() < limit; i++) {
            JsonObject s = list.get(i).getAsJsonObject();
            String title = Json.str(s, "name");
            String id = Json.str(s, "mid");
            if (title.isEmpty() || id.isEmpty()) {
                continue;
            }
            Song song = new Song(Source.QQ);
            song.title = title;
            song.id = id;
            song.artist = Json.joinNames(arrayOf(s, "singer"), "name");
            JsonObject album = Json.obj(s, "album");
            song.album = album == null ? "" : Json.str(album, "name");
            song.durationSec = Json.i(s, "interval");
            String albummid = album == null ? "" : Json.str(album, "mid");
            song.coverUrl = albummid.isEmpty() ? "" : String.format(COVER_TPL, albummid);
            out.add(song);
        }
        return out;
    }

    /** 按 songmid 取歌词。 */
    public static List<LyricLine> lyric(String songmid) throws IOException {
        if (songmid == null || songmid.isEmpty()) {
            throw new IOException("QQ 歌词：songmid 为空");
        }
        String url = LYRIC_URL + songmid
                + "&format=json&nobase64=1&g_tk=5381&inCharset=utf8&outCharset=utf-8";
        String body = Http.get(url, REFERER);
        JsonObject root = Json.obj(Http.firstJsonCallback(body));
        if (root == null) {
            throw new IOException("QQ 歌词返回非法 JSON");
        }
        String text = Json.str(root, "lyric");
        if (text.isEmpty()) {
            throw new IOException("QQ 歌词：无内容");
        }
        return Lrc.parse(text);
    }

    /** 取对象中某个数组字段；缺失时返回空数组。 */
    static JsonArray arrayOf(JsonObject o, String key) {
        if (o == null) {
            return new JsonArray();
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }
}
