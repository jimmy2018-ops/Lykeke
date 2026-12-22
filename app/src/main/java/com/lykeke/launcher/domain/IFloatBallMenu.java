package com.lykeke.launcher.domain;

/**
 *
 * <p><b>为什么需要它</b>：方控动作 {@code ACTION_TOGGLE_FLOATBALL_MENU} 要的是
 * 「把球那份菜单叫出来」，而菜单本身归 {@code floatball/FloatBallService}（UI 表现层）。
 * {@code keys/CustomKeyManager} 属业务领域层，<b>不许 import UI 包</b>
 * （{@code ARCHITECTURE.md} §1.2 的跨层红线）。所以这里只立契约，
 * 由桌面在装配按键执行器时把实现注入进来——与
 * {@link INaviCastSwitch} 同一条路，不为这一件事新开静态桥。
 *
 * <p><b>为什么不让服务自己注册</b>：那会引入一个「进程级静态字段持 UI 服务」的新豁免，
 * 而 {@code 项目约定.md} §4 的静态桥豁免只批给了 Framework 实例化的三类服务
 * （{@code PlayingListener} / {@code KeyCaptureService} / {@code GlobalActionService}）。
 * {@code FloatBallService} 是本应用自己起来的，不在其列，不给它开后门。
 *
 * <p><b>诚实可用性</b>：{@link #toggleMenu()} 返回 {@code false} 表示「这一下什么都没做成」
 * ——球被用户关掉、服务没起来、窗口没挂上都属于这一种。调用方据此记一条脱敏日志，
 * <b>不要</b>把它当异常往上抛：用户按键时球恰好不在屏，不该让桌面崩。
 */
public interface IFloatBallMenu {

    /**
     * 开 / 关一次悬浮球菜单（开着就收起、关着就展开）。
     *
     * <p>必须在主线程调用：它要改窗口标志位并重挂窗口。
     *
     * @return true 表示真的翻了一次；false 表示球不在屏或用户已关掉球，什么都没做
     */
    boolean toggleMenu();
}
