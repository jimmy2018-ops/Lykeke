package com.lykeke.launcher.update;

/**
 * 应用自更新检查契约。
 *
 * <p>实现方 {@link UpdateChecker} 去拉发布版本清单（GitHub Releases）并与本机版本比较，
 * 结果通过 {@link Callback} 回传。三个回调互斥，且一次 {@link #check} 只会触发其中一个。
 *
 * <p>线程约定：回调在主线程触发，界面可以直接改控件。
 *
 * <p>分层约定：本接口与实现都在业务领域层，不碰任何 View、不读 SharedPreferences；
 * 「要不要提示、要不要下载」由界面与 {@link UpdateManager} 决定。
 */
public interface IUpdateChecker {

    /** 异步检查。 */
    void check(Callback cb);

    /** 检查结果回调，三个方法互斥。 */
    interface Callback {

        /** 有新版本。 */
        void onUpdateAvailable(UpdateInfo info);

        /** 已是最新。 */
        void onUpToDate();

        /** 检查失败，{@code reason} 是已脱敏的人话说明。 */
        void onError(String reason);
    }
}
