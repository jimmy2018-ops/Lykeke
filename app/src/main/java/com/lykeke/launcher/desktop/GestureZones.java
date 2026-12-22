package com.lykeke.launcher.desktop;

/**
 * 竖直手势的分区判定（纯 Java，零 Android 依赖）。
 *
 * <p>桌面模式区下部有一条 {@code 160dp} 的手势带：从这条带里上滑是「开应用抽屉」，
 * 起手在带外上滑是「切视频壁纸」。带内外的换算与退化输入的处理留在这里，
 * 是为了能在 JVM 上把边界值（起手点正好落在带上沿）测清楚——真机上一像素之差就是另一种行为，
 * 靠肉眼验收很难发现。</p>
 *
 * <p>调用方负责把 dp 换成像素并传进来（本类不 import Android，不知道 density 是什么）。</p>
 */
public final class GestureZones {

    private GestureZones() {
    }

    /**
     * 起手点是否落在屏幕下部手势带内。
     *
     * @param startY 按下点 Y（像素）
     * @param height 手势区高度（像素）
     * @param bandPx 手势带高度（像素）
     * @return 落在带内返回 true；{@code bandPx <= 0}、高度未量出来（{@code height <= 0}）
     *         或起手点不在可视区（{@code startY} 为负 / 超过高度）时返回 false
     */
    public static boolean isBottomBand(int startY, int height, int bandPx) {
        if (bandPx <= 0 || height <= 0 || startY < 0) {
            return false;
        }
        return startY >= height - bandPx;
    }
}
