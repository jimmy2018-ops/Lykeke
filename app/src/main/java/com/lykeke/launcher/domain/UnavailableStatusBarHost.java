package com.lykeke.launcher.domain;

/**
 *
 * <p><b>不是空壳</b>：{@link #isSupported()} 如实返回 false，
 * {@link #setStatusBarHidden(boolean)} 如实返回 false（一次系统调用都不发），
 * {@link #unavailableReason()} 给出<b>缺哪个权限、怎么申请</b>的可读说明。
 * 「如实报不可用 + 告诉人怎么接上」本身就是行为。
 *
 * <p><b>为什么不写成「发一个 {@code StatusBarManager.disable()} 的反射调用，失败就算了」</b>：
 * 反射一个 {@code signature} 级系统服务只会拿到 {@code SecurityException}，
 * 在系统日志里留下一条本应用越权的记录；而按平台规范，这条路在应用侧就是走不通的。
 * 所以本类一个反射都不做——宁可说清，不去试。
 *
 * <p>零 Android import，可在 JVM 单测里直接断言。
 */
public final class UnavailableStatusBarHost implements IStatusBarHost {

    /** 缺什么权限、怎么申请，一句话说全。 */
    public static final String REASON_NO_PERMISSION =
            "改状态栏隐藏位需要 STATUS_BAR / EXPAND_STATUS_BAR 两个系统级权限，"
                    + "只有预装在系统分区并持有平台签名的应用才能拿到；"
                    + "本工程不申请这两个权限，因此这一项保持置灰";

    @Override
    public boolean isSupported() {
        return false;
    }

    @Override
    public boolean setStatusBarHidden(boolean hidden) {
        return false;               // 没有权限：一次系统调用都不发，不制造越权日志
    }

    @Override
    public boolean isStatusBarHidden() {
        return false;               // 读不到：不猜「现在是显示的」
    }

    @Override
    public String unavailableReason() {
        return REASON_NO_PERMISSION;
    }
}
