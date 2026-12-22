package com.lykeke.launcher.floatball;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

import com.lykeke.launcher.data.GlobalActionBridge;

/**
 * 全局导航动作的无障碍服务（UI 表现层，只做转发）。
 *
 * 提供「返回 / 回桌面 / 最近任务」三个入口才有得用；而这三件事只有
 * {@code AccessibilityService#performGlobalAction} 能做——普通应用发不了系统级的
 * BACK / HOME / RECENTS。
 *
 * 底栏的「返回 / 回桌面 / 最近任务 / 息屏」四个动作也走这里——派单明令「复用同一个服务」。
 * 新增的只是 {@link GlobalActionBridge#ACTION_DISPLAY_OFF} 这一路
 * （{@code GLOBAL_ACTION_LOCK_SCREEN}，28 起才有；低版本系统会返回 false，见下面的说明）。
 *
 * <p><b>最小权限面，只做全局动作</b>：
 * <ul>
 *   <li>{@link #onAccessibilityEvent} <b>空实现</b>：不读界面内容、不监听事件；</li>
 *   <li><b>不实现</b> {@code onKeyEvent}：不抓按键、不拦按键（那是 {@code ui/KeyCaptureService}
 *       的活，两者互不复用）；</li>
 *   <li>XML 能力集只有 {@code canPerformGestures="false"} 与 {@code feedbackGeneric}，
 *       不申请窗口内容检索、不申请键过滤。</li>
 * </ul>
 *
 * <p><b>业务零</b>：本类全部内容是「动作号 → 平台常量」一次映射 + 转发一行，
 * 不含界面、不落盘、不启线程、不写业务日志。动作号定义在
 * {@link GlobalActionBridge}，本类不反向依赖悬浮球。
 *
 * <p><b>Framework 实例化</b>：服务由系统在用户授权后绑定，无法构造注入，
 * 故连上时向 {@link GlobalActionBridge#attach} 登记自己，解绑时撤销。
 * 这是 {@code 项目约定.md} §4「Framework 实例化的 Service 允许 static 桥」口径的第三处应用。
 */
public class GlobalActionService extends AccessibilityService implements GlobalActionBridge.Performer {

    /**
     * 「没有这个动作」的哨兵值。
     *
     * <p>平台动作号从 1 起（{@code GLOBAL_ACTION_BACK} = 1），0 不被任何动作占用；
     * 但本类不直接写 0 字面量——见 {@link #toPlatformAction} 的说明。
     */
    private static final int NO_GLOBAL_ACTION = 0;

    /** 唯一登记表存的就是本实例；解绑时用它撤销。 */
    private final GlobalActionBridge.Performer self = this;

    /** 服务连上：登记进静态桥，悬浮球的三项导航动作从此可用。 */
    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        GlobalActionBridge.attach(self);
    }

    /**
     * 服务被系统解绑：撤销登记。
     *
     * <p>用户关掉无障碍开关、或系统回收本服务时都会走到这里；撤销之后悬浮球立刻回到置灰态，
     * 不会出现「点了没反应」。
     */
    @Override
    public boolean onUnbind(Intent intent) {
        GlobalActionBridge.detach(self);
        return super.onUnbind(intent);
    }

    /** 服务销毁：再撤一次（部分 ROM 解绑后不回调 onUnbind），撤销本身幂等。 */
    @Override
    public void onDestroy() {
        GlobalActionBridge.detach(self);
        super.onDestroy();
    }

    /**
     * 执行全局动作：本类唯一的功能，动作号到平台常量只在 {@link #toPlatformAction} 映射一次。
     *
     * @param action {@link GlobalActionBridge#ACTION_BACK} / {@code ACTION_HOME} /
     *               {@code ACTION_RECENTS} / {@code ACTION_DISPLAY_OFF}
     * @return true 表示系统接受；动作号非法或系统拒绝返回 false
     */
    @Override
    public boolean perform(int action) {
        int platform = toPlatformAction(action);
        if (platform == NO_GLOBAL_ACTION) {
            return false;
        }
        try {
            return performGlobalAction(platform);
        } catch (RuntimeException e) {
            // 个别固件改过 AccessibilityService，performGlobalAction 会抛
            // （与数据层 GlobalActionBridge 的 catch 同一口径：吞掉并回 false，
            // 由界面按「不可用」提示，不让一次点击带崩悬浮窗 / 底栏）
            return false;
        }
    }

    /**
     * 动作号 → {@code AccessibilityService.GLOBAL_ACTION_*}；非法值返回 {@link #NO_GLOBAL_ACTION}。
     *
     * <p><b>为什么用常量而不是字面量 0</b>：{@code GLOBAL_ACTION_BACK} 恰好是 1，
     * 而 0 目前没有动作占用——用魔法 0 当哨兵值，将来平台若新增 0 号动作就会静默错位。
     * 常量名把这个约定写进代码。
     *
     * <p><b>息屏是 28 才有的动作</b>：{@link #GLOBAL_ACTION_LOCK_SCREEN} 这个常量在
     * compileSdk 34 上编得过，但在 28 以下的系统上那个整数没有对应动作，
     * {@code performGlobalAction} 会返回 false。这里<b>不</b>按版本号另开分支——
     * 「能不能做」由 {@code domain/UnavailableNavBarHost#canPerform} 按版本回答，
     * 服务侧只管把动作号递上去。
     */
    private int toPlatformAction(int action) {
        if (action == GlobalActionBridge.ACTION_BACK) {
            return GLOBAL_ACTION_BACK;
        }
        if (action == GlobalActionBridge.ACTION_HOME) {
            return GLOBAL_ACTION_HOME;
        }
        if (action == GlobalActionBridge.ACTION_RECENTS) {
            return GLOBAL_ACTION_RECENTS;
        }
        if (action == GlobalActionBridge.ACTION_DISPLAY_OFF) {
            return GLOBAL_ACTION_LOCK_SCREEN;
        }
        return NO_GLOBAL_ACTION;
    }

    /** 无障碍事件流：本服务不读界面内容，一律忽略。 */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 单一用途：只执行全局动作，不读窗口内容
    }

    /** 无障碍中断：本服务无状态可清，动作控制权本就不在服务手里。 */
    @Override
    public void onInterrupt() {
        // 只做全局动作，无需处理
    }
}
