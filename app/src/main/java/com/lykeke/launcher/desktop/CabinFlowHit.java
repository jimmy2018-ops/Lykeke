package com.lykeke.launcher.desktop;

/**
 *
 * <p><b>为什么从视图里抽出来</b>：{@link CabinFlowView#seatAt} 只读宽高两个整数，
 * 本来就是纯函数。放在视图里得靠 Robolectric 或真机才能验，而它是
 * 「点主驾却切了副驾」这类错唯一的判定点。抽成零 Android import 的静态方法之后，
 * 1280×720 假画布上逐点断言即可。
 *
 * <p><b>热区比画出来的座垫宽</b>：座垫半宽只有 0.045，直接拿来当热区手指按不准；
 * 半宽 0.075 约等于两指宽，且四个座位中心最近相距 0.10，热区不会互相压住。
 * 纵向向上给 0.22（连同出风口那一段）、向下给 0.14（把座位下方那行「风量 N」算进来）。
 */
final class CabinFlowHit {

    /** 座位热区的半宽（归一化 x）；小于相邻座位间距的一半，因此不会互相吞。 */
    static final float HALF_X = 0.075f;

    /** 座位热区向上延伸（归一化 y）：覆盖座位与它上方的气流段。 */
    static final float UP_Y = 0.22f;

    /** 座位热区向下延伸（归一化 y）：覆盖座位下方那行「风量 N」。 */
    static final float DOWN_Y = 0.14f;

    private CabinFlowHit() {
    }

    /**
     * 触摸点落在哪个座位上。
     *
     * @param x      触摸点 x（px）
     * @param y      触摸点 y（px）
     * @param width  视图宽（px）；≤0 时恒返回 -1
     * @param height 视图高（px）；≤0 时恒返回 -1
     * @return 座位编号；不命中返回 -1
     */
    static int seatAt(float x, float y, int width, int height) {
        if (width <= 0 || height <= 0) {
            return -1;
        }
        float nx = x / width;
        float ny = y / height;
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            float centerX = CabinGeometry.seatX(seat);
            float centerY = CabinGeometry.seatY(seat);
            if (Math.abs(nx - centerX) <= HALF_X
                    && ny >= centerY - UP_Y
                    && ny <= centerY + DOWN_Y) {
                return seat;
            }
        }
        return -1;
    }
}
