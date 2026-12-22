package com.lykeke.launcher.floatball;

/**
 * 悬浮球落点几何（纯计算，不 import 任何 Android 类型）。
 *
 * <p><b>为什么单独一个类</b>：拖动要回答两个纯粹的问题——「这一下是点击还是拖」
 * 与「这个坐标落下去会不会跑出屏幕」。两者都是算术，与窗口、MotionEvent 无关。
 * 抽出来之后能直接 JVM 单测（{@code FloatBallGeometryTest}），也把
 * {@code FloatBallService} 从「几何 + 窗口 + 菜单 + 无障碍」四件事里解放出来。</p>
 *
 * <p><b>坐标系</b>：与 {@code WindowManager.LayoutParams} 在
 * {@code FLAG_LAYOUT_IN_SCREEN} 下同一口径——原点在屏幕左上角，{@code x}/{@code y}
 * 是窗口（= 收起态气泡）左上角，单位像素。</p>
 *
 * <p><b>为什么边界要单独给</b>：状态栏与导航栏压在屏幕上下两端，可落点不是
 * {@code 0..宽} 而是 {@code 状态栏高..高-导航栏高}。四边内缩量全部由调用方传入，
 * 本类不查资源、不认设备。</p>
 */
public final class FloatBallGeometry {

    /** 可落点 x 的下限（含）。 */
    private final int minX;
    /** 可落点 y 的下限（含）。 */
    private final int minY;
    /** 可落点 x 的上限（含）。 */
    private final int maxX;
    /** 可落点 y 的上限（含）。 */
    private final int maxY;

    /**
     * @param screenWidth  屏幕宽（像素）
     * @param screenHeight 屏幕高（像素）
     * @param ballWidth    气泡宽（像素）；未知时传 0，退化成「只夹窗口左上角」
     * @param ballHeight   气泡高（像素）
     * @param insetLeft    左侧内缩（像素），负值按 0
     * @param insetTop     顶部内缩（状态栏高）
     * @param insetRight   右侧内缩
     * @param insetBottom  底部内缩（导航栏高）
     */
    public FloatBallGeometry(int screenWidth, int screenHeight, int ballWidth, int ballHeight,
                             int insetLeft, int insetTop, int insetRight, int insetBottom) {
        int left = Math.max(0, insetLeft);
        int top = Math.max(0, insetTop);
        int right = Math.max(left, screenWidth - Math.max(0, insetRight) - Math.max(0, ballWidth));
        int bottom = Math.max(top, screenHeight - Math.max(0, insetBottom) - Math.max(0, ballHeight));
        this.minX = left;
        this.minY = top;
        this.maxX = right;
        this.maxY = bottom;
    }

    /** 把 x 夹进可落点区间。 */
    public int clampX(int x) {
        return Math.min(Math.max(x, minX), maxX);
    }

    /** 把 y 夹进可落点区间。 */
    public int clampY(int y) {
        return Math.min(Math.max(y, minY), maxY);
    }

    /** 可落点最右端：默认「贴右上角」就落在这里。 */
    public int maxX() {
        return maxX;
    }

    /** 可落点区间下限，窗口展开时把菜单顶进来要用。 */
    public int minX() {
        return minX;
    }

    /** 可落点区间下限（纵向）。 */
    public int minY() {
        return minY;
    }

    /** 可落点区间上限（纵向）。 */
    public int maxY() {
        return maxY;
    }

    /**
     * 手指位移是否已超过系统触摸阈值（即「这是拖动，不是点击」）。
     *
     * <p><b>为什么必须比对 slop 而不是「动了就算」</b>：车机屏幕的按压抖动与手指
     * 微移都有几个像素，一动就算拖动会让「点一下开菜单」几乎点不开。slop 由调用方
     * 从 {@code ViewConfiguration} 取，本类不写死数值。</p>
     *
     * @param dx   相对按下点的横向位移
     * @param dy   相对按下点的纵向位移
     * @param slop 系统触摸阈值（像素）
     * @return true 表示已越过阈值，应视为拖动
     */
    public static boolean passedSlop(float dx, float dy, int slop) {
        return Math.abs(dx) > slop || Math.abs(dy) > slop;
    }
}
