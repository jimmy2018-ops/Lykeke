package com.lykeke.launcher.cluster;

/**
 *
 * <p><b>补的是什么</b>：导航投屏时把歌词层<b>让到导航下方</b>，导航结束后恢复。
 * 本工程原来导航与歌词各管各的：投屏只管把画面拨过去，
 * 歌词覆盖层只管把歌词画上来，两者在副屏上互不知情，于是导航一起来就可能被歌词压住。
 *
 * <p><b>为什么必须是纯状态机</b>：「谁在上面」是两个布尔量组合出来的四格真值表，
 * 写成散在窗口代码里的 if 就没法证明四格都对。这里只收
 * {@link #orderFor(boolean, boolean)} 一个纯函数，<b>零 Android import</b>，
 * JVM 单测可把四格逐格钉死。
 *
 * <p><b>顺序参数的含义</b>：返回的是 {@link LayerOrder}，它给出两层的
 * <b>z 序权重</b>（小的在下、大的在上）。真正的「改层序」只有一处执行口——
 * {@link ILayerStack}，由承载副屏窗口的实现去调 {@code removeView} + {@code addView}
 * 或 {@code bringToFront}，不在任何别的地方散写。
 *
 * <p><b>四格真值表</b>：
 * <table border="1">
 *   <caption>投屏 / 歌词 → 层序</caption>
 *   <tr><th>投屏中</th><th>歌词在显示</th><th>谁在上</th><th>理由</th></tr>
 *   <tr><td>否</td><td>否</td><td>{@link #LYRIC_ONLY}</td><td>只有歌词层，导航层不参与</td></tr>
 *   <tr><td>是</td><td>否</td><td>{@link #NAVI_ONLY}</td><td>只有导航层</td></tr>
 *   <tr><td>否</td><td>是</td><td>{@link #LYRIC_ONLY}</td><td>没导航，歌词照常在最上</td></tr>
 *   <tr><td>是</td><td>是</td><td>{@link #NAVI_OVER_LYRIC}</td><td><b>本条的靶心</b>：导航压住歌词</td></tr>
 * </table>
 * 注意第一格与第三格结果相同：没投屏时歌词总是在上——这正是「导航结束后恢复」。
 */
public final class ClusterLayerOrder {

    /** 歌词在导航之上（没投屏时的常态）。 */
    public static final int LYRIC_OVER_NAVI = 0;

    /** 导航在歌词之上（投屏中）。 */
    public static final int NAVI_OVER_LYRIC = 1;

    /** 只有歌词层（导航层不挂）。 */
    public static final int LYRIC_ONLY = 2;

    /** 只有导航层（歌词没在显示）。 */
    public static final int NAVI_ONLY = 3;

    /** 两层都不在（副屏上什么都不挂）。 */
    public static final int NONE = 4;

    private ClusterLayerOrder() {
    }

    /**
     * 投屏状态 + 歌词状态 → 层序。纯函数，可单测。
     *
     * @param casting     导航是否正在投屏
     * @param lyricVisible 歌词覆盖层是否在显示
     * @return {@link #LYRIC_OVER_NAVI} / {@link #NAVI_OVER_LYRIC} / {@link #LYRIC_ONLY} /
     *         {@link #NAVI_ONLY} / {@link #NONE} 之一
     */
    public static int orderFor(boolean casting, boolean lyricVisible) {
        if (casting && lyricVisible) {
            return NAVI_OVER_LYRIC;
        }
        if (casting) {
            return NAVI_ONLY;
        }
        if (lyricVisible) {
            return LYRIC_ONLY;
        }
        return NONE;
    }

    /**
     * 这一种层序里，歌词层必须在导航层<b>下方</b>吗。
     *
     * <p>直接回答派单那句「歌词让到导航下方」，也比让调用方去比较两个权重更不容易错。
     *
     * @param order {@link #orderFor} 的返回值
     * @return true 表示歌词在下
     */
    public static boolean lyricBelowNavi(int order) {
        return order == NAVI_OVER_LYRIC;
    }

    /**
     * 歌词层的 z 序权重（小的在下）。纯函数。
     *
     * <p>只有两层，所以权重取 0 / 1 就够：{@link #NONE} 与 {@link #NAVI_ONLY}
     * 这两种层序里歌词层本就不挂，权重无意义，统一给 0，调用方不该用它们。
     *
     * @param order {@link #orderFor} 的返回值
     * @return 歌词层权重
     */
    public static int lyricZ(int order) {
        return order == LYRIC_OVER_NAVI || order == LYRIC_ONLY ? 1 : 0;
    }

    /**
     * 导航层的 z 序权重（小的在下）。
     *
     * @param order {@link #orderFor} 的返回值
     * @return 导航层权重
     */
    public static int naviZ(int order) {
        return order == NAVI_OVER_LYRIC || order == NAVI_ONLY ? 1 : 0;
    }

    /**
     * 该层序下某一层要不要挂出来。纯函数。
     *
     * @param order 层序
     * @param lyric true 问歌词层 / false 问导航层
     * @return true 表示这一层应当挂出来
     */
    public static boolean isVisible(int order, boolean lyric) {
        if (order == NONE) {
            return false;
        }
        if (order == LYRIC_ONLY) {
            return lyric;
        }
        if (order == NAVI_ONLY) {
            return !lyric;
        }
        return true;                    // 两层都在（谁上谁下由权重定）
    }

    /**
     * 层序变化需不需要真的动窗口。
     *
     * <p>同一层序重复上报是常态（每次投屏数据包都会重新算一遍），
     * 每包都 {@code removeView + addView} 会让副屏闪一下。只有真的变了才动。
     *
     * @param previous 上一次的层序；{@link #NONE} 表示「还没算过」
     * @param next     这次算出来的层序
     * @return true 表示需要重排窗口
     */
    public static boolean needsRestack(int previous, int next) {
        return previous != next;
    }
}
