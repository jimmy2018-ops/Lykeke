package com.lykeke.launcher.pip;

/**
 * 把屏幕上的触摸点换算成虚拟屏坐标（纯几何，零 Android import）。
 *
 * <p><b>为什么必须抽成纯函数</b>：虚拟屏是另一个坐标系。手指落在我们放画面的那块
 * {@code SurfaceView} 上时，系统给的坐标是<b>本屏</b>的像素；而虚拟屏上的应用只认
 * <b>它自己</b>那块屏的像素。两者通常不是 1:1——虚拟屏我们按卡片尺寸建（车机卡片
 * 常见 500×260），对方可能按自己的密度布局，尺寸一改就对不上。
 * 这份换算是「触摸点能不能落到对方那个按钮上」的唯一依据，写错了表现为
 * <b>点偏几十像素</b>——这种错在真机上靠手点很难定位，所以算术本体必须能 JVM 单测。
 *
 * <p><b>坐标系口径</b>（三条，与 {@code SurfaceView} 上拿到的坐标一致）：
 * <ol>
 *   <li>入参 {@code localX / localY} 是<b>相对画面视图左上角</b>的像素（不是屏幕坐标）；</li>
 *   <li>输出是<b>相对虚拟屏左上角</b>的像素，落在 {@code [0, viewWidth-1] × [0, viewHeight-1]}；</li>
 *   <li><b>落在画面外一律返回 null</b>——调用方据此不注入这次事件。把屏外坐标夹进边界
 *       会让「在卡片外面滑一下」变成「在对方界面右下角点一下」，那种错比不响应更糟。</li>
 * </ol>
 *
 * <p><b>零尺寸怎么办</b>：虚拟屏宽或高为 0 时也返回 null。真实场景是
 * 「刚建屏、还没 layout」——这一刻注入任何坐标都是无意义的，跳过即可。
 */
public final class TouchMapping {

    /**
     * 一次换算的结果（不可变值对象）。
     *
     * <p>为什么不直接用两个 {@code int} 或 {@code int[]}：调用方还要做一次
     * 「是否需要缩放」的判断（{@code scaled}），三样事实绑在一起才不会错位。
     */
    public static final class Point {

        /** 虚拟屏上的 x（像素）。 */
        public final int x;
        /** 虚拟屏上的 y（像素）。 */
        public final int y;
        /** 虚拟屏尺寸与画面视图尺寸不一致时为 true（发生过缩放）。 */
        public final boolean scaled;

        Point(int x, int y, boolean scaled) {
            this.x = x;
            this.y = y;
            this.scaled = scaled;
        }
    }

    private TouchMapping() {
    }

    /**
     * 把画面视图内的触摸点换算成虚拟屏坐标。
     *
     * <p>换算公式是<b>按比例映射</b>，整数运算不引入浮点：
     * {@code vx = localX * displayWidth / viewWidth}，取整用截断（与像素栅格的直觉一致——
     * 落在第 k 个源像素上的手指换算到第 k 个目标像素，不会跑到下一个去）。
     *
     * @param localX        触摸点相对画面视图左上角的 x
     * @param localY        触摸点相对画面视图左上角的 y
     * @param viewWidth     画面视图宽（像素）；非正时返回 null
     * @param viewHeight    画面视图高（像素）；非正时返回 null
     * @param displayWidth  虚拟屏宽（像素）；非正时返回 null
     * @param displayHeight 虚拟屏高（像素）；非正时返回 null
     * @return 换算结果；触摸点落在画面外、或任何一维尺寸非正时返回 null
     */
    public static Point toVirtual(int localX, int localY,
                                  int viewWidth, int viewHeight,
                                  int displayWidth, int displayHeight) {
        if (viewWidth <= 0 || viewHeight <= 0 || displayWidth <= 0 || displayHeight <= 0) {
            return null;
        }
        if (localX < 0 || localY < 0 || localX >= viewWidth || localY >= viewHeight) {
            return null;
        }
        return new Point(scale(localX, displayWidth, viewWidth),
                scale(localY, displayHeight, viewHeight),
                viewWidth != displayWidth || viewHeight != displayHeight);
    }

    /**
     * 一维比例映射：把 {@code value} 从 {@code [0, sourceSize)} 换到 {@code [0, targetSize)}。
     *
     * <p>单独拆出来是为了那两条边界能被单独钉住：目标尺寸 0 时返回 0（不除零），
     * 结果绝不越过 {@code targetSize - 1}（比例映射在极端取值下可能正好顶到 targetSize，
     * 例如 {@code 999 * 500 / 1000 = 499} 不会，但 {@code 1000 * 500 / 1000 = 500} 会——
     * 而 {@code value} 的合法上界是 {@code sourceSize - 1}，所以只需兜住
     * sourceSize 本身被误传的情况）。
     *
     * @param value      源坐标，调用方保证非负
     * @param targetSize 目标边长的像素数
     * @param sourceSize 源边长的像素数
     * @return 目标坐标；任一尺寸非正时返回 0
     */
    public static int scale(int value, int targetSize, int sourceSize) {
        if (targetSize <= 0 || sourceSize <= 0) {
            return 0;
        }
        int mapped = (int) Math.min((long) targetSize - 1,
                (long) value * targetSize / sourceSize);
        return Math.max(0, mapped);
    }
}
