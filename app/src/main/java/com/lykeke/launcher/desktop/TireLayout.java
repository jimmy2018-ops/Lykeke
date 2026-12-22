package com.lykeke.launcher.desktop;

/**
 * 胎压车模俯视布局（纯 Java，零 Android 依赖）。
 *
 * <p>只算几何：车身矩形与四个轮位矩形各在哪。抽出来是为了让「轮子不许压到车身」
 * 这条版式约束能被单测直接验证——{@link TireTopView} 只剩绘制。
 *
 * <p><b>为什么车横着放</b>：胎压卡又宽又矮（下排磁贴一百多 dp 高，车模区更矮）。
 * 若四个轮子上下各摆两个，两行文字框就吃掉大半高度，中间只剩几 dp 的缝当车身，
 * 既不像车也没法看。所以车身沿横向摆：车头在左、车尾在右，每端上下各一个轮子，
 * 车身纵向占满整块，四轮天然落在车身前后两端的外侧。
 *
 * <p><b>版式规则</b>：轮位框贴视图四角；车身左右各内缩「轮位框宽 + 缝」，
 * 上下只留一条窄缝。于是车身必然落在四轮围出的中间区域，两者在构造上就不可能重叠。
 * 轮位框先按视图比例取，再抬到能装下文字的最小尺寸；车身由轮位框反推，
 * 而不是各写一套比例互相猜。
 */
final class TireLayout {

    /** 轮位框宽占视图宽的比例（下限，文字更宽时以文字为准）。 */
    static final float WHEEL_WIDTH_RATIO = 0.30f;

    /** 轮位框高占视图高的比例（下限，文字更高时以文字为准）。 */
    static final float WHEEL_HEIGHT_RATIO = 0.40f;

    /** 轮位框与车身之间的缝（像素）。 */
    static final float BODY_GAP = 4f;

    private TireLayout() {
    }

    /**
     * 轮位框的宽高：比例值与文字所需的最小值取大。
     *
     * @param width  视图宽
     * @param height 视图高
     * @param minW   轮位框最小宽（像素），由文字宽度算
     * @param minH   轮位框最小高（像素），由文字行高算
     * @return 长度 2 的数组：{宽, 高}
     */
    static float[] wheelSize(int width, int height, float minW, float minH) {
        float boxW = Math.max(width * WHEEL_WIDTH_RATIO, minW);
        float boxH = Math.max(height * WHEEL_HEIGHT_RATIO, minH);
        // 轮位框最多占一半，否则中间没地方放车身
        return new float[]{Math.min(boxW, width * 0.5f), Math.min(boxH, height * 0.5f)};
    }

    /**
     * 轮位框写入 out：车头在左、车尾在右，每端上下各一个。
     *
     * @param index 0 左前 / 1 右前 / 2 左后 / 3 右后
     */
    static void wheel(int width, int height, float boxW, float boxH, int index, Box out) {
        boolean right = index == 1 || index == 3;
        boolean bottom = index == 2 || index == 3;
        float left = right ? width - boxW : 0f;
        float top = bottom ? height - boxH : 0f;
        out.set(left, top, left + boxW, top + boxH);
    }

    /**
     * 车身矩形写入 out：左右各内缩「轮位框宽 + 缝」，上下只留一条窄缝。
     * 视图太小时退化为零面积，调用方据此跳过绘制，不画一条压住轮子的车身。
     */
    static void body(int width, int height, float boxW, float boxH, Box out) {
        float insetX = boxW + BODY_GAP;
        float left = insetX;
        float top = BODY_GAP;
        float right = width - insetX;
        float bottom = height - BODY_GAP;
        out.set(left, top, Math.max(left, right), Math.max(top, bottom));
    }

    /** 两个矩形是否有面积重叠（边缘相接不算重叠）。 */
    static boolean overlaps(Box a, Box b) {
        return a.left < b.right && b.left < a.right
                && a.top < b.bottom && b.top < a.bottom;
    }

    /** 可变的浮点矩形，避免 onDraw 里反复分配对象。 */
    static final class Box {

        float left;
        float top;
        float right;
        float bottom;

        Box() {
        }

        void set(float left, float top, float right, float bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        float width() {
            return right - left;
        }

        float height() {
            return bottom - top;
        }

        float centerX() {
            return (left + right) * 0.5f;
        }

        float centerY() {
            return (top + bottom) * 0.5f;
        }
    }
}
