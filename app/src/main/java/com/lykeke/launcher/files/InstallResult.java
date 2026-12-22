package com.lykeke.launcher.files;

/**
 *
 * <p><b>为什么要自己一套码</b>：本页的安装要走两段——装前校验
 * （{@code update/SelfUpgradeCheck}，只对「本应用升级包」有意义）与交给系统安装器
 * （{@code update/ApkInstaller}）。两段的码域不同，页面若直接拿两套码去 {@code switch}，
 * 就会出现「3 到底是签名不符还是包名不符」这种要靠记忆维持的判断。
 *
 * <p>所以在 {@code data/FileBrowserActions} 里把两段折成本类这一套，
 * 页面只认这里。文案映射在 {@link InstallMessage}，一处对一处。
 *
 * <p><b>与 {@code update/InstallOutcome} 不合并</b>：那个类回答的是「我刚才那次安装
 * 到底装成了没有」（按 {@code lastUpdateTime} 回读判定），本类回答的是「我这次发起
 * 安装的结果码是什么」。两个问题发生在不同时刻，合成一个会让「发起失败」与
 * 「发起成功但没装成」这两件事分不开。
 */
public final class InstallResult {

    /** 已打开系统安装器，等用户在安装器里点确认。 */
    public static final int OK_SYSTEM = 0;

    /** 平台签名静默提交成功，装完自动生效。 */
    public static final int OK_SILENT = 1;

    /** 没放行「安装未知应用」，要用户去设置里打开。 */
    public static final int DENIED_UNKNOWN_SOURCES = 2;

    /** 本机没有能响应安装请求的安装器。 */
    public static final int NO_INSTALLER = 3;

    /** 共享安装包失败（FileProvider 未配置 / 路径不在授权范围）。 */
    public static final int URI_FAILED = 4;

    /** 安装包已经不在了。 */
    public static final int FILE_GONE = 5;

    /** 这是本应用的升级包，但签名与已装版本不一致。 */
    public static final int GUARD_SIGNATURE = 6;

    /** 这是本应用的升级包，但版本号没有递增。 */
    public static final int GUARD_DOWNGRADE = 7;

    /** 这是本应用的升级包，但解析不了或读不到签名。 */
    public static final int GUARD_UNREADABLE = 8;

    /** 其余失败（厂商 ROM 抛的意外异常等）。 */
    public static final int FAILED = 9;

    private InstallResult() {
    }

    /**
     * 这个码算不算「安装已经交出去了」。
     *
     * <p>界面对这两档的处理一样（都提示「去安装器里确认」或「已静默提交」），
     * 但文案不同，所以码分开。
     *
     * @param code 本类的码
     * @return true 表示安装器已打开或已静默提交
     */
    public static boolean started(int code) {
        return code == OK_SYSTEM || code == OK_SILENT;
    }

    /**
     * 这个码是不是「缺安装未知应用的放行」——只有它该给一颗去设置的按钮。
     *
     * @param code 本类的码
     * @return true 表示缺 {@code REQUEST_INSTALL_PACKAGES} 的运行时放行
     */
    public static boolean needsUnknownSourcesSetting(int code) {
        return code == DENIED_UNKNOWN_SOURCES;
    }
}
