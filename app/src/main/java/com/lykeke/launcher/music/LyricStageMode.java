package com.lykeke.launcher.music;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * 但只有这一种形态——用户想要「只显示当前行，把屏幕让出来」时没有开关。
 * 本类给出两种形态，并把「形态 → 窗口半径」这条映射收在一处。
 *
 * <p><b>为什么形态切换不会让歌词跳行 / 丢行</b>：当前行从来不是「游标」，
 * 而是每次 tick 用 {@link LyricTimeline#indexOf} 从播放位置现算出来的
 * （见 {@code DesktopLyricController#emitWindow}）。所以：
 * <ul>
 *   <li>换形态<b>不改任何索引</b>——它只改变「以当前行为中心取几行」；</li>
 *   <li>换形态后当前行仍然由时间轴决定，与切换前一模一样；</li>
 *   <li>两种形态下当前行擦除高亮都走 {@link LyricTimeline#progressOf}，同一个数。</li>
 * </ul>
 * 这是结构上成立的，不是靠「切换时保存 / 恢复索引」那种容易漏的代码。
 *
 * <p><b>为什么紧凑态是「当前行 ± 1」而不是只剩一行</b>：真实车机上用户经常在
 * 「刚要唱下一句」的时候抬头看一眼，只剩一行会让他在换行那一刻完全失去上下文，
 * 表现为「歌词一跳一跳」。±1（共 3 行）既显著收窄了占屏面积，又保留了一句前瞻。
 */
public final class LyricStageMode {

    /** 落盘 key：形态（0 = 展开，1 = 紧凑）。 */
    public static final String KEY_COMPACT = "lyric_stage_compact";

    public static final boolean DEFAULT_COMPACT = false;

    /** 展开态的邻行半径：上 2 行 + 当前行 + 下 2 行。与既有常量同值。 */
    public static final int RADIUS_EXPANDED = 2;

    /** 紧凑态的邻行半径：当前行 ± 1，共 3 行。 */
    public static final int RADIUS_COMPACT = 1;

    private LyricStageMode() {
    }

    /**
     * 该形态的邻行半径。
     *
     * @param compact true 表示紧凑
     * @return {@link #RADIUS_COMPACT} 或 {@link #RADIUS_EXPANDED}
     */
    public static int radiusOf(boolean compact) {
        return compact ? RADIUS_COMPACT : RADIUS_EXPANDED;
    }

    /**
     * 该形态的窗口行数（{@code 2*radius+1}）。
     *
     * @param compact true 表示紧凑
     * @return 3 或 5
     */
    public static int rowsOf(boolean compact) {
        return radiusOf(compact) * 2 + 1;
    }

    /** 形态名，界面与日志共用（不各写一份中文）。 */
    public static String nameOf(boolean compact) {
        return compact ? "紧凑" : "展开";
    }

    /** 切到另一种形态。 */
    public static boolean toggle(boolean compact) {
        return !compact;
    }

    /**
     * 形态的读写契约；抽接口是为了让「切换 / 落盘往返」能在 JVM 单测里验完。
     */
    public interface Store {

        /** 当前是否紧凑态。 */
        boolean isCompact();

        /**
         * 写形态并同步落盘。
         *
         * @param compact 目标形态
         * @return 是否写入成功
         */
        boolean setCompact(boolean compact);
    }

    /**
     * 落盘实现。
     *
     * @param storage 存储出口；null 时读返回默认值、写恒失败
     * @return 永不为 null
     */
    public static Store real(final ISettingsStore storage) {
        return new Store() {
            @Override
            public boolean isCompact() {
                return storage != null
                        && storage.getBoolean(KEY_COMPACT, DEFAULT_COMPACT);
            }

            @Override
            public boolean setCompact(boolean compact) {
                return storage != null && storage.putBoolean(KEY_COMPACT, compact);
            }
        };
    }
}
