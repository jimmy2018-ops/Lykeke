package com.lykeke.launcher.wallpaper;

/**
 * 视频壁纸清单内的循环取下标（纯 Java，零 Android 依赖）。
 *
 * <p>手势切视频只需要知道「下一条 / 上一条是谁」，别的都不该知道：清单怎么来的、
 * 换了之后怎么落盘，分别归 {@link VideoLibrary} 与 {@link IWallpaperController}。
 * 把取下标这一段单独拿出来，是为了能在 JVM 上把回绕与「当前视频不在清单里」两种
 * 边界直接测掉——这类下标算术一旦越界，真机上表现是黑屏，很难一次性复现。</p>
 *
 * <p><b>为什么 current 允许为负</b>：清单是异步查出来的，用户在查询回来之前又删了文件、
 * 或者落盘路径指向一张已被移除的存储卡，都会让「当前视频」在清单里找不到。
 * 这种情况按方向取两端（下一个 → 第 0 条，上一个 → 最后一条），比原地不动更像用户预期。</p>
 */
public final class VideoRotation {

    private VideoRotation() {
    }

    /**
     * 清单内循环取下一个下标。
     *
     * @param count   清单条数
     * @param current 当前条下标；负数表示当前视频不在清单里
     * @param step    增量：正数向后、负数向前
     * @return 目标下标；{@code count <= 0} 时返回 -1（无视频，调用方不动作）
     */
    public static int nextIndex(int count, int current, int step) {
        if (count <= 0) {
            return -1;
        }
        if (current < 0) {
            return step > 0 ? 0 : count - 1;
        }
        int raw = (current + step) % count;
        return (raw + count) % count;
    }
}
