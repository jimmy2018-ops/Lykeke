package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>测的是「按键落到哪」</b>：对话框里四个键各管一件事（左右选格、上下换类型、
 * 确认提交、返回回滚），选中态与类型的推进全是整数运算。这些能算错的地方都在这里钉住，
 * 真机只需看「画出来是不是四行」。
 */
public class SlotReorderDialogStateTest {

    // ---------------- 1. 初始与边界 ----------------

    /** 四格：初始选中第 0 格。 */
    @Test
    public void startsOnFirstSlot() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(4, state.slotCount());
        assertEquals(0, state.selected());
    }

    /** 零格（控制器没接上）：没有选中，所有键都是 NONE。 */
    @Test
    public void emptyDockHasNoSelection() {
        SlotReorderDialogState state = new SlotReorderDialogState(0);
        assertEquals(-1, state.selected());
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.stepSelection(1));
        assertEquals(-1, state.moveTarget(1));
    }

    /** 负数格数按 0 处理，不崩。 */
    @Test
    public void negativeCountIsTreatedAsZero() {
        SlotReorderDialogState state = new SlotReorderDialogState(-5);
        assertEquals(0, state.slotCount());
        assertEquals(-1, state.selected());
    }

    // ---------------- 2. 左右选格：回绕 ----------------

    /** 右键走到底回绕到第 0 格（不是停在边界）。 */
    @Test
    public void rightKeyWrapsToFirst() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        for (int i = 0; i < 4; i++) {
            assertEquals(SlotReorderDialogState.ACTION_SELECTION, state.stepSelection(1));
        }
        assertEquals("按满四格必须回到第 0 格", 0, state.selected());
    }

    /** 左键从第 0 格回绕到最后一格。 */
    @Test
    public void leftKeyWrapsToLast() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_SELECTION, state.stepSelection(-1));
        assertEquals(3, state.selected());
    }

    /** 方向为 0 时不动，也不报「选中态变了」。 */
    @Test
    public void zeroDirectionDoesNothing() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.stepSelection(0));
        assertEquals(0, state.selected());
    }

    /** 直接选中：同一格不重复报变化（界面不会被无意义地重画）。 */
    @Test
    public void selectingSameSlotIsNoop() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.select(0));
        assertEquals(SlotReorderDialogState.ACTION_SELECTION, state.select(2));
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.select(2));
    }

    /** 越界选中被忽略。 */
    @Test
    public void selectingOutOfRangeIsIgnored() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        state.select(2);
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.select(9));
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.select(-1));
        assertEquals(2, state.selected());
    }

    // ---------------- 3. 上下换类型 ----------------

    /** 从「动作」往下换，第一档就是时间（SLOT_TYPE_ORDER 的第二项）。 */
    @Test
    public void downKeyMovesToNextTypeInOrder() {
        String next = SlotReorderDialogState.nextType(1, INavBarController.SLOT_TYPE_ACTION, null);
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, next);
    }

    /** 从「动作」往上换，回绕到顺序表末尾的「空位」。 */
    @Test
    public void upKeyWrapsToLastType() {
        String prev = SlotReorderDialogState.nextType(-1, INavBarController.SLOT_TYPE_ACTION, null);
        assertEquals(INavBarController.SLOT_TYPE_EMPTY, prev);
    }

    /** 已占满的类型要跳过：`clock` 不能再加时，向下换应跳过它。 */
    @Test
    public void occupiedTypesAreSkipped() {
        SlotReorderDialogState.Allowed allowed = new SlotReorderDialogState.Allowed() {
            @Override
            public boolean canAdd(String type) {
                return !INavBarController.SLOT_TYPE_CLOCK.equals(type);
            }
        };
        String next = SlotReorderDialogState.nextType(1, INavBarController.SLOT_TYPE_ACTION, allowed);
        assertEquals("时间已占满，必须跳到歌词", INavBarController.SLOT_TYPE_LYRIC, next);
    }

    /** 全部类型都不能加时返回 null（不动，也不报错）。 */
    @Test
    public void noAllowedTypeYieldsNull() {
        SlotReorderDialogState.Allowed blocked = new SlotReorderDialogState.Allowed() {
            @Override
            public boolean canAdd(String type) {
                return false;
            }
        };
        assertNull(SlotReorderDialogState.nextType(1, INavBarController.SLOT_TYPE_ACTION, blocked));
    }

    /** 只有一个类型可选且就是当前类型时，返回 null 而不是原地打转。 */
    @Test
    public void onlyCurrentTypeAllowedYieldsNull() {
        SlotReorderDialogState.Allowed onlyAction = new SlotReorderDialogState.Allowed() {
            @Override
            public boolean canAdd(String type) {
                return INavBarController.SLOT_TYPE_ACTION.equals(type);
            }
        };
        assertNull(SlotReorderDialogState.nextType(1, INavBarController.SLOT_TYPE_ACTION,
                onlyAction));
    }

    /** 方向为 0 时不动。 */
    @Test
    public void zeroDirectionYieldsNull() {
        assertNull(SlotReorderDialogState.nextType(0, INavBarController.SLOT_TYPE_ACTION, null));
    }

    /** 未知类型从第一档开始找，不抛异常。 */
    @Test
    public void unknownCurrentTypeStartsFromFirst() {
        String next = SlotReorderDialogState.nextType(1, "nope", null);
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, next);
    }

    /** 上下键走完整状态机：先算类型，再取走（取一次就清空）。 */
    @Test
    public void upDownKeyFillsPendingTypeOnce() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        int action = state.onKey(SlotReorderDialogState.KeyCodes.DOWN,
                INavBarController.SLOT_TYPE_ACTION, null);
        assertEquals(SlotReorderDialogState.ACTION_CONTENT, action);
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, state.consumePendingType());
        assertNull("取过一次就该清空", state.consumePendingType());
    }

    // ---------------- 4. 换位与选中跟随 ----------------

    /** 右键换位目标是下一格；左键是上一格。 */
    @Test
    public void moveTargetIsAdjacentSlot() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(1, state.moveTarget(1));
        state.select(2);
        assertEquals(1, state.moveTarget(-1));
        assertEquals(3, state.moveTarget(1));
    }

    /** 边界不换位（返回 -1），由调用方吃掉按键。 */
    @Test
    public void moveTargetAtEdgesIsMinusOne() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals("第 0 格不能再往左换", -1, state.moveTarget(-1));
        state.select(3);
        assertEquals("最后一格不能再往右换", -1, state.moveTarget(1));
    }

    /** 换位后选中态跟过去，用户感觉是「拿着这一格在走」。 */
    @Test
    public void selectionFollowsMovedSlot() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_CONTENT, state.followMove(2));
        assertEquals(2, state.selected());
    }

    /** 越界的跟随目标被忽略。 */
    @Test
    public void followMoveOutOfRangeIsIgnored() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_NONE, state.followMove(9));
        assertEquals(0, state.selected());
    }

    // ---------------- 5. 确认 / 返回 ----------------

    /** 确认键与返回键各产出对应的面板动作。 */
    @Test
    public void confirmAndBackMapToCommitAndCancel() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_COMMIT,
                state.onKey(SlotReorderDialogState.KeyCodes.CONFIRM,
                        INavBarController.SLOT_TYPE_ACTION, null));
        assertEquals(SlotReorderDialogState.ACTION_CANCEL,
                state.onKey(SlotReorderDialogState.KeyCodes.BACK,
                        INavBarController.SLOT_TYPE_ACTION, null));
    }

    /** 未映射的键（例如菜单键）返回 NONE，由调用方另行处理。 */
    @Test
    public void unmappedKeyIsNone() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        assertEquals(SlotReorderDialogState.ACTION_NONE,
                state.onKey(999, INavBarController.SLOT_TYPE_ACTION, null));
    }

    // ---------------- 6. 读数文案 ----------------

    /** 每格的读数：四格都有名字，越界给「空位」。 */
    @Test
    public void labelsCoverEverySlot() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        SlotReorderDialogState.TypeLabel labels = new SlotReorderDialogState.TypeLabel() {
            @Override
            public String labelOf(String type) {
                if (INavBarController.SLOT_TYPE_CLOCK.equals(type)) {
                    return "时间";
                }
                return type == null ? "空位" : "动作";
            }
        };
        List<String> shown = state.labelsOf(new String[]{
                INavBarController.SLOT_TYPE_ACTION, INavBarController.SLOT_TYPE_CLOCK,
                null, null}, labels);
        assertEquals(Arrays.asList("动作", "时间", "空位", "空位"), shown);
    }

    /** 选中读数带「第几格 / 共几格」，方向键连按时用户知道还有多远到头。 */
    @Test
    public void selectionLabelShowsPosition() {
        SlotReorderDialogState state = new SlotReorderDialogState(4);
        state.select(2);
        SlotReorderDialogState.TypeLabel labels = new SlotReorderDialogState.TypeLabel() {
            @Override
            public String labelOf(String type) {
                return "时间";
            }
        };
        String text = state.selectionLabel(INavBarController.SLOT_TYPE_CLOCK, labels);
        assertTrue(text.contains("第 3 格"));
        assertTrue(text.contains("时间"));
    }

    /** 没有选中时读数为空串。 */
    @Test
    public void selectionLabelEmptyWithoutSelection() {
        SlotReorderDialogState state = new SlotReorderDialogState(0);
        assertEquals("", state.selectionLabel(INavBarController.SLOT_TYPE_ACTION, null));
    }

    /** 空槽位表返回空清单；类型表比槽位短时，缺的格子给「空位」。 */
    @Test
    public void labelsPadMissingTypesAsEmpty() {
        assertEquals(0, new SlotReorderDialogState(0).labelsOf(null, null).size());
        List<String> shown = new SlotReorderDialogState(4)
                .labelsOf(new String[]{INavBarController.SLOT_TYPE_ACTION}, null);
        assertEquals(4, shown.size());
        assertEquals("空位", shown.get(3));
    }

    @Test
    public void typeOrderIsRegistered() {
        assertTrue(INavBarController.SLOT_TYPE_ORDER.length >= 8);
        assertTrue("早期迭代补了风量槽，顺序表至少 9 档",
                INavBarController.SLOT_TYPE_ORDER.length >= 9);
        assertFalse(INavBarController.SLOT_TYPE_ORDER[0].isEmpty());
    }
}
