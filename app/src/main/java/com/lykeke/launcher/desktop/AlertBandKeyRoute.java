package com.lykeke.launcher.desktop;

import android.view.KeyEvent;

/**
 * 告警浮层带的<b>焦点路由</b>（§4A.8.2 那张表，逐行实现；可 JVM 单测）。
 *
 * <p><b>规格原文逐行对应</b>（{@code docs/HMI-SmartBar与小窗-两个方向.md} 608~628 行）：
 * <table border="1">
 *   <caption>从 / 按 / 到</caption>
 *   <tr><th>从</th><th>按</th><th>到</th><th>本类的常量</th></tr>
 *   <tr><td>Dock 最后一站（临态宽格）</td><td>UP</td><td>「查看」动作片（唯一入口）</td>
 *       <td>{@link #STAY_ON_BAND} → {@link #FOCUS_ACTION}</td></tr>
 *   <tr><td>Dock 任一站（非最后一站）</td><td>UP</td><td>桌面内容区，<b>不跳到带</b></td>
 *       <td>{@link #DESKTOP_CONTENT}</td></tr>
 *   <tr><td>「查看」动作片</td><td>LEFT / RIGHT / UP</td><td>留在带上（自指）</td>
 *       <td>{@link #STAY_ON_BAND}</td></tr>
 *   <tr><td>「查看」动作片</td><td>DOWN</td><td>回 Dock 最后一站（唯一出口）</td>
 *       <td>{@link #DOCK_LAST_SLOT}</td></tr>
 *   <tr><td>「查看」动作片</td><td>ENTER</td><td>打开告警详情页</td>
 *       <td>{@link #OPEN_DETAIL}</td></tr>
 *   <tr><td>「查看」动作片</td><td>BACK</td><td><b>先收带</b>，再按一次才退屏</td>
 *       <td>{@link #RETRACT_BAND}</td></tr>
 * </table>
 *
 * <p><b>带默认不进主焦点链</b>（§4A.8 的核心原则）：本类没有「从别的站走到带」的路径——
 * 唯一的进门是「Dock 最后一站 + UP」，唯一出门是「DOWN 回 Dock 最后一站」。
 * 方控在 Dock 里走一圈不会掉进带里。
 *
 * <p><b>为什么路由要独立成类</b>：四件事（方位键 / ENTER / BACK / 焦点不许掉到桌面）
 * 分散在 {@code LauncherActivity.onKeyDown} 与 {@code LauncherBackRouter} 两处，
 * 迟早出现「按 DOWN 回不去」或者「BACK 收带又把焦点丢给桌面」这类只在特定顺序下复现的问题。
 * 位移与出口只在这一张表里，按键侧只负责执行。
 */
public final class AlertBandKeyRoute {

    /** 什么都不做（本拍不接管这个键，交回既有路由）。 */
    public static final int PASS = 0;

    /** 把焦点移到带上的「查看」动作片（唯一入口）。 */
    public static final int FOCUS_ACTION = 1;

    /** 焦点留在带上（自指：左右没有别的站，上面也没有）。 */
    public static final int STAY_ON_BAND = 2;

    /** 焦点回 Dock 最后一站（唯一出口）。 */
    public static final int DOCK_LAST_SLOT = 3;

    /** 回桌面内容区（既有 {@code LauncherInputRoute} 路由）。 */
    public static final int DESKTOP_CONTENT = 4;

    /** 打开告警详情页（车辆状态 / 胎压页，按告警类型决定）。 */
    public static final int OPEN_DETAIL = 5;

    /** BACK：先收带，焦点回 Dock 最后一站；本次不退出任何屏。 */
    public static final int RETRACT_BAND = 6;

    private AlertBandKeyRoute() {
    }

    /**
     * 带在屏上时按某个键的结论。
     *
     * @param keyCode       键码
     * @param bandVisible   带此刻是否在屏上；不在屏上时本函数一律 {@link #PASS}
     * @param onBand        焦点是否在带的「查看」动作片上
     * @param onDockLast    焦点是否在 Dock 最后一站（临态宽格）
     * @param bandFocusable 带上此刻有没有可获焦的「查看」动作（§4A.8.1：无动作时带是 0 站）
     * @return 路由结论之一
     */
    public static int onBandKey(int keyCode, boolean bandVisible, boolean onBand,
                                boolean onDockLast, boolean bandFocusable) {
        if (!bandVisible) {
            return PASS;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // §4A.8.2：带在屏上时 BACK 一次只做一件事——先收带，与焦点在不在带上无关。
            // 判定只看「带在屏上」：若按焦点分流，「带在屏上、焦点在 Dock」会走到下面的
            return RETRACT_BAND;
        }
        if (onBand) {
            return fromBand(keyCode);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            // 「Dock 最后一站 UP → 查看」是唯一入口；非最后一站的 UP 照旧去桌面内容区。
            if (onDockLast && bandFocusable) {
                return FOCUS_ACTION;
            }
            return DESKTOP_CONTENT;
        }
        return PASS;
    }

    /** 焦点在带上时那张表的逐行实现（BACK 已由上面的可见性判据统一处理）。 */
    private static int fromBand(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
                // 带内只有这一站，左右上下都没有别的站 → 自指，焦点不许跑去桌面。
                return STAY_ON_BAND;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return DOCK_LAST_SLOT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return OPEN_DETAIL;
            default:
                return PASS;
        }
    }

    /**
     * 带收起之后焦点该落在哪。
     *
     * <p>§4A.8.2 返回路径第 2 条写死："带先收起（焦点回 Dock 最后一站，<b>不掉到桌面</b>）"。
     * 不许收起之后就撒手不管。
     *
     * @return 常量 {@link #DOCK_LAST_SLOT}
     */
    public static int focusAfterRetract() {
        return DOCK_LAST_SLOT;
    }

    /**
     * 这个结论要不要吃掉按键（不让它继续往系统里走）。
     *
     * <p>{@link #PASS} 与 {@link #DESKTOP_CONTENT} 都不吃：后者是「交给既有路由」，
     * 由既有路由决定吃什么。其余六个都是本类明确的去向，必须吃掉。
     *
     * @param route 路由结论
     * @return true 表示调用方应消费这个按键
     */
    public static boolean consumes(int route) {
        return route != PASS && route != DESKTOP_CONTENT;
    }

    /**
     * 焦点站数（§4A.8.1 那张表的一列）。
     *
     * <p>口径沿用 §3.5 一个字不改：一个可获焦的控件算一站；分隔线不计站；
     * 装饰（状态点、大数字）不计站。
     *
     * @param dockStations   Dock 的站数（方向 A 的 8 站，由调用方数出来）
     * @param bandFocusable  带上此刻有没有可获焦的「查看」
     * @return 合计站数：① 8 / ② 无动作 8 / ② 有动作 9
     */
    public static int stationCount(int dockStations, boolean bandFocusable) {
        int dock = Math.max(0, dockStations);
        return bandFocusable ? dock + 1 : dock;
    }
}
