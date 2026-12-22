package com.lykeke.launcher.desktop;

import android.content.Context;
import java.util.List;

/**
 * 桌面与常驻 Dock 应用路由契约接口。
 * 遵循三层架构隔离，管理应用列表枚举、路由拉起与 Dock 排列即时落盘。
 */
public interface ILauncherManager {

    /**
     * 异步加载已安装的应用列表。
     */
    void loadInstalledApps(AppCallback callback);

    /**
     * 拉起指定应用。
     *
     * @param context 上下文
     * @param pkg     应用包名
     * @param cls     主入口 Activity 类名（可为 null）
     * @return 是否成功拉起
     */
    boolean launchApp(Context context, String pkg, String cls);

    /**
     * 获取常驻 Dock 栏应用列表。
     */
    List<AppItem> getDockApps();

    /**
     * 保存常驻 Dock 栏应用列表并即时落盘。
     */
    void saveDockApps(List<AppItem> apps);

    /**
     * 当前桌面模式：{@link LauncherMode#MODE_WALLPAPER} / {@link LauncherMode#MODE_VEHICLE} /
     * {@link LauncherMode#MODE_MAP}，读取时保证落在合法区间。
     */
    int getLauncherMode();

    /**
     * 设置桌面模式并立即落盘，越界钳制到合法区间。
     *
     * @param mode 见 {@link LauncherMode} 常量
     */
    void setLauncherMode(int mode);

    interface AppCallback {
        void onLoaded(List<AppItem> apps);

        /**
         * 加载失败回调（主线程）。
         *
         * <p>旧调用端若未覆写此方法，默认实现为空操作，确保向后兼容。
         * 失败不等于空列表——空列表走 {@link #onLoaded}，仅真正抛出异常才走此路。
         *
         * @param cause 失败原因，可为 null（表示未知异常）
         */
        default void onError(Exception cause) {
            // 默认空操作：旧调用端无需修改即可安全兼容
        }
    }
}
