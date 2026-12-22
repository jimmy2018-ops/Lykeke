package com.lykeke.launcher.files;

import android.content.Context;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么单独一格</b>：{@code update/UpdateManager#installErrorText} 那一套
 * 是给「本应用自更新」写的（「安装包已不存在，请重新下载」——下载是那条链路的事）。
 * 本页的文件是车主自己放进目录的，同一个「文件不在」的正确说法是
 * 「已经不在了，重新扫描一次」。两套文案分属两条流程<b>不能复用</b>，
 * 但码必须来自同一处（{@link InstallResult}），否则「这个码什么意思」会变成第二个真相。
 *
 * <p>本类只认资源 id，不读 {@code Build}、不碰 {@code View}，
 * 因此「每个码都有话说」这条能在 JVM 单测里逐格验。
 */
public final class InstallMessage {

    private InstallMessage() {
    }

    /**
     * 结果码 → 文案资源。
     *
     * @param result {@link InstallResult} 的码
     * @return 资源 id，永不为 0（{@link InstallResult#FAILED} 也有话说）
     */
    public static int resOf(int result) {
        switch (result) {
            case InstallResult.OK_SYSTEM:
                return R.string.file_browser_install_started;
            case InstallResult.OK_SILENT:
                return R.string.file_browser_install_silent;
            case InstallResult.DENIED_UNKNOWN_SOURCES:
                return R.string.file_browser_install_denied;
            case InstallResult.NO_INSTALLER:
                return R.string.file_browser_install_no_installer;
            case InstallResult.URI_FAILED:
                return R.string.file_browser_install_uri_failed;
            case InstallResult.FILE_GONE:
                return R.string.file_browser_install_file_gone;
            case InstallResult.GUARD_SIGNATURE:
                return R.string.file_browser_install_guard_signature;
            case InstallResult.GUARD_DOWNGRADE:
                return R.string.file_browser_install_guard_downgrade;
            case InstallResult.GUARD_UNREADABLE:
                return R.string.file_browser_install_unreadable;
            default:
                return R.string.file_browser_install_failed;
        }
    }

    /**
     * 取文案。
     *
     * @param context 任意 Context；null 时返回空串
     * @param result  {@link InstallResult} 的码
     * @return 人话说明，永不为 null
     */
    public static String textOf(Context context, int result) {
        if (context == null) {
            return "";
        }
        return context.getString(resOf(result));
    }
}
