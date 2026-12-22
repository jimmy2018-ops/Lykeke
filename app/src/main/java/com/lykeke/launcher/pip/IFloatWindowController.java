package com.lykeke.launcher.pip;

import android.view.View;

/**
 * 导航悬浮小窗控制契约（domain 层接口）。
 *
 * <p>本工程不用系统画中画（{@code PictureInPictureMode} 只能让本应用 Activity 进小窗，
 * 无法在别的应用上层悬浮显示导航），统一用 {@code WindowManager} 悬浮小窗，
 * API 19 起全档通用。实现见 {@link FloatWindowController}。
 */
public interface IFloatWindowController {

    /**
     * 显示小窗。
     *
     * @param content  小窗内容视图
     * @param l        生命周期回调，可为 null
     */
    void show(View content, Listener l);

    /** 隐藏小窗；未显示时为安全空操作。 */
    void hide();

    /** 小窗当前是否在屏上。 */
    boolean isShowing();

    /**
     * 把小窗移到指定坐标（左上角原点，px）。越界会被夹回屏幕内并同步落盘。
     * 触摸拖动与方向键平移都走这里。
     */
    void setPosition(int x, int y);

    /** 当前坐标 {@code [x, y]}。 */
    int[] position();

    /** 是否允许触摸拖动；false 时窗身触摸交给内容视图（如关闭按钮）。 */
    void setDraggable(boolean draggable);

    /** 小窗生命周期回调。 */
    interface Listener {
        void onShown();

        void onHidden();

        void onPositionChanged(int x, int y);

        /** 无法显示时回调（能力缺失 / 无悬浮窗权限 / 加窗失败），不抛异常。 */
        void onError(String reason);
    }
}
