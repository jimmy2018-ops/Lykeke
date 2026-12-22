package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.music.source.MergedSong;

import java.util.List;

/**
 *
 * <p><b>它管的是「曲库这一块现在铺哪几行」</b>：本机在前、远端在后，
 * 远端行走 {@link MusicLibraryRemoteRow}（多一枚来源标记片、无动作片）。
 *
 * <p><b>为什么单独一个类</b>：{@code MusicLibraryPageView} 卡在 500 行纯代码门槛，
 * 而「本机行怎么排、远端行怎么排、点远端行做什么」是一段与页面形态无关的话。
 *
 * <p><b>顺序口径</b>：本机在前、远端在后（由 {@code SourceLibrary#merged} 定的，
 * 见 {@code LibraryMerge} 的类注释）。本机那部分仍按曲名排序
 * （{@code LocalGrouping#sorted}），远端那部分保持同步器给的顺序
 * （服务器上是什么就是什么，不重排）。
 *
 * <p><b>本机行的两枚动作片</b>（「收藏」「加入歌单」）：由 {@link LocalActions} 出口交给页面
 * ——页面手里有 {@code FavoriteStore} 与歌单页，**页内不复制第二份收藏 / 歌单规则**。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibraryMergedRows {

    /**
     * 本机行上那两枚动作片的出口（页面提供：它手里有 {@code FavoriteStore} 与歌单页）。
     */
    interface LocalActions {
        /**
         * 起播这一首本机曲（走既有 {@code playAt} 链路）。
         *
         * @param song 那首本机曲
         */
        void onPlay(LocalSong song);

        /**
         * 「收藏」被点了。
         *
         * @param song 那首本机曲
         */
        void onToggleFavorite(LocalSong song);

        /**
         *
         * <p><b>为什么行要问这一句</b>：动作片是 toggle，但片名一直写着「收藏」——
         * 已收藏时再点一次**取消收藏**，片子却还说「收藏」（矛盾）。
         * 状态问 {@code FavoriteStore}（{@code isFavorite}），行自己不存第二份真相。
         *
         * @param song 那首本机曲
         * @return 已收藏时为 true
         */
        boolean isFavorite(LocalSong song);

        /**
         * 「加入歌单」被点了。
         *
         * @param song 那首本机曲
         */
        void onAddToPlaylist(LocalSong song);

        /**
         *
         * @param song 那首本机曲
         */
        void onEditTag(LocalSong song);
    }

    /** 行容器。 */
    private final LinearLayout rowHost;

    /** 远端来源那座桥（合流 + 点远端行出声）。 */
    private final MusicRemoteBridge remote;

    /** 本机行的动作出口。 */
    private final LocalActions localActions;

    /** 点远端行放不了时说的话（界面显示它）。 */
    private final OnExplain explain;

    /** 当前是否夜间档（行底与字色跟着换）。 */
    private boolean night;

    /** 行底 drawable。 */
    private int background;

    /**
     * 「这一行放不了」的话要往哪儿去（页面把它写进状态行）。
     */
    interface OnExplain {
        /**
         * 播不了这一行。
         *
         * @param reason 一句人话
         */
        void onCannotPlay(String reason);
    }

    /**
     * @param rowHost     行容器
     * @param remote      远端来源那座桥
     * @param localActions 本机行的动作出口
     * @param explain     播不了时的话往哪儿去
     */
    MusicLibraryMergedRows(LinearLayout rowHost, MusicRemoteBridge remote,
                            LocalActions localActions, OnExplain explain) {
        this.rowHost = rowHost;
        this.remote = remote;
        this.localActions = localActions;
        this.explain = explain;
    }

    /**
     * 铺合流列表。
     *
     * @param merged     合流表（本机在前、远端在后）
     * @param isNight    当前是否夜间档
     * @param rowBackground 行底 drawable（按档取）
     */
    void render(List<MergedSong> merged, boolean isNight, int rowBackground) {
        night = isNight;
        background = rowBackground;
        if (rowHost == null) {
            return;
        }
        rowHost.removeAllViews();
        if (merged == null) {
            return;
        }
        for (MergedSong song : merged) {
            if (song == null) {
                continue;
            }
            if (song.isLocal()) {
                rowHost.addView(localRow(song.local));
                continue;
            }
            rowHost.addView(remoteRow(song));
        }
    }

    /** 一行本机曲库（带「收藏」「加入歌单」两枚动作片）。 */
    private View localRow(final LocalSong local) {
        boolean favorite = localActions != null && localActions.isFavorite(local);
        return MusicLibrarySongRow.build(context(), local, false, favorite, background, night,
                new MusicLibrarySongRow.Actions() {
                    @Override
                    public void onPlay(LocalSong picked) {
                        if (localActions != null) {
                            localActions.onPlay(picked);
                        }
                    }

                    @Override
                    public void onToggleFavorite(LocalSong picked) {
                        if (localActions != null) {
                            localActions.onToggleFavorite(picked);
                        }
                    }

                    @Override
                    public void onAddToPlaylist(LocalSong picked) {
                        if (localActions != null) {
                            localActions.onAddToPlaylist(picked);
                        }
                    }

                    @Override
                    public void onEditTag(LocalSong picked) {
                        if (localActions != null) {
                            localActions.onEditTag(picked);
                        }
                    }
                });
    }

    /** 一行远端曲目（多一枚来源标记片、无动作片）。 */
    private View remoteRow(final MergedSong song) {
        return MusicLibraryRemoteRow.build(context(), song, background, night,
                new MusicLibraryRemoteRow.OnPick() {
                    @Override
                    public void onPlay(MergedSong picked) {
                        if (!remote.playRemote(picked) && explain != null) {
                            explain.onCannotPlay(remote.explain(picked));
                        }
                    }
                });
    }

    /** 宿主上下文。 */
    private Context context() {
        return rowHost == null ? null : rowHost.getContext();
    }
}
