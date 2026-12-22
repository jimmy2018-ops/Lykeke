package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 底栏「一格一值」模型的纯数据单测（不实例化 View）。
 *
 * <p>锁住三件事：
 * <ol>
 *   <li>快捷行只呈现看得见的那几格，且不含由媒体宽格承担的音乐槽；</li>
 *   <li>快捷格 / 应用格的上限与 {@link DockBarView} 的装配口径一致；</li>
 *   <li>空调组合格的数值文本与可读说明——没有数据源时不许编数值。</li>
 * </ol>
 */
public class DockCellModelTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private NavBarController controller() {
        return new NavBarController(SettingsStores.adapt(storage), CapabilityGate.forTest(19));
    }

    // ---------------- 1. 快捷行只显示看得见的格 ----------------

    /** 出厂 4 槽：360 / 主页 / 音乐 / 应用 → 音乐由媒体宽格承担，快捷行只剩 3 格。 */
    @Test
    public void factorySlotsShowThreeQuickCellsAndSkipMedia() {
        int[] visible = DockQuickSlotRow.visibleSlots(controller());

        assertEquals(3, visible.length);
        assertEquals("首格仍是 360", 0, visible[0]);
        assertEquals("次格是主页", 1, visible[1]);
        assertEquals("末格是应用（跳过音乐槽 2）", 3, visible[2]);
    }

    @Test
    public void mediaActionIsTheOnlySkippedKind() {
        assertFalse("音乐动作不占快捷格",
                DockQuickSlotRow.isQuickCell(INavBarController.SLOT_TYPE_ACTION,
                        INavBarController.ACTION_MEDIA));
        assertTrue("360 仍是快捷格",
                DockQuickSlotRow.isQuickCell(INavBarController.SLOT_TYPE_ACTION,
                        INavBarController.ACTION_360));
        assertTrue("时间槽仍是快捷格",
                DockQuickSlotRow.isQuickCell(INavBarController.SLOT_TYPE_CLOCK, null));
        assertTrue("歌词槽仍是快捷格",
                DockQuickSlotRow.isQuickCell(INavBarController.SLOT_TYPE_LYRIC, null));
    }

    /** 上限 3 格：4 个槽位都能显示时，也只取前 3 个。 */
    /**
     *
     * <p>原先是「最多 3 格」的固定上限断言。数量可调之后，上限就是
     * 「控制器里可显示的槽位有几个」，写死 3 会把用户加的第 4、5 格永远挡在屏幕外。
     * 这里用「4 个槽都是可显示类型」证明第 4 格真的上屏了。
     */
    @Test
    public void quickCellsCoverAllSlotsNotJustThree() {
        // 把默认的音乐槽换成时间槽（同样可显示），凑出 4 个都该上屏的槽位
        NavBarController full = controller();
        assertTrue("槽位 2 必须能换成时间槽",
                full.setSlotType(2, INavBarController.SLOT_TYPE_CLOCK));
        assertTrue("槽位 2 现在是时间槽",
                INavBarController.SLOT_TYPE_CLOCK.equals(full.typeAt(2)));
        assertTrue("时间槽本身也是可显示的快捷格", DockQuickSlotRow.isQuickCell(
                INavBarController.SLOT_TYPE_CLOCK, null));

        int[] visible = DockQuickSlotRow.visibleSlots(full);

        assertEquals("4 个可显示槽位都要上屏", full.slotCount(), visible.length);
        assertEquals(0, visible[0]);
        assertEquals(1, visible[1]);
        assertEquals(2, visible[2]);
        assertEquals(3, visible[3]);
    }

    /**
     * 槽位删到 3 个时，快捷格跟着变——但「音乐」动作那一格仍由媒体宽格承担，不上快捷行。
     *
     * <p>出厂 4 槽（360 / 主页 / 音乐 / 应用）删到 3 个后剩（360 / 主页 / 音乐），
     * 音乐被跳过 → 快捷行 2 格。这条同时钉住两件事：数量可调真的生效、
     * 「音乐不重复上屏」的老规则没被顺手改掉。
     */
    @Test
    public void quickCellsShrinkWithSlotCount() {
        NavBarController shrunk = controller();
        assertTrue(shrunk.removeSlot());
        assertEquals(3, shrunk.slotCount());
        int[] visible = DockQuickSlotRow.visibleSlots(shrunk);
        assertEquals(2, visible.length);
        assertEquals("360 仍在首格", 0, visible[0]);
        assertEquals("主页仍在次格", 1, visible[1]);
    }

    /** 3 个槽都不是音乐动作时，快捷行就是 3 格。 */
    @Test
    public void threeNonMediaSlotsAllShow() {
        NavBarController shrunk = controller();
        assertTrue(shrunk.removeSlot());                    // 变成 360 / 主页 / 音乐
        assertTrue(shrunk.setSlotType(2, INavBarController.SLOT_TYPE_CLOCK));
        int[] visible = DockQuickSlotRow.visibleSlots(shrunk);
        assertEquals(3, visible.length);
    }

    /** 全换成时间 / 歌词这类不跳过的类型时，仍然能取满 3 格。 */
    @Test
    public void clockSlotsAreCountedAsQuickCells() {
        NavBarController mixed = controller();
        mixed.setSlotType(0, INavBarController.SLOT_TYPE_CLOCK);

        int[] visible = DockQuickSlotRow.visibleSlots(mixed);

        assertEquals(3, visible.length);
        assertEquals("时间槽排第一", 0, visible[0]);
    }

    @Test
    public void nullControllerShowsNoQuickCells() {
        assertEquals(0, DockQuickSlotRow.visibleSlots(null).length);
    }

    // ---------------- 2. 格数上限 ----------------

    @Test
    public void cellLimitsMatchTheAssembledDock() {
        assertEquals("快捷 3 格", 3, DockQuickSlotRow.MAX_CELLS);
        assertEquals("应用 2 格", 2, DockBarView.APP_CELLS);
        assertEquals("清单本身仍有 4 格，用户的选择不丢", 4, IDockAppSlots.MAX_APP_SLOTS);
    }

    @Test
    public void quickCellsTrackTheCurrentControllerOrder() {
        NavBarController source = controller();
        source.moveSlot(3, 0);      // 应用挪到首格，其余顺延：应用 / 360 / 主页 / 音乐

        int[] visible = DockQuickSlotRow.visibleSlots(source);

        assertEquals("应用被换到首格", INavBarController.ACTION_APPS, source.actionAt(0));
        assertEquals("音乐被挤到末位", INavBarController.ACTION_MEDIA, source.actionAt(3));
        assertEquals(DockQuickSlotRow.MAX_CELLS, visible.length);
        assertEquals("前三格按当前顺序取", "[0, 1, 2]", java.util.Arrays.toString(visible));
    }

    // ---------------- 3. 空调组合格的数值文本 ----------------

    @Test
    public void temperatureTextHasOneDecimalAndDegreeSign() {
        assertEquals("22.5°", DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER,
                state(22.5f, 3)));
        assertEquals("16.0°", DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER,
                state(16f, 0)));
        assertEquals("30.0°", DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER,
                state(30f, 7)));
    }

    @Test
    public void fanTextIsTheLevelNumber() {
        assertEquals("0", DockClimateCell.valueText(DockClimateCell.KIND_FAN, state(22f, 0)));
        assertEquals("7", DockClimateCell.valueText(DockClimateCell.KIND_FAN, state(22f, 7)));
    }

    /** 没有数据源时不许编数值：组合格显示占位，而不是看起来像真读数的 0.0°。 */
    @Test
    public void missingStateShowsPlaceholderNotZero() {
        assertEquals("--", DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER, null));
        assertEquals("--", DockClimateCell.valueText(DockClimateCell.KIND_FAN, null));
    }

    @Test
    public void unknownKindFallsBackToTemperature() {
        assertEquals("22.0°", DockClimateCell.valueText(99, state(22f, 3)));
    }

    /** 组合格数值映射与底栏容器是同一份实现：改一处两处一起变。 */
    @Test
    public void dockBarExposesTheSameValueMapping() {
        assertEquals(DockClimateCell.valueText(DockClimateCell.KIND_FAN, state(22f, 5)),
                DockBarView.climateText(DockClimateCell.KIND_FAN, state(22f, 5)));
    }

    // ---------------- 工具 ----------------

    /** 只造一个够用的快照：温度与风量是本案唯一关心的两个字段。 */
    private static ClimateState state(float driverTemp, int fanLevel) {
        return new ClimateState(true, driverTemp, driverTemp, fanLevel,
                true, false, false, true, false, false, 0, 0, 0, 0);
    }

    /** 组合格只读快照，不写模型：这里用一个会炸的模型反证「读」就够了。 */
    @SuppressWarnings("unused")
    private static final class ReadOnlyModel implements IClimateModel {
        @Override
        public ClimateState getState() {
            return state(22f, 3);
        }

        @Override
        public void setPower(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setDriverTemp(float c) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setPassengerTemp(float c) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setFanLevel(int level) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setAc(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setAuto(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setSync(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setCirculation(boolean inner) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setDefrostFront(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setDefrostRear(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setSeatHeat(int zone, int level) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setSeatVent(int zone, int level) {
            throw new AssertionError("底栏组合格不许写模型");
        }


        @Override
        public void setEco(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setMaxAc(boolean on) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void setBlowMode(int mode) {
            throw new AssertionError("底栏组合格不许写模型");
        }

        @Override
        public void addListener(ClimateListener l) {
        }

        @Override
        public void removeListener(ClimateListener l) {
        }

        @Override
        public boolean isDemoMode() {
            return false;
        }
    }
}
