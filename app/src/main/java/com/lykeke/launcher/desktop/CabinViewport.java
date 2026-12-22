package com.lykeke.launcher.desktop;

/**
 *
 * <hr>
 * <p><b>要解决什么</b>：用户实报「车厢气流穿模」。真因是<b>画面被拉伸成一条</b>——
 * {@link CabinFlowView} 把车厢按<b>整个视图的宽高</b>铺满，而车辆模式里这块视图的
 * 实际比例是 1240×120 px（宽高比 ≈ 10.3:1）。真实车厢侧视剖面约 1.78:1，于是：
 * <ul>
 *   <li>车身被压成一条横杠，座椅变成几个小短横，认不出是车；</li>
 *   <li>座位下方那行「风量 N」顶到视图底边，字被切掉一半；</li>
 *   <li>出风口与座位在 y 方向只差十几个像素，粒子流糊在一起。</li>
 * </ul>
 *
 * <p><b>修法</b>：先算一个<b>保持比例的内容框</b>（在视图里居中），所有绘制与命中判定
 * 都用这个框的坐标系。宽高比超过 {@link #MAX_ASPECT} 时框按比例缩窄、两侧留白；
 * 不到上限时框就是整个视图，与改动前逐像素一致。
 *
 * <p><b>为什么上限取 3.0</b>：三档车机屏（1024×600 / 1080×600 / 1280×720）上这块视图
 * 本来就偏扁。取 2.2（车厢真实比例）会让车厢只占一半屏宽、两侧一大片空；
 * 取 5.6（视图真实比例）等于不修。3.0 是「车身认得出、宽度也用得满」的折中。
 *
 * <p><b>为什么返回 float[] 而不是 RectF</b>：本类要在 JVM 单测里逐值断言，
 * 而单元测试的 {@code android.jar} 是空壳（{@code RectF.set()} 不产生任何效果）。
 * 纯数组 + 纯算术才测得动。
 */
final class CabinViewport {

    /**
     * 内容框允许的最大宽高比：超过它就按比例缩窄并居中，不再拉伸。
     *
     * <p><b>取 3.0 的依据</b>：这块视图在车辆模式下只有约 1240×220 px（宽高比 5.6:1），
     * 而车厢侧视剖面本身约 2.2:1。收到 2.2 会让车厢只占屏宽的一半、左右各留一大片空；
     * 放到 5.6 又变回一条横杠（那就是用户报的「穿模」）。3.0 是「车身比例仍然看得出来
     * （座垫 / 靠背 / 车窗 / 出风口四件都对得上）、宽度也用得比较满」的折中，
     * 屏宽 1280 上内容框约 660 px、约占一半多，观感与卡片带平衡。
     *
     * <p>目标三档车机屏（1024×600 / 1080×600 / 1280×720）上这块视图都远宽于 3.0，
     * 因此内容框一律按比例收窄——这正是修「穿模」的那一步。
     */
    static final float MAX_ASPECT = 3.0f;

    /** 结果数组的下标：内容框左边界。 */
    static final int LEFT = 0;

    /** 结果数组的下标：内容框上边界。 */
    static final int TOP = 1;

    /** 结果数组的下标：内容框宽。 */
    static final int WIDTH = 2;

    /** 结果数组的下标：内容框高。 */
    static final int HEIGHT = 3;

    private CabinViewport() {
    }

    /**
     * 按视图尺寸算内容框。
     *
     * <p>高度始终用满（车厢是竖着看最舒服的方向），只在宽度上收：宽超过
     * {@code 高 × MAX_ASPECT} 时把它压到那个值并水平居中。
     *
     * @param width  视图宽（px）
     * @param height 视图高（px）
     * @return 长度 4 的数组 {@code [left, top, width, height]}；入参非正时返回全 0
     */
    static float[] contentBox(int width, int height) {
        if (width <= 0 || height <= 0) {
            return new float[]{0f, 0f, 0f, 0f};
        }
        float maxWidth = height * MAX_ASPECT;
        if (width <= maxWidth) {
            return new float[]{0f, 0f, width, height};
        }
        float left = (width - maxWidth) / 2f;
        return new float[]{left, 0f, maxWidth, height};
    }

    /**
     * 视图坐标是否落在内容框内（框外的点击不该被当成「点了车厢」）。
     *
     * @param x      触摸点 x（视图坐标）
     * @param y      触摸点 y（视图坐标）
     * @param box    {@link #contentBox} 的结果
     */
    static boolean contains(float x, float y, float[] box) {
        if (box == null || box.length < 4 || box[WIDTH] <= 0f || box[HEIGHT] <= 0f) {
            return false;
        }
        return x >= box[LEFT] && x <= box[LEFT] + box[WIDTH]
                && y >= box[TOP] && y <= box[TOP] + box[HEIGHT];
    }
}
