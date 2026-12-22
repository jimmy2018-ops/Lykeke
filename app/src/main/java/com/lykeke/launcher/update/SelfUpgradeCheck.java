package com.lykeke.launcher.update;

import android.content.Context;

import java.io.File;

/**
 *
 * <hr>
 * <p><b>为什么要有这个类</b>：文件管理页让用户从下载目录里挑任意 APK 来装。
 * 其中有一类特殊：<b>包名与本应用相同</b>——那是本应用自己的新版本包
 * （车主从群里拿到的测试版、或者官网下的安装包）。这一类<b>必须</b>过
 * {@link ApkInstallGuard} 的三道校验（包名 / 签名 / versionCode 递增），
 * 否则「拿一个别人签的同名包换掉本应用」这件事只需要把文件拷进 Download 就能做。
 *
 * <p><b>为什么不让页面直接调 {@code ApkInstallGuard}</b>：那个类是包私有的，
 * 而且它的错误码是本包内部的编号。把它整片开成 public 会让「校验链长什么样」
 * 变成全工程可改的东西。所以对外只留这一个类、一套 {@code RESULT_*} 码：
 * 页面拿到码去查文案，校验的实现仍然只有 {@link ApkInstallGuard#check(File)} 一处。
 *
 * <p><b>第三方包不走这里</b>：包名不同，第 1 条就判不符。第三方包的签名校验主体是
 * <b>系统包管理器</b>（装的时候系统自己验），本应用没有权力也没有能力替它验——
 * 这不是「绕过校验」，是「校验主体不同」。
 */
public final class SelfUpgradeCheck {

    /** 不是本应用的包（包名对不上）——调用方该把它交给系统安装器，而不是拦下。 */
    public static final int RESULT_NOT_SELF = 0;

    /** 是本应用的升级包，三道校验全过，可以装。 */
    public static final int RESULT_OK = 1;

    /** 解析不了或读不到签名。 */
    public static final int RESULT_UNREADABLE = 2;

    /** 签名与已装版本不一致，需先卸载（会丢配置）。 */
    public static final int RESULT_SIGNATURE_MISMATCH = 3;

    /** 版本号没有递增，拒绝降级。 */
    public static final int RESULT_NOT_UPGRADE = 4;

    private final ApkInstallGuard guard;
    private final String ownPackageName;

    /**
     * 生产构造。
     *
     * @param context 任意 Context（内部持应用 Context，用来读本机包与解析待装包）
     */
    public SelfUpgradeCheck(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        Context safe = app != null ? app : context;
        this.guard = safe == null ? null : new ApkInstallGuard(safe);
        this.ownPackageName = safe == null ? "" : safe.getPackageName();
    }

    /**
     * 本应用包名（供调用方判「这个包是不是我自己的」）。
     *
     * @return 包名；拿不到时为空串
     */
    public String ownPackageName() {
        return ownPackageName;
    }

    /**
     * 过一遍装前校验。
     *
     * @param apk 待装安装包；null 返回 {@link #RESULT_UNREADABLE}
     * @return {@link #RESULT_NOT_SELF} / {@link #RESULT_OK} / {@link #RESULT_UNREADABLE} /
     *         {@link #RESULT_SIGNATURE_MISMATCH} / {@link #RESULT_NOT_UPGRADE}
     */
    public int check(File apk) {
        if (guard == null || apk == null || !apk.isFile()) {
            return RESULT_UNREADABLE;
        }
        int code = guard.check(apk);
        switch (code) {
            case ApkInstallGuard.OK:
                return RESULT_OK;
            case ApkInstallGuard.ERR_PACKAGE_MISMATCH:
                return RESULT_NOT_SELF;
            case ApkInstallGuard.ERR_SIGNATURE_MISMATCH:
                return RESULT_SIGNATURE_MISMATCH;
            case ApkInstallGuard.ERR_NOT_UPGRADE:
                return RESULT_NOT_UPGRADE;
            default:
                return RESULT_UNREADABLE;
        }
    }

    /**
     * 这个结论是不是「可以继续往下装」。
     *
     * @param result {@link #check(File)} 的返回值
     * @return 只有 {@link #RESULT_OK} 与 {@link #RESULT_NOT_SELF} 为 true
     *         （后者表示「不是我的包」，该交给系统安装器，不是拦下）
     */
    public static boolean allowsInstall(int result) {
        return result == RESULT_OK || result == RESULT_NOT_SELF;
    }
}
