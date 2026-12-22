package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.camera360.Camera360Controller;

/**
 * Dock 快捷动作路由（ui 层）。
 *
 * <p>{@link NavBarHost} 只负责「槽位视图 ↔ domain 控制器」这一半，动作 token 经
 * {@link NavBarHost.OnNavAction} 透传出来；本类是那一半的落点，把 token 翻成真实动作。
 * 抽出来的理由与 {@link NavBarHost} 相同：桌面 {@code LauncherActivity} 已经贴着单文件行数上限，
 * 路由不该继续堆在它里面。
 *
 * <p><b>依赖方向</b>：全景只需要一个 Activity，本类自己执行；
 * 而「收起叠加层」「打开内置音乐页」「打开应用抽屉」这三件事必须由桌面自己收抽屉 / 弹层 / 全屏页，
 * 本类看不到那些视图，因此经构造传入的三个 {@link Runnable} 回调给宿主，
 * 不反向持有桌面视图。
 *
 * <p>旧导航条遗留 token（最近 / 音量 / 设置）不走这里——{@link NavBarHost} 已就地兼容。
 * 本类只认 Dock 当前默认四槽，未知 token 静默忽略，不做假动作。
 */
public final class DockActionRouter implements NavBarHost.OnNavAction {

    private final Activity activity;
    /** 收起抽屉 / 弹层 / 音乐全屏页，把焦点交回当前模式的磁贴。 */
    private final Runnable closeOverlays;
    /** 打开内置音乐全屏页。 */
    private final Runnable openMusicPage;
    /** 打开应用抽屉（叠加层显隐与扫码由 {@link AppDrawerHost} 负责）。 */
    private final Runnable openAppDrawer;

    /**
     * @param activity       目标桌面，用于拉起全景；为 null 时静默不做
     * @param closeOverlays  收起叠加层的出口，可为 null
     * @param openMusicPage  打开内置音乐页的出口，可为 null
     * @param openAppDrawer  打开应用抽屉的出口，可为 null
     */
    public DockActionRouter(Activity activity, Runnable closeOverlays, Runnable openMusicPage,
                            Runnable openAppDrawer) {
        this.activity = activity;
        this.closeOverlays = closeOverlays;
        this.openMusicPage = openMusicPage;
        this.openAppDrawer = openAppDrawer;
    }

    @Override
    public void onNavAction(String action) {
        if (INavBarController.ACTION_360.equals(action)) {
            openCamera360();
            return;
        }
        if (INavBarController.ACTION_HOME.equals(action)) {
            run(closeOverlays);
            return;
        }
        if (INavBarController.ACTION_MEDIA.equals(action)) {
            run(openMusicPage);
            return;
        }
        if (INavBarController.ACTION_APPS.equals(action)) {
            run(openAppDrawer);
        }
    }

    private static void run(Runnable task) {
        if (task != null) {
            task.run();
        }
    }

    /** 360 环视：交给领域层按包名 / 广播拉起，打不开时与桌面车控胶囊统一弹出 Toast 提示。 */
    private void openCamera360() {
        if (activity != null && !Camera360Controller.getInstance(activity).launchAvmCamera(activity)) {
            Toast.makeText(activity, R.string.vehicle_control_avm_unavailable,
                    Toast.LENGTH_SHORT).show();
        }
    }
}
