package com.lykeke.launcher.keys;

import java.util.HashMap;
import java.util.Map;

/**
 * 单击 / 双击 / 长按的<b>唯一调度处</b>（业务领域层，零 android import，可 JVM 单测）。
 *
 * <p><b>它解决什么问题</b>：一个物理按键会被三条通道同时看见——
 * 桌面前台（{@code LauncherActivity.onKeyDown/onKeyUp}）、
 * 媒体键广播（{@code GlobalKeyReceiver} → {@code GlobalKeyRouter}）、
 * 无障碍键过滤（{@code KeyCaptureService} → {@code GlobalKeyRouter}）。
 * 三条通道各自都要回答「刚才那下算什么」。若各建一个 {@link KeyGestureGate}，
 * 同一次按键会被数成两三次，双击变四次单击；若只在其中一条上做分档，
 * 用户会发现「在桌面按是双击、在导航里按是两下单击」。
 *
 * <p>所以：<b>每个键全进程只有一个 {@link KeyGestureGate}</b>，三条通道都喂进本类。
 * 本类是进程级单例（与 {@code GlobalKeyRouter} 的去重记账同一性质：那是进程级事实，
 * 不是某个 Activity 的状态）。
 *
 * <p><b>跨通道去重只挡「别人的重复」，不挡「自己的连按」</b>：同一次物理按键可能既走广播
 * 又走无障碍，两路相隔不到 20ms。判据是<b>通道</b>而不是单纯的时间——只有「另一条通道」
 * 在窗口内报来同向事件才丢。同一条通道连报两次按下是真实连按（双击的第一、二下），
 * 绝不能拦。这一条是本类最初写成「纯时间去重」时踩到的坑：100ms 间隔的双击一次都没判出来。
 *
 * <p><b>定时器</b>：本类自己不碰 {@code Handler}，通过 {@link Scheduler} 排表，
 * 于是「窗口到点」的边界能在 JVM 上用手工 {@code tick()} 直接验，不必睡线程。
 */
public final class KeyGestureDispatcher {

    /** 桌面前台通道（{@code LauncherActivity} 的实体键盘事件）。 */
    public static final int CHANNEL_FOREGROUND = 1;

    /** 媒体键广播通道（{@code GlobalKeyReceiver}）。 */
    public static final int CHANNEL_BROADCAST = 2;

    /** 无障碍键过滤通道（{@code KeyCaptureService}）。 */
    public static final int CHANNEL_ACCESSIBILITY = 3;

    /**
     * 跨通道去重窗口（毫秒）。
     *
     * <p><b>上下夹得很紧，取不了整</b>：下界是两条通道对同一次按键的分发间隔
     * （{@code GlobalKeyPolicy} 实测不到 20ms），窗口必须明显大于它才挡得住重复；
     * 上界是人手连按两下的最快间隔（约 120ms），窗口必须明显小于它，
     * 否则真实的双击会被自己的去重吃掉。
     *
     * <p>80ms 落在 20 与 120 中间，两边各留三倍以上余量。
     */
    public static final long CHANNEL_DEDUP_MS = 80L;

    /** 定时器出口；没接时到点判定只能靠下一次按键推动（降级但不崩）。 */
    public interface Scheduler {

        /**
         * 排一次到点回调。
         *
         * @param keyCode 键码
         * @param delayMs 延迟毫秒
         */
        void schedule(int keyCode, long delayMs);

        /** 撤掉这个键挂着的到点回调；没挂着时是空操作。 */
        void cancel(int keyCode);
    }

    /** 手势定案后的动作派发口。 */
    public interface Listener {

        /**
         * @param keyCode 键码
         * @param event   定案结果，永不为 {@link KeyGestureGate#Event#NONE}
         */
        void onGesture(int keyCode, KeyGestureGate.Event event);
    }

    /** 触发方式的读取口（生产实现是 {@link KeyTriggerSettings.Store}）。 */
    public interface ModeSource {

        /**
         * @param keyCode 键码
         * @return 该键配置的触发方式位
         */
        int modeOf(int keyCode);

        /** 是否「单击立即响应」。 */
        boolean immediateSingle();
    }

    /** 每个方向上，最近一次事件来自哪条通道、什么时候。 */
    private static final class Stamp {
        int lastDownChannel;
        long lastDownAt = -1L;
        int lastUpChannel;
        long lastUpAt = -1L;
    }

    private final Map<Integer, KeyGestureGate> gates = new HashMap<Integer, KeyGestureGate>();
    private final Map<Integer, Stamp> stamps = new HashMap<Integer, Stamp>();
    private final Map<Integer, String> lastDecisions = new HashMap<Integer, String>();

    private ModeSource modeSource;
    private Listener listener;
    private Scheduler scheduler;

    /**
     * 接线。
     *
     * @param modeSource 触发方式读取口；null 时所有键按「单击」
     * @param listener   定案派发口；null 时只记账不派发
     * @param scheduler  定时器；null 时退化为「下一次按键推动判定」
     */
    public void bind(ModeSource modeSource, Listener listener, Scheduler scheduler) {
        this.modeSource = modeSource;
        this.listener = listener;
        this.scheduler = scheduler;
        gates.clear();
    }

    /**
     * 喂一次按键事件。
     *
     * @param keyCode 物理键码
     * @param down    true 表示按下，false 表示松开
     * @param channel 来源通道，取 {@link #CHANNEL_FOREGROUND} 等常量
     * @param nowMs   当前时刻（单调递增毫秒）
     * @return 定案结果；{@link KeyGestureGate#Event#NONE} 表示还要等窗口
     */
    public KeyGestureGate.Event onKey(int keyCode, boolean down, int channel, long nowMs) {
        if (deduped(keyCode, down, channel, nowMs)) {
            return KeyGestureGate.Event.NONE;      // 另一条通道刚报过同一下，丢掉
        }
        KeyGestureGate gate = gateOf(keyCode);
        KeyGestureGate.Event event = down ? gate.onDown(nowMs) : gate.onUp(nowMs);
        settle(keyCode, gate, event, nowMs);
        return event;
    }

    /**
     * 定时器到点：让这个键的判定有机会兑现。
     *
     * @param keyCode 键码
     * @param nowMs   当前时刻
     * @return 定案结果；{@link KeyGestureGate#Event#NONE} 表示还没到点或不需定案
     */
    public KeyGestureGate.Event tick(int keyCode, long nowMs) {
        KeyGestureGate gate = gates.get(Integer.valueOf(keyCode));
        if (gate == null) {
            return KeyGestureGate.Event.NONE;
        }
        KeyGestureGate.Event event = gate.onTimer(nowMs);
        settle(keyCode, gate, event, nowMs);
        return event;
    }

    /** 某个键当前在等什么（诊断页展示用）；没有挂起时返回「空闲」。 */
    public String phaseOf(int keyCode) {
        KeyGestureGate gate = gates.get(Integer.valueOf(keyCode));
        return gate == null ? "空闲" : gate.phaseName();
    }

    /** 某个键最近一次定案结果的人话名（诊断页展示用）；从没定案过返回空串。 */
    public String lastDecisionOf(int keyCode) {
        String decision = lastDecisions.get(Integer.valueOf(keyCode));
        return decision == null ? "" : decision;
    }

    /** 清空全部挂起的手势与记账（换映射、关全局方控、单测复位时用）。 */
    public void reset() {
        gates.clear();
        stamps.clear();
        lastDecisions.clear();
    }

    /**
     * 只丢掉某个键挂着的半个手势（改了这个键的映射时调）。
     *
     * <p>不丢的话会出现「用户刚把某个键改成双击，而它上面正卡着一次等窗口的按下，
     * 那次按下的相位被带进新配置」。只丢一个键，不动其它键。
     *
     * @param keyCode 键码
     */
    public void forget(int keyCode) {
        Integer key = Integer.valueOf(keyCode);
        gates.remove(key);
        stamps.remove(key);
        lastDecisions.remove(key);
    }

    // ---------------- 内部 ----------------

    /** 这个键的闸门；触发方式改了就地换新的，旧相位不带到新配置上。 */
    private KeyGestureGate gateOf(int keyCode) {
        Integer key = Integer.valueOf(keyCode);
        int mode = modeSource == null ? KeyGestureGate.MODE_SINGLE : modeSource.modeOf(keyCode);
        boolean immediate = modeSource != null && modeSource.immediateSingle();
        KeyGestureGate gate = gates.get(key);
        if (gate != null && gate.configuredMode() == mode) {
            return gate;
        }
        KeyGestureGate fresh = new KeyGestureGate(mode, immediate);
        gates.put(key, fresh);
        return fresh;
    }

    /** 定案了就派发、记账、撤表；没定案就按闸门给的时刻排下一次。 */
    private void settle(int keyCode, KeyGestureGate gate, KeyGestureGate.Event event, long nowMs) {
        if (event != KeyGestureGate.Event.NONE) {
            lastDecisions.put(Integer.valueOf(keyCode), eventName(event));
            Listener target = listener;
            if (target != null) {
                target.onGesture(keyCode, event);
            }
        }
        reschedule(keyCode, gate, nowMs);
    }

    /** 排/撤定时器：一个键只留一张表，先撤旧的再排新的。 */
    private void reschedule(int keyCode, KeyGestureGate gate, long nowMs) {
        Scheduler timers = scheduler;
        if (timers == null) {
            return;
        }
        long deadline = gate.nextDeadline(nowMs);
        timers.cancel(keyCode);
        if (deadline < 0L) {
            return;
        }
        long delay = deadline - nowMs;
        timers.schedule(keyCode, delay < 0L ? 0L : delay);
    }

    /** 事件名的唯一定义处，界面与日志都读它，避免两处各写一份中文。 */
    public static String eventName(KeyGestureGate.Event event) {
        switch (event) {
            case SINGLE:
                return "单击";
            case DOUBLE:
                return "双击";
            case LONG:
                return "长按";
            default:
                return "";
        }
    }

    /** 另一条通道在窗口内报过同向事件就丢掉；同一条通道连报不算重复（那是真实连按）。 */
    private boolean deduped(int keyCode, boolean down, int channel, long nowMs) {
        Integer key = Integer.valueOf(keyCode);
        Stamp stamp = stamps.get(key);
        if (stamp == null) {
            stamp = new Stamp();
            stamps.put(key, stamp);
        }
        return down ? dedupDown(stamp, channel, nowMs) : dedupUp(stamp, channel, nowMs);
    }

    private static boolean dedupDown(Stamp stamp, int channel, long nowMs) {
        boolean repeat = stamp.lastDownAt >= 0L
                && stamp.lastDownChannel != channel
                && nowMs - stamp.lastDownAt < CHANNEL_DEDUP_MS;
        stamp.lastDownChannel = channel;
        stamp.lastDownAt = nowMs;
        return repeat;
    }

    private static boolean dedupUp(Stamp stamp, int channel, long nowMs) {
        boolean repeat = stamp.lastUpAt >= 0L
                && stamp.lastUpChannel != channel
                && nowMs - stamp.lastUpAt < CHANNEL_DEDUP_MS;
        stamp.lastUpChannel = channel;
        stamp.lastUpAt = nowMs;
        return repeat;
    }
}
