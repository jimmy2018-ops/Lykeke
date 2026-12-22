package com.lykeke.launcher.desktop;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.lykeke.launcher.floatball.FloatBallService;
import com.lykeke.launcher.log.AppLog;

/**
 * 开放服务入口（UI 层，对应 docs/自建开放服务架构.md）：
 * 把 {@code com.lykeke.launcher.action.*} 六条广播翻译成既有功能入口，本类不含业务逻辑。
 *
 * <p>与 {@code daynight.DayNightReceiver} 同性质：外部事件转接，只做「action → 入口」派发，
 * 不 new View、不读写存储、不打印 extras。{@code exported} 且不声明权限，
 * 方控改键 App / 自动化脚本 / 第三方桌面这类普通 APK 才能调得动。
 *
 * <p><b>为什么派发抽成 {@link Host} 接口</b>：本工程只有 JUnit 4，没有 Robolectric 与 Mockito，
 * {@link BroadcastReceiver} 在 JVM 上构造即抛 {@code Stub!}。把「调谁」抽成接口后，
 * 派发与白名单能在纯 JVM 单测里跑（见 {@code OpenServiceReceiverTest}），
 * 版本相关的降级判定集中在 {@link ServiceHost} 一处。
 */
public class OpenServiceReceiver extends BroadcastReceiver {

    private static final String TAG = "OpenService";

    // ---------------- 对外协议（改名即破坏兼容） ----------------
    // 改动作顺序固定：先改架构文档 §1.1 → 再改这里 → 最后改 README

    /** A1 显示悬浮球。 */
    public static final String ACTION_SHOW_FLOATBALL = "com.lykeke.launcher.action.SHOW_FLOATBALL";
    /** A2 隐藏悬浮球。 */
    public static final String ACTION_HIDE_FLOATBALL = "com.lykeke.launcher.action.HIDE_FLOATBALL";
    /** A3 切换悬浮球显隐（真相源是服务实例，不另存副本）。 */
    public static final String ACTION_TOGGLE_FLOATBALL = "com.lykeke.launcher.action.TOGGLE_FLOATBALL";
    /** A4 拉起桌面并回壁纸模式。 */
    public static final String ACTION_OPEN_DESKTOP = "com.lykeke.launcher.action.OPEN_DESKTOP";
    /** A5 拉起桌面并打开应用抽屉。 */
    public static final String ACTION_OPEN_APP_DRAWER = "com.lykeke.launcher.action.OPEN_APP_DRAWER";
    /** A6 切桌面模式，需要 int extra {@link QuickActions#EXTRA_LAUNCHER_MODE}。 */
    public static final String ACTION_SWITCH_MODE = "com.lykeke.launcher.action.SWITCH_MODE";

    /**
     *
     * <p><b>为什么补这一条</b>：Dock 媒体宽格与壁纸卡的音乐入口都是<b>应用内</b>的点击，
     * 第三方（方控改键 App、自动化脚本、车机上的其它桌面）没有任何办法把用户带到音乐页：
     * {@code EXTRA_OPEN_MUSIC} 那条 extra 只能挂在「拉起桌面」的 Intent 上，
     * 而广播侧过去只暴露了拉桌面 / 开抽屉 / 切模式三条。
     *
     * <p>协议与其余六条同构：{@code exported}、不声明权限、无 extra、幂等
     * （音乐页已开着时 {@code openMusic()} 直接返回，不会叠第二层）。
     */
    public static final String ACTION_OPEN_MUSIC = "com.lykeke.launcher.action.OPEN_MUSIC";

    /** 同一 action 的防抖窗口（毫秒）。 */
    public static final long DEBOUNCE_MS = 500L;

    /**
     * A1/A3 兜底复检延迟（毫秒）。
     *
     * <p>{@code startService} 是异步的：onReceive 跑在主线程，服务 onCreate 要等本条广播
     * 返回后才执行，所以「调完 start 立刻查」必然查到「不在屏」，会把每次调用都误判成失败。
     * 等一帧再查，仍不在屏才是真没起来（后台限制 / 无悬浮窗权限）。
     */
    private static final long SHOW_RECHECK_MS = 250L;

    /** 进程级唯一防抖器：每条广播通常是新的 Receiver 实例，实例字段等于没防抖。 */
    private static final ActionDebouncer DEBOUNCER = new ActionDebouncer(DEBOUNCE_MS);

    /** 兜底复检用的主线程队列，进程内一份，别每次广播都新建 Handler。 */
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * 派发目标：真实实现见 {@link ServiceHost}，单测用假实现。
     *
     * <p>拆出这一层是为了可测性，不是新增分层——实现仍全部落在 desktop / floatball 既有入口。
     */
    interface Host {
        void showFloatBall();

        void hideFloatBall();

        boolean isFloatBallShowing();

        void openDesktop();

        void openAppDrawer();

        void switchMode(int mode);

        void openMusic();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (!isKnownAction(action)) {
            return;     // 陌生 action 静默忽略：不抛异常、不打日志，别被陌生 App 刷日志
        }
        handle(new ServiceHost(context), DEBOUNCER, action, SystemClock.uptimeMillis(),
                QuickActions.readLauncherModeExtra(intent));
    }

    /**
     * 白名单：开放服务只认自己那 7 条，别的 action 一律不借道（尤其 BOOT_COMPLETED，
     * 开机逻辑归 DayNightReceiver / ScheduledTaskReceiver / KeepAliveReceiver）。
     */
    static boolean isKnownAction(String action) {
        return ACTION_SHOW_FLOATBALL.equals(action)
                || ACTION_HIDE_FLOATBALL.equals(action)
                || ACTION_TOGGLE_FLOATBALL.equals(action)
                || ACTION_OPEN_DESKTOP.equals(action)
                || ACTION_OPEN_APP_DRAWER.equals(action)
                || ACTION_SWITCH_MODE.equals(action)
                || ACTION_OPEN_MUSIC.equals(action);
    }

    /**
     * 过滤 + 防抖 + 派发（纯 Java，可单测）。
     *
     * @param mode SWITCH_MODE 的目标模式；null 表示缺 extra 或类型不符，整条 action 忽略
     * @return 是否真的派发了
     */
    static boolean handle(Host host, ActionDebouncer debouncer, String action, long nowMs,
                          Integer mode) {
        if (host == null || debouncer == null || !isKnownAction(action)) {
            return false;
        }
        if (!debouncer.allow(action, nowMs)) {
            AppLog.w(TAG, "dropped by debounce: " + action);
            return false;
        }
        dispatch(host, action, mode);
        return true;
    }

    /** 按 action 走对应入口；不碰 Context / Intent，单测直接调这个。 */
    static void dispatch(Host host, String action, Integer mode) {
        if (host == null) {
            return;
        }
        if (ACTION_SHOW_FLOATBALL.equals(action)) {
            host.showFloatBall();
        } else if (ACTION_HIDE_FLOATBALL.equals(action)) {
            host.hideFloatBall();
        } else if (ACTION_TOGGLE_FLOATBALL.equals(action)) {
            // 真相源是服务实例：桌面销毁等路径也会改这个状态，自记 boolean 会分叉
            if (host.isFloatBallShowing()) {
                host.hideFloatBall();
            } else {
                host.showFloatBall();
            }
        } else if (ACTION_OPEN_DESKTOP.equals(action)) {
            host.openDesktop();
        } else if (ACTION_OPEN_APP_DRAWER.equals(action)) {
            host.openAppDrawer();
        } else if (ACTION_SWITCH_MODE.equals(action)) {
            dispatchSwitchMode(host, mode);
        } else if (ACTION_OPEN_MUSIC.equals(action)) {
            host.openMusic();
        }
    }

    /** 模式值越界由 {@link LauncherMode#clamp} 兜底；缺 extra / 类型不符只记日志不动作。 */
    private static void dispatchSwitchMode(Host host, Integer mode) {
        if (mode == null) {
            AppLog.w(TAG, "switch mode without valid extra, ignored");
            return;
        }
        host.switchMode(LauncherMode.clamp(mode));
    }

    /** 真实派发目标：全部落回既有入口，本类不新写业务逻辑。 */
    private static final class ServiceHost implements Host {

        private final Context context;

        ServiceHost(Context context) {
            Context app = context.getApplicationContext();
            this.context = app != null ? app : context;
        }

        @Override
        public void showFloatBall() {
            FloatBallService.setEnabled(context, true);
            // §6.2 降级：不判版本、不靠捕获异常猜原因，只看「服务起来后球在不在屏」。
            // 仍不在屏就拉起桌面兜底——桌面 onCreate 本来就会 FloatBallService.start。
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!FloatBallService.isShowing()) {
                        QuickActions.goHome(context);
                    }
                }
            }, SHOW_RECHECK_MS);
        }

        @Override
        public void hideFloatBall() {
            FloatBallService.setEnabled(context, false);
        }

        @Override
        public boolean isFloatBallShowing() {
            // 没悬浮窗权限时球永远不在屏，按在屏翻转会让用户点两次才关得掉
            return FloatBallService.isEnabled(context);
        }

        @Override
        public void openDesktop() {
            QuickActions.goHome(context);
        }

        @Override
        public void openAppDrawer() {
            QuickActions.openAppDrawer(context);
        }

        @Override
        public void switchMode(int mode) {
            QuickActions.switchLauncherMode(context, mode);
        }

        @Override
        public void openMusic() {
            // 复用既有的「拉起桌面 + EXTRA_OPEN_MUSIC」那一条：音乐页是桌面实例状态，
            // Receiver 拿不到也不该拿，由桌面在 onCreate / onNewIntent 里消费。
            QuickActions.launchMusicPage(context);
        }
    }
}
