package com.lykeke.launcher.keys;

import java.util.List;

/**
 * 方向盘按键拦截与动作派发契约接口。
 * 遵循三层架构隔离，管理方控物理按键拦截、持久化映射规则与车载系统动作派发。
 *
 * <p>action 常量区由项目经理统一维护（见 docs/ARCHITECTURE.md 2.6 节）。
 * 新增动作只能在此处追加，业务层不得另立一套同义常量。
 */
public interface ICustomKeyManager {

    // ---------------- 动作常量 ----------------
    int ACTION_NONE = 0;
    int ACTION_MUTE = 1;
    int ACTION_NEXT_TRACK = 2;
    int ACTION_PREV_TRACK = 3;
    int ACTION_TOGGLE_360 = 4;
    int ACTION_HOME = 5;
    /** 唤起语音助手。 */
    int ACTION_VOICE = 6;
    /** 切换驾驶模式。 */
    int ACTION_DRIVE_MODE = 7;
    // 8 号已退役（原动作：熄屏），编号永久烧掉，不得复用。
    //
    // 为什么空着不填：custom_key_action_<keyCode> 是【按动作号落盘】的。若把后面的动作
    // 往前挪一格（例如让 NAVI_CAST 从 9 变成 8），老设备上存过的 8（当初是熄屏）重启后
    // 就会被读成新含义——用户从没配过，键却开始执行另一个动作。这类静默错位不崩溃、
    // 不报错，只表现为「我没设置过它自己动了」，比崩溃难查得多。
    // 因此退役动作的编号只烧不还：宁可留个洞，也不许让老设备上的配置错位。
    /** 切换导航投屏 / HUD 下发开关。 */
    int ACTION_NAVI_CAST = 9;

    /**
     *
     * <p><b>为什么必须有这一档</b>：悬浮球的常驻窗口带 {@code FLAG_NOT_FOCUSABLE}，
     * 它<b>一个按键都收不到</b>；而菜单里那行「切换成小宠物」是外观切换在无触摸屏下的
     * 唯一入口。于是「工具球档 + 没有触摸屏」会出现死锁：叫不出菜单 → 切不到宠物 → 更叫不出菜单。
     * 这个动作把「叫菜单」这件事从<b>窗口</b>挪到<b>方控动作</b>上，与窗口焦点无关：
     * 按键由 {@code GlobalKeyRouter} / 桌面 {@code LauncherActivity} 接住，
     * 走到 {@code FloatBallService} 的菜单出口，与点气泡那颗按钮是同一条路。
     *
     * <p><b>为什么接在 9 后面而不是填空位 8</b>：8 号（熄屏）已退役，
     * 编号<b>只烧不还</b>——老设备盘上存着 8，重用它会让那些键「自己动起来」。
     * 理由与 {@link #RETIRED_ACTIONS} 那一段逐字相同。
     */
    int ACTION_TOGGLE_FLOATBALL_MENU = 10;

    /** 已定义动作上限，用于设置页下拉列表的边界校验。 */
    int ACTION_MAX = ACTION_TOGGLE_FLOATBALL_MENU;

    /**
     * 已退役的动作编号集合（语义永久失效，编号永不回收）。
     *
     * <p>当前只有 8（熄屏）。它既在 {@link #ACTION_MAX} 范围之内、又不再是合法动作，
     * 所以「范围合法」与「可用」是两件事：{@link #isValidAction} 必须显式排掉这一组，
     * 光判范围会把它放过去。
     */
    int[] RETIRED_ACTIONS = {8};

    /**
     * 拦截 KeyEvent 并判断是否消费。
     *
     * @param keyCode     物理按键键码
     * @param eventAction KeyEvent 动作（ACTION_DOWN / ACTION_UP）
     * @return true 表示已被拦截消费，系统无需继续向下派发
     */
    boolean handleKeyEvent(int keyCode, int eventAction);

    /**
     * 设置按键映射动作。
     *
     * @param keyCode  物理按键键码
     * @param actionId 目标动作 ID，必须是 {@link #ACTION_NONE} ~ {@link #ACTION_MAX} 之间的合法值
     */
    void setKeyAction(int keyCode, int actionId);

    /**
     * 查询指定按键的映射动作。
     *
     * @param keyCode 物理按键键码
     * @return 映射的动作 ID，若未配置返回 {@link #ACTION_NONE}
     */
    int getKeyAction(int keyCode);

    /**
     * 判断动作 ID 是否合法。
     *
     * @param actionId 待校验动作 ID
     * @return true 表示在已定义动作范围内
     */
    boolean isValidAction(int actionId);

    /**
     *
     * <p>为什么需要：{@link #getKeyAction(int)} 只能「给定键码查动作」，
     * 而设置页要反过来问「现在配了哪些键」。没有这条口子之前，
     * 「当前映射表」这份数据在接口之外无从遍历。
     *
     * <p><b>契约口径</b>：
     * <ul>
     *   <li>只返回<b>有过配置记录</b>的键：落过盘（任何动作值，含 {@link #ACTION_NONE}），
     *       或持有出厂默认值；从没配过的键不出现；</li>
     *   <li>值为 {@link #ACTION_NONE} 的键<b>仍在清单里</b>——「配成不动作」和「没配过」
     *       是两回事，前者要能再被改回去。设置页据此把它们单列成「未映射」一段，
     *       否则用户一旦清除，那个键在界面上就永远消失、再也配不回来；</li>
     *   <li>升序、去重、不可修改；空表返回空集合而不是 null。</li>
     * </ul>
     *
     * <p>本方法只读，不改任何状态、不落盘。
     *
     * @return 键码清单，永不为 null
     */
    List<Integer> configuredKeyCodes();
}
