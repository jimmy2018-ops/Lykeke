package com.lykeke.launcher.desktop;

/**
 * 增强导航栏槽位管理契约（P1，对应差距表 §2.3 的
 * 导航栏管理 / 槽位 / 设置三项缺口）。
 *
 * <p>导航栏是一排固定数量的槽位，每个槽位是「类型 + 载荷」：类型为 {@link #SLOT_TYPE_ACTION}
 * 的槽位绑一个动作（默认：360 / 回家 / 音乐 / 应用），{@link #SLOT_TYPE_CLOCK} 显示时间、
 * {@link #SLOT_TYPE_LYRIC} 显示一行歌词。用户可以调整槽位顺序与类型，两者都必须落盘、
 * 熄火断电不丢。本接口是这条能力的唯一出口：上层只关心「有几个槽位、每个槽位什么类型、
 * 什么载荷、怎么重排」，不关心底下存到哪、怎么存。
 *
 * <p>动作 token 分两代：{@link #ACTION_360} / {@link #ACTION_HOME} / {@link #ACTION_MEDIA} /
 * {@link #ACTION_APPS} 是 Dock 栏当前的默认槽位；{@link #ACTION_RECENT} / {@link #ACTION_VOLUME} /
 * {@link #ACTION_SETTINGS} 是旧导航条遗留槽位，只在已落盘配置里还可能出现，仍被识别、可重排。
 *
 * <p>实现方 {@link NavBarController} 在 domain 层，只管槽位数据与落盘，不碰任何 View；
 * 单槽位渲染在 ui 层的 {@link DockQuickSlotRow}（动作槽 {@link DockQuickButton}、
 * 时间槽 {@link DockClockSlot}、歌词槽 {@link DockLyricSlot}）。
 *
 * <p>无触摸屏约束：重排不使用拖拽（拖拽必须有触摸屏），而是进入重排模式后
 * 用左右方向键把焦点槽位与相邻槽位换位、上下方向键循环该槽位的类型，
 * 再按 DPAD_CENTER 确认并落盘；中途取消则回滚到进入重排前的顺序与类型。
 *
 * <p>分档：槽位管理属 {@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_BASE}，
 * API 19 起全档通用，不按车机型号或系统版本另开分支。
 *
 * （{@link #goBack()} / {@link #goHome()}）。触摸手势区、悬浮返回钮、Dock「主页」动作
 * 与实体按键都调这两个方法，谁也不自己拼一套叠加层收起顺序。
 * 它们与槽位数据无关——不读写槽位、不影响落盘，只是挂在本接口上的导航语义。
 */
public interface INavBarController {

    // ---- 槽位可绑定的动作（与 ICustomKeyManager 的 action 常量同一套命名习惯） ----

    /** 回桌面首屏。 */
    String ACTION_HOME = "home";

    /** 最近应用列表。 */
    String ACTION_RECENT = "recent";

    /** 音量面板。 */
    String ACTION_VOLUME = "volume";

    /** 设置入口。 */
    String ACTION_SETTINGS = "settings";

    /** 360 环视全景（Dock 默认首槽）。 */
    String ACTION_360 = "camera360";

    /** 音乐全屏页入口（Dock 默认第三槽）。 */
    String ACTION_MEDIA = "media";

    /** 应用列表入口（Dock 默认末槽）。 */
    String ACTION_APPS = "apps";

    // ---- 槽位类型（每个槽位是「类型 + 载荷」，不再只是一个动作 token） ----

    /** 槽位类型：绑定一个动作 token（原有行为）。 */
    String SLOT_TYPE_ACTION = "action";

    /** 槽位类型：显示当前时间与日期。全 Dock 最多 1 个。 */
    String SLOT_TYPE_CLOCK = "clock";

    /** 槽位类型：显示当前一行歌词。全 Dock 最多 1 个。 */
    String SLOT_TYPE_LYRIC = "lyric";

    String SLOT_TYPE_MEDIA = "media";

    String SLOT_TYPE_CLIMATE = "climate";

    String SLOT_TYPE_ICON = "icon";

    String SLOT_TYPE_SEPARATOR = "separator";

    String SLOT_TYPE_EMPTY = "empty";

    /**
     *
     * <p>与 {@link #SLOT_TYPE_CLIMATE} 同一数据源（{@code IHvacController#getFanSpeed()}），
     * 不另起取数线程；确认键循环档位，交互与底栏空调组合格的风量格一致。
     * 拿不到读数时显示 {@code --}。
     */
    String SLOT_TYPE_FAN = "fan";

    /**
     *
     * <p><b>全工程只此一份</b>：Dock 自己的重排循环（{@code DockQuickSlotRow}）、
     * 设计器循环（{@link com.lykeke.launcher.designer.DockDesigner}）与容量规则表
     * （{@code NavBarSlotRules}）都读它。此前三处各抄一份，加类型时漏一处就会出现
     * 「重排里换得出来、设计器里翻不过去」。
     *
     * <p><b>顺序的用意</b>：动作与读数型（时间 / 歌词 / 媒体 / 温度 / 风量）排在前面，
     * 三种纯装饰型（图标 / 分隔 / 空位）垫底——用户按上下键先看到有内容的那几档。
     * 风量紧跟温度：两者都是空调读数，同一批数据、同一种「拿不到就 --」的降级。
     */
    String[] SLOT_TYPE_ORDER = {
            SLOT_TYPE_ACTION, SLOT_TYPE_CLOCK, SLOT_TYPE_LYRIC, SLOT_TYPE_MEDIA,
            SLOT_TYPE_CLIMATE, SLOT_TYPE_FAN, SLOT_TYPE_ICON, SLOT_TYPE_SEPARATOR,
            SLOT_TYPE_EMPTY,
    };

    /**
     * 固定槽位数量。车机导航栏横向空间只够 4 个，数量本身不可由用户改动，
     * 用户能改的只有顺序。
     */
    int slotCount();

    /**
     * 指定槽位的类型。
     *
     * @param slotIndex 槽位下标，0 起
     * @return {@link #SLOT_TYPE_ACTION} 等类型常量；下标越界返回 null，不抛异常
     */
    String typeAt(int slotIndex);

    /**
     * 指定槽位绑定的动作。
     *
     * <p>语义收紧：只有 {@link #SLOT_TYPE_ACTION} 类型的槽位有动作，
     * 时间槽与歌词槽返回 null（它们没有可执行动作）。
     */
    String actionAt(int slotIndex);

    /**
     * 该类型最多能占几个槽位。
     *
     * @param type 类型常量
     * @return ACTION 返回 {@link #slotCount()}；CLOCK / LYRIC 返回 1；未知类型返回 0
     */
    int maxCountOf(String type);

    /**
     * 当前该类型已占几个槽位。未知类型返回 0。
     */
    int countOf(String type);

    /**
     * 是否还能再放一个该类型槽位。等于 {@code countOf(type) < maxCountOf(type)}。
     */
    boolean canAdd(String type);

    /**
     * 换掉某槽位的类型，并立即落盘（重排模式中只改内存，见 {@link #exitReorderMode(boolean)}）。
     *
     * <p>新类型为 ACTION 时，自动绑一个「当前没被其它动作槽占用」的动作 token；
     * 7 个动作里最多只占 4 个槽，因此一定选得到。
     *
     * <p>超限（已有 1 个 CLOCK 再加 CLOCK）、下标越界、未知类型、
     * 或能力门不可用时返回 false 且不改任何数据。
     */
    boolean setSlotType(int slotIndex, String type);

    /**
     * 把槽位从 {@code fromIndex} 移到 {@code toIndex}，其余槽位顺延。
     *
     * <p>不在重排模式时立即落盘（熄火即断电，关键状态不留到下次）；
     * 在重排模式时只改内存里的工作副本，等 {@link #exitReorderMode(boolean)} 决定是否落盘。
     *
     * <p>下标越界、两个下标相同、或能力门判定不可用时静默忽略，不抛异常。
     *
     * @param fromIndex 源槽位下标，0 起
     * @param toIndex   目标槽位下标，0 起
     */
    void moveSlot(int fromIndex, int toIndex);

    /**
     * 恢复默认顺序（360 / 回家 / 音乐 / 应用）并立即落盘。
     *
     * <p>重排模式中调用会先退出重排模式，再写入默认顺序。
     */
    void resetToDefault();

    /**
     * 当前是否处于重排模式。
     *
     * <p>重排模式只影响落盘时机与界面提示，不改变槽位数据本身的读写方式。
     */
    boolean isReorderMode();

    /**
     * 进入重排模式，并记下当前顺序作为取消时的回滚点。
     *
     * <p>已在重排模式时重复调用不会覆盖回滚点；能力门判定不可用时不进入。
     */
    void enterReorderMode();

    /**
     * 退出重排模式。
     *
     * @param save true 表示确认本次重排并立即落盘；false 表示放弃，
     *             槽位顺序回滚到进入重排前的快照（不写盘）
     */
    void exitReorderMode(boolean save);


    /**
     * 返回上一层。
     *
     * <p><b>这不是「上一页槽位」，是「收起最内层叠加层」</b>：按从内到外的顺序
     * （重排模式 → 桌面快捷菜单 → 应用抽屉 → 全屏页），与实体 BACK 键、
     * {@code LauncherBackRouter} 走的是<b>同一条</b>判定，不另立第二套返回优先级——
     * 两套优先级迟早会各收各的，用户看到的就是「有的浮层退不出去」。
     *
     * <p>没有任何叠加层开着时<b>什么也不做</b>（停在桌面）：桌面角色的返回键与
     * 返回手势都不能把用户甩回系统原始桌面。
     *
     * @return true 表示真的收掉了一层；false 表示当时没有可收的层
     */
    boolean goBack();

    /**
     * 回桌面主屏。
     *
     * <p>语义是「一步到家」：收起全部叠加层（含重排模式的未保存改动）、
     * 关掉全屏页，并把焦点落回当前模式的磁贴。<b>不改也不落盘用户选的模式</b>——
     * 用户在车辆模式按「回桌面」，回的仍是车辆模式那屏，不会被顺手切回壁纸模式。
     *
     * @return true 表示确实收掉了东西或焦点已归位；false 表示本来就在干净的主屏上
     */
    boolean goHome();
}
