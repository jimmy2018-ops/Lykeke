package com.lykeke.launcher.motion;

/**
 *
 * <p><b>为什么单独一个类</b>：转速这件事的本质是「时间 → 角度」的一次乘法，
 * 但它有三条容易写错的分支——暂停不转、减少动画时静止、长时间不动后角度不能溢出成
 * 负数或 {@code NaN}。这三条放进 {@code MusicCardView} 里就和布局代码混在一起，
 * 只能用设备人工看；抽成纯函数之后在 JVM 上就能把边界钉死。
 *
 * <p><b>口径取自黑胶本体，不取自进度条</b>：33⅓ 转/分是唱片工业标准，
 * 一圈 360°，即<b>每秒 200°</b>。这是唯一能让用户认出「这是唱片在转」的速度——
 * 比它慢看着像卡住，比它快像风扇。
 *
 * <p><b>为什么不跟播放进度</b>：外部音乐应用的通知里根本没有可靠的毫秒进度
 * （{@code NowPlaying} 只有是否在播），本工程自播那一路虽然有进度，但唱片转速与
 * 进度本来就不是一回事——真实唱机上唱片匀速转，不会因为曲子快进就加速。
 * 因此按固定角速度推进，只有「在播 / 暂停」两档。
 *
 * <p><b>角度为什么用 {@code long} 累计</b>：{@code float} 转几个小时后有效位数会被
 * 大数吃掉，表现为「转过 100 圈之后速度开始抖」；{@code long} 毫秒 × 0.2 度再取模，
 * 单调性与精度都不丢。
 *
 * <p>零 Android 依赖，可在 JVM 单测里直接调。
 */
public final class VinylSpin {

    /** 一圈的角度。 */
    public static final float DEGREES_PER_TURN = 360f;

    /**
     * 33⅓ 转/分 = 200°/秒。
     *
     * <p>写成「每秒度数」而不是「每毫秒度数」：前者是黑胶领域的通用说法，
     * 后者要写成 {@code 0.2f} 这种看不出出处的数。
     */
    public static final float DEGREES_PER_SECOND = 200f;

    /** 一毫秒推进多少度。 */
    private static final float DEGREES_PER_MS = DEGREES_PER_SECOND / 1000f;

    private VinylSpin() {
    }

    /**
     * 从起点开始累计了 {@code elapsedMs} 毫秒后的角度（已归一化到 0~360）。
     *
     * <p>负的经过时间按 0 处理：时钟回拨（系统校时、时区切换）在车机上并不罕见，
     * 放任负数会让唱片倒着转，那是明显的 bug 而不是特性。
     *
     * @param elapsedMs 已经过毫秒
     * @return 归一化角度，恒在 {@code [0, 360)}；入参非正时为 0
     */
    public static float angleAt(long elapsedMs) {
        if (elapsedMs <= 0L) {
            return 0f;
        }
        float raw = elapsedMs * DEGREES_PER_MS;
        return normalize(raw);
    }

    /**
     * 推进一帧：在上一角度基础上加上这一帧经过时间对应的角度。
     *
     * <p>与 {@link #angleAt(long)} 分开是有原因的——本方法用<b>增量</b>推进，
     * 帧间隔抖动不会累积成漂移；而 {@code angleAt} 用<b>绝对时间</b>，
     * 视图重建（切模式、进设计器）后接回来仍然是同一角度。
     * 桌面卡片用增量（每帧只算一次减法），重建时用绝对时间校准。
     *
     * @param angle      当前角度，任意值（内部会归一化）
     * @param deltaMs    这一帧经过的毫秒；非正时原样返回归一化后的当前角度
     * @param animatable 是否允许转动；false 时角度不推进（减少动画 / 已暂停）
     * @return 推进后的归一化角度
     */
    public static float advance(float angle, long deltaMs, boolean animatable) {
        float base = normalize(angle);
        if (!animatable || deltaMs <= 0L) {
            return base;
        }
        return normalize(base + deltaMs * DEGREES_PER_MS);
    }

    /**
     * 是否该让唱片转：在播、且系统没关动画。
     *
     * <p><b>必须两个条件都成立</b>：{@code reduce motion} 下即便在播也要静止——
     * 用户在系统里关掉动画就是不想看动效，转盘是动效，不是「当前播放态」的必需表达
     * （播放态另有播放键图标与歌词进度在说）。
     *
     * @param playing    当前是否在播放
     * @param canAnimate {@link MotionGate#canAnimate()} 的结果
     * @return true 表示该转
     */
    public static boolean shouldSpin(boolean playing, boolean canAnimate) {
        return playing && canAnimate;
    }

    /**
     * 把任意角度归一化到 {@code [0, 360)}。
     *
     * <p>不用 {@code %} 直接取：{@code float} 的 {@code %} 对负数返回负值，
     * 而 {@code drawArc} / {@code rotate} 拿到负角度不会报错、只会画到看不出问题的位置，
     * 属于最难发现的一类错误，所以显式加一圈再取。
     *
     * @param angle 任意角度
     * @return 归一化角度；{@code NaN} / 无穷大返回 0
     */
    public static float normalize(float angle) {
        if (Float.isNaN(angle) || Float.isInfinite(angle)) {
            return 0f;
        }
        float wrapped = angle % DEGREES_PER_TURN;
        return wrapped < 0f ? wrapped + DEGREES_PER_TURN : wrapped;
    }
}
