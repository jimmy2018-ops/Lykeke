package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一条歌单（值对象）：用户歌单与内置「喜欢」共用同一个类型。
 *
 * <p><b>为什么「喜欢」也做成歌单</b>：收藏与歌单在信息结构上是同一件事——「一组曲目 + 一个名字」。
 * 分成两个类型会逼着界面写两套列表、两套空态、两套焦点链；合成一个类型后，歌单页与收藏页
 * 只是数据来源不同（{@link #systemLiked} 为真的那条来自 {@link FavoriteStore}）。
 *
 * <p><b>不可变</b>：字段全 {@code final}，{@link #trackPaths} 是构造时做的只读副本，
 * 外部改不动。改一条歌单只能经 {@link PlaylistStore}（改名 / 加曲 / 删曲），
 * 这样「谁改了歌单」只有一处答案，也不会出现界面持有一份旧表继续往上面加曲的情况。
 */
public final class Playlist {

    /** 歌单 id：用户歌单是随机 uuid，内置「喜欢」恒为 {@link PlaylistStore#SYSTEM_LIKED_ID}。 */
    public final String id;
    /** 显示名。内置「喜欢」固定为 {@link PlaylistStore#SYSTEM_LIKED_NAME}。 */
    public final String name;
    /** 是否是内置「喜欢」：不可改名、不可删除，曲目由 {@link FavoriteStore} 提供。 */
    public final boolean systemLiked;
    /** 曲目路径，<b>只读副本</b>；顺序即播放顺序。 */
    public final List<String> trackPaths;

    /**
     * 只允许 {@link PlaylistStore} 构造：歌单的唯一铸造点是那个 Store，
     * 否则任何人都能编一条「喜欢」出来，双真相又回来了。
     *
     * @param tracks 曲目路径，会被复制成只读列表；{@code null} 当空表
     */
    Playlist(String id, String name, boolean systemLiked, List<String> tracks) {
        this.id = id;
        this.name = name;
        this.systemLiked = systemLiked;
        this.trackPaths = copyOf(tracks);
    }

    /** 曲目数。 */
    public int size() {
        return trackPaths.size();
    }

    /** 复制成只读列表，跳过 {@code null} 与空白项。 */
    private static List<String> copyOf(List<String> tracks) {
        if (tracks == null || tracks.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<String>(tracks.size());
        for (String path : tracks) {
            if (path != null && !path.trim().isEmpty()) {
                out.add(path.trim());
            }
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public String toString() {
        return name + " (" + trackPaths.size() + ")" + (systemLiked ? " [内置]" : "");
    }
}
