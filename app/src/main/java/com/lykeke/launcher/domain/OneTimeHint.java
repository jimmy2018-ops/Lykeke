package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>它替代了什么</b>：本类取代被删除的整屏 {@code FirstRunGuide} 三页引导。
 * 用户的话是设计目标：「为什么需要单独的新手引导，不能分布在对应位置只出现一次吗？」
 * 于是提示改成出现在<b>要做那件事的地方</b>（桌面 / 应用抽屉 / 工具箱），
 * 且每一处只出现一次——「出现过了吗」这件事就是本类的全部职责。
 *
 * <hr>
 * <p><b>为什么每条提示一个实例、键名集中在这里</b>：目前共三条
 * （默认桌面 / 抽屉长按 / 工具箱方向键），判定与落盘逻辑完全同构，
 * 只有键名不同。键名收在这里一处，落盘数据就只能长这一张表，
 * 不会出现三个宿主各写一个字面量、日后对不上账的局面。
 *
 * <hr>
 * <p><b>落盘口径（与原 {@code FirstRunGuide} 一致，一条不变）</b>：
 * 写的是<b>一次 {@code commit()} 同步落盘 + 立刻回读</b>。
 * 车机熄火即断电，「写完就当成功」等于赌运气；回读对不上就照实返回 false，
 * 下一次还会再提示一次——多看一句提示是可接受的，假装记下了才是。
 *
 * <p><b>没有存储源时宁可不提示</b>：{@code storage == null}（单测 / 无 Context 装配）
 * 时 {@link #shouldShow()} 返回 false。提示是锦上添花的东西，
 * 「记不住还每次都弹」比「不弹」糟得多。
 */
public final class OneTimeHint {

    /** 落盘键：首启那条「还不是默认桌面」提示看过没有。 */
    public static final String KEY_DEFAULT_DESKTOP_SEEN = "hint_default_desktop_seen";

    /** 落盘键：应用抽屉「长按图标加到桌面」提示看过没有。 */
    public static final String KEY_DRAWER_LONG_PRESS_SEEN = "hint_drawer_long_press_seen";

    /** 落盘键：工具箱「所有功能都能用方向键选」提示看过没有。 */
    public static final String KEY_TOOLBOX_DPAD_SEEN = "hint_toolbox_dpad_seen";

    public static final String KEY_OVERLAY_PERMISSION_SEEN = "hint_overlay_permission_seen";

    private final ISettingsStore storage;
    private final String key;

    private OneTimeHint(ISettingsStore storage, String key) {
        this.storage = storage;
        this.key = key;
    }

    /** 首启的「还不是默认桌面」提示（宿主：桌面底部提示条）。 */
    public static OneTimeHint defaultDesktop(ISettingsStore storage) {
        return new OneTimeHint(storage, KEY_DEFAULT_DESKTOP_SEEN);
    }

    /** 应用抽屉的「长按图标」提示（宿主：抽屉底部提示条）。 */
    public static OneTimeHint drawerLongPress(ISettingsStore storage) {
        return new OneTimeHint(storage, KEY_DRAWER_LONG_PRESS_SEEN);
    }

    /** 工具箱的「方向键能选」提示（宿主：工具箱顶部提示条）。 */
    public static OneTimeHint toolboxDpad(ISettingsStore storage) {
        return new OneTimeHint(storage, KEY_TOOLBOX_DPAD_SEEN);
    }

    /**
     *
     * <p><b>为什么这条也要一次性</b>：它同样是「操作常识 + 一条出路」，不是状态展示。
     * 天天进桌面就弹一遍会把桌面挡成噪声；用户看过一次、知道自己去授权，
     * 剩下的路走的是工具箱那格「悬浮球与桌宠」（那里有常驻的状态行与「去授权」按钮）。
     */
    public static OneTimeHint overlayPermission(ISettingsStore storage) {
        return new OneTimeHint(storage, KEY_OVERLAY_PERMISSION_SEEN);
    }

    // ---------------- 首次判定与落盘 ----------------

    /** 这条提示该不该出现（没看过才出现）。 */
    public boolean shouldShow() {
        return storage != null && !storage.getBoolean(key, false);
    }

    /** 已落盘的「看过」标记（只读）。 */
    public boolean seen() {
        return storage != null && storage.getBoolean(key, false);
    }

    /**
     * 记下「看过了」，写完立刻回读核对。
     *
     * <p><b>为什么必须回读</b>：落盘失败、被 ROM 拦下、存储只读——这些情况
     * 在 {@code putBoolean} 的返回值上分不清，回读一次才是「真的记住了」。
     *
     * @return true 表示回读确认已落盘
     */
    public boolean markSeen() {
        if (storage == null) {
            return false;
        }
        if (!storage.putBoolean(key, true)) {
            return false;
        }
        return storage.getBoolean(key, false);
    }

    // ---------------- 首启默认桌面提示的判据 ----------------

    /**
     * 首启那条默认桌面提示该不该出现（纯函数，唯一判据）。
     *
     * <p><b>为什么只认 {@link DefaultHomeState#NO}</b>：这条提示的文案是断言句
     * （「本应用还不是默认桌面」）。{@link DefaultHomeState#UNKNOWN} 是「系统不让查」，
     * 不许替用户下结论——他可能早就设好了，对他喊「你还没设」是错的
     * （与 {@code DefaultHomeState} 类头「UNKNOWN 不许被当成 NO」同一约定）。
     * 已是默认桌面（YES）更不该弹：开机直接进本桌面，这条提示毫无信息量。
     *
     * @param hint  「看过没有」的状态；null 视为不该弹
     * @param state 默认桌面三态；null 视为「查不到」，不弹
     * @return true 表示该弹这一条
     */
    public static boolean shouldShowDefaultDesktop(OneTimeHint hint, DefaultHomeState state) {
        return hint != null && hint.shouldShow() && state != null && state.isNo();
    }


    /**
     * 「要开悬浮窗授权」这条提示该不该出现（纯函数，唯一判据）。
     *
     * <p><b>两个条件都要成立</b>：
     * <ol>
     *   <li>用户还开着悬浮球（{@code ballEnabled}）——关掉球的用户不需要授权，
     *       对他喊「球没了」是错的；</li>
     *   <li>这台设备上球<b>画不出来</b>（{@code canDrawOverlays == false}）——
     *       API 19~22 恒 true，所以那三档天然不会弹（{@link OverlayPermission} 的口径）。</li>
     * </ol>
     * 再叠一次「没看过」（{@link #shouldShow()}）。三件全成立才弹。
     *
     * @param hint            提示状态；null 视为不该弹
     * @param ballEnabled     用户是否开着悬浮球（落盘的 {@code float_ball_enabled}）
     * @param canDrawOverlays 本机此刻能不能画悬浮窗
     * @return true 表示该弹这一条
     */
    public static boolean shouldShowOverlayPermission(OneTimeHint hint, boolean ballEnabled,
                                                      boolean canDrawOverlays) {
        return hint != null && hint.shouldShow() && ballEnabled && !canDrawOverlays;
    }
}
