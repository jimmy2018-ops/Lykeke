package com.lykeke.launcher.desktop;

/**
 *
 * <p><b>它算什么</b>：给定「哪个座位开空调 / 风量多大 / 现在过了多久」，
 * 算出每个活跃座位那串粒子的位置。座位状态 → 粒子位置序列，
 * 这是本功能唯一需要被证明对的部分，所以它<b>不含一行 Canvas 代码</b>，
 * 可以在 JVM 单测里逐点断言。
 *
 * <p><b>三条与车机相关的约束，都落在这一层</b>：
 * <ol>
 *   <li><b>≤20fps</b>：见 {@link #FRAME_INTERVAL_MS}（50ms）。与桌宠同一口径
 *       （{@code pet/PetSurface}），车机 CPU 弱，不为一条风流动画跑 60fps；</li>
 *   <li><b>静止零重绘</b>：{@link #isFlowing()} 为 false 时（没有座位开空调）
 *       视图<b>一帧都不排</b>，连定时器都不起；</li>
 *   <li><b>风量决定强度</b>：风量越大，粒子越快、越密、越亮（见 {@link #speedScale} /
 *       {@link #particleCount} / {@link #alphaScale}）。</li>
 * </ol>
 *
 * <p><b>为什么粒子用「相位」而不是「速度 + 位置」</b>：每帧给每颗粒子做一次积分，
 * 帧间隔抖动会累积成漂移，长时间运行后同一档风量会越流越快或越流越慢。
 * 这里只维护一个全局相位 {@code phase}（0~1 循环），每颗粒子的位置由
 * {@code (phase + 粒子固有偏移) % 1} 直接算出——<b>无累积误差</b>，
 * 且「暂停再继续」时相位还在原处，画面上不会跳。
 *
 * <p>零 Android import。
 */
public final class CabinFlow {

    /**
     * 帧间隔（毫秒）：1000 / 20 = 50，即 20fps 上限。
     *
     * <p>值与 {@code pet/PetSurface#FRAME_INTERVAL_MS} 相同，但两个类各自持有——
     * 它们属于两个独立功能，将来某一方调整节奏不该牵动另一方。
     */
    public static final int FRAME_INTERVAL_MS = 50;

    /** 每档风量对应的粒子数量（下标 = 风量档 0~7；0 档不流）。 */
    private static final int[] PARTICLES_BY_FAN = {0, 3, 4, 5, 6, 7, 8, 9};

    /** 每档风量的速度倍率（下标 = 风量档 0~7）。 */
    private static final float[] SPEED_BY_FAN = {0f, 0.35f, 0.5f, 0.62f, 0.75f, 0.86f, 1f, 1.15f};

    /** 基准流速：风量 6 档时相位每秒推进多少（1.0 = 每秒走完一整条流径）。 */
    private static final float BASE_PHASE_PER_SECOND = 0.55f;

    private final boolean[] activeSeats = new boolean[CabinGeometry.SEAT_COUNT];

    /** 单座位风量档 0~7；0 视为该座位没开空调。 */
    private final int[] fanLevels = new int[CabinGeometry.SEAT_COUNT];

    /** 全局相位 0~1，循环。 */
    private float phase;

    /** 上一帧时刻；{@code Long.MIN_VALUE} 表示还没推进过。 */
    private long lastFrameMs = Long.MIN_VALUE;

    /**
     * 算某个座位此刻的粒子位置，写进调用方给的数组（每帧不 new 对象）。
     *
     * <p>位置以 <b>0~1 的流径进度</b>表示：0 在出风口、1 在座位中心。
     * 视图只需按 {@link CabinGeometry#ventX}/{@link CabinGeometry#ventY} 与座位中心做线性插值，
     * 不必知道粒子怎么算出来的。
     *
     * <p><b>越界座位返回 0 而不是钳到边缘</b>：钳制会让「传错座位号」静默画到主驾身上，
     * 那种错最难发现；返回 0（没有粒子）当场就能看出不对。
     *
     * @param seat 座位编号，越界时返回 0
     * @param out  输出数组，长度即本次最多写入的粒子个数
     * @return 实际写入的粒子个数；该座位没开空调或座位号越界时为 0
     */
    public int positionsOf(int seat, float[] out) {
        if (out == null || out.length == 0 || seat < 0 || seat >= CabinGeometry.SEAT_COUNT) {
            return 0;
        }
        int count = particleCount(activeSeats[seat], fanLevels[seat]);
        int written = Math.min(count, out.length);
        for (int i = 0; i < written; i++) {
            out[i] = progressOf(i, count);
        }
        return written;
    }

    /**
     * 第 i 颗粒子此刻的流径进度。
     *
     * <p>粒子在流径上等间距铺开，整体随 {@link #phase} 前移：这样同一座位上的粒子
     * 永远保持均匀间距（像一串被风推着走的光点），不会出现「挤成一根线」或「突然空一段」。
     *
     * @param particleIndex 第几颗，从 0 起
     * @param count         该座位此刻的粒子总数
     * @return 0~1 的进度
     */
    public float progressOf(int particleIndex, int count) {
        if (count <= 0) {
            return 0f;
        }
        float spacing = 1f / count;
        float raw = phase + particleIndex * spacing;
        return raw - (float) Math.floor(raw);        // 循环到 0~1，负数也能正确归一
    }

    /**
     * 推进一帧相位。
     *
     * @param nowMs 当前单调时刻（{@code SystemClock.uptimeMillis()}）
     * @return true 表示这一帧应该重绘；false 表示调用方什么都不做（不画、不排帧）
     */
    public boolean advance(long nowMs) {
        if (!isFlowing()) {
            lastFrameMs = nowMs;      // 静止时也记时，重新流动时不必补算空转那段
            return false;
        }
        if (lastFrameMs == Long.MIN_VALUE) {
            lastFrameMs = nowMs;
            return true;             // 第一帧立刻画，不白等一个间隔
        }
        long delta = nowMs - lastFrameMs;
        if (delta < FRAME_INTERVAL_MS) {
            return false;            // 20fps 上限：这一帧不放行
        }
        lastFrameMs = nowMs;
        phase += speedScale(maxFan()) * BASE_PHASE_PER_SECOND * (delta / 1000f);
        phase -= (float) Math.floor(phase);
        return true;
    }

    /**
     * 现在有没有风在流。
     *
     * <p>判据是「至少一个座位既开了空调、风量又大于 0」。两者缺一都不流：
     * 座位开关关掉是「这个位置不吹」，风量 0 是「风机不转」。
     *
     * @return true 表示视图需要排帧
     */
    public boolean isFlowing() {
        for (int i = 0; i < CabinGeometry.SEAT_COUNT; i++) {
            if (activeSeats[i] && fanLevels[i] > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * 设置某座位是否开空调。
     *
     * @param seat  座位编号，越界忽略
     * @param active 是否在吹
     */
    public void setSeatActive(int seat, boolean active) {
        if (seat < 0 || seat >= CabinGeometry.SEAT_COUNT) {
            return;
        }
        activeSeats[seat] = active;
    }

    /** 该座位是否在吹风。 */
    public boolean isSeatActive(int seat) {
        return seat >= 0 && seat < CabinGeometry.SEAT_COUNT && activeSeats[seat];
    }

    /**
     * 设置某座位的风量档。
     *
     * @param seat 座位编号，越界忽略
     * @param fan  风量 0~7，越界钳制
     */
    public void setSeatFan(int seat, int fan) {
        if (seat < 0 || seat >= CabinGeometry.SEAT_COUNT) {
            return;
        }
        fanLevels[seat] = fan < 0 ? 0 : (fan > 7 ? 7 : fan);
    }

    /** 该座位的风量档（0~7）。 */
    public int fanOf(int seat) {
        return seat >= 0 && seat < CabinGeometry.SEAT_COUNT ? fanLevels[seat] : 0;
    }

    /** 当前相位 0~1（供视图做光带偏移与单测断言）。 */
    public float phase() {
        return phase;
    }

    /**
     * 该座位此刻的粒子个数。
     *
     * @param active 座位是否在吹
     * @param fan    风量档
     * @return 粒子个数；不吹时为 0
     */
    public static int particleCount(boolean active, int fan) {
        if (!active || fan <= 0) {
            return 0;
        }
        int level = fan > 7 ? 7 : fan;
        return PARTICLES_BY_FAN[level];
    }

    /**
     * 该风量档的速度倍率（相对基准流速）。
     *
     * @param fan 风量档，越界钳制
     * @return 0~1.15 的倍率；0 档为 0（不流）
     */
    public static float speedScale(int fan) {
        if (fan <= 0) {
            return 0f;
        }
        return SPEED_BY_FAN[fan > 7 ? 7 : fan];
    }

    /**
     * 该风量档的粒子不透明度倍率（风大时更显眼）。
     *
     * @param fan 风量档，越界钳制
     * @return 0.35~1.0 的倍率
     */
    public static float alphaScale(int fan) {
        if (fan <= 0) {
            return 0f;
        }
        int level = fan > 7 ? 7 : fan;
        return 0.35f + 0.65f * (level / 7f);
    }

    /** 当前所有活跃座位里的最大风量（流速按它算，画面上多条流才同步）。 */
    private int maxFan() {
        int max = 0;
        for (int i = 0; i < CabinGeometry.SEAT_COUNT; i++) {
            if (activeSeats[i] && fanLevels[i] > max) {
                max = fanLevels[i];
            }
        }
        return max;
    }
}
