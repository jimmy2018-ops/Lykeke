package com.lykeke.launcher.dockoverlay;

/**
 * 悬浮 Dock 栏的显示状态机（业务领域层，纯 Java，零 android import）。
 *
 * <p><b>三个状态</b>：
 * <ul>
 *   <li>{@link #MODE_HIDDEN} —— 窗口不挂：用户没开这个功能，或者本应用某个 Activity
 *       正在前台（那时桌面自己就有底栏，再盖一条是重复），或者前台应用命中了
 *   <li>{@link #MODE_COLLAPSED} —— 只在屏幕底部留一条细横条，点一下才展开；</li>
 *   <li>{@link #MODE_EXPANDED} —— 展开成一行（应用槽位 + 时间 + 当前播放）。</li>
 * </ul>
 *
 * <p><b>为什么把状态机单独拎出来</b>：三态之间的迁移条件全部是纯布尔运算
 * （用户开关 × 本应用是否在前台 × 当前是否展开），不该埋在 Service 的窗口代码里——
 * 那里既测不了，也必然被下一次改版写成第二套判断。本类不碰窗口、不碰定时器、
 * 不碰存储，输入只有两个熔断开关与两个显式动作，输出只有「状态变没变」。
 *
 * <p><b>「本应用在前台」为什么能替代无障碍判前台</b>：本工程自己就是桌面，
 * 用 {@code ActivityLifecycleCallbacks} 记「有几个自家 Activity 起来了」即可，
 * 不需要任何授权，也不需要知道别的应用叫什么（见 {@link DockOverlayForeground}）。
 *
 * <p><b>迁移规则只有两条</b>：
 * <ol>
 *   <li>不满足 {@link #canShow()}（关掉了 / 自家 Activity 在前台）→ 一律 {@code HIDDEN}；</li>
 *   <li>满足 {@code canShow()} 时：原本展开的仍然展开，原本收起的 / 原本隐藏的都落到
 *       {@code COLLAPSED}——回到前台再退出去，先给细横条而不是直接甩一整行。</li>
 * </ol>
 */
public final class DockOverlayState {

    /** 不挂窗口。 */
    public static final int MODE_HIDDEN = 0;

    /** 只露底部细横条。 */
    public static final int MODE_COLLAPSED = 1;

    /** 展开成一行。 */
    public static final int MODE_EXPANDED = 2;

    /** 用户是否开着悬浮 Dock（默认关）。 */
    private boolean enabled;

    /** 本应用是否有 Activity 在前台。 */
    private boolean selfForeground;

    /**
     *
     * <p><b>默认必须为 false</b>：false ＝ 不隐藏 ＝ 保持显示。派单硬要求
     * 「探测不可知时 Dock 保持显示（宁可多显示，不可误隐藏）」，而不可知在上游
     * （{@code domain/ForegroundYield#shouldYield}）就已经折算成 false 了。
     * 这一层因此只认一个布尔，不重复做第二套判定——两处各判一次，迟早一处写反。
     */
    private boolean hiddenByPackage;

    private int mode = MODE_HIDDEN;

    /** 当前状态，取值见本类三个 {@code MODE_*} 常量。 */
    public int mode() {
        return mode;
    }

    /** 用户是否开着这个功能。 */
    public boolean isEnabled() {
        return enabled;
    }

    /** 本应用此刻是否在前台。 */
    public boolean isSelfForeground() {
        return selfForeground;
    }

    /** 窗口此刻是否该挂着（收起或展开都算挂着）。 */
    public boolean isShowing() {
        return mode != MODE_HIDDEN;
    }

    /** 是否展开态。 */
    public boolean isExpanded() {
        return mode == MODE_EXPANDED;
    }

    /**
     * 改用户开关。
     *
     * @param value true 表示以后都要这条 Dock
     * @return 状态是否因此发生了变化
     */
    public boolean setEnabled(boolean value) {
        if (enabled == value) {
            return false;
        }
        enabled = value;
        return settle();
    }

    /**
     * 改「本应用是否在前台」。
     *
     * @param value true 表示自家某个 Activity 起来了
     * @return 状态是否因此发生了变化
     */
    public boolean setSelfForeground(boolean value) {
        if (selfForeground == value) {
            return false;
        }
        selfForeground = value;
        return settle();
    }

    /**
     *
     * @param value true 表示要按包名隐藏；false 表示显示（含「判不出来」这一档）
     * @return 状态是否因此发生了变化
     */
    public boolean setHiddenByPackage(boolean value) {
        if (hiddenByPackage == value) {
            return false;
        }
        hiddenByPackage = value;
        return settle();
    }

    /** 此刻是否正因包名命中而隐藏（供设置页/诊断显示，不参与 settle 之外的计算）。 */
    public boolean isHiddenByPackage() {
        return hiddenByPackage;
    }

    /**
     * 展开：只有「该显示 + 当前是收起态」才有效。
     *
     * @return 是否真的展开了
     */
    public boolean expand() {
        if (!canShow() || mode != MODE_COLLAPSED) {
            return false;
        }
        mode = MODE_EXPANDED;
        return true;
    }

    /**
     * 收起：只有展开态才有效。
     *
     * @return 是否真的收起了
     */
    public boolean collapse() {
        if (mode != MODE_EXPANDED) {
            return false;
        }
        mode = canShow() ? MODE_COLLAPSED : MODE_HIDDEN;
        return true;
    }

    /**
     * 点一下细横条 / 再点一下展开态：收起与展开放进同一个入口，界面只调这一句。
     *
     * @return 状态是否发生了变化
     */
    public boolean tap() {
        if (mode == MODE_EXPANDED) {
            return collapse();
        }
        return expand();
    }

    /**
     * 该不该显示：用户开着，自家没有 Activity 在前台，且前台应用不在隐藏名单里。
     *
     * <p><b>三条熔断，全部是「任一不满足就藏」</b>。第三条（{@link #hiddenByPackage}）是
     */
    public boolean canShow() {
        return enabled && !selfForeground && !hiddenByPackage;
    }

    /** 按两个熔断开关重算一次状态；返回是否变化。 */
    private boolean settle() {
        int next = MODE_HIDDEN;
        if (canShow()) {
            next = mode == MODE_EXPANDED ? MODE_EXPANDED : MODE_COLLAPSED;
        }
        if (next == mode) {
            return false;
        }
        mode = next;
        return true;
    }
}
