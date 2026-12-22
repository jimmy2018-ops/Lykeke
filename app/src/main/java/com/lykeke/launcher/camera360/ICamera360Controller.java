package com.lykeke.launcher.camera360;

import android.content.Context;

/**
 * 360 环视倒车联动控制契约接口。
 * 遵循三层架构隔离，管理倒车档位信号、防抖处理与 360 影像拉起/关闭状态机。
 */
public interface ICamera360Controller {

    int ACTION_NONE = 0;

    int ACTION_OPEN = 1;

    int ACTION_CLOSE = 2;

    /**
     * 档位发生变更。
     *
     * @param gear 目标档位代码，例如 "R", "D", "P", "N"
     */
    void onGearChanged(String gear);

    void onRadarAppeared();

    /**
     * 触发唤起 360 环视应用。
     *
     * @param context 上下文
     * @return 唤起动作是否执行成功
     */
    boolean launchAvmCamera(Context context);

    /**
     * 关闭 360 环视回到桌面。
     *
     * @param context 上下文
     * @return 关闭动作是否执行成功
     */
    boolean closeAvmCamera(Context context);

    /**
     * 是否启用倒车自动唤起 360 环视。
     */
    boolean isAutoTriggerEnabled();

    /**
     * 设置是否启用倒车自动唤起 360 环视。
     */
    void setAutoTriggerEnabled(boolean enabled);
}
