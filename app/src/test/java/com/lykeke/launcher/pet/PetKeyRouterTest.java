package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/**
 *
 * <p><b>要钉死的是「方向键可达」</b>——派单验收写着「确认键能弹出菜单」。
 * 路由是纯函数，所以这里能逐键验，不必先造真窗口。
 */
public class PetKeyRouterTest {

    private static final int DOWN = KeyEvent.ACTION_DOWN;
    private static final int UP = KeyEvent.ACTION_UP;

    // ---------------- 移动态：每个键都认 ----------------

    @Test
    public void fourDirectionsMapToFourMoves() {
        assertEquals(PetKeyRouter.Action.MOVE_LEFT,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_LEFT, PetKeyRouter.Mode.MOVING));
        assertEquals(PetKeyRouter.Action.MOVE_RIGHT,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_RIGHT, PetKeyRouter.Mode.MOVING));
        assertEquals(PetKeyRouter.Action.MOVE_UP,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_UP, PetKeyRouter.Mode.MOVING));
        assertEquals(PetKeyRouter.Action.MOVE_DOWN,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_DOWN, PetKeyRouter.Mode.MOVING));
    }

    @Test
    public void confirmOpensTheExistingMenu() {
        // 派单验收：方向键可达，确认键能弹出菜单
        assertEquals(PetKeyRouter.Action.OPEN_MENU,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_CENTER, PetKeyRouter.Mode.MOVING));
        assertEquals("回车键与确认键同义", PetKeyRouter.Action.OPEN_MENU,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_ENTER, PetKeyRouter.Mode.MOVING));
        assertEquals("小键盘回车同义", PetKeyRouter.Action.OPEN_MENU,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_NUMPAD_ENTER, PetKeyRouter.Mode.MOVING));
    }

    @Test
    public void backLeavesMovingMode() {
        assertEquals(PetKeyRouter.Action.EXIT_MOVING,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_BACK, PetKeyRouter.Mode.MOVING));
        assertEquals("ESC 同义", PetKeyRouter.Action.EXIT_MOVING,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_ESCAPE, PetKeyRouter.Mode.MOVING));
    }

    @Test
    public void unknownKeysAreNotConsumedInMovingMode() {
        assertEquals("音量键不归桌宠管", PetKeyRouter.Action.NONE,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_VOLUME_UP, PetKeyRouter.Mode.MOVING));
        assertEquals("HOME 键不归桌宠管", PetKeyRouter.Action.NONE,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_HOME, PetKeyRouter.Mode.MOVING));
    }

    // ---------------- 常驻态与菜单态：一个键都不认 ----------------

    @Test
    public void collapsedModeConsumesNothing() {
        int[] keys = {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE,
        };
        for (int key : keys) {
            assertEquals("常驻态收不到任何键（否则会吃掉桌面方向键）",
                    PetKeyRouter.Action.NONE,
                    PetKeyRouter.actionOf(key, PetKeyRouter.Mode.COLLAPSED));
        }
    }

    @Test
    public void menuModeHandsEveryKeyBackToTheMenu() {
        assertEquals("菜单展开时方向键归菜单", PetKeyRouter.Action.NONE,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_DOWN, PetKeyRouter.Mode.MENU));
        assertEquals("确认键同样归菜单", PetKeyRouter.Action.NONE,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_CENTER, PetKeyRouter.Mode.MENU));
        assertEquals("返回键由菜单自己的监听器处理", PetKeyRouter.Action.NONE,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_BACK, PetKeyRouter.Mode.MENU));
    }

    @Test
    public void nullModeIsTreatedAsCollapsed() {
        assertEquals("null 态按常驻处理，不崩", PetKeyRouter.Action.NONE,
                PetKeyRouter.actionOf(KeyEvent.KEYCODE_DPAD_LEFT, null));
    }

    // ---------------- 沿与消费 ----------------

    @Test
    public void onlyTheDownEdgeExecutes() {
        assertTrue("按下沿执行", PetKeyRouter.isExecuteEdge(DOWN));
        assertFalse("抬起沿不执行（否则一次按键挪两格）", PetKeyRouter.isExecuteEdge(UP));
    }

    @Test
    public void bothEdgesAreConsumed() {
        // 抬起沿也必须消费：漏给系统会被转成一次点击，又挪一格
        assertTrue(PetKeyRouter.consumes(PetKeyRouter.Action.MOVE_LEFT));
        assertTrue(PetKeyRouter.consumes(PetKeyRouter.Action.OPEN_MENU));
        assertTrue(PetKeyRouter.consumes(PetKeyRouter.Action.EXIT_MOVING));
        assertFalse("NONE 不消费", PetKeyRouter.consumes(PetKeyRouter.Action.NONE));
        assertFalse("null 不消费", PetKeyRouter.consumes(null));
    }

    // ---------------- 位移算术 ----------------

    @Test
    public void moveArithmeticIsSignedCorrectly() {
        int step = 32;
        assertEquals(-step, PetKeyRouter.moveX(PetKeyRouter.Action.MOVE_LEFT, step));
        assertEquals(step, PetKeyRouter.moveX(PetKeyRouter.Action.MOVE_RIGHT, step));
        assertEquals(-step, PetKeyRouter.moveY(PetKeyRouter.Action.MOVE_UP, step));
        assertEquals(step, PetKeyRouter.moveY(PetKeyRouter.Action.MOVE_DOWN, step));
        assertEquals("横向动作不该有纵向位移", 0,
                PetKeyRouter.moveY(PetKeyRouter.Action.MOVE_LEFT, step));
        assertEquals("纵向动作不该有横向位移", 0,
                PetKeyRouter.moveX(PetKeyRouter.Action.MOVE_UP, step));
        assertEquals("开菜单不该挪位置", 0,
                PetKeyRouter.moveX(PetKeyRouter.Action.OPEN_MENU, step));
        assertEquals("开菜单不该挪位置", 0,
                PetKeyRouter.moveY(PetKeyRouter.Action.OPEN_MENU, step));
    }

    @Test
    public void stepScalesWithDensityAndNeverCollapsesToZero() {
        assertEquals("1x 密度 = 16 像素", 16, PetKeyRouter.stepPx(1f));
        assertEquals("2x 密度 = 32 像素", 32, PetKeyRouter.stepPx(2f));
        assertEquals("3x 密度 = 48 像素", 48, PetKeyRouter.stepPx(3f));
        assertEquals("密度未知时必须至少 1 像素（不能按了不动）", 1, PetKeyRouter.stepPx(0f));
        assertEquals("负密度也至少 1 像素", 1, PetKeyRouter.stepPx(-2f));
    }

    @Test
    public void stepIsWideEnoughToBeatAnyTouchSlop() {
        // 系统触摸溢出量在车机上实测约 8~24px；16dp 在任何密度下都更宽，
        // 所以「按一下」不会被误判成一格都没动
        assertTrue("步长必须明显大于触摸阈值", PetKeyRouter.stepPx(1f) >= 16);
        assertEquals("步长落在 8dp 栅格上", 0, PetKeyRouter.STEP_DP % 8);
    }

    @Test
    public void entryKeyIsTheMenuKey() {
        assertEquals("常驻态的入口键必须是 MENU", KeyEvent.KEYCODE_MENU, PetKeyRouter.KEY_ENTRY);
    }
}
