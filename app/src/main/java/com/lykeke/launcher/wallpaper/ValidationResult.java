package com.lykeke.launcher.wallpaper;

/**
 * 视频分辨率判定结果（纯 Java 值对象，零 android 依赖，JVM 可单测）。
 *
 * <p>门槛只有一条，写在 {@link #of(int, int)} 里一处：长边超过
 * {@link #MAX_LONG_EDGE} 或短边超过 {@link #MAX_SHORT_EDGE} 判超限，
 * 恰好等于门槛按放行处理（1080p 不拦）。
 *
 * <p>长边管横向 2K/4K，短边管竖屏视频：车机屏是横屏，竖屏片子会被 centerCrop
 * 横向放大，解码代价比同尺寸横屏更高，所以两个方向都要卡。
 */
public final class ValidationResult {

    /** 在门槛内，可以放心播。 */
    public static final int LEVEL_OK = 0;
    /** 超出门槛，播起来可能卡顿发热，提示用户自行决定。 */
    public static final int LEVEL_OVERSIZE = 1;
    /** 读不到宽高（损坏文件 / 编码不支持 / 没权限），静默放行。 */
    public static final int LEVEL_UNKNOWN = 2;

    /** 长边上限：2K / 4K 从这里拦。 */
    public static final int MAX_LONG_EDGE = 1920;
    /** 短边上限：竖屏 1080×1920 从这里拦。 */
    public static final int MAX_SHORT_EDGE = 1080;

    private final int level;
    private final int width;
    private final int height;

    private ValidationResult(int level, int width, int height) {
        this.level = level;
        this.width = width;
        this.height = height;
    }

    /**
     * 按宽高判定，门槛规则的唯一实现。
     *
     * @param width  视频宽，读不到传 0 或负数
     * @param height 视频高，读不到传 0 或负数
     * @return 判定结果；任一维度非正数时返回 {@link #unknown()}
     */
    public static ValidationResult of(int width, int height) {
        if (width <= 0 || height <= 0) {
            return unknown();
        }
        int longEdge = Math.max(width, height);
        int shortEdge = Math.min(width, height);
        int level = longEdge > MAX_LONG_EDGE || shortEdge > MAX_SHORT_EDGE
                ? LEVEL_OVERSIZE : LEVEL_OK;
        return new ValidationResult(level, width, height);
    }

    /** 读不到元数据：宽高记 0，调用方据此静默放行。 */
    public static ValidationResult unknown() {
        return new ValidationResult(LEVEL_UNKNOWN, 0, 0);
    }

    /** 判定档位：{@link #LEVEL_OK} / {@link #LEVEL_OVERSIZE} / {@link #LEVEL_UNKNOWN}。 */
    public int level() {
        return level;
    }

    /** 视频宽，未知时为 0。 */
    public int width() {
        return width;
    }

    /** 视频高，未知时为 0。 */
    public int height() {
        return height;
    }

    /** 是否需要弹提示：只有超限才打扰用户，未知一律放行。 */
    public boolean shouldWarn() {
        return level == LEVEL_OVERSIZE;
    }
}
