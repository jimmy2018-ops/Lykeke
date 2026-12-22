package com.lykeke.launcher.cluster;

import com.lykeke.launcher.log.AppLog;

/**
 * 副屏掉线自愈（domain 层）：按 {@link DisplayRetryBackoff} 的节奏反复探测，
 * 成功即停、插入即立刻重试、拔出即停。
 *
 * <p><b>与既有 {@link ClusterDisplayFinder} 的关系：不推翻，只补节奏</b>。
 * 探测逻辑（挑哪块屏、怎么筛）一个字没改，{@link Probe} 的实现就是
 * {@code ClusterDisplayFinder.findClusterDisplay(ctx) != null}。
 * 本类只回答「什么时候再问一次」——那正是原先缺的那一半。
 *
 * <p><b>为什么调度器是一个接口而不是直接 {@code Handler.postDelayed}</b>：
 * 单测要求「不 sleep」，所以时间不能由本类自己等。{@link Timer} 把「过多久再跑」
 * 交出去，测试实现只记录 delay 并手动触发，于是 1.5 s → 60 s 的整条曲线能在毫秒内验完。
 *
 * <p><b>无副屏能力时零重试</b>：{@link Available} 说本机没有 DisplayManager（或类根本不在位）时，
 * {@link #start()} 直接返回 false，一次 {@link Timer#schedule} 都不发、一次 {@link Probe} 都不调，
 * 桌面照常可用——绝大多数车机只有一个屏，这是常态而不是故障。
 */
public final class ClusterDisplayHealer {

    private static final String TAG = "ClusterHeal";

    /** 本机有没有「副屏」这套系统服务；false 时零重试。 */
    public interface Available {
        boolean isAvailable();
    }

    /** 现在能不能找到副屏。实现里通常调 {@link ClusterDisplayFinder}。 */
    public interface Probe {
        boolean probe();
    }

    /** 延迟执行器。生产实现 post 到主线程；测试实现只记账。 */
    public interface Timer {
        /**
         * 排一个延迟任务；实现方要保证同一时刻只有一个（排新的先撤旧的，或用 {@link #cancel()}）。
         *
         * @param delayMs 延迟毫秒数
         * @param task    到点要跑的动作
         */
        void schedule(long delayMs, Runnable task);

        /** 撤掉当前排着的任务；没有时是空操作。 */
        void cancel();
    }

    /** 探到副屏之后的回调：宿主据此把内容重新贴上去。 */
    public interface Listener {
        /** 副屏已就绪（此时 {@link ClusterDisplayFinder} 已经能找到它）。 */
        void onRecovered();
    }

    private final Available available;
    private final Probe probe;
    private final Timer timer;
    private final DisplayRetryBackoff backoff;

    /** 探到副屏时通知谁；可为 null（只想观察状态、不想做事的调用方）。 */
    private Listener listener;

    /** 是否处在「正在自愈」状态（已开始、尚未成功也未停止）。 */
    private boolean running;

    /**
     * @param available 能力判定；null 按「不可用」处理
     * @param probe     探测动作；null 按「永远找不到」处理
     * @param timer     延迟执行器，不可为 null
     * @param backoff   退避曲线；null 时自建一份
     */
    public ClusterDisplayHealer(Available available, Probe probe, Timer timer,
                                DisplayRetryBackoff backoff) {
        this.available = available;
        this.probe = probe;
        this.timer = timer;
        this.backoff = backoff != null ? backoff : new DisplayRetryBackoff();
    }

    /** 是否正在自愈。 */
    public boolean running() {
        return running;
    }

    /**
     * 装回调（探到副屏时通知它）。可重复调用，后装的覆盖先装的；null 表示不通知。
     *
     * @param listener 回调；null 时只更新状态
     */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 当前退避对象（只读用途：诊断页与单测核对次数）。 */
    public DisplayRetryBackoff backoff() {
        return backoff;
    }

    /**
     * 开始自愈：先<b>立刻</b>试一次，失败才排下一次。
     *
     * <p>「先试一次」而不是「先等 1.5 秒」：{@link #start()} 的调用点就是「刚才没找到副屏」，
     * 那一刻再试一次几乎必然还是失败，但这一次失败会把节奏交给退避——
     * 若直接排 1.5 s 之后，就会漏掉「两次探测之间副屏刚好上电」这一格。
     *
     * @return true 表示已进入自愈（或本来就在自愈中）；false 表示本机没有这套服务，零动作
     */
    public boolean start() {
        if (!isAvailable()) {
            return false;
        }
        if (running) {
            return true;
        }
        running = true;
        attempt();
        return true;
    }

    /** 停止自愈并撤掉排着的任务；可重复调用。 */
    public void stop() {
        running = false;
        timer.cancel();
        backoff.resetNow();
    }

    /**
     * 收到「副屏插上了」：<b>立刻</b>重试，不等退避到期，并把退避重置回初始值。
     *
     * <p>不重置就重试的话，一个已经退到 60 s 的线路在插上之后第一次失败还是会排 60 s，
     * 用户插了副屏却要等一分钟——插拔是最强的「情况变了」信号，节奏理应从最短重新开始。
     */
    public void onDisplayAdded() {
        if (!isAvailable()) {
            return;
        }
        timer.cancel();
        backoff.resetNow();
        if (!running) {
            running = true;
        }
        attempt();
    }

    /** 收到「副屏拔了」：停止重试（屏都不在，再探也没有意义）。 */
    public void onDisplayRemoved() {
        if (!running) {
            return;
        }
        AppLog.w(TAG, "副屏已拔出，停止自愈");
        stop();
    }

    /**
     * 试一次；成功就停，失败就按退避排下一次。
     *
     * <p>一次性方法而不是循环：循环会让「等多久」和「试几次」混在同一个栈里，
     * 老车机上长时间挂着调用栈不是好主意；排任务让栈深恒为 1。
     */
    private void attempt() {
        timer.cancel();
        if (!running) {
            return;
        }
        if (probeSaysReady()) {
            AppLog.w(TAG, "副屏已就绪，自愈结束");
            backoff.onSuccess();
            running = false;
            notifyRecovered();
            return;
        }
        final long delay = backoff.onFailure();
        timer.schedule(delay, new Runnable() {
            @Override
            public void run() {
                attempt();
            }
        });
    }

    private boolean isAvailable() {
        try {
            return available != null && available.isAvailable();
        } catch (RuntimeException e) {
            // 能力判定本身抛异常（个别固件的系统服务异常）：按不可用处理，绝不连累桌面
            AppLog.w(TAG, "副屏能力判定失败，按不可用处理");
            return false;
        }
    }

    /**
     * 探一次屏；探测自己抛异常时按「还没找到」处理。
     *
     * <p>为什么必须吞：探测走的是 {@code DisplayManager.getDisplays()} + 隐藏 API 反射，
     * 在个别固件上会抛 {@code SecurityException} / {@code NoSuchMethodError}。
     * 那是「这台车探不到」，不是「桌面该崩」——退避还会再来一次。
     */
    private boolean probeSaysReady() {
        if (probe == null) {
            return false;
        }
        try {
            return probe.probe();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏探测失败，下一跳再试", e);
            return false;
        }
    }

    /** 通知回调；回调自己抛异常也吞掉（它是宿主的事，不该让自愈状态机跟着坏）。 */
    private void notifyRecovered() {
        Listener current = listener;
        if (current == null) {
            return;
        }
        try {
            current.onRecovered();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏恢复后的动作失败", e);
        }
    }
}
