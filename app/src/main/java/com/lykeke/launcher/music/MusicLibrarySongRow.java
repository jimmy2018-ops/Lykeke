package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么抽出来</b>：曲库页已经贴着 500 行门槛，而「一行曲目带两枚行尾动作片
 * （收藏 / 加入歌单）、两枚片各接一个动作」是一段与「曲库现在是什么形态」无关的话。
 * 抽出来之后曲库页只剩「铺哪一行、按下去做什么」两句。
 *
 * <p><b>一行的两个焦点站</b>：正文（曲名 / 歌手–专辑 / 时长，可获焦）
 * 与行尾那两枚动作片（各自可获焦）。左右键在同一行内从正文走到动作片，
 * 上下键走「正文 → 下一行正文」。
 *
 * <p><b>零新增色值</b>：行底用 {@code bg_music_library_row_day / _night}
 * （近透明三层 + 焦点框），文字三档走 {@link com.lykeke.launcher.ui.SoftGlassScheme} 的
 * 主 / 弱 / 强调角色，按日夜档取。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibrarySongRow {

    /** 一行曲目要做的四件事。 */
    interface Actions {
        /** 起播这一首。 */
        void onPlay(LocalSong song);

        /** 收藏 / 取消收藏这一首。 */
        void onToggleFavorite(LocalSong song);

        /** 「加入歌单」：切到歌单页去挑一条歌单。 */
        void onAddToPlaylist(LocalSong song);

        /**
         *
         * <p><b>只对本机行有</b>——远端歌没有本机文件可写。
         */
        void onEditTag(LocalSong song);
    }

    private MusicLibrarySongRow() {
    }

    /**
     * 造一行曲目（曲名 / 歌手–专辑 / 时长 + 收藏 + 加入歌单 + 改标签三枚动作片）。
     *
     * @param context    宿主上下文
     * @param song       曲目
     * @param playing    是否是当前曲目（当前曲走强调色）
     *                   （「收藏」/「取消收藏」——toggle 的片名不能永远写着「收藏」）
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param actions    四件事的出口
     * @return 已配好的行
     */
    static View build(Context context, final LocalSong song, boolean playing, boolean favorite,
                      int background, boolean night, final Actions actions) {
        return MusicLibraryRows.songRow(context, song, playing, background, night,
                context.getString(favorite
                        ? R.string.music_action_favorite_remove
                        : R.string.music_action_favorite),
                new MusicLibraryRows.OnSongAction() {
                    @Override
                    public void run(LocalSong picked) {
                        if (actions != null) {
                            actions.onPlay(picked);
                        }
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (actions != null) {
                            actions.onToggleFavorite(song);
                        }
                    }
                },
                context.getString(R.string.music_action_playlist_add),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (actions != null) {
                            actions.onAddToPlaylist(song);
                        }
                    }
                },
                context.getString(R.string.music_action_tag_edit),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (actions != null) {
                            actions.onEditTag(song);
                        }
                    }
                });
    }

    /**
     *
     * <p><b>为什么要有这一个重载</b>：{@link #build} 总会画出「收藏」「加入歌单」两枚片。
     * 搜索页的语义只有「找到并播放」——它不提供收藏，也不提供加入歌单。
     * 用 {@code build} 再把两个回调写成空方法是**画出来按了没反应**，
     * 光板行没有那两枚片，用户就不会去按一件不存在的事。
     *
     * @param context    宿主上下文
     * @param song       曲目
     * @param playing    是否是当前曲目
     * @param background 行底 drawable（按档取）
     * @param night      当前是否夜间档
     * @param onPlay     点正文做什么（起播）
     * @return 已配好的行（只有一个焦点站）
     */
    static View buildPlain(Context context, final LocalSong song, boolean playing, int background,
                           boolean night, final OnPick onPlay) {
        return MusicLibraryRows.songRow(context, song, playing, background, night, null,
                new MusicLibraryRows.OnSongAction() {
                    @Override
                    public void run(LocalSong picked) {
                        if (onPlay != null) {
                            onPlay.onPlay(picked);
                        }
                    }
                }, null, null, null, null, null);
    }

    /** 光板行唯一的动作：起播这一首。 */
    interface OnPick {
        /** 用户点了这一行。 */
        void onPlay(LocalSong song);
    }
}
