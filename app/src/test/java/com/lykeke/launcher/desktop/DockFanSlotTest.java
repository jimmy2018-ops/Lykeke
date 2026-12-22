package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>派单点名的四件事逐条落在下面：
 * <ol>
 *   <li>容量规则含风扇（最多 1 个、可落盘可回读）；</li>
 *   <li>顺序表含风扇（设计器 / 重排能翻到它）；</li>
 *   <li>无读数降级为 {@code --}；</li>
 *   <li>确认键循环档位与底栏风量格同一口径。</li>
 * </ol>
 *
 * <p>纯 JVM 测试：只验数据、落盘串与静态纯函数，不实例化 View（工程无 Robolectric，
 */
public class DockFanSlotTest {

    /** 出厂落盘串：4 个纯动作槽。 */
    private static final String DEFAULT_PERSISTED =
            "action:camera360,action:home,action:media,action:apps";

    private InMemorySharedPreferences prefs;
    private NavBarController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        controller = newController();
    }

    private NavBarController newController() {
        return new NavBarController(SettingsStores.adapt(new StorageRepository(prefs)),
                CapabilityGate.forTest(19));
    }

    // ---------------- 1. 容量规则含风扇 ----------------

    /** 风量槽是读数型：全 Dock 最多 1 个，与温度槽同一裁量。 */
    @Test
    public void fanSlotIsCappedAtOne() {
        assertEquals("风量槽最多 1 个", 1,
                controller.maxCountOf(INavBarController.SLOT_TYPE_FAN));
        assertEquals("与温度槽同一档", controller.maxCountOf(INavBarController.SLOT_TYPE_CLIMATE),
                controller.maxCountOf(INavBarController.SLOT_TYPE_FAN));
    }

    /** 空底栏上能放下第一个风量槽。 */
    @Test
    public void firstFanSlotIsAccepted() {
        assertTrue("还没有风量槽时必须能加",
                controller.canAdd(INavBarController.SLOT_TYPE_FAN));
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_FAN));
        assertEquals(INavBarController.SLOT_TYPE_FAN, controller.typeAt(0));
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_FAN));
        assertFalse("加满之后不能再加", controller.canAdd(INavBarController.SLOT_TYPE_FAN));
    }

    /** 第二个风量槽被拒，且被拒时一个字节都不写盘。 */
    @Test
    public void secondFanSlotIsRejectedWithoutWriting() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_FAN));
        int commits = prefs.getCommitCount();

        assertFalse("已有风量槽就不能再加", controller.setSlotType(1, INavBarController.SLOT_TYPE_FAN));

        assertEquals("被拒绝时不得写盘", commits, prefs.getCommitCount());
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_FAN));
        assertEquals("被拒绝的那格仍是原类型",
                INavBarController.SLOT_TYPE_ACTION, controller.typeAt(1));
    }

    /** 风量槽与温度槽互不占用配额：两个读数可以同时存在。 */
    @Test
    public void fanAndClimateOccupiesSeparateQuotas() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_FAN));
        assertTrue("温度槽的配额没被风量槽吃掉",
                controller.setSlotType(1, INavBarController.SLOT_TYPE_CLIMATE));

        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_FAN));
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_CLIMATE));
    }

    /** 落盘 → 回读：类型必须原样回来，且它不带动作载荷。 */
    @Test
    public void fanSlotRoundTripsThroughStorage() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "fan:,action:home,action:media,action:apps").commit();

        NavBarController restored = newController();

        assertEquals(INavBarController.SLOT_TYPE_FAN, restored.typeAt(0));
        assertEquals("风量槽是读数型，没有可执行动作", null, restored.actionAt(0));
    }

    /** 「风量槽」是新增类型，最老的三类存档读回来不得多出它。 */
    @Test
    public void legacyArchiveDoesNotGainAFanSlot() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "action:camera360,clock:,action:media,lyric:").commit();

        NavBarController restored = newController();

        assertEquals(0, restored.countOf(INavBarController.SLOT_TYPE_FAN));
    }

    /** 风量槽带载荷是坏配置：整条回落出厂（读数据不带第二份真相）。 */
    @Test
    public void fanSlotWithPayloadFallsBackWholesale() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "fan:3,action:home,action:media,action:apps").commit();

        NavBarController restored = newController();

        assertEquals("脏配置必须整体回落默认", DEFAULT_PERSISTED, persistOf(restored));
    }

    /** 两个风量槽同样是坏配置。 */
    @Test
    public void duplicateFanSlotsFallBackWholesale() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "fan:,fan:,action:media,action:apps").commit();

        NavBarController restored = newController();

        assertEquals(DEFAULT_PERSISTED, persistOf(restored));
    }

    // ---------------- 2. 顺序表含风扇 ----------------

    /** 风量槽在统一顺序表里，且只登记一次。 */
    @Test
    public void fanSlotIsInTheCycleOrder() {
        int found = 0;
        int index = -1;
        for (int i = 0; i < INavBarController.SLOT_TYPE_ORDER.length; i++) {
            if (INavBarController.SLOT_TYPE_FAN.equals(INavBarController.SLOT_TYPE_ORDER[i])) {
                found++;
                index = i;
            }
        }
        assertEquals("顺序表里必须有且只有一个风量槽", 1, found);
        assertEquals("风量槽紧跟在温度槽之后（两者同为空调读数）",
                indexOf(INavBarController.SLOT_TYPE_CLIMATE) + 1, index);
    }

    /**
     * 设计器的上下键循环必须能翻到风量槽。
     *
     * <p>设计器读的是 {@code INavBarController.SLOT_TYPE_ORDER} 这一份表（
     * {@code DockDesignerTest#typeCyclesThroughAllNineTypesInOrder} 已逐档验过「下一档就是
     * 表里的下一个」），所以这里钉的是「表里风量槽紧跟在温度槽之后」这个位置关系；
     * 直接调 {@code DockDesigner.nextType} 是包内可见的，跨包测不到。
     */
    @Test
    public void designerCycleReachesTheFanSlot() {
        assertEquals("温度槽的下一档就是风量槽",
                INavBarController.SLOT_TYPE_FAN,
                INavBarController.SLOT_TYPE_ORDER[
                        indexOf(INavBarController.SLOT_TYPE_CLIMATE) + 1]);
        assertEquals("风量槽的下一档是图标",
                INavBarController.SLOT_TYPE_ICON,
                INavBarController.SLOT_TYPE_ORDER[
                        indexOf(INavBarController.SLOT_TYPE_FAN) + 1]);
    }

    /** 重排对话框的类型循环同样翻得到（它读同一份顺序表）。 */
    @Test
    public void reorderDialogCycleReachesTheFanSlot() {
        assertEquals(INavBarController.SLOT_TYPE_FAN,
                SlotReorderDialogState.nextType(1, INavBarController.SLOT_TYPE_CLIMATE, null));
    }

    // ---------------- 3. 无读数降级 ----------------

    /** 没有快照时显示占位，不冒充 0 档。 */
    @Test
    public void fanShowsPlaceholderWithoutState() {
        assertEquals("没快照必须显示占位，不许编 0 档", DockFanSlot.PLACEHOLDER,
                DockFanSlot.textOf(null, true));
        assertEquals("--", DockFanSlot.textOf(null, true));
    }

    /** 能力门不放行时哪怕有快照也不显示读数。 */
    @Test
    public void fanShowsPlaceholderWhenGateBlocked() {
        assertEquals("能力门不放行时不许显示读数", DockFanSlot.PLACEHOLDER,
                DockFanSlot.textOf(state(22f, 5), false));
    }

    /** 有快照时复用底栏风量组合格的格式化：纯档位数字。 */
    @Test
    public void fanReusesTheCombinationCellFormatting() {
        ClimateState state = state(22f, 5);
        assertEquals(DockClimateCell.valueText(DockClimateCell.KIND_FAN, state),
                DockFanSlot.textOf(state, true));
        assertEquals("5", DockFanSlot.textOf(state, true));
        assertEquals("0", DockFanSlot.textOf(state(22f, 0), true));
        assertEquals("7", DockFanSlot.textOf(state(22f, 7), true));
    }

    /** 占位串必须与风量组合格一致，否则同一辆车两个位置写法不同。 */
    @Test
    public void placeholderMatchesTheCombinationCell() {
        assertEquals(DockClimateCell.valueText(DockClimateCell.KIND_FAN, null),
                DockFanSlot.textOf(null, true));
        assertEquals(DockClimateCell.valueText(DockClimateCell.KIND_FAN, null),
                DockFanSlot.textOf(state(22f, 3), false));
    }

    // ---------------- 4. 确认键循环档位 ----------------

    /**
     * 确认键把档位往上加一档，到顶回零——与底栏风量格「点一下 = 循环」同一口径。
     *
     * <p>换算全在 {@code HvacBarMath.fanTarget(OP_TAP, ...)}：这里同时断言「值对」与
     * 「就是那个函数算出来的」，防止有人在槽位里另写一份「到顶回零」。
     */
    @Test
    public void confirmKeyCyclesTheFanLevel() {
        for (int level = ClimateState.FAN_MIN; level < ClimateState.FAN_MAX; level++) {
            assertEquals("第 " + level + " 档按一下要变成 " + (level + 1),
                    level + 1, DockFanSlot.nextLevel(level));
        }
        assertEquals("到顶回零", ClimateState.FAN_MIN, DockFanSlot.nextLevel(ClimateState.FAN_MAX));
    }

    /** 循环换算必须与底栏风量格用的是同一个函数，不许另写一份。 */
    @Test
    public void cycleUsesTheSameMathAsTheCombinationCell() {
        for (int level = ClimateState.FAN_MIN; level <= ClimateState.FAN_MAX; level++) {
            assertEquals("档位 " + level + " 的换算必须与空调快控条一致",
                    com.lykeke.launcher.climate.HvacBarMath.fanTarget(
                            com.lykeke.launcher.climate.HvacBarMath.OP_TAP, level),
                    DockFanSlot.nextLevel(level));
        }
    }

    /**
     * 越界输入不许算出越界的档位（脏快照不能把写入口带出去改到 8 档 / 负数）。
     *
     * <p>这一条抓到过真缺陷：{@code HvacBarMath.fanTarget} 的循环口径假定入参合法，
     * 直接把 99 喂进去会算出 100，经 {@code setFanSpeed} 发到车上。
     * 现在入参先过 {@code ClimateState.clampFan}，循环只在合法区间里发生。
     */
    @Test
    public void cycleClampsOutOfRangeInput() {
        for (int dirty : new int[]{99, 8, -5, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            int next = DockFanSlot.nextLevel(dirty);
            assertTrue("入参 " + dirty + " 算出的 " + next + " 越界了",
                    next >= ClimateState.FAN_MIN && next <= ClimateState.FAN_MAX);
        }
        assertEquals("越界高值先钳到 7，再循环回零",
                ClimateState.FAN_MIN, DockFanSlot.nextLevel(99));
        assertEquals("越界低值先钳到 0，再循环到 1",
                1, DockFanSlot.nextLevel(-5));
    }

    // ---------------- 5. 槽位类型本身 ----------------

    /** 风量槽不是动作槽、不是图标槽，也不参与「一个动作只占一格」的去重。 */
    @Test
    public void fanSlotCarriesNoAction() {
        NavBarSlot fan = new NavBarSlot(INavBarController.SLOT_TYPE_FAN, "");
        assertFalse("风量槽不是动作槽", fan.isAction());
        assertFalse("风量槽不是图标槽", fan.isIcon());
        assertFalse("风量槽没有可执行动作", fan.hasAction());
    }

    /** 风量槽要出现在快捷行里：它不是「音乐动作」那个唯一例外。 */
    @Test
    public void fanSlotIsAQuickCell() {
        assertTrue("风量槽必须上屏",
                DockQuickSlotRow.isQuickCell(INavBarController.SLOT_TYPE_FAN, null));
        assertNotEquals("风量槽的位置与音乐动作无关",
                INavBarController.ACTION_MEDIA, INavBarController.SLOT_TYPE_FAN);
    }

    // ---------------- 辅助 ----------------

    private static int indexOf(String type) {
        for (int i = 0; i < INavBarController.SLOT_TYPE_ORDER.length; i++) {
            if (INavBarController.SLOT_TYPE_ORDER[i].equals(type)) {
                return i;
            }
        }
        return -1;
    }

    /** 只造一个够用的快照：温度与风量是本案唯一关心的两个字段。 */
    private static ClimateState state(float driverTemp, int fanLevel) {
        return new ClimateState(true, driverTemp, driverTemp, fanLevel,
                true, false, false, true, false, false, 0, 0, 0, 0);
    }

    private static String persistOf(NavBarController target) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < target.slotCount(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(target.typeAt(i)).append(':');
            String action = target.actionAt(i);
            sb.append(action == null ? "" : action);
        }
        return sb.toString();
    }
}
