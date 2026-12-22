package com.lykeke.launcher.desktop;

import android.app.Activity;

/**
 * 高德广播 → 桌面视图的翻译（UI 层）：地图磁贴、导航小窗、主题跟随。
 *
 * 广播来一条数据，转给某个已经存在的视图，既不判状态也不落盘。抽出来之后
 * 桌面只剩一句 {@code new LauncherGuideBinder(this, modeMap, theme, quickMenu)}。
 *
 * <p><b>为什么不是三个回调</b>：三个落点的<b>触发源是同一个</b>（{@code IAmapBridge.GuideListener}），
 * 拆成三个 lambda 就得在宿主里留三个字段、三行装配，还要让宿主知道「导航更新顺手开小窗」
 * 这种跨视图细节。合成一个类之后，「广播做什么」只在本类里读得到。
 *
 * <p>分层：只调视图的公开方法，不 import domain / data，不落盘、不判系统版本。
 */
final class LauncherGuideBinder implements LauncherSignalAdapters.GuideTarget {

    private final Activity activity;
    private final MapModeView modeMap;
    private final LauncherTheme theme;
    private final QuickMenuView quickMenu;

    /**
     * @param activity  宿主页面（导航小窗要拿它起浮窗）；可为 null，此时只更新磁贴与主题
     * @param modeMap   地图模式视图，不可为 null
     * @param theme     主题跟随器，可为 null
     * @param quickMenu 快捷菜单，可为 null（菜单没建好时跳过日夜）
     */
    LauncherGuideBinder(Activity activity, MapModeView modeMap, LauncherTheme theme,
                        QuickMenuView quickMenu) {
        this.activity = activity;
        this.modeMap = modeMap;
        this.theme = theme;
        this.quickMenu = quickMenu;
    }

    @Override
    public void onGuide(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {
        if (modeMap != null) {
            modeMap.updateGuide(curRoad, nextRoad, iconType, remainDist, remainTime);
        }
        if (activity != null) {
            NavMiniWindowTrigger.onGuideUpdate(activity, nextRoad, iconType, remainDist);
        }
    }

    @Override
    public void onDriveWay(int laneCount, int[] laneTypes, int[] laneStatus) {
        if (modeMap != null) {
            modeMap.updateDriveWay(laneCount, laneTypes, laneStatus);
        }
    }

    @Override
    public void onDayNight(int dayNightMode) {
        if (theme != null) {
            theme.applyMode(dayNightMode);
        }
        if (quickMenu != null) {
            quickMenu.setDayNightMode(dayNightMode);
        }
        // 与卡片 / Dock 同一条规矩（日间白玻璃、夜间黑玻璃）。
        // 这里是高德广播那条真实的切档路径（onResume 那条只在前台切换时走）。
        if (activity != null) {
            com.lykeke.launcher.safety.SafeModeBanner.refreshGlass(activity);
        }
    }
}
