package com.lykeke.launcher.cluster;

/**
 *
 * <p><b>为什么要一个接口</b>：派单明确要求「实际改层序的地方要走一个接口，不要散写」。
 * 副屏上两层视图由 {@link ClusterLyricOverlay} 与导航投屏实现方各自加窗，
 * 谁去调 {@code removeView} / {@code addView} / {@code bringToFront} 必须有唯一出口，
 * 否则每加一条层序规则就会多一处「顺手把它提到最前」的散写，
 * 下一个人再看不出「谁在上」是由什么决定的。
 *
 * <p><b>实现方要做的</b>：按 {@link ClusterLayerOrder#lyricZ(int)} /
 * {@link ClusterLayerOrder#naviZ(int)} 的权重把两层摆好；权重小的在下。
 * 具体手段（移除后重加 / 视图层级 API）由实现方决定，<b>但只能有一处</b>。
 *
 * <p><b>不得抛异常</b>：副屏可能已经拔了、窗口 token 可能失效。实现内部兜底，
 * 失败只记日志；这里没有返回值可表达失败，因为层序对用户是「尽力而为」的可视效果，
 * 不该因为它失败去打断投屏本身。
 */
public interface ILayerStack {

    /**
     * 按给定层序重排副屏上的两层。
     *
     * @param order {@link ClusterLayerOrder#orderFor} 算出来的层序
     */
    void restack(int order);

    /**
     * 歌词层是否可上图（层序里歌词该不该显示）。
     *
     * <p>与 {@link ClusterLayerOrder#isVisible(int, boolean)} 同口径，但由实现方回答，
     * 这样调用方不必同时认识层序表与窗口状态。
     *
     * @param order 层序
     * @return true 表示歌词层应当可见
     */
    boolean lyricVisible(int order);
}
