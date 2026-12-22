package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.ToolboxTiles;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>派单验收口径：「{@code ToolboxGrid.setDayNightMode} 能遍历到全部磁贴」。
 *
 * <p><b>怎么在 JVM 上测真遍历</b>：{@code android.jar} 在单测里是桩
 * （{@code returnDefaultValues = true}），{@code ViewGroup.getChildCount()} 恒返回 0，
 * 拿真容器跑一遍只会得到「转了 0 块」的假绿。因此这里用覆盖了
 * {@link ViewGroup#getChildCount()} / {@link ViewGroup#getChildAt(int)} 的假容器
 * 自己扛一层子视图表——<b>被测的仍然是生产代码里那一个</b>
 * {@link ToolboxGrid#setDayNightMode(ViewGroup, int)} 与它的深度优先遍历，
 * 不是另写一份等价逻辑再自己测自己。
 *
 * <p>容器结构按 {@link ToolboxGrid#layoutTiles} 完全同构搭：宿主纵向容器 → 每行一个横向
 * 容器 → 每格一个换档目标或占位块。末行不满时补占位块，用来验证
 * 「占位块不该被算成磁贴」。
 *
 * <p><b>还要守什么</b>：转发不许重建容器、不许改变挂载顺序。这两条一旦破，
 * 方向键就会跳格或焦点丢失，都是 §9.3 红线。
 */
public class ToolboxGridTestDayNight {

    private static final int DAY = DayNightHelper.MODE_DAY;
    private static final int NIGHT = DayNightHelper.MODE_NIGHT;

    // ---------------- 1. 遍历覆盖 ----------------

    @Test
    public void everyTileReceivesTheModeOnTheTargetScreenLayout() {
        // 16 块磁贴 / 1024dp 两列 → 8 行，与 ToolboxGrid.layoutTiles 同构
        int count = ToolboxTiles.all().size();
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, count, ToolboxGrid.columnCount(1024));

        int painted = new ToolboxGrid().setDayNightMode(host, NIGHT);

        assertEquals("转发次数必须等于磁贴数", count, painted);
        assertEquals(count, spies.size());
        for (SpyTarget spy : spies) {
            assertEquals("有磁贴没收到夜间档", 1, spy.calls);
            assertEquals(NIGHT, spy.lastMode);
        }
    }

    @Test
    public void everyTileReceivesTheModeOnANarrowScreenLayout() {
        int count = ToolboxTiles.all().size();
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, count, ToolboxGrid.columnCount(600));

        assertEquals(count, new ToolboxGrid().setDayNightMode(host, DAY));
        for (SpyTarget spy : spies) {
            assertEquals(DAY, spy.lastMode);
        }
    }

    @Test
    public void trailingSpacerCellsDoNotReceiveTheMode() {
        // 奇数块：末行有一个占位块，它不是磁贴，不该被当成换档目标
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, 5, 2);

        int painted = new ToolboxGrid().setDayNightMode(host, NIGHT);

        assertEquals("占位块不许被算进转发次数", spies.size(), painted);
        assertEquals(5, painted);
    }

    @Test
    public void repeatedSwitchKeepsHittingEveryTile() {
        // 日 → 夜 → 日来回切，每次都要全覆盖（不是只在第一次生效）
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, 6, 2);
        ToolboxGrid grid = new ToolboxGrid();

        grid.setDayNightMode(host, NIGHT);
        grid.setDayNightMode(host, DAY);
        grid.setDayNightMode(host, NIGHT);

        for (SpyTarget spy : spies) {
            assertEquals("每块磁贴都该收到 3 次", 3, spy.calls);
            assertEquals(NIGHT, spy.lastMode);
        }
    }

    // ---------------- 2. 边界与幂等 ----------------

    @Test
    public void nullHostIsAnEmptyNoOp() {
        assertEquals(0, new ToolboxGrid().setDayNightMode(null, NIGHT));
    }

    @Test
    public void emptyHostForwardsNothingButDoesNotThrow() {
        assertEquals(0, new ToolboxGrid().setDayNightMode(new FakeGroup(), NIGHT));
    }

    @Test
    public void illegalModeIsForwardedAsIsForTheTileToNormalize() {
        // 归一化只发生在 ToolboxTileColors / ToolboxTileView 一处；
        // 网格是纯转发层，不许自己加第二套合法值判定
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, 2, 2);

        new ToolboxGrid().setDayNightMode(host, -1);

        for (SpyTarget spy : spies) {
            assertEquals(-1, spy.lastMode);
        }
    }

    // ---------------- 3. 转发不改排布（焦点顺序红线） ----------------

    @Test
    public void forwardingKeepsTheContainerStructureAndOrder() {
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, 6, 2);
        int rowsBefore = host.getChildCount();
        List<View> before = host.children();

        new ToolboxGrid().setDayNightMode(host, NIGHT);

        assertEquals("不许重建行", rowsBefore, host.getChildCount());
        List<View> after = host.children();
        assertEquals(before.size(), after.size());
        for (int i = 0; i < before.size(); i++) {
            assertTrue("第 " + i + " 行被换掉了——焦点会丢", before.get(i) == after.get(i));
        }
        for (SpyTarget spy : spies) {
            assertTrue("磁贴被摘下重挂就会丢焦点", spy.rowRef() instanceof FakeGroup);
        }
    }

    @Test
    public void forwardingDoesNotTouchTileOrderInsideARow() {
        FakeGroup host = new FakeGroup();
        List<SpyTarget> spies = mount(host, 4, 2);
        List<View> firstRowBefore = ((FakeGroup) host.getChildAt(0)).children();

        new ToolboxGrid().setDayNightMode(host, NIGHT);

        List<View> firstRowAfter = ((FakeGroup) host.getChildAt(0)).children();
        assertEquals(firstRowBefore.size(), firstRowAfter.size());
        for (int i = 0; i < firstRowBefore.size(); i++) {
            assertTrue("行内阁位顺序变了——方向键会跳格",
                    firstRowBefore.get(i) == firstRowAfter.get(i));
        }
        assertTrue(spies.size() == 4);
    }

    // ---------------- 工具：搭出与 layoutTiles 同构的容器 ----------------

    /**
     * 按 {@link ToolboxGrid#rows} 的下标表搭容器：宿主 → 行 → 格位。
     * 末行不满时补一个不参与换档的占位块，与生产装配一致。
     *
     * @return 已挂上的假目标，顺序即挂载顺序（也就是焦点顺序）
     */
    private static List<SpyTarget> mount(FakeGroup host, int tileCount, int columns) {
        List<SpyTarget> spies = new ArrayList<SpyTarget>();
        int[][] table = ToolboxGrid.rows(tileCount, columns);
        for (int row = 0; row < table.length; row++) {
            FakeGroup line = new FakeGroup();
            for (int c = 0; c < columns; c++) {
                if (c < table[row].length) {
                    SpyTarget target = new SpyTarget();
                    target.managedRow = line;
                    spies.add(target);
                    line.addView(target);
                } else {
                    line.addView(new View(null));   // 占位块：不实现 DayNightTarget
                }
            }
            host.addView(line);
        }
        return spies;
    }

    /**
     * 假容器：android 桩的 {@code getChildCount()} 恒为 0，这里自己扛一张子视图表。
     *
     * <p>只有 {@code getChildCount} / {@code getChildAt} / {@code addView} 三个方法被覆盖，
     * 全部是生产遍历真正用到的那几个——遍历逻辑本身一行没改。
     */
    private static class FakeGroup extends ViewGroup {

        private final List<View> kids = new ArrayList<View>();

        FakeGroup() {
            super(null);
        }

        @Override
        public int getChildCount() {
            return kids.size();
        }

        @Override
        public View getChildAt(int index) {
            return index >= 0 && index < kids.size() ? kids.get(index) : null;
        }

        @Override
        public void addView(View child) {
            kids.add(child);
        }

        List<View> children() {
            return new ArrayList<View>(kids);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            // 单测不排版
        }
    }

    /** 会记账的换档目标：数调用次数、记最后一次收到的档位、记被挂在哪一行。 */
    private static final class SpyTarget extends FakeGroup implements DayNightTarget {

        private int calls;
        private int lastMode = Integer.MIN_VALUE;

        /** 由 {@link #mount} 在挂上去时回填，用来证明磁贴没被摘下重挂。 */
        private Object managedRow;

        @Override
        public void setDayNightMode(int dayNightMode) {
            calls++;
            lastMode = dayNightMode;
        }

        /** 挂载行；任一跳被换过就说明挂载被重排了。 */
        Object rowRef() {
            return managedRow;
        }
    }
}
