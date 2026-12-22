package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.util.Log;
import android.widget.Toast;

import com.lykeke.launcher.R;

/**
 * Dock 栏的宿主编排（ui 层）。
 *
 * <p>把「快捷按钮段 ↔ domain 控制器 ↔ 动作执行」这三件事从
 * {@link LauncherActivity} 里抽出来，桌面本身只保留一句 {@link #attach()} 与
 * 返回键上的 {@link #cancelReorder()}。
 *
 * <p><b>动作分发怎么分两处</b>：Dock 当前四槽（360 / 主页 / 音乐 / 应用）是桌面导航动作，
 * 由宿主经 {@link OnNavAction} 自己决定怎么执行（要收抽屉 / 音乐页 / 弹层，本类看不到这些视图）；
 * 旧导航条遗留 token（最近 / 音量 / 设置）只是为了让老用户已落盘的配置还能用，
 * 行为与界面无关，因此由本类就地兼容，不下发宿主。两处职责不重叠，也不重复实现同一段逻辑。
 *
 * <p>职责边界：槽位顺序只读 {@link INavBarController}，本类不落盘、不读写存储；
 * 未实现的动作如实提示，不假装成功。
 *
 * <p>无触摸屏：重排入口挂在快捷菜单（方向键可达），换位与确认全在
 * {@link DockBarView} 内部落到控制器，返回键取消并回滚。
 */
public final class NavBarHost implements DockBarView.OnQuickAction, DockBarView.OnReorderModeChanged {

    private static final String TAG = "NavBarHost";

    /** Dock 快捷动作回调，由宿主实现（各动作的实际执行方式只有宿主知道）。 */
    public interface OnNavAction {

        /**
         * 执行快捷动作。
         *
         * @param action {@link INavBarController#ACTION_360} 等动作 token
         */
        void onNavAction(String action);
    }

    private final Activity activity;
    private final DockBarView dockBar;
    private final INavBarController controller;
    private final OnNavAction navAction;

    public NavBarHost(Activity activity, DockBarView dockBar, INavBarController controller,
                      OnNavAction navAction) {
        this.activity = activity;
        this.dockBar = dockBar;
        this.controller = controller;
        this.navAction = navAction;
    }

    /** 渲染槽位并接上动作与重排提示；可重复调用。 */
    public void attach() {
        if (dockBar == null) {
            return;
        }
        dockBar.setQuickActions(controller);
        dockBar.setOnQuickAction(this);
        dockBar.setOnReorderModeChanged(this);
    }

    /** 是否处于重排模式（宿主按键路由用）。 */
    public boolean isReordering() {
        return dockBar != null && dockBar.isReordering();
    }

    /** 进入重排模式；控制器不可用时静默不进入。 */
    public void beginReorder() {
        if (dockBar != null) {
            dockBar.beginReorder();
        }
    }

    /**
     * 取消重排并回滚到进入前的顺序（不落盘）。
     *
     * @return true 表示确实取消了一次进行中的重排
     */
    public boolean cancelReorder() {
        if (!isReordering()) {
            return false;
        }
        dockBar.endReorder(false);
        toast(R.string.nav_reorder_canceled);
        return true;
    }

    // ---------------- DockBarView.OnQuickAction ----------------

    @Override
    public void onQuickAction(String action) {
        if (handleLegacyAction(action)) {
            return;
        }
        if (navAction != null) {
            navAction.onNavAction(action);
        }
    }

    // ---------------- DockBarView.OnReorderModeChanged ----------------

    @Override
    public void onReorderModeChanged(boolean reorder) {
        toast(reorder ? R.string.nav_reorder_hint : R.string.nav_reorder_saved);
    }

    // ---------------- 内部 ----------------

    /**
     * 旧导航条遗留 token 的就地兼容。
     *
     * <p>默认槽位已经换成 360 / 主页 / 音乐 / 应用，但这些 token 仍可能存在于老用户的落盘配置里，
     * 被换进槽位后按下必须有反应，否则等于给了个死按钮。
     *
     * @return true 表示本类已处理，不再下发宿主
     */
    private boolean handleLegacyAction(String action) {
        if (INavBarController.ACTION_SETTINGS.equals(action)) {
            // 与快捷菜单同一口径：先开本应用工具箱（系统设置是它里面的二级入口）
            QuickActions.launchToolbox(activity);
            return true;
        }
        if (INavBarController.ACTION_VOLUME.equals(action)) {
            toast(toggleMute() ? R.string.nav_volume_muted : R.string.nav_volume_unmuted);
            return true;
        }
        if (INavBarController.ACTION_RECENT.equals(action)) {
            // 最近应用列表属平台受限能力，本机拿不到时如实提示，不编造列表
            toast(R.string.nav_recent_unavailable);
            return true;
        }
        return false;
    }

    /**
     * 音量槽位：媒体流静音开关。
     *
     * <p>用音量档位表达静音（0 = 静音），不用 {@code isStreamMute} / {@code setStreamMute}：
     * 前者是 API 23 新增、后者自 API 23 起已废弃，而且部分车机 ROM 直接限制媒体流静音。
     * {@code getStreamVolume} / {@code setStreamVolume} 是 API 1 起就有的稳定接口。
     *
     * @return 切换后是否为静音态；系统服务不可用时按未静音返回
     */
    private boolean toggleMute() {
        AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return false;
        }
        try {
            boolean muted = am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
            // 取消静音时恢复到中档而不是上次音量，给旋钮一个能听见的起点
            int target = muted ? Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2) : 0;
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            return !muted;
        } catch (RuntimeException e) {
            // 部分车机 ROM 限制媒体流音量：只记失败事实，界面照常
            Log.w(TAG, "媒体流静音切换失败", e);
            return false;
        }
    }

    private void toast(int resId) {
        if (activity != null && !activity.isFinishing()) {
            Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show();
        }
    }
}
