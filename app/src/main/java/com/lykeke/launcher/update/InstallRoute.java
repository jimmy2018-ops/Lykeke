package com.lykeke.launcher.update;

/**
 *
 * <p><b>为什么单独一格</b>：本工程的单测跑在 JVM 上，没有 Robolectric，
 * {@link ApkInstaller} 那种要 {@code Context} / {@code PackageManager} / {@code startActivity}
 * 的类在开发机上跑不动。而本轮最要紧的三条行为恰好全是<b>顺序</b>上的事：
 * <ol>
 *   <li>持有 {@code INSTALL_PACKAGES} 时先试静默，试成了就不再弹安装器；</li>
 *   <li>静默没试成（或被系统拒绝、或反射抛错）必须<b>退回</b>原路径，不许点了没反应；</li>
 *   <li>没有这条权限时<b>一步都不许变</b>——静默那条分支连调都不该被调到。</li>
 * </ol>
 * 把顺序抽到这里，三条都能在 JVM 上直接验，{@code ApkInstaller} 只剩「拼 Intent / 建会话」。
 *
 * <p><b>它不判断「该不该装」</b>：装前的完整性 / 摘要 / 包名 / 签名 / versionCode 校验
 * 在 {@link UpdateManager#install()} 里、在调用本类<b>之前</b>就已经跑完。
 * 能静默不等于可以不防篡改，这条顺序不在本类手上，也不能被本类绕过。
 */
public final class InstallRoute {

    /** 一次安装尝试的返回值口径：与 {@link ApkInstaller} 的错误码同域。 */
    public interface Attempt {
        /**
         * 走一次。
         *
         * @return 成功返回 {@link ApkInstaller#OK} 或 {@link ApkInstaller#OK_SILENT}，
         *         失败返回 {@link ApkInstaller} 的某个 {@code ERR_*}（或 {@code UpdateManager} 的层外码）
         */
        int attempt();
    }

    private InstallRoute() {
    }

    /**
     * 按「有没有静默特权」决定先走哪条，失败即退回系统安装器。
     *
     * <p><b>静默那一步的任何异常都算「没试成」</b>：包括 {@code NoSuchMethodError} /
     * {@code SecurityException} / 反射参数对不上。它们全是 {@code Throwable} 的子类，
     * 而 {@link Error} 不是 {@code RuntimeException}——只 catch {@code RuntimeException}
     * 会让一次反射失败直接崩掉更新页，所以这里接的是 {@code Throwable}。
     *
     * @param hasSilentPrivilege 是否持有 {@code INSTALL_PACKAGES}（由能力门给出）
     * @param silent             静默安装入口；无特权时<b>一次都不会被调用</b>
     * @param system             系统安装器入口（现有路径，含「未知来源」检查）
     * @return 实际生效那条路径的返回值：静默成功是 {@link ApkInstaller#OK_SILENT}，
     *         否则原样是系统安装器的返回值
     */
    public static int install(boolean hasSilentPrivilege, Attempt silent, Attempt system) {
        if (hasSilentPrivilege && silent != null) {
            int silentResult = attemptQuietly(silent);
            if (silentResult == ApkInstaller.OK_SILENT) {
                return silentResult;
            }
        }
        return system == null ? ApkInstaller.ERR_NO_INSTALLER : system.attempt();
    }

    /**
     * 跑一次静默安装，把任何意外都折成「没试成」。
     *
     * @return 静默成功返回 {@link ApkInstaller#OK_SILENT}；其余（含抛异常）返回
     *         {@link ApkInstaller#ERR_SILENT_UNSUPPORTED}
     */
    private static int attemptQuietly(Attempt silent) {
        try {
            return silent.attempt() == ApkInstaller.OK_SILENT
                    ? ApkInstaller.OK_SILENT : ApkInstaller.ERR_SILENT_UNSUPPORTED;
        } catch (Throwable broken) {
            // 反射签名对不上 / 厂商 ROM 改了包管理器 / 权限被拒：一律按「这条路走不通」处理，
            // 由调用方接着走系统安装器。绝不把异常抛给界面。
            return ApkInstaller.ERR_SILENT_UNSUPPORTED;
        }
    }
}
