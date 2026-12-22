package com.lykeke.launcher.keys;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.lykeke.launcher.ForegroundTracker;
import com.lykeke.launcher.domain.MediaKeys;
import com.lykeke.launcher.log.AppLog;

/**
 * 全局方控唯一接线点（业务领域层）：两条通道都只调它。
 *
 * <p><b>两条通道</b>：
 * <ol>
 *   <li>媒体键广播（{@code keys/GlobalKeyReceiver}）——不需要无障碍授权；
 *       注：API 19 上系统优先把媒体键直送已注册的 {@code RemoteControlClient}，
 *       没有播放器占用时才广播出来，详见冒烟记录 §B0；</li>
 *   <li>无障碍键过滤（{@code ui/KeyCaptureService}）——需要用户授权，覆盖面更广。</li>
 * </ol>
 * 两边的规则判定全在 {@link GlobalKeyPolicy}，本类只做「取数 → 判定 → 执行 → 记账」。
 *
 * <p><b>分层</b>：本类不 import {@code ui} 包（与 {@code data/KeyCaptureAccessibilitySource}
 * 同一口径），也不碰 {@code android.media.session}。动作执行走既有
 * {@link CustomKeyManager#executeAction(int)}——那是全工程唯一执行出口。
 *
 * <p><b>执行必须在主线程</b>：动作里有 {@code startActivity}、{@code AudioManager} 与
 * 窗口操作，广播接收器与 {@code AccessibilityService.onKeyEvent} 都不保证在主线程，
 * 所以统一 {@code post} 到主线程。
 *
 * <p><b>去重记账</b>：按 keyCode 记「上次真正执行」的时刻，{@link GlobalKeyPolicy} 用它
 * 判定 350ms 窗口。只记<b>已执行</b>的键——放行的键不记，否则用户先按一次被放行的
 * 「下一首」，紧接着改派成「回桌面」再按，会被自己的历史误挡。
 */
public final class GlobalKeyRouter {

    private static final String TAG = "GlobalKeyRouter";

    /** 记录最近处理时刻的键码数量上限：方控键不会多，留一点余量即可。 */
    private static final int HISTORY_CAPACITY = 32;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 最近一次「真的执行了动作」的时刻，按 keyCode 索引。 */
    private static final int[] historyCodes = new int[HISTORY_CAPACITY];
    private static final long[] historyTimes = new long[HISTORY_CAPACITY];
    private static int historySize;

    /**
     *
     * <p><b>为什么是一个可换的静态字段而不是常量</b>：它要由桌面在
     * {@code KeyActionHost.attach()} 装配（那里才知道能力门与 Context），
     * 而在那之前（冷启动早期、或桌面还没起来）必须没有转发器——
     * {@link MediaKeyRelay} 对 null 通道的处理是「全部放行」，正是我们要的。
     *
     * <p>用 {@code volatile}：装配在 UI 线程，按键可能在任何线程的广播里到达。
     */
    private static volatile MediaKeyRelay relay;

    private GlobalKeyRouter() {
    }

    /**
     *
     * <p>与 {@code KeyActionHost} 的既有范式一致：装配与撤销成对出现，撤销传 null。
     *
     * @param next 转发器；null 表示撤销（不做任何转发）
     */
    public static void bindMediaKeyRelay(MediaKeyRelay next) {
        relay = next;
    }

    /** 当前是否装了转发器（界面据此说明「媒体键会转给当前播放器」是否生效）。 */
    public static boolean mediaRelayReady() {
        return relay != null;
    }


    /**
     * 媒体键广播通道入口。
     *
     * 那个键只要配了任何一档（含双击 / 长按），这一次按键就归分档处理，
     * 由它按手势定案后再执行动作；不再走「一次按下立刻执行一次」的老路。
     * 只有<b>一档都没配</b>的键才落到原来的 {@link #route} 上。
     *
     * @param context 广播接收器拿到的 Context
     * @param intent  收到的广播
     * @return true 表示要消费这条广播（接收器据此 {@code abortBroadcast}）
     */
    public static boolean onMediaKeyBroadcast(Context context, Intent intent) {
        KeyEvent event = intent == null
                ? null : (KeyEvent) intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (event == null) {
            return false;
        }
        if (routeGesture(context, event, KeyGestureDispatcher.CHANNEL_BROADCAST)) {
            return true;
        }
        boolean fromSelf = MediaKeys.isSelfIntent(intent);
        if (route(context, event.getKeyCode(), event.getAction(), event.getRepeatCount(), fromSelf)) {
            return true;
        }
        return relayIfMapped(context, event, fromSelf);
    }

    /**
     * 无障碍键过滤通道入口。
     *
     * <p>与广播通道的唯一差别是 {@code fromSelf} 恒 false（无障碍看到的是物理按键，
     * 不是本应用自己发的广播）。分档的处理顺序与广播通道完全一致。
     *
     * @param context 服务 Context
     * @param event   物理按键
     * @return true 表示要消费（服务据此 {@code return true}）
     */
    public static boolean onAccessibilityKey(Context context, KeyEvent event) {
        if (event == null) {
            return false;
        }
        if (routeGesture(context, event, KeyGestureDispatcher.CHANNEL_ACCESSIBILITY)) {
            return true;
        }
        if (route(context, event.getKeyCode(), event.getAction(), event.getRepeatCount(), false)) {
            return true;
        }
        return relayIfMapped(context, event, false);
    }

    /**
     *
     * <p><b>为什么放在两个入口的最末尾</b>：派单硬约束「{@code keys/} 里既有的 CONSUME 判定与
     * 映射逻辑原样保留，只在『本机无对应功能』的那条路径上补转发」。放在末尾就是这条约束的
     * 代码形态——只要上面任何一处返回 true，本方法根本不会被调用，连判定都不会跑第二遍。
     *
     * <p><b>为什么自己再问一次映射</b>：{@code route(...)} 返回 false 有四种原因
     * （开关关 / 抬起 / 连发 / 自家广播 / 判定放行），其中只有「判定放行」的是
     * {@code GlobalKeyPolicy} 那条「透传动作」。{@link MediaKeyRelayPolicy#shouldSkip}
     * 会用同一套原始值再判一次，两处判据同源、结论一致。
     *
     * @return true 表示<b>转发成功、应消费这条按键</b>；false 表示放行给系统
     */
    private static boolean relayIfMapped(Context context, KeyEvent event, boolean fromSelf) {
        MediaKeyRelay current = relay;
        if (current == null || context == null) {
            return false;
        }
        try {
            return current.onMediaKey(
                    event.getKeyCode(),
                    event.getAction(),
                    event.getRepeatCount(),
                    fromSelf,
                    hasMapping(context, event.getKeyCode()),
                    GlobalKeySettings.isEnabledFast(context),
                    ForegroundTracker.isAppForeground());
        } catch (Throwable t) {
            // 转发是「锦上添花」：出任何问题都要放行，绝不能让用户的按键石沉大海
            AppLog.w(TAG, "媒体键转发失败，按放行处理: " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** 这个键在本机有没有配动作（{@code ACTION_NONE} 与「没配过」都算没有）。 */
    private static boolean hasMapping(Context context, int keyCode) {
        int actionId = CustomKeyManager.getInstance(context).getKeyAction(keyCode);
        return actionId != ICustomKeyManager.ACTION_NONE;
    }

    /**
     * 分档通道：配了触发方式就交给调度处，返回是否吞掉。
     *
     * <p><b>只处理 ACTION_DOWN / ACTION_UP</b>：{@code ACTION_MULTIPLE} 之类的杂项交给
     * 原来的路由，不去污染相位机。连发（{@code repeatCount > 0}）也交给原路由——
     * 分档只认真正的「按下 / 松开」这一对。
     *
     * @return true 表示这条事件已由分档接管
     */
    private static boolean routeGesture(Context context, KeyEvent event, int channel) {
        if (context == null || !GlobalKeySettings.isEnabledFast(context)) {
            return false;               // 全局方控关着：分档也不接管，按键原样放行
        }
        if (ForegroundTracker.isAppForeground()) {
            return false;               // 本应用前台：由桌面自己的按键入口处理，不在这里重复消费
        }
        int action = event.getAction();
        if (action != GlobalKeyPolicy.ACTION_DOWN && action != GlobalKeyPolicy.ACTION_UP) {
            return false;
        }
        if (GlobalKeyPolicy.isProtectedKey(event.getKeyCode())) {
            return false;               // 系统导航键永不接管，与既有策略同一条
        }
        CustomKeyManager manager = CustomKeyManager.getInstance(context);
        return manager.handleGestureEvent(event.getKeyCode(), action == GlobalKeyPolicy.ACTION_DOWN,
                channel, KeyGestureHub.nowMs());
    }

    /** 清空去重记账（单测与「开关关掉再打开」时保证从零开始）。 */
    public static void resetForTest() {
        historySize = 0;
    }

    // ---------------- 内部 ----------------

    /**
     * 统一路由：取开关与前台快照、查映射、判定、执行、记账。
     *
     * @return true 表示这条按键已被本应用消费
     */
    private static boolean route(Context context, int keyCode, int eventAction,
                                 int repeatCount, boolean fromSelf) {
        if (context == null) {
            return false;
        }
        // 开关关 / 抬起 / 长按连发 / 自家广播：这四种最便宜，先判掉，连映射表都不查
        if (!GlobalKeySettings.isEnabledFast(context)
                || eventAction != GlobalKeyPolicy.ACTION_DOWN
                || repeatCount > 0
                || fromSelf) {
            return false;
        }
        CustomKeyManager manager = CustomKeyManager.getInstance(context);
        int actionId = manager.getKeyAction(keyCode);
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true,
                ForegroundTracker.isAppForeground(),
                keyCode,
                actionId,
                eventAction,
                repeatCount,
                fromSelf,
                sinceLastMs(keyCode));
        if (GlobalKeyPolicy.decide(input) != GlobalKeyPolicy.Decision.CONSUME) {
            return false;
        }
        execute(manager, keyCode, actionId);
        return true;
    }

    /**
     * 主线程执行 + 记一条脱敏日志 + 记账。
     *
     * 在手势定案后直接调 {@code CustomKeyManager#executeAction}，本方法只剩
     * 「一档都没配的老键」这一条入口。
     */
    private static void execute(final CustomKeyManager manager, final int keyCode, final int actionId) {
        remember(keyCode);
        // 脱敏口径：只记键码与动作号，不带任何车辆信息、不带歌名
        AppLog.w(TAG, "全局方控消费 keyCode=" + keyCode + " actionId=" + actionId);
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                manager.executeAction(actionId);
            }
        });
    }

    /** 距上次执行同一个键过去了多久；从没执行过返回 {@link GlobalKeyPolicy.Input#NEVER}。 */
    private static long sinceLastMs(int keyCode) {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < historySize; i++) {
            if (historyCodes[i] == keyCode) {
                long elapsed = now - historyTimes[i];
                return elapsed < 0L ? 0L : elapsed;
            }
        }
        return GlobalKeyPolicy.Input.NEVER;
    }

    /** 记账：同一个键只留最新一条，满了就整体左移一格丢掉最旧的。 */
    private static void remember(int keyCode) {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < historySize; i++) {
            if (historyCodes[i] == keyCode) {
                historyTimes[i] = now;
                return;
            }
        }
        if (historySize < HISTORY_CAPACITY) {
            historyCodes[historySize] = keyCode;
            historyTimes[historySize] = now;
            historySize++;
            return;
        }
        System.arraycopy(historyCodes, 1, historyCodes, 0, HISTORY_CAPACITY - 1);
        System.arraycopy(historyTimes, 1, historyTimes, 0, HISTORY_CAPACITY - 1);
        historyCodes[HISTORY_CAPACITY - 1] = keyCode;
        historyTimes[HISTORY_CAPACITY - 1] = now;
    }
}
