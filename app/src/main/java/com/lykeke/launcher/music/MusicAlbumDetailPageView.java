package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>信息结构</b>：封面 + 专辑名 + 艺人 + 曲目数 + 曲目列表；
 * 底部动作：播放 / 加入队列 / 收藏。
 *
 * <p><b>为什么专辑页有封面而艺人 / 文件夹页没有</b>：专辑有内嵌图可取
 * （{@link CoverLoader#loadEmbedded}），艺人与文件夹没有——画一个取不到的封面位
 * 只是一块空框，不如不画。
 *
 * <p><b>副标题</b>：「艺人名 · N 首」。艺人名取组内第一首的歌手
 * （同一张专辑里的歌手通常一致）；取不到时只写曲目数。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
public class MusicAlbumDetailPageView extends MusicDetailPageView {

    /**
     * @param context   宿主上下文
     * @param controller 播放编排；null 时播放 / 加入队列两个动作不生效
     * @param favorites  收藏的真相；null 时收藏动作不生效
     */
    public MusicAlbumDetailPageView(Context context, MusicPageController controller,
                                    FavoriteStore favorites) {
        super(context, controller, favorites);
    }

    /** 专辑页有封面位。 */
    @Override
    protected boolean wantsCover() {
        return true;
    }

    @Override
    protected int detailKind() {
        return KIND_ALBUM;
    }

    /** 副标题：「艺人名 · N 首」。 */
    @Override
    protected CharSequence buildSubtitle(LocalGrouping.Group value) {
        if (value == null) {
            return "";
        }
        String artist = artistOf(value);
        if (artist.isEmpty()) {
            return getContext().getString(R.string.music_detail_count, value.size());
        }
        return getContext().getString(R.string.music_detail_album_subtitle, artist, value.size());
    }

    /** 组内第一首的歌手名；取不到时返回空串。 */
    private static String artistOf(LocalGrouping.Group value) {
        if (value.songs == null) {
            return "";
        }
        for (LocalSong song : value.songs) {
            if (song == null || song.artist == null) {
                continue;
            }
            String artist = song.artist.trim();
            if (!artist.isEmpty()) {
                return artist;
            }
        }
        return "";
    }

    @Override
    protected int emptyTitleRes() {
        return R.string.music_detail_album_empty_title;
    }

    @Override
    protected int emptyHintRes() {
        return R.string.music_detail_album_empty_hint;
    }
}
