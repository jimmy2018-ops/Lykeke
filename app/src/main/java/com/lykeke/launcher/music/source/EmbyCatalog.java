package com.lykeke.launcher.music.source;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析 Emby 的 {@code /Items} 响应（纯函数，零 {@code android.*}，<b>不发请求</b>）。
 *
 * <p><b>协议形态</b>（{@code GET /emby/Items?IncludeItemTypes=Audio&Recursive=true}）：
 * <pre>
 * {"Items":[
 *    {"Id":"a1b2","Name":"曲名","Album":"专辑","Artists":["歌手A","歌手B"],
 *     "RunTimeTicks":1870000000,"MediaSources":[{"Size":5242880,"Container":"mp3"}],
 *     "Path":"/media/music/x.mp3","Type":"Audio"}
 *  ],
 *  "TotalRecordCount":1,"StartIndex":0}
 * </pre>
 *
 * <p><b>字段映射</b>（Emby → {@link RemoteTrack}）：
 * <table>
 *   <tr><th>JSON</th><th>RemoteTrack</th><th>缺省</th></tr>
 *   <tr><td>{@code Id}</td><td>{@code id}</td><td>丢掉这一条（没有 Id 就取不到流）</td></tr>
 *   <tr><td>{@code Name}</td><td>{@code title}</td><td>{@code 未知曲目}</td></tr>
 *   <tr><td>{@code Artists[]}（多值，{@code " / "} 连接）</td><td>{@code artist}</td>
 *       <td>退回 {@code AlbumArtist}；再没有就是空串</td></tr>
 *   <tr><td>{@code Album}</td><td>{@code album}</td><td>空串</td></tr>
 *   <tr><td>{@code RunTimeTicks}</td><td>{@code durationMs}</td>
 *       <td>每 tick 100 纳秒 → 毫秒要除以 {@value #TICKS_PER_MS}；缺省 0</td></tr>
 *   <tr><td>{@code MediaSources[0].Size}</td><td>{@code size}</td><td>0</td></tr>
 *   <tr><td>{@code Path}</td><td>{@code remotePath}</td><td>空串</td></tr>
 *   <tr><td>{@code MediaSources[0].Container}</td><td>{@code suffix}</td><td>空串</td></tr>
 * </table>
 *
 * <p><b>为什么一定要除以 10000</b>：{@code RunTimeTicks} 是「100 纳秒」为单位的整数，
 * 一首四分钟的歌是 {@code 2400000000}，直接当毫秒用会显示成 27 天。这是 Emby / Jellyfin
 * 对接里最常见的错，所以把它写成一个常量、并在解析处只做一次换算。
 *
 * <p><b>不剥 {@code Items} 以外的层</b>：Emby 返回 {@code Items} 顶层数组；Jellyfin 同形，
 * 只是路径前缀从 {@code /emby} 换成 {@code /Items}。因此同一份解析也能吃 Jellyfin 的响应。
 *
 * <p><b>容错</b>：坏 JSON / 根不是对象 / 缺 {@code Items} → 空列表 + 一句错误，不抛；
 * 单条缺 {@code Id} 或 {@code Type} 不是 {@code Audio} 的只丢那一条。
 */
public final class EmbyCatalog {

    /** Emby 的时间单位：1 tick = 100 ns，故 1 ms = 10000 ticks。 */
    public static final long TICKS_PER_MS = 10000L;
    /** 多歌手连接符（与工程里 {@code Json.joinNames} 的口径一致）。 */
    public static final String ARTIST_SEPARATOR = " / ";

    private EmbyCatalog() {
    }

    /**
     * 解析 {@code /Items} 响应。
     *
     * @param json  响应正文
     * @param label 来源显示名
     * @return 解析结果
     */
    public static CatalogResult parse(String json, String label) {
        CatalogJson.Node root = CatalogJson.parseObject(json);
        if (root == null) {
            return CatalogResult.fail("服务器返回的内容不是 JSON（可能被重定向到了登录页）");
        }
        CatalogJson.Node items = root.children("Items");
        if (items == null) {
            return CatalogResult.fail("响应里没有 Items 数组，请确认地址指向 Emby 服务器");
        }
        List<RemoteTrack> tracks = new ArrayList<RemoteTrack>(items.size());
        for (int k = 0; k < items.size(); k++) {
            CatalogJson.Node item = items.at(k);
            if (item == null || !item.isObject()) {
                continue;
            }
            RemoteTrack track = trackOf(item, label);
            if (track != null) {
                tracks.add(track);
            }
        }
        return CatalogResult.of(tracks);
    }

    /**
     * 从一条 Emby {@code Item} 造曲目。
     *
     * @param node  {@code Item} 对象
     * @param label 来源显示名
     * @return 曲目；缺 {@code Id} 或类型不是音频时返回 {@code null}
     */
    static RemoteTrack trackOf(CatalogJson.Node node, String label) {
        String id = node.string("Id").trim();
        if (id.isEmpty()) {
            return null;                        // 没有 Id 就取不到流
        }
        String type = node.string("Type");
        if (!type.isEmpty() && !"Audio".equalsIgnoreCase(type)) {
            return null;                        // 服务端忽略了 IncludeItemTypes 时兜一道
        }
        CatalogJson.Node media = firstMediaSource(node);
        return new RemoteTrack(id,
                node.string("Name"),
                artistOf(node),
                node.string("Album"),
                node.longValue("RunTimeTicks", 0L) / TICKS_PER_MS,
                media == null ? 0L : media.longValue("Size", 0L),
                node.string("Path"),
                media == null ? "" : media.string("Container"),
                label);
    }

    /**
     * 歌手：优先多值 {@code Artists}，退回 {@code AlbumArtist}。
     *
     * <p>不退回 {@code Album}：那会让合流后的列表里出现「歌手=专辑名」的假记录，
     * 而按歌手分组时这一条会自成一组，看起来像另一张专辑。
     */
    static String artistOf(CatalogJson.Node node) {
        CatalogJson.Node artists = node.children("Artists");
        if (artists != null && artists.size() > 0) {
            StringBuilder sb = new StringBuilder(24);
            for (int k = 0; k < artists.size(); k++) {
                CatalogJson.Node one = artists.at(k);
                String name = one == null ? "" : one.asText().trim();
                if (name.isEmpty()) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(ARTIST_SEPARATOR);
                }
                sb.append(name);
            }
            if (sb.length() > 0) {
                return sb.toString();
            }
        }
        return node.string("AlbumArtist");
    }

    /** 第一条 {@code MediaSources}（大小与容器只在这里有）。 */
    private static CatalogJson.Node firstMediaSource(CatalogJson.Node node) {
        CatalogJson.Node sources = node.children("MediaSources");
        if (sources == null || sources.size() == 0) {
            return null;
        }
        CatalogJson.Node first = sources.at(0);
        return first != null && first.isObject() ? first : null;
    }
}
