package com.lykeke.launcher.music.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么不用「返回 null 表示出错」</b>：出错时界面要显示<b>哪句话</b>。
 * 401 是「密码错了」、超时是「连不上」、形态不对是「地址指的不是这台服务器」——
 * 用户据此要做的事完全不同，只给一个 null 就只能显示一句「加载失败」，
 * 那等于把排查工作推给车主。
 *
 * <p>与 {@code SubsonicCatalog} / {@code EmbyCatalog} 共用：两家协议只差 JSON 形状，
 * 「曲目 + 一句话」这个出口没有差别，各写一套只会让 {@link SourceSync} 多一个分支。
 *
 * <p><b>纯数据</b>：零 {@code android.*}，可 JVM 单测。
 */
public final class CatalogResult {

    /** 曲目（不可变，可能为空）。 */
    public final List<RemoteTrack> tracks;
    /** 错误原因（人话，可直接显示）；成功时为空串。 */
    public final String error;

    private CatalogResult(List<RemoteTrack> tracks, String error) {
        this.tracks = tracks == null
                ? Collections.<RemoteTrack>emptyList()
                : Collections.unmodifiableList(new ArrayList<RemoteTrack>(tracks));
        this.error = error == null ? "" : error;
    }

    /**
     * 正常结果。
     *
     * @param tracks 曲目（可为 {@code null}，视为空表）
     * @return 成功结果
     */
    public static CatalogResult of(List<RemoteTrack> tracks) {
        return new CatalogResult(tracks, "");
    }

    /**
     * 失败结果（没有曲目）。
     *
     * @param message 人话原因
     * @return 失败结果
     */
    public static CatalogResult fail(String message) {
        return new CatalogResult(null, message);
    }

    /**
     * 「拿到了曲目，但过程中有几条报了错」的结果。
     *
     * <p><b>为什么不能直接用 {@link #fail}</b>：某些来源是逐层遍历目录结构，
     * 个别子目录没权限访问很常见，而其余曲目都已经收到了。若按失败处理就会把已收曲目全丢，
     * 用户看到一屏空白外加一句错误说明——那是最坏的一种组合。
     *
     * <p>{@link #ok()} 对它的返回值是 {@code false}（因为有错要说），但 {@link #tracks}
     * 里是真曲目。调用方按「有错也收」的方式处理，与「一个专辑坏了不影响其余」同一口径。
     *
     * @param tracks  已收到的曲目（可为 {@code null}）
     * @param message 人话原因；空白时等价于 {@link #of}
     * @return 带曲目与错误的结果
     */
    public static CatalogResult partial(List<RemoteTrack> tracks, String message) {
        String text = message == null ? "" : message.trim();
        return text.isEmpty() ? of(tracks) : new CatalogResult(tracks, text);
    }

    /** 是否拿到了一份正常响应（哪怕曲目为空）。 */
    public boolean ok() {
        return error.isEmpty();
    }

    /** 曲目条数。 */
    public int size() {
        return tracks.size();
    }
}
