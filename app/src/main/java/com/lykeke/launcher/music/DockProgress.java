package com.lykeke.launcher.music;

/**
 *
 * <p><b>为什么单独一个类</b>：「进度条长度」这件事有三个维度（有没有真实值、位置对不对、
 * 时长知不知道），三条都可能独立失效：播放器报 -1、时长没填、位置超过时长。
 * 若把这几个 if 写进 {@code DockMediaInfo.onDraw}，它既不能被 JVM 单测覆盖
 * （老车机没有 Robolectric），又会在下一次改 Dock 配色时被顺手改坏。
 *
 * <p><b>一律不解异常、不读系统服务</b>：只吃两个 long 和一个 boolean，输出一个比例。
 * 拿不到可信数据就返回 {@link #UNKNOWN}，由调用方画静态占位——<b>绝不拿估算值凑</b>，
 *
 * <p><b>为什么是 public</b>：消费方 {@code desktop/DockMediaInfo} 在另一个包。
 * 类本身仍然只有静态纯函数、不持有任何状态，公开它不会引入可被误用的实例。
 */
public final class DockProgress {

    /** 没有可信进度时的哨兵：调用方据此画静态占位条。 */
    public static final float UNKNOWN = -1f;

    /** 位置与时长都可信时的最小分母：不足 1 秒的曲目按 1 秒算，避免除零。 */
    private static final long MIN_DURATION_MS = 1_000L;

    private DockProgress() {
    }

    /**
     * 进度比例。
     *
     * <p>降级面逐条说明：
     * <ul>
     *   <li>{@code gateOpen=false}（API 19 或能力门关闭）→ {@link #UNKNOWN}；</li>
     *   <li>位置为负（{@code PLAYBACK_POSITION_UNKNOWN}）→ {@link #UNKNOWN}；</li>
     *   <li>时长 ≤ 0（播放器没填）→ {@link #UNKNOWN}；</li>
     *   <li>位置超过时长（个别播放器在 seek 后报越界值）→ 收敛到 1.0，不画到格子外面；</li>
     *   <li>结果被钳制在 {@code [0, 1]}，调用方不必再判一次。</li>
     * </ul>
     *
     * @param gateOpen   能力门是否放行（{@code FEATURE_MEDIA_SESSION}）
     * @param positionMs 当前位置毫秒；负数表示播放器没报
     * @param durationMs 总时长毫秒；≤0 表示不知道
     * @return {@code [0, 1]} 的填充比例；不可信时 {@link #UNKNOWN}
     */
    public static float fractionOf(boolean gateOpen, long positionMs, long durationMs) {
        if (!gateOpen || positionMs < 0L || durationMs <= 0L) {
            return UNKNOWN;
        }
        long safeDuration = Math.max(durationMs, MIN_DURATION_MS);
        float fraction = (float) positionMs / (float) safeDuration;
        if (fraction < 0f) {
            return 0f;
        }
        return fraction > 1f ? 1f : fraction;
    }

    /**
     * 进度文本，形如 {@code 1:23}。
     *
     * <p>只用「分:秒」，不写小时：车机上一首歌不会超过一小时，写 {@code 0:01:23} 会被
     * 一格宽度截成两截。位置为负或时长未知时一律返回 {@code --}，
     * 与温度槽的占位同一口径——不知道就写不知道，不写 {@code 0:00}。
     *
     * @param positionMs 当前位置毫秒；负数表示没有
     */
    public static String clockText(long positionMs) {
        if (positionMs < 0L) {
            return "--";
        }
        long totalSeconds = positionMs / 1_000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return minutes + ":" + (seconds < 10L ? "0" + seconds : String.valueOf(seconds));
    }
}
