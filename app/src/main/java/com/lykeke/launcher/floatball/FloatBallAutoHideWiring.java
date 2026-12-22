package com.lykeke.launcher.floatball;

import android.content.Context;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import com.lykeke.launcher.data.AndroidForegroundProbe;
import com.lykeke.launcher.dockoverlay.DockOverlayForeground;
import com.lykeke.launcher.domain.IForegroundProbe;
import com.lykeke.launcher.domain.SettingsStores;

/**
 *
 * <p><b>它管的是「球此刻该不该在屏上」</b>，与「球怎么画、怎么拖」是两件事：
 * 挂前台节拍、按落盘开关先落一次态、以及在前台回调里把「前台是谁」也折进来算一次。
 *
 * <p><b>为什么复用 {@link DockOverlayForeground}</b>：全工程只允许一个「本应用在不在前台」
 * 的计数源（见 {@code 项目约定.md} 对该类的豁免条款）。悬浮 Dock 用的也是它，
 * 两处读同一个真值，不会出现「Dock 说不在前台、球说在前台」。
 *
 * <p><b>探测器按需创建一次、进程内复用</b>：服务是常驻的，每次前台回调都 {@code new}
 * 一个探测器会白建一次对象。智能显隐关着时问都不要问一次——那时结论与老口径完全相同。
 *
 * <p><b>关掉智能显隐时不挂监听</b>：不订阅就不会被回调，也就不存在「关着却还在变」这种事。
 */
final class FloatBallAutoHideWiring {

    private static final String TAG = "FloatBall";

    private final Context context;
    private final FloatBallAutoHideController controller;
    private final WindowManager windowManager;
    private final View ballRoot;
    private final WindowManager.LayoutParams windowParams;

    private IForegroundProbe foregroundProbe;

    private final DockOverlayForeground.Listener foregroundListener =
            new DockOverlayForeground.Listener() {
                @Override
                public void onSelfForegroundChanged(boolean selfForeground) {
                    apply(selfForeground);
                }
            };

    /**
     * @param context       服务 Context（读落盘开关与判默认桌面都用它）
     * @param windowManager 窗口管理器（重刷标志位时用）
     * @param ballRoot      窗口根视图
     * @param windowParams  窗口参数（智能显隐改的是它的 flags）
     */
    FloatBallAutoHideWiring(Context context, WindowManager windowManager, View ballRoot,
                            WindowManager.LayoutParams windowParams) {
        this.context = context;
        this.windowManager = windowManager;
        this.ballRoot = ballRoot;
        this.windowParams = windowParams;
        this.controller = new FloatBallAutoHideController(ballRoot, windowParams, new Reapply());
    }

    /** 挂前台节拍、按落盘开关先落一次态。 */
    void install() {
        boolean smart = smartHideOn();
        // 服务可能晚于工具箱弹层起来（球被系统回收后重启），
        // 那时弹层还开着，球一挂上就得让开，不能先亮一下再消失。
        controller.settle(visibleNow(FloatBallYield.shouldYield()));
        if (smart) {
            DockOverlayForeground.install(context);
            DockOverlayForeground.addListener(foregroundListener);   // 注册即回调一次当前值
        }
    }

    /**
     *
     * <p><b>让位是临时的、压过一切的</b>：模态弹层（工具箱）开着时球一定隐藏，
     * 不看用户开关；弹层关闭后球回到「用户自己的档」，<b>一个落盘值都不改</b>。
     *
     * <p><b>为什么复用 {@link FloatBallAutoHideController#apply}</b>：
     * 那一条支已经把「改不透明度 + 加撤 FLAG_NOT_TOUCHABLE + updateViewLayout」
     * 三件事做齐了——让位必须<b>连触摸一起让</b>，
     * 自己再写一遍就会漏掉标志位（球看不见却还吃触摸）。
     *
     * @param yield true 表示该让位（球临时隐藏）
     */
    void applyYield(boolean yield) {
        controller.apply(visibleNow(yield));
    }

    /**
     * 球此刻最终该不该显示：<b>用户自己的档</b> 与 <b>让位</b> 两条一起算。
     *
     * <p><b>为什么这两条必须合到一处算</b>：前台节拍每秒报一次，
     * 而让位是<b>临时状态</b>。若节拍那条支只按「用户自己的档」算，
     * 它会在下一次节拍里把让位<b>覆盖掉</b>——球又冒回来看不见的地方。
     * 所以两条输入走<b>同一个</b>出口，谁也不许绕过谁。
     *
     * @param yield 此刻是否该让位
     * @return true 表示球该显示
     */
    private boolean visibleNow(boolean yield) {
        boolean smart = smartHideOn();
        boolean wanted = shouldShow(smart, DockOverlayForeground.isSelfForeground());
        // 让位压过一切：弹层开着 → 球一定隐藏，不看用户开关。
        // 弹层关闭 → 球回到「用户自己的档」，一个落盘值都不改。
        // 判定收在 FloatBallYield.visibleGiven 一处（纯函数，可 JVM 单测）。
        return yield ? FloatBallYield.visibleGiven(false)
                : FloatBallYield.visibleGiven(wanted);
    }

    /** 服务销毁时退订：进程级静态表会一直钉住已销毁的服务。 */
    void release() {
        DockOverlayForeground.removeListener(foregroundListener);
        FloatBallYield.setListener(null);
    }

    /**
     * 按前台态与落盘开关算一次该不该显示。
     *
     * 它会在下一秒把让位覆盖掉——球又冒回来看不见的地方。
     */
    private void apply(boolean selfForeground) {
        controller.apply(visibleNow(FloatBallYield.shouldYield()));
    }

    /** 落盘的「智能隐藏」开关（熄火断电不丢，每次现读）。 */
    private boolean smartHideOn() {
        return FloatBallAutoHide.real(SettingsStores.get(context)).isSmartHide();
    }

    /**
     * 把「前台是谁」也折进来算一次该不该显示。
     *
     * 它用「本应用是不是默认桌面 + 本应用在不在前台」两条<b>已知事实</b>重定义
     * 不是默认桌面时不再盲目出球。
     */
    private boolean shouldShow(boolean smart, boolean selfForeground) {
        boolean userEnabled = FloatBallSwitch.isEnabled(context);
        if (!smart) {
            return FloatBallAutoHide.shouldShow(userEnabled, false, selfForeground);
        }
        return ReturnBallPolicy.visibility(userEnabled, true, isDefaultHome(),
                selfForeground, probe().current()) == ReturnBallPolicy.SHOW;
    }

    /**
     * 本应用是不是默认桌面（差距表 #155 的判定复用同一口径，实现在 {@link HomeAction}）。
     *
     * <p>每次算都问一次平台出口：用户可能在本次会话里刚把本应用设成默认桌面，
     * 缓存住会让球在那之后一整个会话里都不出。查询本身是 {@code PackageManager}
     * 的一次解析，被前台回调的节拍（1 秒）兜着，代价可接受。
     */
    private boolean isDefaultHome() {
        return HomeAction.isDefaultHome(context);
    }

    /** 进程内唯一的探测器。 */
    private IForegroundProbe probe() {
        if (foregroundProbe == null) {
            foregroundProbe = new AndroidForegroundProbe(context);
        }
        return foregroundProbe;
    }

    /** 重刷窗口标志位：窗口已被系统摘掉时不改标志位也不崩，下一次挂窗会重新算。 */
    private final class Reapply implements FloatBallAutoHideController.WindowHost {
        @Override
        public boolean reapply() {
            try {
                windowManager.updateViewLayout(ballRoot, windowParams);
                return true;
            } catch (Exception e) {
                Log.w(TAG, "reapply failed", e);
                return false;
            }
        }
    }
}
