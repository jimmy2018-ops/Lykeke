package com.lykeke.launcher.desktop;

/**
 * 胎压卡车身俯视轮廓（纯 Java，零 Android 依赖）。
 *
 * 实拍就是一个空蓝盒子，看着像加载失败。改成按真实车形自绘一个简化轮廓——
 * 前端收窄、中部最宽，再叠一块座舱块。
 *
 * <p><b>朝向必须跟轮位一致</b>：{@link TireLayout} 把左前 / 右前摆在上半侧、
 * 左后 / 右后摆在下半侧，所以车的纵轴是视图的<b>纵轴</b>——车头朝上、车尾朝下，
 * 四轮在车身左右两侧。本类的归一化坐标 y 沿车身长度（0 = 车头）、x 沿车身宽度。
 *
 * <p><b>为什么不在这里碰 Path / Paint</b>：本类只出<em>归一化坐标</em>（0~1），
 * 由 {@link TireTopView} 乘上真实像素再画。这样轮廓能被单测直接验
 * 「点都在车身矩形内」「车头比中部窄」，不需要 Android 运行环境。
 */
final class TireBodyShape {

    /** 轮廓顶点个数（{@code x,y} 交替，共 2 × 本值 个浮点）。 */
    static final int OUTLINE_POINTS = 10;

    /** 车头半宽：车鼻两个角离中线多远（占车身宽的比例）。真车俯视的车头是平的，不是尖的。 */
    static final float NOSE_HALF_WIDTH = 0.20f;

    /** 车尾半宽：车尾比中部略窄，看得出是一台车而不是一个盒子。 */
    static final float TAIL_HALF_WIDTH = 0.22f;

    /** 座舱块在车身矩形里的归一化范围（左 / 上 / 右 / 下），x 沿车宽、y 沿车长。 */
    static final float CABIN_LEFT = 0.28f;
    static final float CABIN_TOP = 0.32f;
    static final float CABIN_RIGHT = 0.72f;
    static final float CABIN_BOTTOM = 0.74f;

    private TireBodyShape() {
    }

    /**
     * 车身轮廓顶点写入 {@code out}（长度须 ≥ {@link #OUTLINE_POINTS} × 2）。
     *
     * <p>顶点顺序是闭合环：车头 → 右侧 → 车尾 → 左侧。
     * 坐标为归一化值，乘以车身矩形的宽 / 高即可落到像素。
     *
     * <p>车头在 y=0 一侧、车尾在 y=1 一侧，与轮位「前轮在上」的摆法一致。
     *
     * @param out 输出数组，{@code x0,y0,x1,y1,…}
     */
    static void outline(float[] out) {
        if (out == null || out.length < OUTLINE_POINTS * 2) {
            return;              // 调用方数组不够长：宁可不画，也不越界写
        }
        int i = 0;
        i = put(out, i, 0.5f - NOSE_HALF_WIDTH, 0f);   // 车鼻左角（平的车头）
        i = put(out, i, 0.5f + NOSE_HALF_WIDTH, 0f);   // 车鼻右角
        i = put(out, i, 0.92f, 0.30f);                 // 前翼板右肩
        i = put(out, i, 1f, 0.62f);                    // 中部最宽（右）
        i = put(out, i, 0.86f, 0.92f);                 // 后翼板右肩
        i = put(out, i, 0.5f + TAIL_HALF_WIDTH, 1f);   // 车尾右角
        i = put(out, i, 0.5f - TAIL_HALF_WIDTH, 1f);   // 车尾左角
        i = put(out, i, 0.14f, 0.92f);                 // 后翼板左肩
        i = put(out, i, 0f, 0.62f);                    // 中部最宽（左）
        put(out, i, 0.08f, 0.30f);                     // 前翼板左肩
    }

    /**
     * 座舱块归一化范围写入 {@code out}（{@code left,top,right,bottom}）。
     *
     * <p>座舱不压到轮廓边缘：四边各留一截，画出来是车里的乘坐区，不是第二个空盒子。
     */
    static void cabin(float[] out) {
        if (out == null || out.length < 4) {
            return;
        }
        out[0] = CABIN_LEFT;
        out[1] = CABIN_TOP;
        out[2] = CABIN_RIGHT;
        out[3] = CABIN_BOTTOM;
    }

    private static int put(float[] out, int index, float x, float y) {
        out[index] = x;
        out[index + 1] = y;
        return index + 2;
    }
}
