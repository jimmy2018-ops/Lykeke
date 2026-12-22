package com.lykeke.launcher.music;

import android.util.Base64;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 酷狗音乐搜索与歌词。
 *
 * <p>搜索优先 v3 接口（返回 hash，正是歌词接口需要的标识），失败回退 v2。
 * 歌词需两步：先用 hash 查候选拿到 id/accesskey，再下载 base64 编码的 lrc。
 */
public final class KugouMusic {

    private static final String SEARCH_V3 = "http://mobilecdn.kugou.com/api/v3/search/song";
    private static final String SEARCH_V2 = "https://songsearch.kugou.com/song_search_v2?keyword=";
    private static final String LYRIC_SEARCH = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&hash=";
    private static final String LYRIC_DOWNLOAD = "https://lyrics.kugou.com/download?ver=1&client=pc&id=";
    private static final String KRC_LEGACY = "http://m.kugou.com/app/i/krc.php?cmd=100&hash=";

    private KugouMusic() {
    }

    public static List<Song> search(String keyword, int limit) throws IOException {
        String url = SEARCH_V3 + "?keyword=" + Http.urlencode(keyword)
                + "&page=1&pagesize=" + limit;
        try {
            JsonObject root = Json.obj(Http.get(url));
            if (root != null) {
                JsonArray list = Json.arr(root, "data", "info");
                List<Song> out = parseV3(list, limit);
                if (!out.isEmpty()) {
                    return out;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 回退 v2
        }

        String url2 = SEARCH_V2 + Http.urlencode(keyword) + "&page=1&pagesize=" + limit;
        JsonObject root2 = Json.obj(Http.firstJsonCallback(Http.get(url2)));
        if (root2 == null) {
            throw new IOException("酷狗搜索返回非法 JSON");
        }
        return parseV2(Json.arr(root2, "data", "lists"), limit);
    }

    private static List<Song> parseV3(JsonArray list, int limit) {
        List<Song> out = new ArrayList<Song>();
        for (int i = 0; i < list.size() && out.size() < limit; i++) {
            JsonObject s = list.get(i).getAsJsonObject();
            String title = Json.str(s, "songname");
            String hash = Json.str(s, "hash");
            if (title.isEmpty() || hash.isEmpty()) {
                continue;
            }
            Song song = new Song(Source.KUGOU);
            song.title = title;
            song.id = hash;
            song.artist = Json.str(s, "singername");
            song.album = Json.str(s, "album_name");
            song.durationSec = Json.i(s, "duration");
            // sqfilesize > 0 表示有无损版本
            if (Json.i(s, "sqfilesize") > 0) {
                song.quality = "SQ";
            }
            out.add(song);
        }
        return out;
    }

    private static List<Song> parseV2(JsonArray list, int limit) {
        List<Song> out = new ArrayList<Song>();
        for (int i = 0; i < list.size() && out.size() < limit; i++) {
            JsonObject s = list.get(i).getAsJsonObject();
            String title = Json.str(s, "SongName");
            String hash = Json.str(s, "FileHash");
            if (title.isEmpty() || hash.isEmpty()) {
                continue;
            }
            Song song = new Song(Source.KUGOU);
            song.title = title;
            song.id = hash;
            song.artist = Json.str(s, "SingerName");
            song.album = Json.str(s, "AlbumName");
            song.durationSec = Json.i(s, "Duration");
            out.add(song);
        }
        return out;
    }

    /** 按 FileHash 取歌词：查候选 → 下载 base64 lrc → 解析。 */
    public static List<LyricLine> lyricByHash(String hash) throws IOException {
        if (hash == null || hash.isEmpty()) {
            throw new IOException("酷狗歌词：hash 为空");
        }
        String body = Http.get(LYRIC_SEARCH + hash);
        JsonObject root = Json.obj(Http.firstJsonCallback(body));
        if (root == null) {
            throw new IOException("酷狗歌词查询返回非法 JSON");
        }
        JsonArray candidates = Json.arr(root, "candidates");
        if (candidates.size() == 0) {
            throw new IOException("酷狗歌词：无候选");
        }
        JsonObject cand = candidates.get(0).getAsJsonObject();
        String id = Json.str(cand, "id");
        String accesskey = Json.str(cand, "accesskey");
        if (id.isEmpty() || accesskey.isEmpty()) {
            throw new IOException("酷狗歌词：候选信息无效");
        }

        String dl = LYRIC_DOWNLOAD + id + "&accesskey=" + accesskey + "&fmt=lrc";
        JsonObject root2 = Json.obj(Http.get(dl));
        if (root2 == null) {
            throw new IOException("酷狗歌词下载返回非法 JSON");
        }
        String content = Json.str(root2, "content");
        if (content.isEmpty()) {
            throw new IOException("酷狗歌词：内容为空");
        }
        byte[] decoded;
        try {
            decoded = Base64.decode(content, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            throw new IOException("酷狗歌词：base64 解码失败", e);
        }
        String text = Http.decode(decoded);
        if (text.isEmpty()) {
            throw new IOException("酷狗歌词：解码后为空");
        }
        return Lrc.parse(text);
    }

    /** 旧版 KRC 逐字歌词。 */
    public static List<LyricLine> krcLegacy(String hash) throws IOException {
        if (hash == null || hash.isEmpty()) {
            throw new IOException("酷狗 KRC：hash 为空");
        }
        String raw = Http.get(KRC_LEGACY + hash + "&timelength=999999");
        String decrypted = Lrc.decryptKrc(raw);
        if (decrypted == null) {
            throw new IOException("酷狗 KRC：解密失败");
        }
        return Lrc.parseKrc(decrypted);
    }
}
