package com.lykeke.launcher.music;

/**
 * 音乐波形的数据生成（domain 层，纯函数，零 android import）。
 *
 * <p><b>为什么是「伪波形」而不是真频谱</b>：真频谱只有
 * {@code android.media.audiofx.Visualizer} 一条路，而它需要 {@code RECORD_AUDIO}
 * 权限——那属于 {@code AndroidManifest.xml} 红线（加一条权限就破坏零 diff）。
 * 换来的只是一段「跟着歌起伏的柱子」，代价却是界面权限表多一项录音授权，
 * 车机上还会与通话 / 语音助手抢音频会话。所以本工程走<b>无权限的伪波形</b>：
 * 用播放进度 + 播放态驱动一组按固定频谱包络起伏的柱子，视觉上像波形，
 * 但不对音频做任何采样。
 *
 * <p><b>为什么不是随机数</b>：随机数每帧都在跳，看起来像噪点而不是音乐。
 * 这里用「三个不同周期的正弦叠加」当包络：低频一条慢波、中频一条中波、
 * 高频一条快波，叠出来的起伏有节奏感又不会真的重复——而且<b>可完全复现</b>，
 * 同一个进度一定得到同一组柱子，单测才能压住。
 *
 * <p><b>成本</b>：一次生成只算 {@link #BAR_COUNT} 个浮点，没有对象分配
 * （数组由调用方传入复用），老车机上按 60ms 刷新也不算负担。
 *
 * <p><b>可替换</b>：将来真拿到录音权限，只要再写一个同签名的生成器、
 * 把 {@link MusicWaveView} 的数据源换掉即可；本类的接口形状就是为这件事留的缝——
 * 它不返回 Path、不返回颜色、不碰 Canvas，只给「每根柱子多高」。
 */
public final class WaveformData {

    /** 柱子数量：24 根在 1080 宽的车机屏上每根约 6dp 宽，看得出形状又不糊成一片。 */
    public static final int BAR_COUNT = 24;

    /**
     * 柱子最低高度系数：留 8% 的底，暂停时看起来仍是一条「静音的波形」，
     * 而不是一排放不下的空白。
     */
    private static final float MIN_LEVEL = 0.08f;

    /** 归一化振幅：三条正弦叠起来的理论上限是 1.0，用它把值压回 0~1。 */
    private static final float AMPLITUDE = 1f;

    /** 低频周期（秒）：主拍，整条波形 3.2 秒走完一个起伏。 */
    private static final double SLOW_PERIOD_S = 3.2;

    /** 中频周期（秒）：与主拍错开，避免整排柱子一起涨落。 */
    private static final double MID_PERIOD_S = 0.9;

    /** 高频周期（秒）：细碎抖动，让波形看着「活」。 */
    private static final double FAST_PERIOD_S = 0.23;

    /** 三条波的权重，合计 1.0。 */
    private static final double SLOW_WEIGHT = 0.5;
    private static final double MID_WEIGHT = 0.32;
    private static final double FAST_WEIGHT = 0.18;

    /** 第 i 根柱子的相位偏移：让每根柱子错开，形成从左到右扫过去的波形。 */
    private static final double PHASE_STEP = 0.42;

    /** 暂停时的收敛步长：每次推进把离目标值的距离缩小这个比例。 */
    private static final float DECAY_RATE = 0.55f;

    private WaveformData() {
    }

    /**
     * 按播放位置生成一组柱子高度。
     *
     * <p>纯函数：同一个 {@code positionMs} 一定得到同一组数，单测可直接压。
     *
     * @param positionMs 播放位置（毫秒）；负数按 0 处理
     * @param out        输出数组，长度不足 {@link #BAR_COUNT} 时只填得下的部分
     * @return 实际填充的柱子数
     */
    public static int generate(long positionMs, float[] out) {
        if (out == null || out.length == 0) {
            return 0;
        }
        int count = Math.min(out.length, BAR_COUNT);
        double seconds = Math.max(0L, positionMs) / 1000d;
        for (int i = 0; i < count; i++) {
            out[i] = levelAt(i, seconds);
        }
        return count;
    }

    /**
     * 单根柱子的高度系数。
     *
     * @param index   柱子下标（0 起）
     * @param seconds 播放位置（秒）
     * @return {@code [MIN_LEVEL, 1]}
     */
    public static float levelAt(int index, double seconds) {
        double phase = index * PHASE_STEP;
        double wave = SLOW_WEIGHT * Math.sin(twoPi(seconds) / SLOW_PERIOD_S + phase)
                + MID_WEIGHT * Math.sin(twoPi(seconds) / MID_PERIOD_S + phase * 1.7d)
                + FAST_WEIGHT * Math.sin(twoPi(seconds) / FAST_PERIOD_S + phase * 2.3d);
        // wave ∈ [-1, 1] → 0~1 之后压振幅，再抬到最低档以上
        float level = (float) ((wave + 1d) / 2d) * AMPLITUDE;
        return clamp01(level) * (1f - MIN_LEVEL) + MIN_LEVEL;
    }

    /**
     * 暂停时把数组往「静止波形」收敛一步。
     *
     * <p><b>为什么不是直接清零</b>：一刀切到 0 看起来像波形被掐断了；按比例收敛
     * 视觉上是「慢慢静下来」，也正是暂停该有的观感。收敛目标保留
     * {@link #MIN_LEVEL} 的静止底线，所以停下来之后仍是一条矮波形，不是空白。
     *
     * @param levels 当前柱子高度（原地修改）
     * @param steps  推进步数；{@code <= 0} 时不动
     */
    public static void decay(float[] levels, int steps) {
        if (levels == null || steps <= 0) {
            return;
        }
        for (int i = 0; i < levels.length; i++) {
            float value = levels[i];
            for (int s = 0; s < steps; s++) {
                value = MIN_LEVEL + (value - MIN_LEVEL) * (1f - DECAY_RATE);
            }
            levels[i] = clamp01(value);
        }
    }

    /** 静止波形：全部柱子停在最低档（暂停收敛到底的样子）。 */
    public static void rest(float[] levels) {
        if (levels == null) {
            return;
        }
        for (int i = 0; i < levels.length; i++) {
            levels[i] = MIN_LEVEL;
        }
    }

    /**
     * 静止时单根柱子的高度（暂停收敛的目标值）。
     *
     * @return {@code MIN_LEVEL}
     */
    public static float restLevel() {
        return MIN_LEVEL;
    }

    private static double twoPi(double value) {
        return value * 2d * Math.PI;
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }
}
