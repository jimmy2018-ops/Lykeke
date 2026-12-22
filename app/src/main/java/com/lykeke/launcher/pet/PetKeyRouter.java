package com.lykeke.launcher.pet;

import android.view.KeyEvent;

/**
 * 桌宠的按键路由（UI 表现层的纯逻辑，可 JVM 单测）。
 *
 * <p><b>为什么单独一个类</b>：派单要求「没有触摸屏的车机上全部功能用方向键走完」，
 * 这句话必须能被测。把「哪个键在哪种窗口态下算什么动作」写成一张纯表，
 * 就能在 JVM 上逐键断言，而不必先造一个真窗口（与曾经的 {@code ui/GuideKeys}
 *
 * <p><b>三种窗口态</b>（由 {@code FloatBallService} 维护，本类只做翻译）：
 * <ul>
 *   <li>{@link Mode#COLLAPSED}——常驻态，窗口带 {@code FLAG_NOT_FOCUSABLE}，
 *       <b>收不到任何按键</b>。这是既有行为，不能改：悬浮窗一旦常驻可获焦，
 *       桌面的方向键就全被它吃掉；</li>
 *   <li>{@link Mode#MOVING}——移动态（窗口可获焦、菜单收起）。方向键挪位置，
 *       确认键弹菜单，返回键退出移动态；</li>
 *   <li>{@link Mode#MENU}——菜单展开，按键全部交给菜单自己（含它既有的 BACK 收起）。</li>
 * </ul>
 *
 * <p><b>为什么确认键在移动态是「弹菜单」而不是「退出移动」</b>：验收要求
 * 「方向键可达（确认键能弹出菜单）」。移动态是唯一「窗口有焦点但菜单没开」的时刻，
 * 确认键留给菜单，退出移动交给返回键——两个出口各管一件事，不打架。
 */
public final class PetKeyRouter {

    /** 一次按键被翻译成的动作。 */
    public enum Action {
        /** 不归桌宠管，交回系统 / 菜单。 */
        NONE,
        /** 向左挪一格。 */
        MOVE_LEFT,
        /** 向右挪一格。 */
        MOVE_RIGHT,
        /** 向上挪一格。 */
        MOVE_UP,
        /** 向下挪一格。 */
        MOVE_DOWN,
        /** 弹出原有菜单。 */
        OPEN_MENU,
        /** 退出移动态（窗口还回焦点、恢复不吃按键的常驻态）。 */
        EXIT_MOVING
    }

    /** 窗口态。 */
    public enum Mode {
        /** 常驻，不可获焦。 */
        COLLAPSED,
        /** 可获焦、菜单收起：方向键挪位置。 */
        MOVING,
        /** 菜单展开（按键归菜单）。 */
        MENU
    }

    /** 方向键每次挪动的步长（dp）。16dp 远大于任何密度的系统触摸阈值，且落在 8dp 栅格上。 */
    public static final int STEP_DP = 16;

    /**
     * 常驻态的入口键：MENU。
     *
     * <p>不用确认键是因为常驻态窗口带 {@code FLAG_NOT_FOCUSABLE}，<b>一个键都收不到</b>；
     * 这个入口是给「已进移动态又退出后想再进」的按键用户准备的，见
     * {@code pet/PetKeyboard#handleEntryKey}。值取自
     * {@code KeyEvent.KEYCODE_MENU}，写成常量是为了本类零 Android 依赖、可纯 JVM 测。
     */
    public static final int KEY_ENTRY = 82;

    /** 键码：确认（中键）。 */
    private static final int KEY_DPAD_CENTER = 23;
    /** 键码：回车。 */
    private static final int KEY_ENTER = 66;
    /** 键码：小键盘回车。 */
    private static final int KEY_NUMPAD_ENTER = 160;
    /** 键码：返回。 */
    private static final int KEY_BACK = 4;
    /** 键码：ESC。 */
    private static final int KEY_ESCAPE = 111;
    /** 键码：方向键四向。 */
    private static final int KEY_LEFT = 21;
    private static final int KEY_UP = 19;
    private static final int KEY_RIGHT = 22;
    private static final int KEY_DOWN = 20;

    private PetKeyRouter() {
    }

    /**
     * 把一个键码翻成动作。
     *
     * @param keyCode 键码
     * @param mode    当前窗口态；null 按常驻态处理
     * @return 动作，永不为 null
     */
    public static Action actionOf(int keyCode, Mode mode) {
        if (mode != Mode.MOVING) {
            // 常驻态收不到键；菜单展开时按键归菜单。两种都说「不归我管」。
            return Action.NONE;
        }
        Action move = moveActionOf(keyCode);
        return move != Action.NONE ? move : commandActionOf(keyCode);
    }

    /**
     * 移动态的方向键 → 位移动作（挪位置）。
     *
     * @param keyCode 键码
     * @return 方向键对应的动作；不是方向键时 {@link Action#NONE}
     */
    private static Action moveActionOf(int keyCode) {
        switch (keyCode) {
            case KEY_LEFT:
                return Action.MOVE_LEFT;
            case KEY_RIGHT:
                return Action.MOVE_RIGHT;
            case KEY_UP:
                return Action.MOVE_UP;
            case KEY_DOWN:
                return Action.MOVE_DOWN;
            default:
                return Action.NONE;
        }
    }

    /**
     * 移动态的其余键 → 菜单 / 退出（方向键之外的映射）。
     *
     * @param keyCode 键码
     * @return 确认类键 {@link Action#OPEN_MENU}、返回类键 {@link Action#EXIT_MOVING}，
     *         其余 {@link Action#NONE}
     */
    private static Action commandActionOf(int keyCode) {
        switch (keyCode) {
            case KEY_DPAD_CENTER:
            case KEY_ENTER:
            case KEY_NUMPAD_ENTER:
                return Action.OPEN_MENU;
            case KEY_BACK:
            case KEY_ESCAPE:
                return Action.EXIT_MOVING;
            default:
                return Action.NONE;
        }
    }

    /**
     * 按下沿才执行一次。
     *
     * <p>两个沿都执行会一次按键挪两格；而两个沿又都必须被<b>消费</b>掉
     * （见 {@link #consumes(Action)}），否则抬起沿会被系统转成一次点击。
     * {@code 0} 就是 {@code KeyEvent.ACTION_DOWN}，写成常量是为了本类零 Android 依赖。
     *
     * @param keyAction {@code KeyEvent.ACTION_DOWN} / {@code ACTION_UP}
     * @return true 表示该执行
     */
    public static boolean isExecuteEdge(int keyAction) {
        return keyAction == 0;
    }

    /** 这个动作该不该被本窗口消费掉（不许漏给底下的桌面）。 */
    public static boolean consumes(Action action) {
        return action != null && action != Action.NONE;
    }

    /**
     * 该动作在横轴上的位移（像素）。
     *
     * @param action 动作
     * @param stepPx 一个方向的步长（像素），见 {@link #stepPx(float)}
     * @return 负数向左、正数向右、其余 0
     */
    public static int moveX(Action action, int stepPx) {
        if (action == Action.MOVE_LEFT) {
            return -stepPx;
        }
        return action == Action.MOVE_RIGHT ? stepPx : 0;
    }

    /**
     * 该动作在纵轴上的位移（像素）。
     *
     * @param action 动作
     * @param stepPx 一个方向的步长（像素）
     * @return 负数向上、正数向下、其余 0
     */
    public static int moveY(Action action, int stepPx) {
        if (action == Action.MOVE_UP) {
            return -stepPx;
        }
        return action == Action.MOVE_DOWN ? stepPx : 0;
    }

    /**
     * 步长换算：{@link #STEP_DP} dp → 像素。
     *
     * @param density 屏幕密度（{@code DisplayMetrics.density}）
     * @return 至少 1 像素（密度未知时退化成 1，不会出现「按了不动」）
     */
    public static int stepPx(float density) {
        if (density <= 0f) {
            return 1;
        }
        return Math.max(1, Math.round(STEP_DP * density));
    }
}
