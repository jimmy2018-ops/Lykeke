package com.lykeke.launcher.cluster;

/**
 *
 * <p>把「投屏是否在走 / 歌词是否在显示 → 层序 → 要不要动窗口」这段状态收进一个对象，
 * 于是 {@link ClusterLyricOverlay} 里不再散着几个布尔量互相推。
 *
 * <p><b>为什么单独一个类而不是塞进 overlay</b>：overlay 里全是 {@code WindowManager}
 * 与线程切换，混进状态机会让「谁决定层序」重新变模糊；而这个对象<b>不碰任何 Android 类</b>，
 * 单测能把四格真值表 + 去抖逐条钉死。
 *
 * <p><b>去抖</b>：{@link #update(boolean, boolean)} 返回 true 才表示层序<b>变了</b>，
 * 调用方据此决定要不要重排窗口。投屏期间每来一个引导包都会调一次 update，
 * 若每次都重排，副屏会闪。
 */
public final class ClusterLayerState {

    /** 当前层序，初值 {@link ClusterLayerOrder#NONE}＝两层都不在。 */
    private int order = ClusterLayerOrder.NONE;

    /** 当前层序。 */
    public int order() {
        return order;
    }

    /**
     * 上报两个外部事实，算出新层序。
     *
     * @param casting      导航是否在投屏
     * @param lyricVisible 歌词是否在显示
     * @return true 表示层序<b>变了</b>（调用方应重排窗口）；false 表示不用动
     */
    public boolean update(boolean casting, boolean lyricVisible) {
        int next = ClusterLayerOrder.orderFor(casting, lyricVisible);
        boolean changed = ClusterLayerOrder.needsRestack(order, next);
        order = next;
        return changed;
    }

    /** 歌词层此刻该不该可见。 */
    public boolean lyricVisible() {
        return ClusterLayerOrder.isVisible(order, true);
    }

    /** 导航层此刻该不该可见。 */
    public boolean naviVisible() {
        return ClusterLayerOrder.isVisible(order, false);
    }

    /**
     * 歌词是否被压到导航下方（派单 {@code restackClusterLyricAfterNavi} 的判据）。
     *
     * @return true 表示歌词在下
     */
    public boolean lyricBelowNavi() {
        return ClusterLayerOrder.lyricBelowNavi(order);
    }

    /** 清回初始态（副屏撤掉 / 页面销毁时调）。 */
    public void reset() {
        order = ClusterLayerOrder.NONE;
    }
}
