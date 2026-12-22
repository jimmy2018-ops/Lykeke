package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.designer.TileRowCursor;

import org.junit.Before;
import org.junit.Test;

/**
 * 设计器按键分流（{@link DesignerKeyRoute}）单测。
 *
 * <p><b>为什么这个类值得单测</b>：它决定「这一下按键归 Dock 层、搬移段还是磁贴段」。
 * 分流错了不会崩、不会有异常，只会表现为「按了键结果动的是别处」——正是最难受查的那类问题。
 * 本类无状态、只依赖 {@link DesignerKeyRoute.Target}，因此可以给一个记录型假目标，
 * 逐条钉住「哪个键落到哪个出口、越了几次界」。
 *
 * <p>覆盖本轮验收要求的第三条：<b>方向键能遍历新增控件所在的层</b>——
 * Dock 编辑层只要开着，四个方向键与确认 / 返回键都必须被它吃掉，不能漏到磁贴段。
 */
public class DesignerKeyRouteTest {

    /** 假目标：记下每一次被调到的出口，其余一律返回 false 交回系统。 */
    private static final class RecordingTarget implements DesignerKeyRoute.Target {

        boolean dockEditing;
        boolean carrying;
        int dockKeys;
        int cursorMoves;
        int steps;
        int nudges;
        int toggles;
        int cycles;
        int carryBegins;
        int drops;
        int carryCancels;
        int saves;
        int cancels;
        int redraws;

        @Override
        public boolean isDockEditing() {
            return dockEditing;
        }

        @Override
        public boolean handleDockKey(int keyCode) {
            dockKeys++;
            return true;
        }

        @Override
        public boolean isCarrying() {
            return carrying;
        }

        @Override
        public boolean moveCursor(TileRowCursor.Move move) {
            cursorMoves++;
            return true;
        }

        @Override
        public void dropCarry() {
            drops++;
        }

        @Override
        public void cancelCarry() {
            carryCancels++;
        }

        @Override
        public boolean stepSelection(int direction) {
            steps++;
            return true;
        }

        @Override
        public boolean nudgeSelection(int direction) {
            nudges++;
            return true;
        }

        @Override
        public boolean toggleSelected() {
            toggles++;
            return true;
        }

        @Override
        public boolean cycleSize() {
            cycles++;
            return true;
        }

        @Override
        public boolean beginCarry() {
            carryBegins++;
            return true;
        }


        boolean styling;
        int styleBegins;
        int styleSteps;
        int styleExits;

        @Override
        public boolean isStyling() {
            return styling;
        }

        @Override
        public boolean beginStyling() {
            styleBegins++;
            styling = true;
            return true;
        }

        @Override
        public boolean styleStep(int direction, boolean vertical) {
            styleSteps++;
            return true;
        }

        @Override
        public void exitStyling() {
            styleExits++;
            styling = false;
        }

        @Override
        public void saveAndExit() {
            saves++;
        }

        @Override
        public void cancelAndExit() {
            cancels++;
        }

        @Override
        public void redraw() {
            redraws++;
        }


        int pageSteps;
        /** 最后一次收到的翻页方向；0 表示还没收到过。 */
        int lastPageDirection;
        /** 翻页是否被允许（模拟编辑态拦页）。 */
        boolean pageAllowed = true;

        @Override
        public boolean stepPage(int direction) {
            if (!pageAllowed) {
                return false;
            }
            pageSteps++;
            lastPageDirection = direction;
            return true;
        }


        /** 清单开着吗。 */
        boolean pickerOpen;
        /** 清单被收起过几次。 */
        int pickerCloses;

        @Override
        public boolean isPickerOpen() {
            return pickerOpen;
        }

        @Override
        public void closePicker() {
            pickerCloses++;
            pickerOpen = false;
        }
    }

    private DesignerKeyRoute route;
    private RecordingTarget target;

    @Before
    public void setUp() {
        route = new DesignerKeyRoute();
        target = new RecordingTarget();
    }

    // ---------------- Dock 层优先 ----------------

    @Test
    public void dockLayerSwallowsEveryArrowAndConfirmKey() {
        target.dockEditing = true;
        int[] dockKeys = {
                android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN,
                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
                android.view.KeyEvent.KEYCODE_BACK,
        };
        for (int key : dockKeys) {
            assertTrue("Dock 层开着时 " + key + " 必须归它",
                    route.onKeyDown(key, keyDown(key), target));
        }
        assertTrue("七个键都落到了 Dock 层", target.dockKeys == dockKeys.length);
        assertTrue("磁贴段一个键都不该收到", target.steps == 0 && target.nudges == 0);
    }

    @Test
    public void dockLayerDoesNotStealMenuLongPress() {
        target.dockEditing = true;
        assertFalse("Dock 层没有长按语义，交回系统",
                route.onKeyLongPress(android.view.KeyEvent.KEYCODE_MENU, target));
        assertTrue("也不该顺手拿起磁贴", target.carryBegins == 0);
    }

    // ---------------- 磁贴段 ----------------

    @Test
    public void tileSegmentRoutesArrowsToSelectionAndNudge() {
        route.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_DOWN,
                keyDown(android.view.KeyEvent.KEYCODE_DPAD_DOWN), target);
        route.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                keyDown(android.view.KeyEvent.KEYCODE_DPAD_LEFT), target);
        route.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                keyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT), target);
        assertTrue("下键换选中", target.steps == 1);
        assertTrue("左右键各一次移格 / 换位", target.nudges == 2);
    }

    @Test
    public void backKeyCancelsTheEditThroughTheTarget() {
        assertTrue(route.onKeyDown(android.view.KeyEvent.KEYCODE_BACK,
                keyDown(android.view.KeyEvent.KEYCODE_BACK), target));
        assertTrue(target.cancels == 1);
        assertTrue("返回键不该被 Dock 层或搬移段先吃掉", target.dockKeys == 0);
    }

    @Test
    public void menuShortPressSavesOnlyWhenNotCarrying() {
        android.view.KeyEvent up = keyUp(android.view.KeyEvent.KEYCODE_MENU);
        assertTrue("菜单键短按 = 确认并保存", route.onKeyUp(
                android.view.KeyEvent.KEYCODE_MENU, up, target));
        assertTrue(target.saves == 1);

        target.saves = 0;
        target.carrying = true;
        assertFalse("搬移段里抬起不保存，用户还要按确认键放下",
                route.onKeyUp(android.view.KeyEvent.KEYCODE_MENU, up, target));
        assertTrue(target.saves == 0);
    }

    @Test
    public void dockEditDoesNotSaveOnMenuKeyUp() {
        target.dockEditing = true;
        assertFalse(route.onKeyUp(android.view.KeyEvent.KEYCODE_MENU,
                keyUp(android.view.KeyEvent.KEYCODE_MENU), target));
        assertTrue("Dock 层的确认键语义在它自己那边，不走磁贴段的菜单键", target.saves == 0);
    }

    /**
     * 构造一个「按下后立刻抬起」的事件：downTime 与 eventTime 取同一个常量，
     * 差值 0，必然小于任何长按阈值。
     *
     * <p><b>为什么写死时间戳而不用 {@code SystemClock.uptimeMillis()}</b>：JVM 单测里
     * {@code android.jar} 的方法体是空壳（返回 0），而 {@link android.view.KeyEvent} 的 5 参构造
     * 会自己再调一次 {@code uptimeMillis()} 补缺省值——两边都拿到 0 时，事件看起来像
     * 「按住了一整个纪元」，短按分支永远走不到（本条单测第一版就是这么红的）。
     * 写死一对常量，验的才是真逻辑，不是桩返回值。
     */
    private static android.view.KeyEvent keyDown(int keyCode) {
        return new android.view.KeyEvent(1000L, 1000L, android.view.KeyEvent.ACTION_DOWN,
                keyCode, 0);
    }

    private static android.view.KeyEvent keyUp(int keyCode) {
        return new android.view.KeyEvent(1000L, 1000L, android.view.KeyEvent.ACTION_UP,
                keyCode, 0);
    }


    @Test
    public void longPressUpEntersStyleSegment() {
        assertTrue("长按上键应进样式段",
                route.onKeyLongPress(android.view.KeyEvent.KEYCODE_DPAD_UP, target));
        assertTrue("进段回调必须被调到一次", target.styleBegins == 1);
        assertTrue("进段后状态位也要跟着变", target.styling);
    }

    @Test
    public void styleSegmentMapsArrowsToItemAndValue() {
        target.styling = true;
        int[] arrows = {
                android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN,
                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
        };
        for (int key : arrows) {
            assertTrue("样式段里 " + key + " 必须由 styleStep 接管",
                    route.onKeyDown(key, keyDown(key), target));
        }
        assertTrue("四个方向键各一次", target.styleSteps == arrows.length);
        assertTrue("样式段里不该再去换选中磁贴", target.steps == 0);
        assertTrue("样式段里不该再去移格 / 换位", target.nudges == 0);
    }

    @Test
    public void styleSegmentConfirmExitsInsteadOfTogglingVisibility() {
        target.styling = true;
        assertTrue(route.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                keyDown(android.view.KeyEvent.KEYCODE_DPAD_CENTER), target));
        assertTrue("确认键在样式段里是「改完了」，不是切显隐", target.toggles == 0);
        assertTrue("退出回调被调到一次", target.styleExits == 1);
    }

    @Test
    public void styleSegmentBackExitsInsteadOfCancellingTheWholeEdit() {
        target.styling = true;
        assertTrue(route.onKeyDown(android.view.KeyEvent.KEYCODE_BACK,
                keyDown(android.view.KeyEvent.KEYCODE_BACK), target));
        assertTrue("返回键先退样式段，不该一把放弃整个编辑", target.cancels == 0);
        assertTrue(target.styleExits == 1);
    }

    @Test
    public void styleSegmentSwallowsMenuKeySoItCannotSaveHalfway() {
        target.styling = true;
        assertTrue("样式段里菜单键不生效（否则会带着半截改动存盘）",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_MENU,
                        keyDown(android.view.KeyEvent.KEYCODE_MENU), target));
        assertFalse("抬起也不该保存", route.onKeyUp(android.view.KeyEvent.KEYCODE_MENU,
                keyUp(android.view.KeyEvent.KEYCODE_MENU), target));
        assertTrue("一次保存都不该发生", target.saves == 0);
    }

    @Test
    public void styleSegmentHasNoSecondLongPressMeaning() {
        target.styling = true;
        assertFalse("样式段里长按上键不该再进一次样式段",
                route.onKeyLongPress(android.view.KeyEvent.KEYCODE_DPAD_UP, target));
        assertFalse("也不该顺手拿起磁贴",
                route.onKeyLongPress(android.view.KeyEvent.KEYCODE_MENU, target));
    }

    @Test
    public void dockLayerWinsOverStyleSegment() {
        target.dockEditing = true;
        target.styling = true;
        assertTrue(route.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                keyDown(android.view.KeyEvent.KEYCODE_DPAD_LEFT), target));
        assertTrue("Dock 层优先级最高", target.dockKeys == 1);
        assertTrue("样式段一个键都不该收到", target.styleSteps == 0);
    }


    @Test
    public void pageKeysFlipPagesInTheTileSegment() {
        assertTrue("PAGE_DOWN = 下一页",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN,
                        keyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN), target));
        assertTrue("PAGE_UP = 上一页",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_UP,
                        keyDown(android.view.KeyEvent.KEYCODE_PAGE_UP), target));
        assertTrue("两次都落到 stepPage", target.pageSteps == 2);
        assertTrue("方向：先 +1 后 -1", target.lastPageDirection == -1);
    }

    @Test
    public void pageKeysDoNotStealAnyOtherSegment() {
        route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN,
                keyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN), target);
        assertTrue("翻页不该换选中磁贴", target.steps == 0);
        assertTrue("翻页不该移格 / 换位", target.nudges == 0);
        assertTrue("翻页不该切显隐", target.toggles == 0);
        assertTrue("翻页不该进样式段", target.styleSteps == 0);
    }

    @Test
    public void dockLayerOwnsPageKeysWhenDockEditing() {
        target.dockEditing = true;
        assertTrue("Dock 编辑态下翻页键仍归 Dock 层",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN,
                        keyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN), target));
        assertTrue("落到 Dock 层的出口", target.dockKeys == 1);
        assertTrue("绝不该换页", target.pageSteps == 0);
    }

    @Test
    public void carryingSegmentSwallowsPageKeys() {
        target.carrying = true;
        assertTrue("搬移段里其它键一律吞掉（含翻页键）",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN,
                        keyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN), target));
        assertTrue("搬移段里不换页", target.pageSteps == 0);
    }

    @Test
    public void stylingSegmentSwallowsPageKeys() {
        target.styling = true;
        assertTrue("样式段里其它键一律吞掉（含翻页键）",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_UP,
                        keyDown(android.view.KeyEvent.KEYCODE_PAGE_UP), target));
        assertTrue("样式段里不换页", target.pageSteps == 0);
    }

    @Test
    public void stepPageRefusalFallsBackToTheSystem() {
        target.pageAllowed = false;
        assertFalse("编辑态拦页时交回系统，不假装换了一页",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN,
                        keyDown(android.view.KeyEvent.KEYCODE_PAGE_DOWN), target));
        assertTrue(target.pageSteps == 0);
    }

    @Test
    public void unrelatedKeysAreStillNotConsumed() {
        assertFalse("没归任何一段的键仍交回系统",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_A,
                        keyDown(android.view.KeyEvent.KEYCODE_A), target));
    }


    /**
     * 清单开着时返回键收清单，<b>不能</b>顺手把整个编辑态也退了。
     *
     * <p>这两件事对用户是两级：先关清单，再按一次才退出编辑。混成一次，
     * 用户在清单里按返回会连编辑一起丢——而他刚才可能只是加错了一张卡。
     */
    @Test
    public void pickerConsumesBackAndLeavesEditingAlone() {
        target.pickerOpen = true;
        assertTrue("清单开着时返回键归清单",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_BACK,
                        keyDown(android.view.KeyEvent.KEYCODE_BACK), target));
        assertTrue("清单被收起一次", target.pickerCloses == 1);
        assertTrue("不该顺手退出编辑态", target.cancels == 0);
    }

    /**
     * 清单开着时方向键交回系统，让清单自己的焦点链吃。
     *
     * <p>为什么不是「清单吞掉方向键」：清单是一列 {@code focusable} 的行，
     * 上下键的遍历由平台焦点链负责。这里若返回 true，方向键就再也走不到那些行上，
     * 旋钮用户看着五项却一项都选不中。
     */
    @Test
    public void pickerLetsDpadThroughToItsOwnFocusChain() {
        target.pickerOpen = true;
        assertFalse("上键交回系统",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_DOWN,
                        keyDown(android.view.KeyEvent.KEYCODE_DPAD_DOWN), target));
        assertTrue("方向键不该改选中磁贴", target.steps == 0);
        assertTrue("也不该收清单", target.pickerCloses == 0);
    }

    /** 清单开着时，其它键（菜单 / 翻页）一律吞掉：一次操作只允许一种语义。 */
    @Test
    public void pickerSwallowsUnrelatedKeys() {
        target.pickerOpen = true;
        assertTrue("菜单键被吞",
                route.onKeyDown(android.view.KeyEvent.KEYCODE_MENU,
                        keyDown(android.view.KeyEvent.KEYCODE_MENU), target));
        assertTrue("不搬移", target.carryBegins == 0);
        assertTrue("不存盘", target.saves == 0);
        assertTrue("不换页", target.pageSteps == 0);
    }
}
