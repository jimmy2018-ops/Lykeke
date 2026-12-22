package com.lykeke.launcher.music;

import java.util.List;

public interface LyricWindowListener {

    /**
     * @param lines    以当前行为中心的窗口（含当前行），顺序即显示顺序；无歌词时为空列表，不为 null
     * @param current  当前行在 lines 中的下标；无歌词时 -1
     * @param progress 当前行擦除进度 0~1，越界值由实现方钳到 [0,1]
     * @param hasLyric 是否取到歌词
     */
    void onLyricWindow(List<String> lines, int current, float progress, boolean hasLyric);
}
