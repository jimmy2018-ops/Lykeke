package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>信息结构</b>：艺人名 + 曲目数 + 曲目列表；
 * 底部动作：播放 / 加入队列 / 收藏。
 *
 * <p><b>为什么艺人页的副标题是「N 首」而不是别的</b>：标题已经是艺人名，
 * 再写一遍就是重复。艺人页没有内嵌封面（歌的封面是专辑的），所以那一块不画。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
public class MusicArtistDetailPageView extends MusicDetailPageView {

    /**
     * @param context   宿主上下文
     * @param controller 播放编排；null 时播放 / 加入队列两个动作不生效
     * @param favorites  收藏的真相；null 时收藏动作不生效
     */
    public MusicArtistDetailPageView(Context context, MusicPageController controller,
                                     FavoriteStore favorites) {
        super(context, controller, favorites);
    }

    /** 副标题：「N 首」。 */
    @Override
    protected CharSequence buildSubtitle(LocalGrouping.Group value) {
        if (value == null) {
            return "";
        }
        return getContext().getString(R.string.music_detail_count, value.size());
    }

    @Override
    protected int detailKind() {
        return KIND_ARTIST;
    }

    @Override
    protected int emptyTitleRes() {
        return R.string.music_detail_artist_empty_title;
    }

    @Override
    protected int emptyHintRes() {
        return R.string.music_detail_artist_empty_hint;
    }
}
