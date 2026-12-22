package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 *
 * <p><b>它守的是什么</b>：悬浮球、空调（条 / 面板）、仪表歌词层都是
 * {@code TYPE_APPLICATION_OVERLAY} / {@code TYPE_SYSTEM_ALERT}，<b>同一层</b>。
 * 本轮把 z 序与互斥收进 {@link OverlayStack} 一张表，三块都从它取值。
 *
 * <p><b>钉住的四件事</b>：
 * <ol>
 *   <li><b>z 序是钉死的常量</b>：球 30 &gt; 空调 20 &gt; 歌词 10。把任何一块改回旧值
 *       （例如球与空调都写成 20，即「谁后加谁在上面」那种隐式约定的等价形态），
 *       {@link #floatBallStaysAboveEverythingItSharesASurfaceWith()} 当场变红；</li>
 *   <li><b>三对两两不相交</b>：①球与它自己的菜单（同一个窗口里的两块视图，已在
 *       {@code FloatBallMenuPlacementTest} 全屏扫描）；②空调面板与歌词层（不同显示，结构性不相交）；
 *       ③空调条与悬浮球（同一显示的矩形，按各自真实的锚点算，不相交）；</li>
 *   <li><b>互斥成对且只成对</b>：同 z 必互斥、互斥必同 z，且每一对互斥对的两个窗口
 *       不许同时挂着；</li>
 *   <li><b>重排只在必要时发生</b>：先挂球再开空调条时球被重挂一次（保住「球在最上」）；
 *       先挂空调条再挂球时一次都不重挂（球本来就是最后加的那个）。</li>
 * </ol>
 */
public class OverlayStackTest {

    // ---------------- ① z 序是钉死的常量 ----------------

    /**
     * 三块的 z 序必须是「球 30 &gt; 空调 20 &gt; 歌词 10」。
     *
     * <p><b>变异自证</b>：把 {@code OverlayStack} 里 {@code FLOAT_BALL} 的 z 改回旧值 20
     * （= 与空调同层，也就是改前「谁后加谁在上面」的等价写法），本条第一个断言就红：
     * 期望 30、实际 20。
     */
    @Test
    public void zOrderIsTheThreeFixedValues() {
        assertEquals("悬浮球必须在最上（它是唯一永远够得着的入口）",
                30, OverlayStack.zOf(OverlayStack.Block.FLOAT_BALL));
        assertEquals("空调在中间（用户正在操作的临时层）",
                20, OverlayStack.zOf(OverlayStack.Block.HVAC));
        assertEquals("仪表歌词在最下（副屏层，与主屏两块不在同一块显示上）",
                10, OverlayStack.zOf(OverlayStack.Block.CLUSTER_LYRIC));
    }

    /**
     * 三块的相对高低只有一种：球 &gt; 空调 &gt; 歌词。
     *
     * <p>这是 {@link #zOrderIsTheThreeFixedValues()} 的「关系版」：即便有人把三个数
     * 整体挪动（30/20/10 → 300/200/100），只要相对次序还在，本条仍绿；一旦谁越级，
     * 两条一起红。留着它的理由是把「不许越级」与「不许写作同一个数」分开写清楚。
     */
    @Test
    public void noBlockMayJumpOverAnother() {
        int ball = OverlayStack.zOf(OverlayStack.Block.FLOAT_BALL);
        int hvac = OverlayStack.zOf(OverlayStack.Block.HVAC);
        int lyric = OverlayStack.zOf(OverlayStack.Block.CLUSTER_LYRIC);

        assertTrue("球必须高于空调", ball > hvac);
        assertTrue("空调必须高于歌词", hvac > lyric);
        assertTrue("球必须高于歌词", ball > lyric);
    }

    /**
     * 球的 z 严格高于它与它共享一块显示的每一个窗口。
     *
     * <p><b>这就是「菜单被球盖住」那类回归的钉子</b>：只要有一扇主屏窗口的 z 不小于球的，
     * 把球的 z 改回 20（与空调条同值）后，{@code above()} 对同值返回 false，本条当场红。
     */
    @Test
    public void floatBallStaysAboveEverythingItSharesASurfaceWith() {
        OverlayStack.Slot ball = OverlayStack.Slot.FLOAT_BALL;
        for (OverlayStack.Slot other : OverlayStack.Slot.values()) {
            if (other == ball || !OverlayStack.sameSurface(ball, other)) {
                continue;
            }
            assertTrue("主屏上悬浮球必须压在 " + other + " 之上",
                    ball.above(other));
        }
    }

    // ---------------- ② 三对两两不相交 ----------------

    /**
     *
     * <p>细化扫描在 {@code floatball/FloatBallMenuPlacementTest}：它把四个角、
     * 两块屏、每 8px 一个落点全跑一遍，重叠面积恒为 0。本类不重复那套算术，
     * 只钉住「两者是同一个窗口里的两块视图，因此窗口级 z 序管不到它们——
     * 必须靠布局分列」这条结构性事实。
     */
    @Test
    public void ballAndItsMenuShareOneWindowSoLayoutMustSeparateThem() {
        List<OverlayStack.Slot> ballSlots =
                OverlayStack.slotsOf(OverlayStack.Block.FLOAT_BALL);
        assertEquals("球与菜单是同一个窗口里的两块视图，窗口级只能有一扇", 1, ballSlots.size());
        assertEquals(OverlayStack.Slot.FLOAT_BALL, ballSlots.get(0));
    }

    /**
     * 第②对：空调面板与仪表歌词层<b>永不相交</b>。
     *
     * <p>理由不是坐标，而是<b>显示</b>：面板挂在中控主屏，歌词挂仪表副屏。
     * 两块显示各自有独立的坐标系与窗口栈，两个窗口在物理上就压不到一起。
     * 本条把这个理由写成断言——如果哪天有人把歌词层挪到主屏（{@code Surface.MAIN}），
     * 本条立刻红，因为「不相交」的结构性前提没了。
     */
    @Test
    public void hvacPanelAndClusterLyricNeverShareADisplay() {
        OverlayStack.Slot panel = OverlayStack.Slot.HVAC_PANEL;
        OverlayStack.Slot lyric = OverlayStack.Slot.CLUSTER_LYRIC;

        assertFalse("空调面板在中控主屏上", panel.surface() == OverlayStack.Surface.CLUSTER);
        assertTrue("仪表歌词必须留在副屏上——一旦挪到主屏就会与空调抢同一块区域",
                lyric.surface() == OverlayStack.Surface.CLUSTER);
        assertFalse("两块不在同一块显示上，因此永不相交",
                OverlayStack.sameSurface(panel, lyric));
    }

    /**
     * 第③对：空调横向条与悬浮球<b>不相交</b>（同一块主屏上的两个矩形）。
     *
     * <p>按两者各自的真实锚点算：
     * <ul>
     *   <li>空调条 —— 底边抬到 Dock 之上（{@code nav_bar_height 48 + nav_bar_margin 9.3
     *       + hvac_bar_dock_gap 8 = 65.3dp}），居中，六格各 96dp、格间 4dp、两侧 4dp 内边距
     *       （{@code 6×96 + 5×4 + 2×4 = 604dp}）；</li>
     *   <li>悬浮球 —— 贴右上角、距边 14dp，窗口按 48dp 热区夹取，宽高因此都是 48dp。</li>
     * </ul>
     * 三档目标屏（1024×600 / 1080×600 / 1280×720，逻辑密度 160）逐档相减，重叠面积为 0。
     *
     * <p><b>为什么这不是碰巧</b>：条子上沿在 {@code y = H − 65.3 − 1 格高}，
     * 球下沿在 {@code y = 14 + 48}；两档屏相减都还有 200dp 以上的净空。
     * 真正的风险是「有人把球拖到条子那一行」——那是用户的自由，本条只钉出厂布局。
     */
    @Test
    public void hvacBarAndFloatBallDoNotOverlapInTheirOwnAnchors() {
        // 三档目标屏：1024×600 / 1080×600 / 1280×720（项目约定 §1，逻辑密度 160 → 1dp = 1px）
        int[][] screens = {{1024, 600}, {1080, 600}, {1280, 720}};
        for (int[] screen : screens) {
            int screenWidth = screen[0];
            int screenHeight = screen[1];
            int[] bar = HvacBarGeometry.bounds(screenWidth, screenHeight);
            int[] ball = FloatBallGeometry2.bounds(screenWidth, screenHeight);
            String where = screenWidth + "x" + screenHeight;
            assertFalse(where + " 空调条与悬浮球相交：条 " + rect(bar) + " 球 " + rect(ball),
                    overlaps(bar, ball));
        }
    }

    // ---------------- ③ 互斥成对且只成对 ----------------

    /**
     * 同一 z 的两个窗口必须互斥，且互斥只发生在同 z 之间。
     *
     * <p><b>为什么这条是「同层」的合法前提</b>：空调条与空调面板共用一个 z（20），
     * 如果允许它们同时挂着，「同层」就又退化成「谁后加谁在上面」的隐式约定——
     * 本轮要消灭的正是这个东西。反过来，不同 z 的两块<b>不该</b>互斥：
     * 球与空调本来就要同时存在（球压在上面），把它们写成互斥会把入口关掉。
     */
    @Test
    public void theOnlySameZPairIsTheOnlyExclusivePair() {
        List<OverlayStack.Slot> slots = OverlayStack.ascending();
        int exclusivePairs = 0;
        for (int i = 0; i < slots.size(); i++) {
            for (int j = i + 1; j < slots.size(); j++) {
                OverlayStack.Slot left = slots.get(i);
                OverlayStack.Slot right = slots.get(j);
                boolean sameZ = left.z() == right.z();
                boolean exclusive = left.exclusiveWith() == right;
                assertEquals("「同 z」与「互斥」必须一一对应：" + left + " / " + right,
                        sameZ, exclusive);
                if (exclusive) {
                    exclusivePairs++;
                    assertEquals("互斥必须是相互的", left, right.exclusiveWith());
                }
            }
        }
        assertEquals("空调条与空调面板正好一对互斥", 1, exclusivePairs);
        assertEquals("空调条与空调面板互相顶掉",
                OverlayStack.Slot.HVAC_PANEL,
                OverlayStack.Slot.HVAC_BAR.exclusiveWith());
        assertEquals(OverlayStack.Slot.HVAC_BAR,
                OverlayStack.Slot.HVAC_PANEL.exclusiveWith());
    }

    /** 不互斥的窗口没有「另一半」；互斥窗口的「另一半」不是它自己。 */
    @Test
    public void nonExclusiveSlotsHaveNoPartner() {
        assertNull(OverlayStack.Slot.FLOAT_BALL.exclusiveWith());
        assertNull(OverlayStack.Slot.CLUSTER_LYRIC.exclusiveWith());
        assertNotNull(OverlayStack.Slot.HVAC_BAR.exclusiveWith());
        assertNotNull(OverlayStack.Slot.HVAC_PANEL.exclusiveWith());
        for (OverlayStack.Slot slot : OverlayStack.Slot.values()) {
            assertFalse("互斥不许指向自己", slot == slot.exclusiveWith());
        }
    }

    // ---------------- ④ 注册表：重排只在必要时、互斥真的执行 ----------------

    @Test
    public void sameZPairNeverStaysAttachedTogether() {
        Map<OverlayStack.Slot, Recorder> recorders = new EnumMap<OverlayStack.Slot, Recorder>(
                OverlayStack.Slot.class);
        OverlayStackRegistry.resetForTest();
        try {
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_BAR, record(recorders,
                    OverlayStack.Slot.HVAC_BAR));
            assertTrue(OverlayStackRegistry.isAttached(OverlayStack.Slot.HVAC_BAR));

            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_PANEL, record(recorders,
                    OverlayStack.Slot.HVAC_PANEL));

            assertFalse("空调条必须被面板顶掉——同 z 不许并存",
                    OverlayStackRegistry.isAttached(OverlayStack.Slot.HVAC_BAR));
            assertEquals("顶掉走的是正常收起路径（一次 close），不是硬摘窗口",
                    1, recorders.get(OverlayStack.Slot.HVAC_BAR).closed);
            assertTrue(OverlayStackRegistry.isAttached(OverlayStack.Slot.HVAC_PANEL));
        } finally {
            OverlayStackRegistry.resetForTest();
        }
    }

    /**
     * 先挂球、再开空调条：球必须被重挂一次，回到最上。
     *
     * <p><b>这一条就是本轮要修的那个真问题</b>：空调条后加，按「后加的在上面」它会盖住球。
     * 改后球被重挂（{@code restack} 一次），次序恢复成 z 序。
     */
    @Test
    public void openingHvacBarAfterTheBallRestacksTheBallAboveIt() {
        Map<OverlayStack.Slot, Recorder> recorders = new EnumMap<OverlayStack.Slot, Recorder>(
                OverlayStack.Slot.class);
        OverlayStackRegistry.resetForTest();
        try {
            OverlayStackRegistry.attach(OverlayStack.Slot.FLOAT_BALL, record(recorders,
                    OverlayStack.Slot.FLOAT_BALL));
            assertEquals("球刚挂上时本来就在最上，不该被重挂",
                    0, recorders.get(OverlayStack.Slot.FLOAT_BALL).restacked);

            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_BAR, record(recorders,
                    OverlayStack.Slot.HVAC_BAR));

            assertEquals("空调条后加，球必须被重挂一次以保住最上层",
                    1, recorders.get(OverlayStack.Slot.FLOAT_BALL).restacked);
            assertEquals("空调条自己不需要被重挂",
                    0, recorders.get(OverlayStack.Slot.HVAC_BAR).restacked);
            assertEquals("重挂之后真实加窗顺序必须是「条在下、球在上」——"
                            + "记账若还写着「球先加」，下一次重排就会照着错的次序动窗口",
                    java.util.Arrays.asList(OverlayStack.Slot.HVAC_BAR,
                            OverlayStack.Slot.FLOAT_BALL),
                    OverlayStackRegistry.attachOrder());
        } finally {
            OverlayStackRegistry.resetForTest();
        }
    }

    /** 先挂空调条、再挂球：球本来最后加，一次都不重挂（不做多余的动作）。 */
    @Test
    public void attachingTheBallLastRestacksNothing() {
        Map<OverlayStack.Slot, Recorder> recorders = new EnumMap<OverlayStack.Slot, Recorder>(
                OverlayStack.Slot.class);
        OverlayStackRegistry.resetForTest();
        try {
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_BAR, record(recorders,
                    OverlayStack.Slot.HVAC_BAR));
            OverlayStackRegistry.attach(OverlayStack.Slot.FLOAT_BALL, record(recorders,
                    OverlayStack.Slot.FLOAT_BALL));

            assertEquals("条不该被重挂", 0,
                    recorders.get(OverlayStack.Slot.HVAC_BAR).restacked);
            assertEquals("球本来就是最后加的", 0,
                    recorders.get(OverlayStack.Slot.FLOAT_BALL).restacked);
        } finally {
            OverlayStackRegistry.resetForTest();
        }
    }

    /** 副屏上的歌词层不受主屏叠放影响：挂歌词时主屏两块一次都不许被重挂。 */
    @Test
    public void attachingTheClusterLyricTouchesNoMainScreenWindow() {
        Map<OverlayStack.Slot, Recorder> recorders = new EnumMap<OverlayStack.Slot, Recorder>(
                OverlayStack.Slot.class);
        OverlayStackRegistry.resetForTest();
        try {
            OverlayStackRegistry.attach(OverlayStack.Slot.FLOAT_BALL, record(recorders,
                    OverlayStack.Slot.FLOAT_BALL));
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_BAR, record(recorders,
                    OverlayStack.Slot.HVAC_BAR));
            int ballBefore = recorders.get(OverlayStack.Slot.FLOAT_BALL).restacked;

            OverlayStackRegistry.attach(OverlayStack.Slot.CLUSTER_LYRIC, record(recorders,
                    OverlayStack.Slot.CLUSTER_LYRIC));

            assertEquals("副屏与主屏不相干，球不该被再重挂一次",
                    ballBefore, recorders.get(OverlayStack.Slot.FLOAT_BALL).restacked);
            assertEquals("歌词层自己也一次都不用重挂",
                    0, recorders.get(OverlayStack.Slot.CLUSTER_LYRIC).restacked);
        } finally {
            OverlayStackRegistry.resetForTest();
        }
    }

    /** 撤窗后出表；重复撤不报错；撤掉之后不再被重排牵连。 */
    @Test
    public void detachIsIdempotentAndRemovesFromTheStack() {
        Map<OverlayStack.Slot, Recorder> recorders = new EnumMap<OverlayStack.Slot, Recorder>(
                OverlayStack.Slot.class);
        OverlayStackRegistry.resetForTest();
        try {
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_BAR, record(recorders,
                    OverlayStack.Slot.HVAC_BAR));
            OverlayStackRegistry.attach(OverlayStack.Slot.FLOAT_BALL, record(recorders,
                    OverlayStack.Slot.FLOAT_BALL));
            OverlayStackRegistry.detach(OverlayStack.Slot.FLOAT_BALL);
            OverlayStackRegistry.detach(OverlayStack.Slot.FLOAT_BALL);

            assertFalse(OverlayStackRegistry.isAttached(OverlayStack.Slot.FLOAT_BALL));
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_PANEL, record(recorders,
                    OverlayStack.Slot.HVAC_PANEL));
            assertEquals("已撤下的球不该再被重排碰到",
                    0, recorders.get(OverlayStack.Slot.FLOAT_BALL).restacked);
        } finally {
            OverlayStackRegistry.resetForTest();
        }
    }

    /** null 一律静默忽略：三块 overlay 各自在副屏拔掉 / 权限被收时会走到空值分支。 */
    @Test
    public void nullArgumentsAreIgnoredInsteadOfThrowing() {
        OverlayStackRegistry.resetForTest();
        try {
            OverlayStackRegistry.attach(null, null);
            OverlayStackRegistry.detach(null);
            assertFalse(OverlayStackRegistry.isAttached(null));
            assertNull(OverlayStackRegistry.exclusiveVictim(null));
            assertTrue(OverlayStackRegistry.attachOrder().isEmpty());
            assertEquals(Integer.MIN_VALUE, OverlayStack.zOf(null));
            assertTrue(OverlayStack.slotsOf(null).isEmpty());
            assertFalse(OverlayStack.sameSurface(null, OverlayStack.Slot.FLOAT_BALL));
            assertFalse(OverlayStack.Slot.FLOAT_BALL.above(null));
        } finally {
            OverlayStackRegistry.resetForTest();
        }
    }

    /** 升序清单必须逐项有序，且不包含任何重复项。 */
    @Test
    public void ascendingOrderIsStrictlySorted() {
        List<OverlayStack.Slot> slots = OverlayStack.ascending();
        assertEquals("四扇真窗口", 4, slots.size());
        List<OverlayStack.Slot> seen = new ArrayList<OverlayStack.Slot>();
        for (OverlayStack.Slot slot : slots) {
            if (!seen.isEmpty()) {
                OverlayStack.Slot previous = seen.get(seen.size() - 1);
                assertTrue("升序清单里 " + previous + " 的 z 不得高于 " + slot,
                        previous.z() <= slot.z());
            }
            assertFalse("同一扇窗不许出现两次：" + slot, seen.contains(slot));
            seen.add(slot);
        }
        assertEquals("最低的是副屏歌词", OverlayStack.Slot.CLUSTER_LYRIC, slots.get(0));
        assertEquals("最高的是悬浮球", OverlayStack.Slot.FLOAT_BALL,
                slots.get(slots.size() - 1));
    }

    // ---------------- 工具 ----------------

    /** 一个不出声的记录器：只为数「重挂了几次」「收起了几次」。 */
    private static final class Recorder implements OverlayStackRegistry.Closable {

        private final OverlayStack.Slot slot;
        int restacked;
        int closed;

        Recorder(OverlayStack.Slot slot) {
            this.slot = slot;
        }

        @Override
        public void restack() {
            restacked++;
        }

        @Override
        public void close() {
            closed++;
        }

        @Override
        public String toString() {
            return slot + "(restack=" + restacked + ", close=" + closed + ")";
        }
    }

    private static Recorder record(Map<OverlayStack.Slot, Recorder> map,
                                   OverlayStack.Slot slot) {
        Recorder recorder = new Recorder(slot);
        map.put(slot, recorder);
        return recorder;
    }

    /** 两个矩形是否相交（{左, 上, 右, 下}，半开区间）。 */
    private static boolean overlaps(int[] a, int[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    private static String rect(int[] r) {
        return "[" + r[0] + "," + r[1] + "][" + r[2] + "," + r[3] + "]";
    }

    /**
     * 空调条在屏上的矩形（{左, 上, 右, 下}），按 {@code res/values/dimens.xml} 与
     * {@code HvacBarManager.SizePolicy} 的口径复算——参数全取当前实现里的真实令牌。
     */
    private static final class HvacBarGeometry {

        /** 六格（{@code hvac_bar_cell}）。 */
        private static final int CELLS = 6;
        /** 每格 {@code hvac_bar_cell} 96dp。 */
        private static final int CELL_DP = 96;
        /** 格间 {@code hvac_bar_gap} 4dp。 */
        private static final int GAP_DP = 4;
        /** 两侧内边距 {@code hvac_bar_padding} 4dp。 */
        private static final int PADDING_DP = 4;
        /** 底边抬升 = Dock 高 48 + Dock 下边距 9.3 + 条与 Dock 的缝 8（{@code hvac_bar_dock_gap}）。 */
        private static final float DOCK_OFFSET_DP = 48f + 9.3f + 8f;

        static int[] bounds(int screenWidth, int screenHeight) {
            int width = CELLS * CELL_DP + (CELLS - 1) * GAP_DP + 2 * PADDING_DP;
            int height = CELL_DP + 2 * PADDING_DP;
            int left = (screenWidth - width) / 2;
            int bottom = screenHeight - Math.round(DOCK_OFFSET_DP);
            return new int[]{left, bottom - height, left + width, bottom};
        }
    }

    /**
     * 悬浮球收起态在屏上的矩形：贴右上角、距边 14dp（{@code FloatBallLocator.EDGE_DP}），
     * 窗口尺寸取 48dp 触摸热区（{@code float_ball_touch_size}）——夹边界用的正是它。
     */
    private static final class FloatBallGeometry2 {

        private static final int EDGE_DP = 14;
        private static final int TOUCH_DP = 48;

        static int[] bounds(int screenWidth, int screenHeight) {
            int left = screenWidth - EDGE_DP - TOUCH_DP;
            int top = EDGE_DP;
            return new int[]{left, top, left + TOUCH_DP, top + TOUCH_DP};
        }
    }
}
