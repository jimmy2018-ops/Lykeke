package com.lykeke.launcher.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 网易云音乐搜索与歌词。
 *
 * <p>搜索使用非 weapi 的旧接口，POST 表单提交且无需 CSRF token；
 * 必须带 Referer，否则返回 405。
 */
public final class NeteaseMusic {

    private static final String SEARCH_URL = "https://music.163.com/api/search/get/web";
    private static final String LYRIC_URL = "https://music.163.com/api/song/lyric?id=";
    private static final String REFERER = "https://music.163.com/";

    private NeteaseMusic() {
    }

    /** 取对象中某个数组字段；缺失时返回空数组。 */
    private static JsonArray arrayOf(JsonObject o, String key) {
        if (o == null) {
            return new JsonArray();
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    public static List<Song> search(String keyword, int limit) throws IOException {
        String form = "s=" + Http.urlencode(keyword)
                + "&type=1&offset=0&limit=" + limit;
        String body = Http.postForm(SEARCH_URL, form, REFERER);
        JsonObject root = Json.obj(Http.firstJsonCallback(body));
        if (root == null) {
            throw new IOException("网易云搜索返回非法 JSON");
        }

        List<Song> out = new ArrayList<Song>();
        JsonArray songs = Json.arr(root, "result", "songs");
        for (int i = 0; i < songs.size() && out.size() < limit; i++) {
            JsonObject s = songs.get(i).getAsJsonObject();
            String title = Json.str(s, "name");
            int id = Json.i(s, "id");
            if (title.isEmpty() || id == 0) {
                continue;
            }
            Song song = new Song(Source.NETEASE);
            song.title = title;
            song.id = String.valueOf(id);
            song.artist = Json.joinNames(arrayOf(s, "artists"), "name");
            JsonObject album = Json.obj(s, "album");
            song.album = album == null ? "" : Json.str(album, "name");
            song.coverUrl = album == null ? "" : Json.str(album, "picUrl");
            // 网易云的 duration 是毫秒
            song.durationSec = Json.i(s, "duration") / 1000;
            out.add(song);
        }
        return out;
    }

    public static List<LyricLine> lyric(String songId) throws IOException {
        if (songId == null || songId.isEmpty()) {
            throw new IOException("网易云歌词：id 为空");
        }
        String body = Http.get(LYRIC_URL + songId + "&lv=-1&kv=-1&tv=-1", REFERER);
        JsonObject root = Json.obj(body);
        if (root == null) {
            throw new IOException("网易云歌词返回非法 JSON");
        }
        JsonObject lrc = Json.obj(root, "lrc");
        String text = lrc == null ? "" : Json.str(lrc, "lyric");
        if (text.isEmpty()) {
            throw new IOException("网易云歌词：无内容");
        }
        return Lrc.parse(text);
    }
}
