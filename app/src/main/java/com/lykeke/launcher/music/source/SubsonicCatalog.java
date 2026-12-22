package com.lykeke.launcher.music.source;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析 Subsonic / Navidrome 的曲目列表响应（纯函数，零 {@code android.*}，<b>不发请求</b>）。
 *
 * <p><b>协议形态</b>（{@code /rest/getAlbumList2.view?f=json} 与 {@code /rest/getAlbum.view?f=json}）：
 * <pre>
 * {"subsonic-response":{"status":"ok","version":"1.16.1","albumList2":{"album":[
 *    {"id":"al-1","name":"Album","artist":"X","songCount":2,"song":[{"id":"s-1",…}]},
 *    …]}}}
 * </pre>
 *
 * <p><b>字段映射</b>（Subsonic 的 {@code Child} → {@link RemoteTrack}）：
 * <table>
 *   <tr><th>JSON</th><th>RemoteTrack</th><th>缺省</th></tr>
 *   <tr><td>{@code id}</td><td>{@code id}</td><td>丢掉这一条（没有 id 就取不到流）</td></tr>
 *   <tr><td>{@code title}</td><td>{@code title}</td><td>{@code 未知曲目}</td></tr>
 *   <tr><td>{@code artist}</td><td>{@code artist}</td><td>空串（不拿 album 顶替，那会在合流时造出假歌手）</td></tr>
 *   <tr><td>{@code album}</td><td>{@code album}</td><td>空串</td></tr>
 *   <tr><td>{@code duration}（秒）</td><td>{@code durationMs} = 秒 × 1000</td><td>0</td></tr>
 *   <tr><td>{@code size}（字节）</td><td>{@code size}</td><td>0</td></tr>
 *   <tr><td>{@code path}</td><td>{@code remotePath}</td><td>空串</td></tr>
 *   <tr><td>{@code suffix}</td><td>{@code suffix}</td><td>空串</td></tr>
 * </table>
 *
 * <p><b>不只看层级、还看语义</b>：{@code subsonic-response.status} 为 {@code failed} 时，
 * 服务端仍会返回 HTTP 200，正文里却只有一个 {@code error} 对象（{@code code} + {@code message}）。
 * 若照常往下找 {@code albumList2}，结果是「空列表」——界面会说「这台服务器没有歌」，
 * 而真实原因是「密码错了」。所以失败分支走 {@link #failureMessage}，把服务端那句话带出去。
 *
 * <p><b>容错</b>：坏 JSON / 根不是对象 / 缺 {@code subsonic-response} → 空列表 + 一句错误，
 * <b>不抛</b>；单条曲目缺 id 只丢那一条，其余照收。
 */
public final class SubsonicCatalog {

    /** 曲目可能挂在这些键下（不同版本 / 不同接口各不相同）。 */
    private static final String[] SONG_KEYS = {"song", "entry"};

    private SubsonicCatalog() {
    }

    /**
     * 解析 {@code getAlbumList2} 的响应。
     *
     * <p>{@code getAlbumList2} 本身只返回专辑；但部分兼容实现（含某些 Navidrome 版本）
     * 会把 {@code song[]} 内联在专辑里。本方法两样都收：有内联曲目就取出，
     * 没有就返回空表——要不要对每个专辑再取一次，是 {@link SourceSync} 的决定，
     * 解析层不替它猜（那样会让纯函数偷偷发起网络请求）。
     *
     * @param json  响应正文
     * @param label 来源显示名（写进每条曲目，合流时用来区分来源）
     * @return 解析结果，永不为 {@code null}
     */
    public static CatalogResult parseAlbumList(String json, String label) {
        CatalogJson.Node response = open(json);
        if (response == null) {
            return CatalogResult.fail(failureMessage(json));
        }
        CatalogJson.Node list = firstOf(response, "albumList2", "albumList", "albumList2/shortcut");
        CatalogJson.Node albums = list == null ? null : list.children("album");
        if (albums == null) {
            return CatalogResult.of(null);          // 空库：响应里没有 album 数组
        }
        List<RemoteTrack> tracks = new ArrayList<RemoteTrack>();
        for (int k = 0; k < albums.size(); k++) {
            CatalogJson.Node album = albums.at(k);
            if (album != null && album.isObject()) {
                collectSongs(album, label, tracks);
            }
        }
        return CatalogResult.of(tracks);
    }

    /**
     * 解析 {@code getAlbum} 的响应（{@code album.song[]}）。
     *
     * @param json  响应正文
     * @param label 来源显示名
     * @return 解析结果，永不为 {@code null}
     */
    public static CatalogResult parseAlbumSongs(String json, String label) {
        CatalogJson.Node response = open(json);
        if (response == null) {
            return CatalogResult.fail(failureMessage(json));
        }
        CatalogJson.Node album = response.child("album");
        if (album == null) {
            return CatalogResult.of(null);
        }
        List<RemoteTrack> tracks = new ArrayList<RemoteTrack>();
        collectSongs(album, label, tracks);
        return CatalogResult.of(tracks);
    }

    /**
     * 从专辑列表里取出专辑 id（供 {@link SourceSync} 决定要不要逐个取曲目）。
     *
     * @param json 响应正文
     * @return 专辑 id 表（顺序同响应）；解析失败或没有专辑返回空表
     */
    public static List<String> albumIds(String json) {
        List<String> ids = new ArrayList<String>();
        CatalogJson.Node response = open(json);
        CatalogJson.Node list = response == null ? null
                : firstOf(response, "albumList2", "albumList", "albumList2/shortcut");
        CatalogJson.Node albums = list == null ? null : list.children("album");
        if (albums == null) {
            return ids;
        }
        for (int k = 0; k < albums.size(); k++) {
            CatalogJson.Node album = albums.at(k);
            String id = album == null ? "" : album.string("id").trim();
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return ids;
    }

    /**
     * 解析单条曲目（{@code getSong}）。
     *
     * @param json  响应正文
     * @param label 来源显示名
     * @return 一条曲目；解析不出返回 {@code null}
     */
    public static RemoteTrack parseSong(String json, String label) {
        CatalogJson.Node response = open(json);
        CatalogJson.Node song = response == null ? null : response.child("song");
        return song == null ? null : trackOf(song, label);
    }

    /**
     * 从一条 {@code Child} 对象造曲目。
     *
     * @param node  {@code Child} 对象
     * @param label 来源显示名
     * @return 曲目；缺 {@code id} 时返回 {@code null}
     */
    static RemoteTrack trackOf(CatalogJson.Node node, String label) {
        String id = node.string("id").trim();
        if (id.isEmpty()) {
            return null;                            // 没有 id 就取不到流，收了也没用
        }
        return new RemoteTrack(id,
                node.string("title"),
                node.string("artist"),
                node.string("album"),
                node.longValue("duration", 0L) * 1000L,
                node.longValue("size", 0L),
                node.string("path"),
                node.string("suffix"),
                label);
    }

    /**
     * 打开一份响应，校验 {@code subsonic-response} 层与 {@code status}。
     *
     * @param json 响应正文
     * @return {@code subsonic-response} 节点；失败返回 {@code null}（文案由 {@link #failureMessage} 给）
     */
    static CatalogJson.Node open(String json) {
        CatalogJson.Node root = CatalogJson.parseObject(json);
        if (root == null) {
            return null;
        }
        CatalogJson.Node response = root.child("subsonic-response");
        if (response == null) {
            return null;
        }
        return "failed".equalsIgnoreCase(response.string("status")) ? null : response;
    }

    /**
     * 失败时给人看的一句话。
     *
     * <p>优先用服务端 {@code error.message}（「Wrong username or password」这种话只有服务端知道）；
     * 拿不到就按「不是 Subsonic 响应」处理；有错误码时一并带上——Subsonic 的错误码
     * 40=认证失败、50=无权限、70=找不到，用户拿去搜索就能对上。
     *
     * @param json 响应正文
     * @return 一句话
     */
    static String failureMessage(String json) {
        CatalogJson.Node root = CatalogJson.parseObject(json);
        CatalogJson.Node response = root == null ? null : root.child("subsonic-response");
        CatalogJson.Node error = response == null ? null : response.child("error");
        if (error != null) {
            String message = error.string("message").trim();
            long code = error.longValue("code", 0L);
            if (!message.isEmpty()) {
                return code > 0 ? message + "（错误码 " + code + "）" : message;
            }
        }
        return "服务器返回的内容不是 Subsonic 响应";
    }

    /** 取第一个存在的子对象（各版本服务端放列表的位置不同）。 */
    static CatalogJson.Node firstOf(CatalogJson.Node response, String... names) {
        for (String name : names) {
            int slash = name.indexOf('/');
            CatalogJson.Node node = slash < 0
                    ? response.child(name)
                    : nestedChild(response, name.substring(0, slash), name.substring(slash + 1));
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    /** 两层路径取子对象。 */
    private static CatalogJson.Node nestedChild(CatalogJson.Node parent, String first, String second) {
        CatalogJson.Node inner = parent.child(first);
        return inner == null ? null : inner.child(second);
    }

    /**
     * 把一个容器对象里的曲目全收进来。
     *
     * <p>{@code song} 与 {@code entry}（歌单接口的叫法）都认，遇到第一个非空的就收——
     * 同一层里不会同时存在两份。
     */
    private static void collectSongs(CatalogJson.Node container, String label, List<RemoteTrack> out) {
        for (String key : SONG_KEYS) {
            CatalogJson.Node array = container.children(key);
            if (array == null || array.size() == 0) {
                continue;
            }
            for (int k = 0; k < array.size(); k++) {
                CatalogJson.Node item = array.at(k);
                if (item == null || !item.isObject()) {
                    continue;
                }
                RemoteTrack track = trackOf(item, label);
                if (track != null) {
                    out.add(track);
                }
            }
            return;
        }
    }
}
