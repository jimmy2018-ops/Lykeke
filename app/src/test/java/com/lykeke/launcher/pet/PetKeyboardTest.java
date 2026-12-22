package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>用假宿主记账，因此「确认键真的会去调 expandMenu」「方向键真的会去 moveBy」
 * 这些**接线**（而不只是路由表）都能在 JVM 上验。
 */
public class PetKeyboardTest {

    private static final int DOWN = KeyEvent.ACTION_DOWN;
    private static final int UP = KeyEvent.ACTION_UP;

    /** 假宿主：只记账，不碰窗口。 */
    private static final class FakeHost implements PetKeyboard.Host {
        boolean menuExpanded;
        boolean moving;
        int menuOpens;
        int enters;
        int exits;
        final List<int[]> moves = new ArrayList<int[]>();
        float density = 2f;

        @Override
        public boolean isMenuExpanded() {
            return menuExpanded;
        }

        @Override
        public boolean isMovingMode() {
            return moving;
        }

        @Override
        public void enterMovingMode() {
            enters++;
            moving = true;
        }

        @Override
        public void exitMovingMode() {
            exits++;
            moving = false;
        }

        @Override
        public void expandMenu() {
            menuOpens++;
        }

        @Override
        public void moveBy(int dx, int dy) {
            moves.add(new int[]{dx, dy});
        }

        @Override
        public float density() {
            return density;
        }
    }

    private FakeHost host;
    private PetKeyboard keyboard;

    private PetKeyboard movingKeyboard() {
        host = new FakeHost();
        host.moving = true;
        keyboard = new PetKeyboard(host);
        return keyboard;
    }

    @Test
    public void confirmKeyOpensTheExistingMenu() {
        movingKeyboard();
        assertTrue("确认键必须被消费", keyboard.handle(KeyEvent.KEYCODE_DPAD_CENTER, DOWN));
        assertEquals("确认键必须真的去调 expandMenu（不是只改内部状态）", 1, host.menuOpens);
    }

    @Test
    public void theMenuOpensOnlyOnceEvenThoughBothEdgesArrive() {
        movingKeyboard();
        keyboard.handle(KeyEvent.KEYCODE_DPAD_CENTER, DOWN);
        keyboard.handle(KeyEvent.KEYCODE_DPAD_CENTER, UP);
        assertEquals("按下 + 抬起只该开一次菜单", 1, host.menuOpens);
    }

    @Test
    public void bothEdgesAreConsumedSoNothingLeaksToTheDesktop() {
        movingKeyboard();
        assertTrue("按下沿消费", keyboard.handle(KeyEvent.KEYCODE_DPAD_LEFT, DOWN));
        assertTrue("抬起沿也要消费，否则系统会把它转成一次点击", keyboard.handle(
                KeyEvent.KEYCODE_DPAD_LEFT, UP));
    }

    @Test
    public void aDirectionKeyMovesExactlyOneStep() {
        movingKeyboard();
        keyboard.handle(KeyEvent.KEYCODE_DPAD_RIGHT, DOWN);
        assertEquals("按一次右键只挪一格", 1, host.moves.size());
        assertEquals("2x 密度下步长是 32", 32, host.moves.get(0)[0]);
        assertEquals("横向移动不该有纵向分量", 0, host.moves.get(0)[1]);
    }

    @Test
    public void longPressRepeatDoesNotTeleportThePet() {
        // 同一次按键的 DOWN + UP 只产生一次位移
        movingKeyboard();
        keyboard.handle(KeyEvent.KEYCODE_DPAD_DOWN, DOWN);
        keyboard.handle(KeyEvent.KEYCODE_DPAD_DOWN, UP);
        assertEquals("一次按键只挪一格", 1, host.moves.size());
        assertEquals(32, host.moves.get(0)[1]);
    }

    @Test
    public void backLeavesMovingMode() {
        movingKeyboard();
        assertTrue(keyboard.handle(KeyEvent.KEYCODE_BACK, DOWN));
        assertEquals("返回键要真的退出移动态", 1, host.exits);
    }

    @Test
    public void movingModeSwallowsDirectionsEvenWhenTheMenuIsClosed() {
        movingKeyboard();
        for (int key : new int[]{KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN}) {
            assertTrue("移动态四个方向键都要消费", keyboard.handle(key, DOWN));
        }
        assertEquals("四个方向各挪一格", 4, host.moves.size());
    }

    // ---------------- 常驻态：入口键 ----------------

    @Test
    public void menuKeyEntersMovingModeWhenCollapsed() {
        host = new FakeHost();
        host.moving = false;
        keyboard = new PetKeyboard(host);
        assertTrue("常驻态必须有一个按键入口（否则按键用户永远进不去）",
                keyboard.handle(PetKeyRouter.KEY_ENTRY, DOWN));
        assertEquals("MENU 键要真的进入移动态", 1, host.enters);
    }

    @Test
    public void entryKeyAlsoFiresOnlyOncePerPress() {
        host = new FakeHost();
        keyboard = new PetKeyboard(host);
        keyboard.handle(PetKeyRouter.KEY_ENTRY, DOWN);
        keyboard.handle(PetKeyRouter.KEY_ENTRY, UP);
        assertEquals("按下 + 抬起只进一次移动态", 1, host.enters);
    }

    @Test
    public void collapsedModeIgnoresOtherKeys() {
        host = new FakeHost();
        keyboard = new PetKeyboard(host);
        assertFalse("常驻态不许吃掉方向键（会抢桌面）",
                keyboard.handle(KeyEvent.KEYCODE_DPAD_LEFT, DOWN));
        assertEquals(0, host.moves.size());
    }

    // ---------------- 菜单态：一个键都不接 ----------------

    @Test
    public void menuModeHandsEveryKeyBack() {
        host = new FakeHost();
        host.moving = true;
        host.menuExpanded = true;
        keyboard = new PetKeyboard(host);
        assertFalse("菜单展开时方向键归菜单",
                keyboard.handle(KeyEvent.KEYCODE_DPAD_DOWN, DOWN));
        assertFalse("菜单展开时确认键归菜单",
                keyboard.handle(KeyEvent.KEYCODE_DPAD_CENTER, DOWN));
        assertEquals("一个位移都不该发生", 0, host.moves.size());
        assertEquals("不该重复开菜单", 0, host.menuOpens);
    }

    // ---------------- 健壮性 ----------------

    @Test
    public void nullHostNeverCrashes() {
        PetKeyboard safe = new PetKeyboard(null);
        assertFalse("null 宿主下什么都不做", safe.handle(KeyEvent.KEYCODE_DPAD_LEFT, DOWN));
    }

    @Test
    public void unknownKeysAreNotConsumedInMovingMode() {
        movingKeyboard();
        assertFalse("音量键不该被桌宠吃掉",
                keyboard.handle(KeyEvent.KEYCODE_VOLUME_UP, DOWN));
        assertEquals(0, host.moves.size());
    }
}
