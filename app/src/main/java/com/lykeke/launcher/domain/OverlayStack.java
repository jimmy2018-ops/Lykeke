package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 *
 * <p><b>它替代的是什么</b>：我们有三块 {@code TYPE_APPLICATION_OVERLAY} /
 * {@code TYPE_SYSTEM_ALERT} 浮窗——悬浮球（含菜单，{@code floatball/FloatBallService}）、
 * 空调（横向条 {@code climate/HvacBarManager} 与整屏面板 {@code climate/HvacPanelManager}）、
 * 仪表歌词层（{@code cluster/ClusterLyricOverlay}）。它们<b>同一窗口类型同一层</b>，
 * 都是这个隐式约定的直接后果。现在三块<b>都从本表取值</b>，不许各写各的。
 *
 * <p><b>为什么落 domain 层</b>：这里的每一行都是「平台窗口的叠放次序」而不是外观，
 * 而判定输入只有枚举与整数，零 Android import——于是整张表能在 JVM 单测里逐格钉死，
 * 与 {@link OverlayWindowType}（窗口类型唯一出处）同一处置，也不必为它起模拟器。
 *
 * <p><b>z 越大越靠上</b>。三条定序理由：
 * <ol>
 *   <li><b>悬浮球在最上（30）</b>：它是「永远够得着的唯一入口」（回桌面 / 最近任务 / 关空调面板
 *       所以无论谁先加到窗口管理器，球都必须最后挂上去。</li>
 *   <li><b>空调在中间（20）</b>：条子与面板都是临时 UI，属于「用户在操作的那一层」，
 *       压在桌面之上、球之下。</li>
 *   <li><b>仪表歌词在最下（10）</b>：它挂在<b>副屏</b>（{@link Surface#CLUSTER}），
 *       与主屏两块根本不在同一块显示上，数值只用于「将来副屏出现第二块浮窗」时有据可依；
 *       本机就是它与厂商导航画面对层序，那条链在 {@code cluster/ClusterLayerOrder} 里，
 *       本表不重复定义。</li>
 * </ol>
 *
 * <p><b>互斥不是 z 的替代品</b>：空调条与空调面板<b>共用一个 z（20）却不许同时出现</b>——
 * 「同一层」的合法前提正是「互斥」。这条不写成注释而写成 {@link Exclusive} 列，
 * 由 {@code OverlayStackRegistry} 在加窗时强制，单测钉住「同 z 必互斥、互斥必同 z」。
 */
public final class OverlayStack {

    /** 窗口挂在哪块显示上。不同显示上的两个窗口不可能相交。 */
    public enum Surface {
        /** 中控主屏（{@code Display.DEFAULT_DISPLAY}）。 */
        MAIN,
        /** 仪表副屏（{@code cluster/ClusterDisplayFinder} 挑出来的那块）。 */
        CLUSTER
    }

    /** 三块 overlay。同一块里的多个窗口共用一个 z。 */
    public enum Block {
        /** 仪表歌词层：副屏上的一条歌词 + 进度。 */
        CLUSTER_LYRIC,
        /** 空调：横向快控条与整屏面板两个窗口，共用一个 z，互斥。 */
        HVAC,
        /** 悬浮球：球与菜单是<b>同一个</b>窗口里的两块视图，只有一扇窗。 */
        FLOAT_BALL
    }

    /**
     * 互斥组：同一组里的窗口一个时刻<b>只许挂一个</b>。
     *
     * <p>{@link #NONE} 表示不参与任何互斥——它不会因为别人打开而自动收掉。
     */
    public enum Exclusive {
        /** 不互斥。 */
        NONE,
        /** 「空调只留一层」：条子与面板不许同时挂（{@code HvacBarManager.openDetail} 的老口径）。 */
        HVAC_ONE
    }

    /**
     * 一个一个真窗口（不是「一块」）：叠放次序是<b>窗口</b>的属性。
     *
     * <p>四行就是全部真窗口。要加第五个浮窗，先在这里加一行并想清楚 z 与互斥，
     * 再去 {@code domain/OverlayStackRegistry} 登记——不许在窗口代码里另写一个数。
     */
    public enum Slot {

        /** 副屏歌词覆盖层（{@code ClusterLyricOverlay}）。 */
        CLUSTER_LYRIC(Block.CLUSTER_LYRIC, 10, Surface.CLUSTER, Exclusive.NONE),

        /** 空调横向快控条（{@code HvacBarManager}）。 */
        HVAC_BAR(Block.HVAC, 20, Surface.MAIN, Exclusive.HVAC_ONE),

        /** 空调整屏面板（{@code HvacPanelManager}）。 */
        HVAC_PANEL(Block.HVAC, 20, Surface.MAIN, Exclusive.HVAC_ONE),

        /** 悬浮球 + 菜单（{@code FloatBallService}）——一个窗口，两块视图。 */
        FLOAT_BALL(Block.FLOAT_BALL, 30, Surface.MAIN, Exclusive.NONE);

        private final Block block;
        private final int z;
        private final Surface surface;
        private final Exclusive exclusive;

        Slot(Block block, int z, Surface surface, Exclusive exclusive) {
            this.block = block;
            this.z = z;
            this.surface = surface;
            this.exclusive = exclusive;
        }

        /** @return 本窗口属于哪一块 overlay */
        public Block block() {
            return block;
        }

        /** @return z 序权重，越大越靠上 */
        public int z() {
            return z;
        }

        /** @return 挂在哪块显示上 */
        public Surface surface() {
            return surface;
        }

        /** @return 互斥组；{@link Exclusive#NONE} 表示不互斥 */
        public Exclusive exclusive() {
            return exclusive;
        }

        /**
         * 本窗口与谁互斥。
         *
         * @return 同一互斥组里的另一个窗口；不互斥时返回 null
         */
        public Slot exclusiveWith() {
            if (exclusive == Exclusive.NONE) {
                return null;
            }
            for (Slot other : values()) {
                if (other != this && other.exclusive == exclusive) {
                    return other;
                }
            }
            return null;
        }

        /**
         * 本窗口是否该压在另一个窗口之上。
         *
         * <p>只比 z；不同显示上的比较没有意义，调用方先用 {@link #sameSurface} 过滤。
         *
         * @param other 另一个窗口
         * @return true 表示本窗口应挂在它上面
         */
        public boolean above(Slot other) {
            return other != null && z > other.z;
        }
    }

    /** z 升序（靠下的在前）。 */
    private static final Comparator<Slot> BY_Z = new Comparator<Slot>() {
        @Override
        public int compare(Slot left, Slot right) {
            int byZ = Integer.compare(left.z, right.z);
            // z 相同（只可能是互斥的一对）：按枚举声明次序兜底，保证排序稳定可断言
            return byZ != 0 ? byZ : left.compareTo(right);
        }
    };

    private OverlayStack() {
    }

    /**
     * 全部窗口按 z 升序（最底下的在最前）。
     *
     * @return 不可变的升序清单
     */
    public static List<Slot> ascending() {
        List<Slot> slots = new ArrayList<Slot>();
        Collections.addAll(slots, Slot.values());
        Collections.sort(slots, BY_Z);
        return Collections.unmodifiableList(slots);
    }

    /**
     * 某一块的 z 序。
     *
     * @param block 目标块
     * @return 该块全部窗口共用的 z；块为 null 时返回 {@code Integer.MIN_VALUE}
     */
    public static int zOf(Block block) {
        int z = Integer.MIN_VALUE;
        for (Slot slot : Slot.values()) {
            if (slot.block() == block) {
                z = Math.max(z, slot.z());
            }
        }
        return z;
    }

    /**
     * 某一块包含哪些窗口。
     *
     * @param block 目标块
     * @return 该块的窗口清单（升序）；块为 null 时为空表
     */
    public static List<Slot> slotsOf(Block block) {
        List<Slot> slots = new ArrayList<Slot>();
        if (block == null) {
            return Collections.unmodifiableList(slots);
        }
        for (Slot slot : ascending()) {
            if (slot.block() == block) {
                slots.add(slot);
            }
        }
        return Collections.unmodifiableList(slots);
    }

    /**
     * 两个窗口是否在同一块显示上。
     *
     * <p>不在同一块显示上就不存在「谁压谁」这个问题，也永远不可能相交——
     * 这是「空调面板与仪表歌词层不相交」的<b>结构性</b>理由（不是靠坐标算出来的）。
     *
     * @param left  窗口一；null 视为不相干
     * @param right 窗口二；null 视为不相干
     * @return true 表示两者共享一块显示
     */
    public static boolean sameSurface(Slot left, Slot right) {
        return left != null && right != null && left.surface() == right.surface();
    }
}
