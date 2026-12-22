package com.lykeke.launcher.music;

import java.util.List;

/**
 * 永远取不到词的占位在线源（domain 层）。
 *
 * <p>生产路径用 {@link OnlineLyricProvider}；本类保留给单测固定「车上没有在线源」
 * 这条路径：断网的车机不崩、不重试、不产生任何外联。
 */
public final class NoOnlineProvider implements ILyricProvider {

    /** 源名，日志与界面标注用。 */
    public static final String NAME = "no-online";

    @Override
    public List<LyricLine> fetch(String title, String artist, int durationSec) {
        return null;
    }

    @Override
    public String name() {
        return NAME;
    }
}
