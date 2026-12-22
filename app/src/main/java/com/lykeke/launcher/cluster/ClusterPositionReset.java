package com.lykeke.launcher.cluster;

/**
 *
 * <hr>
 * <p><b>先把现状查清楚：{@code cluster/} 里到底有哪些落盘键</b>
 *
 * <p>派单写的是「走既有 {@code cluster/} 存储键，不新造一套」。查证结果如下，
 * 必须如实记下来：
 * <ul>
 *   <li>{@code cluster/} 下<b>没有任何一处</b> {@code StorageRepository} /
 *       {@code ISettingsStore} / {@code SharedPreferences} 的引用；</li>
 *   <li>副屏歌词窗的位置<b>不落盘</b>——它是 {@code ClusterLyricOverlay#layoutParams(boolean)}
 *       按「投屏中？歌词在显示？」两个<b>运行时</b>事实现算出来的 gravity
 *       （投屏时贴底、否则贴顶）；</li>
 *   <li>层序状态在 {@link ClusterLayerState}，同样是运行时对象，进程退出即归零。</li>
 * </ul>
 *
 * <p><b>所以「复位」在这里的正确含义是「把运行时摆放恢复到出厂档」</b>，
 * 而不是「把几个存储键改回默认值」。本类因此<b>不新增任何落盘键</b>——
 * 新造一套 {@code cluster_*} 键才是违背「不新造一套」的那一边。
 *
 * <p><b>出厂档是什么</b>：{@link ClusterLayerOrder#LYRIC_ONLY}——歌词窗贴顶部、
 * 也是用户第一次打开副屏歌词时看到的样子。
 *
 * <hr>
 * <p><b>为什么复位要连「投屏态」一起清</b>：位置是投屏态推出来的，只清位置不清投屏态，
 * 下一次 {@code applyLayerOrder()} 会立刻按旧投屏态把窗重新贴回底部——用户看到的是
 * 「点了复位没反应」。所以 {@link Plan} 里带着 {@code naviCasting=false}。
 *
 * <p><b>为什么是纯函数</b>：真正动窗口只有 {@code ClusterLyricOverlay} 一处
 * （{@code updateViewLayout}），而「该不该动、动完是什么档」这一段必须能在 JVM 上断言。
 */
public final class ClusterPositionReset {

    /** 结果：已复位到出厂档。 */
    public static final int RESULT_DONE = 0;

    /** 结果：当前就在出厂档，没有可复位的东西（如实说，不假装执行过）。 */
    public static final int RESULT_ALREADY_DEFAULT = 1;

    /** 结果：副屏不在（没插副屏 / 歌词窗没显示），复位无从谈起。 */
    public static final int RESULT_NO_DISPLAY = 2;

    /**
     * 复位要动的落盘键清单。
     *
     * <p><b>它是空的，而且必须一直是空的</b>：本类只复位运行时摆放。
     * 留这个常量是为了让「复位有没有顺手改了别人的配置」这件事可断言——
     * {@code ClusterPositionResetTest} 逐键比对复位前后的全量存储快照。
     */
    private static final String[] TOUCHED_KEYS = new String[0];

    private ClusterPositionReset() {
    }

    /** 复位计划：算出来该变成什么，由调用方去动窗口。 */
    public static final class Plan {

        /** 复位后该用的层序。 */
        public final int order;

        /** 复位后该用的投屏态（恒 false——复位就是清掉它）。 */
        public final boolean naviCasting;

        /** 复位前后是否真的有变化。 */
        public final boolean changed;

        Plan(int order, boolean naviCasting, boolean changed) {
            this.order = order;
            this.naviCasting = naviCasting;
            this.changed = changed;
        }

        /** 复位后歌词窗该贴底吗（false＝贴顶，即出厂档）。 */
        public boolean belowNavi() {
            return ClusterLayerOrder.lyricBelowNavi(order);
        }

        /** 对应的结果码。 */
        public int result() {
            return changed ? RESULT_DONE : RESULT_ALREADY_DEFAULT;
        }
    }

    /**
     * 算出复位计划。
     *
     * @param currentOrder 当前层序（{@link ClusterLyricOverlay#currentLayerOrder()} 的值）
     * @param naviCasting  当前投屏态
     * @param lyricVisible 歌词窗此刻是否在显示（决定复位后的层序是 LYRIC_ONLY 还是 NONE）
     * @return 计划；永不为 null
     */
    public static Plan plan(int currentOrder, boolean naviCasting, boolean lyricVisible) {
        int next = ClusterLayerOrder.orderFor(false, lyricVisible);
        boolean changed = ClusterLayerOrder.needsRestack(currentOrder, next) || naviCasting;
        return new Plan(next, false, changed);
    }

    /**
     * 副屏不在时的计划（{@link #RESULT_NO_DISPLAY}）。
     *
     * @return 永远是「没变化」的计划，层序取 {@link ClusterLayerOrder#NONE}
     */
    public static Plan unavailable() {
        return new Plan(ClusterLayerOrder.NONE, false, false);
    }

    /**
     * 本机没有副屏时该给的结果码。
     *
     * @return {@link #RESULT_NO_DISPLAY}
     */
    public static int noDisplayResult() {
        return RESULT_NO_DISPLAY;
    }

    /** 复位会动的落盘键（空数组；见 {@link #TOUCHED_KEYS} 的说明）。 */
    public static String[] touchedKeys() {
        return TOUCHED_KEYS.clone();
    }

    /**
     * 结果码 → 一句人话（状态行直接显示）。
     *
     * @param result 取值见本类 {@code RESULT_*} 常量
     * @return 永不为 null
     */
    public static String describe(int result) {
        switch (result) {
            case RESULT_DONE:
                return "仪表显示位置已复位";
            case RESULT_ALREADY_DEFAULT:
                return "仪表显示本来就在默认位置";
            default:
                return "没有找到仪表副屏，位置无需复位";
        }
    }
}
