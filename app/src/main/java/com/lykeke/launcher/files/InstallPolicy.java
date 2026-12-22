package com.lykeke.launcher.files;

/**
 *
 * <hr>
 * <p><b>为什么这里要有一道判定</b>：{@code update/ApkInstallGuard} 的三道校验
 * （包名 / 签名 / versionCode 递增）是为<b>本应用自己的升级</b>设计的——
 * 它断言「待装的包必须与本机同包名、同签名、版本更高」。第三方 APK
 * （用户从 {@code Download} 里挑的那些）<b>一条都不满足</b>：包名不同、签名不同、
 * 版本号与本应用没有可比性。把第三方包塞进那条链路，只会得到三句
 * 「安装包不是本应用的版本，已拦下」。
 *
 * <p><b>所以本类把两条路分清楚</b>：
 * <ul>
 *   <li>{@link #SELF_UPGRADE}：包名与本应用相同。这是用户拿本应用的新版本包手动升级，
 *       必须走 {@code ApkInstallGuard} 全套校验——签名不符就拦（否则会被换成别人的包）。</li>
 *   <li>{@link #THIRD_PARTY}：包名与本应用不同。走系统的包安装器，
 *       <b>由系统校验签名与权限</b>，不由我们替它做决定。
 *       这不是「绕过校验」，是「校验主体不同」：本应用没有权力替系统决定
 *       某个第三方包该不该装，也不该假装自己有。</li>
 *   <li>{@link #BLOCKED}：包名读不到 / 文件不可读，连「装的是谁」都不知道，不发起安装。</li>
 * </ul>
 *
 * <p><b>为什么不直接用「包名相同就静默安装」</b>：静默安装走的是
 * {@code INSTALL_PACKAGES} 特权。那条路只给<b>本应用自己的升级</b>用，
 * 拿它去装任意第三方包等于把车主车机上的包管理权交给了这个页面——
 * 本页不提供这种能力，第三方包一律交回系统安装器由用户确认。
 */
public final class InstallPolicy {

    /** 本应用的升级包：交给 {@code ApkInstallGuard} 三道校验。 */
    public static final int SELF_UPGRADE = 0;

    /** 第三方包：交给系统安装器，由系统校验签名与权限。 */
    public static final int THIRD_PARTY = 1;

    /** 未知：包名读不到或文件不可读，不发起安装。 */
    public static final int BLOCKED = 2;

    private InstallPolicy() {
    }

    /**
     * 判一个条目该走哪条路。
     *
     * @param entry          待装条目；null 返回 {@link #BLOCKED}
     * @param ownPackageName 本应用包名；null / 空表示拿不到，此时一切按 {@link #BLOCKED}
     * @return {@link #SELF_UPGRADE} / {@link #THIRD_PARTY} / {@link #BLOCKED}
     */
    public static int routeOf(ApkEntry entry, String ownPackageName) {
        if (entry == null || entry.path().isEmpty()) {
            return BLOCKED;
        }
        String archive = entry.packageName();
        if (archive.isEmpty()) {
            return BLOCKED;
        }
        if (ownPackageName == null || ownPackageName.isEmpty()) {
            return THIRD_PARTY;
        }
        return ownPackageName.equals(archive) ? SELF_UPGRADE : THIRD_PARTY;
    }

    /**
     * 这条路由要不要先过 {@code ApkInstallGuard}。
     *
     * @param route {@link #routeOf} 的返回值
     * @return 只有 {@link #SELF_UPGRADE} 为 true
     */
    public static boolean needsSelfGuard(int route) {
        return route == SELF_UPGRADE;
    }

    /**
     * 这条路由能不能发起安装。
     *
     * @param route {@link #routeOf} 的返回值
     * @return {@link #BLOCKED} 之外都是 true
     */
    public static boolean canInstall(int route) {
        return route != BLOCKED;
    }
}
