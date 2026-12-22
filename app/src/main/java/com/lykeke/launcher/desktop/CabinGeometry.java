package com.lykeke.launcher.desktop;

/**
 *
 * <p><b>它回答什么</b>：给定一块画布尺寸，车厢轮廓与四个座位的位置在哪；
 * 每个座位的出风口在哪、座位中心在哪。这些是<b>纯几何</b>，与 Canvas、颜色、
 * 动画无关，所以能在 JVM 单测里逐点钉死——车厢视图只负责把这里的数字画出来。
 *
 * <p><b>为什么坐标用「比例」而不是像素</b>：目标车机有 1024×600 / 1080×600 / 1280×720
 * 三档横屏。写死像素就得为每档各调一遍，三档各写一份必然漂。这里所有坐标都在
 * 0~1 的归一化空间里算，再由 {@link #xAt} / {@link #yAt} 折算到当前画布。
 *
 * <p><b>侧视剖面，车头朝左</b>：与常见车控 App 的车厢视图同一朝向（驾驶员在左前台）。
 * 座位顺序按「离车头远近」排：主驾（左前）→ 副驾（右前）→ 左后 → 右后。
 *
 * <p>零 Android import。
 */
public final class CabinGeometry {

    /** 座位编号：主驾。 */
    public static final int SEAT_DRIVER = 0;
    /** 座位编号：副驾。 */
    public static final int SEAT_PASSENGER = 1;
    /** 座位编号：左后。 */
    public static final int SEAT_REAR_LEFT = 2;
    /** 座位编号：右后。 */
    public static final int SEAT_REAR_RIGHT = 3;

    /** 座位总数。 */
    public static final int SEAT_COUNT = 4;

    /**
     * 四个座位的归一化中心 x（0 车头 → 1 车尾）。
     *
     * <p>前排在剖面里只看得见一个「近侧」座位，但车内实际是两排各两个，
     * 因此前排两个座位在侧视里用<b>略微错开的 x</b>表示（近侧在前、远侧稍后），
     * 后排同理——这样四个座位在剖面里都点得到、也都看得到粒子流。
     */
    private static final float[] SEAT_X = {0.30f, 0.40f, 0.62f, 0.72f};

    /** 座位中心的归一化 y（0 车顶 → 1 车底）。 */
    private static final float SEAT_Y = 0.66f;

    /**
     * 出风口归一化位置：{x, y}。
     *
     * <p>中控台出风口给前排、B 柱出风口给后排；四个出风口各自服务一个座位，
     * 于是「哪个座位开空调」这件事在画面上是四条独立的流，不是一条全局的流。
     */
    private static final float[][] VENT_XY = {
            {0.16f, 0.50f},   // 主驾：中控台偏左
            {0.22f, 0.46f},   // 副驾：中控台偏右（侧视里略高，近侧/远侧错位）
            {0.56f, 0.42f},   // 左后：B 柱
            {0.68f, 0.42f},   // 右后：B 柱
    };

    /** 座位靠背的归一化半宽（画座垫与靠背用）。 */
    private static final float SEAT_HALF_W = 0.045f;

    private CabinGeometry() {
    }

    /**
     * 该座位的归一化中心 x。
     *
     * @param seat 座位编号，越界钳到合法范围
     */
    public static float seatX(int seat) {
        return SEAT_X[clampSeat(seat)];
    }

    /** 该座位的归一化中心 y。 */
    public static float seatY(int seat) {
        clampSeat(seat);
        return SEAT_Y;
    }

    /**
     * 该座位对应出风口的归一化 x。
     *
     * @param seat 座位编号，越界钳到合法范围
     */
    public static float ventX(int seat) {
        return VENT_XY[clampSeat(seat)][0];
    }

    /** 该座位对应出风口的归一化 y。 */
    public static float ventY(int seat) {
        return VENT_XY[clampSeat(seat)][1];
    }

    /** 座位靠背的归一化半宽（画座垫用）。 */
    public static float seatHalfWidth() {
        return SEAT_HALF_W;
    }

    /** 座位编号钳制：[0, SEAT_COUNT-1]。 */
    public static int clampSeat(int seat) {
        if (seat < 0) {
            return 0;
        }
        return seat >= SEAT_COUNT ? SEAT_COUNT - 1 : seat;
    }
    /** 归一化 x → 画布像素。 */
    public static float xAt(float fraction, int width) {
        return fraction * width;
    }

    /** 归一化 y → 画布像素。 */
    public static float yAt(float fraction, int height) {
        return fraction * height;
    }
}
