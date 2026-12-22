package com.lykeke.launcher.floatball;

import android.content.Context;
import android.os.Build;

import com.lykeke.launcher.data.GlobalActionBridge;
import com.lykeke.launcher.domain.INavBarHost;
import com.lykeke.launcher.domain.UnavailableNavBarHost;

/**
 *
 * <hr>
 * <p><b>它复用同一个无障碍服务，不新增服务</b>：四个动作全部经
 * {@link GlobalActionBridge} 递给既有的 {@link GlobalActionService}——
 * <b>不</b>改 XML 能力集、<b>不</b>新增权限。
 *
 * <p><b>做得到的那一半（真做）</b>：返回 / 回桌面 / 最近任务 / 息屏四个动作都走
 * {@code performGlobalAction}，那是公开 API + 无障碍权限，车主在系统设置里打开即可。
 *
 * <p><b>做不到的那一半（如实降级）</b>：接管系统导航栏窗口要
 * {@code TYPE_NAVIGATION_BAR_PANEL} 与 insets 供给，那是系统签名那一档。
 * {@link #tryAttachNavWindow()} 恒返回 false 并把原因交给
 * {@link UnavailableNavBarHost#REASON_NO_NAV_WINDOW}——本工程<b>不</b>为它写假实现。
 *
 * <p><b>版本判定只在这里</b>：息屏的 {@code GLOBAL_ACTION_LOCK_SCREEN} 是 28 起才有，
 * 按 {@code 项目约定.md} §4「版本分档口径」，这项判定放在平台适配层是允许的，
 * 且只读一次 {@code Build.VERSION.SDK_INT}。业务层拿到的只是 {@link #canPerform(int)} 的布尔。
 *
 * <p><b>不持 Context 之外的东西</b>：授权状态经
 * {@link GlobalActionBridge#isEnabled(Context)} 现查（它内部用
 * {@code data/AccessibilityServices} 的三判据），本类不缓存、不落盘。
 */
public final class AccessibilityNavBarHost implements INavBarHost {

    /** 息屏全局动作的最低系统版本（{@code GLOBAL_ACTION_LOCK_SCREEN} 的 since）。 */
    public static final int MIN_DISPLAY_OFF = 28;

    /** 授权查询用的应用上下文；null 时授权一律按「没开」处理（不崩、不猜）。 */
    private final Context context;

    /** 本机系统版本：构造时读一次，之后只比大小。 */
    private final int sdkInt;

    /**
     * @param context 任意 Context；内部只留应用上下文
     */
    public AccessibilityNavBarHost(Context context) {
        Context app = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.context = app;
        this.sdkInt = Build.VERSION.SDK_INT;
    }

    // ---------------- 接管系统导航栏窗口：做不到 ----------------

    @Override
    public boolean tryAttachNavWindow() {
        // 系统签名那一档。不写假实现：写一个恒 true 的空方法会让界面以为系统栏被接管了
        return false;
    }

    @Override
    public boolean isProvidingSystemInsets() {
        return false;               // 没有那个窗口，就没有 insets 可供给
    }

    @Override
    public String navWindowReason() {
        return UnavailableNavBarHost.REASON_NO_NAV_WINDOW;
    }

    // ---------------- 四个动作：真做 ----------------

    @Override
    public boolean perform(int action) {
        if (!canPerform(action)) {
            return false;           // 路都不通：不把动作递上去，免得在系统日志里留一串失败
        }
        return GlobalActionBridge.deliver(toBridgeAction(action));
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
        if (!isKnownAction(action)) {
            return false;
        }
        if (action == ACTION_DISPLAY_OFF && sdkInt < MIN_DISPLAY_OFF) {
            return false;           // 28 以下没有息屏动作
        }
        // 服务绑上了就能执行（isAvailable 只认「真连上」，不看系统设置里那条授权记录）
        return GlobalActionBridge.isAvailable();
    }

    @Override
    public String reasonOf(int action) {
        if (!isKnownAction(action)) {
            return UnavailableNavBarHost.REASON_NO_GLOBAL_ACTION;
        }
        if (action == ACTION_DISPLAY_OFF && sdkInt < MIN_DISPLAY_OFF) {
            return UnavailableNavBarHost.REASON_NO_DISPLAY_OFF;
        }
        if (GlobalActionBridge.isAvailable()) {
            return "";
        }
        // 版本够、只是没授权：给一句「你能自己开」的话，而不是「本机不支持」
        return GlobalActionBridge.isEnabled(context)
                ? "无障碍服务正在重新连接，稍后再试"
                : UnavailableNavBarHost.REASON_NOT_AUTHORIZED;
    }

    @Override
    public String displayOffReason() {
        return canPerform(ACTION_DISPLAY_OFF) ? "" : UnavailableNavBarHost.REASON_NO_DISPLAY_OFF;
    }

    /** 动作号是否在本契约的四个动作里。 */
    private static boolean isKnownAction(int action) {
        return action == ACTION_BACK || action == ACTION_HOME
                || action == ACTION_RECENTS || action == ACTION_DISPLAY_OFF;
    }

    /**
     * 契约动作号 → 数据层动作号。
     *
     * <p><b>为什么不在接口上直接复用 GlobalActionBridge 的常量</b>：那会把 data 层的整型
     * 语义漏进 domain 契约；两个号码目前恰好同值，但它们是两件事——
     * 领域层说「我要回桌面」，数据层说「把 2 号动作递上去」。这个映射只写这一处。
     *
     * @param action 契约动作号
     * @return 数据层动作号
     */
    private static int toBridgeAction(int action) {
        if (action == ACTION_BACK) {
            return GlobalActionBridge.ACTION_BACK;
        }
        if (action == ACTION_HOME) {
            return GlobalActionBridge.ACTION_HOME;
        }
        if (action == ACTION_RECENTS) {
            return GlobalActionBridge.ACTION_RECENTS;
        }
        return GlobalActionBridge.ACTION_DISPLAY_OFF;
    }
}
