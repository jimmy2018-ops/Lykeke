package com.lykeke.launcher.music;

/**
 * 曲目下标的环形步进与钳制（业务领域层纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么从 {@code MusicPageController} 里搬出来</b>：这两条规则同时服务
 * 「本地曲库」与「云盘目录」两条完全不同的列表（{@link CloudTracks#step} 也要用它），
 * 挂在控制器上会让云盘那个类为了一个算术反过来依赖播放编排。搬成静态工具后，
 * 两边都只依赖一个纯函数，且都能在 JVM 上直接测。
 */
public final class SongIndex {

    private SongIndex() {
    }

    /**
     * 环形前进/后退。
     *
     * @param count   列表长度
     * @param current 当前位置（{@code -1} 表示"还没播过"，按 0 处理）
     * @param step    {@code +1} 下一个 / {@code -1} 上一个
     * @return 目标下标，恒在 {@code [0, count)}；{@code count <= 0} 返回 {@code -1}
     */
    public static int wrap(int count, int current, int step) {
        if (count <= 0) {
            return -1;
        }
        int moved = (current < 0 ? 0 : current) + step;
        int wrapped = moved % count;
        return wrapped < 0 ? wrapped + count : wrapped;
    }

    /**
     * 把下标钳到 {@code [0, count)}。
     *
     * @param target 目标下标
     * @param count  列表长度
     * @return 钳后的下标；{@code count <= 0} 返回 {@code -1}
     */
    public static int clamp(int target, int count) {
        if (count <= 0) {
            return -1;
        }
        if (target < 0) {
            return 0;
        }
        return target >= count ? count - 1 : target;
    }
}
