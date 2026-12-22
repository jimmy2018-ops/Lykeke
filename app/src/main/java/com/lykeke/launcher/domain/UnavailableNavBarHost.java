package com.lykeke.launcher.domain;

/**
 *
 * <p><b>它不是空实现</b>：每个方法都有确定的真实行为——
 * 两个「接管系统栏」的查询如实返回 false 并给出可读原因，
 * 四个动作的 {@code perform} 全部返回 false（因为确实没有执行通路），
 * {@link #canPerform(int)} / {@link #reasonOf(int)} 也不会假装支持。
 * 「如实报不可用」本身就是一种行为，界面据此置灰并写原因。
 *
 * <p><b>什么时候用得到它</b>：
 * <ul>
 *   <li>系统版本低于 {@link ICapabilityGate#FEATURE_NAV_BAR_REPLACE} 的门槛（19~22）；
 *   <li>无障碍服务没被车主打开（{@code floatball/GlobalActionService} 没绑上）；
 *   <li>JVM 单测（没有 Framework，真实实现造不出来）。
 * </ul>
 *
 * <p>零 Android import，可在 JVM 单测里直接断言每一句话。
 */
public final class UnavailableNavBarHost implements INavBarHost {

    /** 接管系统导航栏窗口为什么做不到（本工程恒为这一句）。 */
    public static final String REASON_NO_NAV_WINDOW =
            "接管系统导航栏窗口需要系统签名，本工程没有该权限；底栏仍是本应用自绘的";

    /** 息屏为什么做不到（28 以下的系统）。 */
    public static final String REASON_NO_DISPLAY_OFF =
            "本车机系统版本较低，没有息屏用的全局动作";

    /** 其余三个动作在「无障碍服务没打开 / 版本不够」时的原因。 */
    public static final String REASON_NO_GLOBAL_ACTION =
            "无障碍服务没有打开，或本车机系统版本较低，导航动作走不了";

    /** 版本够、只是无障碍服务还没被车主打开时的那一句（车主自己就能解决）。 */
    public static final String REASON_NOT_AUTHORIZED =
            "还没打开无障碍服务，点下面的按钮去系统设置里打开即可";

    /**
     * 被挡住的到底是哪一档（只用于挑一句原因，不参与任何判定）。
     *
     * <p>两档在界面上是两句不同的话：
     * 「版本不够」是这台车永远做不到，「授权没开」是车主点一下就能开。
     * 混成一句会让用户对着一个本来能自己解决的开关干瞪眼。
     */
    public enum Cause {

        /** 系统版本低于门槛：这条路在本机永远不通。 */
        VERSION,

        /** 版本够，但无障碍服务没被打开：车主自己就能开。 */
        NOT_AUTHORIZED
    }

    private final Cause cause;

    /** 息屏是否可用（由装配方按系统版本算好传进来；默认不可用）。 */
    private final boolean displayOffAvailable;

    /** 只按「版本不够」降级（最常见的一档）。 */
    public UnavailableNavBarHost() {
        this(Cause.VERSION, false);
    }

    /**
     * @param cause               被挡住的那一档；null 按 {@link Cause#VERSION}
     * @param displayOffAvailable 息屏这条路通不通（28+ 且授权已开才可能是 true）
     */
    public UnavailableNavBarHost(Cause cause, boolean displayOffAvailable) {
        this.cause = cause == null ? Cause.VERSION : cause;
        this.displayOffAvailable = displayOffAvailable;
    }

    @Override
    public boolean tryAttachNavWindow() {
        return false;                   // 系统签名那一档：不是「还没做」，是本工程拿不到
    }

    @Override
    public boolean isProvidingSystemInsets() {
        return false;                   // 没有那个窗口，自然也没有 insets 可供给
    }

    @Override
    public boolean perform(int action) {
        return false;                   // 没有执行通路：不许返回 true 假装动过
    }

    @Override
    public boolean performHome() {
        return perform(ACTION_HOME);
    }

    @Override
    public boolean performRecents() {
        return perform(ACTION_RECENTS);
    }

    @Override
    public boolean performBack() {
        return perform(ACTION_BACK);
    }

    @Override
    public boolean performDisplayOff() {
        return perform(ACTION_DISPLAY_OFF);
    }

    @Override
    public boolean canPerform(int action) {
        // 息屏单独一条：它是「版本够 + 授权开了」才通的那一档；
        // 其余三个动作在本实现里一律不通（本类只代表「没有执行通路」这件事）
        return action == ACTION_DISPLAY_OFF && displayOffAvailable;
    }

    @Override
    public String reasonOf(int action) {
        if (canPerform(action)) {
            return "";
        }
        if (action == ACTION_DISPLAY_OFF) {
            return REASON_NO_DISPLAY_OFF;
        }
        return reasonForGlobalAction();
    }

    @Override
    public String navWindowReason() {
        return REASON_NO_NAV_WINDOW;
    }

    @Override
    public String displayOffReason() {
        return displayOffAvailable ? "" : REASON_NO_DISPLAY_OFF;
    }

    /** 被挡住的那一档（界面据此决定要不要出「去授权」按钮）。 */
    public Cause cause() {
        return cause;
    }

    /** 三个全局动作不可用的那一句：两档说得不一样。 */
    private String reasonForGlobalAction() {
        return cause == Cause.NOT_AUTHORIZED ? REASON_NOT_AUTHORIZED : REASON_NO_GLOBAL_ACTION;
    }
}
