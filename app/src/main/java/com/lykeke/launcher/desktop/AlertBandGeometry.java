package com.lykeke.launcher.desktop;

/**
 * 告警浮层带的几何（纯算术，零 android import，可 JVM 单测）。
 *
 * <p><b>规格来源</b>：{@code docs/HMI-SmartBar与小窗-两个方向.md} §4A.3 三行写死——
 * <ul>
 *   <li><b>x 范围 = Dock 胶囊的范围</b>（"与 Dock 胶囊同宽"，§4A.3 第 1 行）；</li>
 *   <li><b>下沿 = Dock 胶囊上沿</b>，间隙 <b>0dp</b>（§4A.3 第 2 行 + 第 7 行"贴住，间隙 0dp"）；</li>
 *   <li><b>高 = Dock 胶囊高</b>（§4A.3 第 3 行"与 Dock 胶囊同高"）。</li>
 * </ul>
 *
 * <p><b>为什么这三个值不写在这里、而由调用方传 Dock 的实际矩形</b>：Dock 的左右留白
 * （12dp）写在 {@code activity_launcher.xml} 的 {@code layout_marginLeft/Right} 上、
 * 高度按用户选的三档（紧凑 / 标准 / 宽松）由 {@code DockBarView#dockHeightPx()} 现算。
 * 本类再去抄一份 12 / 64 就是在两处维护同一个事实——Dock 一换档，带就跟着错位。
 * 传矩形既有唯一真相，也让"同宽 / 贴住 / 同高"这三条可以被单测验算。
 *
 * <p><b>圆角 = 高 ÷ 2</b>（{@code 界面规范.md} §4「胶囊 = 高度/2」那档，§4A.3 第 4 行
 * 写的也是 32dp = 64 ÷ 2）。
 */
public final class AlertBandGeometry {

    /**
     * 带与 Dock 之间的间隙（dp）。
     *
     * <p>§4A.3 第 7 行："**贴住，间隙 0dp**"。方向 B 那条 8dp 是"版面上的第二行"，
     * C 的带是浮层，不走 {@code sg_grid_gap}。
     */
    public static final int GAP_DP = 0;

    private AlertBandGeometry() {
    }

    /**
     * 算带的矩形。
     *
     * @param dockLeft   Dock 左缘（同一坐标系）
     * @param dockRight  Dock 右缘
     * @param dockTop    Dock 上沿；带的下沿就是它
     * @param bandHeight 带高（= Dock 高）
     * @return {@code [left, top, right, bottom]}；越界一律夹到非负，且保证 left ≤ right、top ≤ bottom
     */
    public static int[] rectOf(int dockLeft, int dockRight, int dockTop, int bandHeight) {
        int left = Math.max(0, Math.min(dockLeft, dockRight));
        int right = Math.max(left, Math.max(dockLeft, dockRight));
        int bottom = Math.max(0, dockTop);
        int top = Math.max(0, bottom - Math.max(0, bandHeight));
        return new int[]{left, top, right, bottom};
    }

    /**
     * 矩形高（px）。被屏幕顶边裁过时它小于请求的带高——那时圆角与内容都按实际高算，
     * 免得画出"半条带"。
     *
     * @param rect {@link #rectOf} 的返回值；null 返回 0
     * @return 高（px，≥0）
     */
    public static int heightOf(int[] rect) {
        if (rect == null || rect.length < 4) {
            return 0;
        }
        return Math.max(0, rect[3] - rect[1]);
    }

    /**
     * 胶囊圆角（px）：高 ÷ 2（{@code 界面规范.md} §4 胶囊档）。
     *
     * @param height 带高（px）
     * @return 圆角（px，≥0）
     */
    public static int radiusOf(int height) {
        return Math.max(0, height) / 2;
    }

    /**
     * 这个点落不落在带里。
     *
     * <p>§4A.4 第 4 条："带本身可点……带**以外**的桌面区域触摸照常到桌面"。
     * 判据是矩形包含，与视觉完全一致（带自身就是那块矩形，没有额外热区外溢）。
     *
     * @param rect 带矩形
     * @param x    触点 x
     * @param y    触点 y
     * @return true 表示这一笔属于带
     */
    public static boolean contains(int[] rect, float x, float y) {
        if (rect == null || rect.length < 4) {
            return false;
        }
        return x >= rect[0] && x < rect[2] && y >= rect[1] && y < rect[3];
    }
}
