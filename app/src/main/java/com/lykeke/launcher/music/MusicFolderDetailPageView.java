package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>信息结构</b>：文件夹名 + 路径 + 曲目数 + 曲目列表；
 * 底部动作：播放 / 加入队列 / 收藏。
 *
 * <p><b>副标题写文件夹路径</b>：曲库页那一层只显示文件夹名（父目录最后一段），
 * 详情页多给一层完整路径——两张盘上同名文件夹被并成一组时，
 * 路径是唯一能把它们区分开的东西。
 *
 * <p><b>路径怎么来</b>：组内第一首曲目的父目录。取不到时退回文件夹名。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
public class MusicFolderDetailPageView extends MusicDetailPageView {

    /**
     * @param context   宿主上下文
     * @param controller 播放编排；null 时播放 / 加入队列两个动作不生效
     * @param favorites  收藏的真相；null 时收藏动作不生效
     */
    public MusicFolderDetailPageView(Context context, MusicPageController controller,
                                     FavoriteStore favorites) {
        super(context, controller, favorites);
    }

    /** 副标题：「文件夹路径 · N 首」。 */
    @Override
    protected CharSequence buildSubtitle(LocalGrouping.Group value) {
        if (value == null) {
            return "";
        }
        String path = pathOf(value);
        if (path.isEmpty()) {
            return getContext().getString(R.string.music_detail_count, value.size());
        }
        return getContext().getString(R.string.music_detail_folder_subtitle, path, value.size());
    }

    /** 组内第一首曲目的父目录路径；取不到时返回空串。 */
    private static String pathOf(LocalGrouping.Group value) {
        if (value.songs == null) {
            return "";
        }
        for (LocalSong song : value.songs) {
            if (song == null || song.path == null) {
                continue;
            }
            String parent = parentOf(song.path);
            if (!parent.isEmpty()) {
                return parent;
            }
        }
        return "";
    }

    /**
     * 取路径的父目录。
     *
     * <p><b>为什么自己切而不走 {@code new File(path).getParent()}</b>：
     * 车机上的路径是 {@code /storage/…}（正斜杠），而 {@code java.io.File}
     * 在 Windows 上只认反斜杠——测试机上算出来的会不对。这里按两种分隔符自己切。
     *
     * @param path 曲目路径
     * @return 父目录路径；取不到时返回空串
     */
    static String parentOf(String path) {
        if (path == null) {
            return "";
        }
        String trimmed = path.trim();
        int end = trimmed.length();
        while (end > 0 && isSep(trimmed.charAt(end - 1))) {
            end--;
        }
        if (end == 0) {
            return "";
        }
        int nameStart = end;
        while (nameStart > 0 && !isSep(trimmed.charAt(nameStart - 1))) {
            nameStart--;
        }
        if (nameStart <= 0) {
            return "";
        }
        int dirEnd = nameStart - 1;
        if (dirEnd <= 0) {
            return "";
        }
        int dirStart = dirEnd;
        while (dirStart > 0 && !isSep(trimmed.charAt(dirStart - 1))) {
            dirStart--;
        }
        return trimmed.substring(0, dirEnd).trim();
    }

    /** 是不是路径分隔符（正斜杠与反斜杠都算）。 */
    private static boolean isSep(char c) {
        return c == '/' || c == '\\';
    }

    @Override
    protected int detailKind() {
        return KIND_FOLDER;
    }

    @Override
    protected int emptyTitleRes() {
        return R.string.music_detail_folder_empty_title;
    }

    @Override
    protected int emptyHintRes() {
        return R.string.music_detail_folder_empty_hint;
    }
}
