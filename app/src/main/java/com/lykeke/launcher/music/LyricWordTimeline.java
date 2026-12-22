package com.lykeke.launcher.music;

import java.util.List;

/**
 * 逐字时间表的「亮到哪儿了」计算（纯 JVM，不碰 Android API）。
 *
 * <p><b>为什么单独成类</b>：这段是「逐字高亮」的核心判据，
 * 必须能在 JVM 上直接单测；而 {@link LyricWipeTextView} 是 View，
 * 纯 JVM 里造不出来。判据留在这里，View 只负责把它画出来。
 *
 * <p><b>口径</b>：{@link LyricWord#startMs} 是绝对毫秒（与
 * {@link LyricLine#timeMs} 同一时间轴），所以这里直接拿播放位置比。
 *
 * <p><b>分层</b>：纯数据运算，不碰任何 Android API。
 */
final class LyricWordTimeline {

    private LyricWordTimeline() {
    }

    /**
     * 已经<b>整字</b>亮到的字数（唱到一半的字不算亮）。
     *
     * <p><b>为什么按整字算</b>：半个字没法上色——真要「半个字亮一半暗」
     * 就得把一个字符拆成两段绘制，那不是字形了（会看出接缝）。
     * 所以口径是：<b>一个字在它的起始时刻一到就整字变亮</b>，
     * 唱到一半也仍然是「亮着但还没唱完」的那一个字。
     *
     * @param words      字级时间表（绝对毫秒）；null / 空表返回 0
     * @param positionMs 当前播放位置（绝对毫秒）
     * @return 已亮的字数（从第一个字的起点算起）
     */
    static int litCharCount(List<LyricWord> words, long positionMs) {
        if (words == null || words.isEmpty()) {
            return 0;
        }
        int lit = 0;
        for (LyricWord word : words) {
            if (word == null) {
                continue;
            }
            if (positionMs < word.startMs) {
                break;
            }
            lit = word.charEnd();
        }
        return lit;
    }
}
