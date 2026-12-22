package com.lykeke.launcher.music;

/**
 * 进度条的换算与可行性判定（业务领域层，<b>零 android import</b>）。
 *
 * <p><b>为什么单独一个纯函数类</b>：进度条有三处要用同一套换算——
 * 拖动预览（fraction → 毫秒）、方向键步进（毫秒 → 毫秒）、刷新进度（毫秒 → fraction）。
 * 三处各写一遍，只要有一处钳制漏了，就会出现「拖到最右再松手 seek 到负一秒」这种
 * 只在真车上偶发的怪事。所以全部收在这里，View 不许自己乘除。
 *
 * <p><b>「能不能拖」的唯一判据是 {@link #canSeek(long)}</b>：时长必须 &gt; 0。
 * 拿不到时长（API 19 外部源、播放器没报时长、控制器还没有）时，进度条整个隐藏，
 * 绝不「估一个时长」或「拖了再回弹装作成功」——那是假数据。
 */
public final class SeekMath {

    /**
     * 方向键一次跳多少毫秒。
     *
     * <p>5000 是车机上「按一下能听出变化、连按十几下也不至于跑完整首」的档位。
     */
    public static final int STEP_MS = 5000;

    /** 方向键语义：后退。 */
    public static final int DIRECTION_BACK = -1;
    /** 方向键语义：前进。 */
    public static final int DIRECTION_FORWARD = 1;

    private SeekMath() {
    }

    /**
     * 进度比例 → 毫秒，钳制到 {@code [0, durationMs]}。
     *
     * @param fraction   0..1 的比例；越界会被钳制，NaN 按 0 处理
     * @param durationMs 总时长；≤0 时返回 0（没有真实时长就不该算出位置）
     * @return 目标位置毫秒
     */
    public static int msFromFraction(float fraction, int durationMs) {
        if (durationMs <= 0) {
            return 0;
        }
        if (Float.isNaN(fraction)) {
            return 0;
        }
        float clamped = fraction <= 0f ? 0f : (fraction >= 1f ? 1f : fraction);
        return Math.round(clamped * durationMs);
    }

    /**
     * 毫秒 → 进度比例，钳制到 {@code [0, 1]}。
     *
     * @param positionMs 当前位置；负数按 0
     * @param durationMs 总时长；≤0 时返回 0
     * @return 0..1 的比例
     */
    public static float fractionFromMs(int positionMs, int durationMs) {
        if (durationMs <= 0 || positionMs <= 0) {
            return 0f;
        }
        if (positionMs >= durationMs) {
            return 1f;
        }
        return (float) positionMs / (float) durationMs;
    }

    /**
     * 方向键步进：{@code ms ± STEP_MS}，钳制到 {@code [0, durationMs]}。
     *
     * @param ms        当前毫秒
     * @param direction {@link #DIRECTION_FORWARD} 前进、{@link #DIRECTION_BACK} 后退；
     *                  其它值原样返回钳制后的 ms（不猜方向）
     * @param durationMs 总时长；≤0 时返回 0
     * @return 目标毫秒
     */
    public static int stepMs(int ms, int direction, int durationMs) {
        if (durationMs <= 0) {
            return 0;
        }
        int base = clamp(ms, durationMs);
        if (direction == DIRECTION_FORWARD) {
            // long 加法：极长音频（接近 Integer.MAX_VALUE）上 int 加法会溢出成负数
            return (int) Math.min((long) base + STEP_MS, durationMs);
        }
        if (direction == DIRECTION_BACK) {
            return clamp(base - STEP_MS, durationMs);
        }
        return base;
    }

    /**
     * 有没有真实时长可供拖动。
     *
     * <p>这是全工程唯一的「能不能拖」判据：时长 ≤0 一律不可拖，界面隐藏进度条。
     *
     * @param durationMs 播放器报来的总时长
     * @return true 表示可以显示可拖进度条
     */
    public static boolean canSeek(long durationMs) {
        return durationMs > 0L;
    }

    /** 钳制到 {@code [0, durationMs]}。 */
    private static int clamp(int ms, int durationMs) {
        if (ms <= 0) {
            return 0;
        }
        return ms >= durationMs ? durationMs : ms;
    }
}
