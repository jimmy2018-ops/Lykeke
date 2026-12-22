package com.lykeke.launcher.keys;

/**
 * 媒体键转发的执行器（业务领域层，<b>零 android import</b>）。
 *
 * <p><b>分工</b>：
 * <ul>
 *   <li>{@link MediaKeyRelayPolicy} 回答「该不该转发」——纯判定，无状态；</li>
 *   <li>本类回答「转发给谁、发了没有、发过几次」——有状态，但状态只有<b>两个 long 与一个 int</b>。</li>
 * </ul>
 * 判定与执行分开的理由与 {@code GlobalKeyPolicy} / {@code GlobalKeyRouter} 一致：
 * 规则要能穷举，记账要能计数。
 *
 * <p><b>怎么跟系统会话打交道</b>：本类<b>不 import {@code android.media.session}</b>。
 * 它只认 {@link SessionLink} 这个三方法接口（有没有会话 / 转发一次 / 当前会话名），
 * 生产实现在 data 层 {@code data/MediaKeyRelay} 里，单测里换成假实现。
 * 这样「转发了几次」「会话消失时怎么办」都能在没有设备的 JVM 上数清楚。
 *
 * <p><b>防抖（验收第 4 / 6 条）</b>：
 * <ol>
 *   <li>只转 {@code ACTION_DOWN}：{@code ACTION_UP} 连判定都不进转发路径
 *       （{@link MediaKeyRelayPolicy#shouldSkip} 里 {@code eventAction != DOWN} 即 skip）；</li>
 *   <li>同一个键 {@link MediaKeyRelayPolicy#RELAY_DEDUP_WINDOW_MS} 内不重复转发
 *       ——这是「两条通道（广播 + 无障碍）同时看到同一个物理键」的挡板；</li>
 *   <li>转发<b>同步执行、不排队</b>：没有 Handler、没有队列、没有延迟任务，
 *       连按 N 次就是 N 次同步调用，内存里永远只有那两个 long 与一个 int。</li>
 * </ol>
 *
 * <p><b>会话在转发途中消失（验收第 5 条）</b>：{@link SessionLink#relay(int)} 返回 false
 * 或抛异常时，本类<b>记为「按放行处理」</b>（返回值 false），由 {@code GlobalKeyRouter}
 * 决定不 abort。绝不崩、绝不重试。
 *
 * <p><b>线程</b>：只在主线程调用，内部不加锁；不做 IO、不开线程、不落盘。
 */
public final class MediaKeyRelay {

    /** 系统会话的最小契约：生产在 data 层实现，单测用假实现。 */
    public interface SessionLink {

        /**
         * 此刻有没有可以接收这次转发的外部会话。
         *
         * @param semantic 键语义（{@link MediaKeyRelayPolicy#SEMANTIC_TOGGLE} 等）
         * @return true 表示有
         */
        boolean hasExternalSession(int semantic);

        /**
         * 把这一次按键转给当前会话。
         *
         * <p>实现方必须保证：会话已经消失、系统拒绝、读不到播放态时
         * <b>返回 false 而不是抛异常</b>。
         *
         * @param semantic 键语义
         * @return true 表示真的发出去了
         */
        boolean relay(int semantic);
    }

    /** 每次记账的键码数量上限：方控上的媒体键不超过十来个，留足余量。 */
    private static final int HISTORY_CAPACITY = 16;

    private final SessionLink link;

    /** 最近一次转发成功的时刻，按键码索引。 */
    private final int[] historyCodes = new int[HISTORY_CAPACITY];
    private final long[] historyTimes = new long[HISTORY_CAPACITY];
    private int historySize;

    /** 累计真正发出去的次数（单测用来断言「连按 100 次没有堆积成 200 次」）。 */
    private int relayedCount;

    /** 处理过的次数（含被跳过与放行的），单测用来断言「没有无限增长」。 */
    private int handledCount;

    /**
     * @param link 会话通道；null 时本类恒返回 false（= 全部放行）
     */
    public MediaKeyRelay(SessionLink link) {
        this.link = link;
    }

    /**
     * 处理一次媒体键。
     *
     * @param keyCode               物理键码
     * @param eventAction           {@code KeyEvent.getAction()}
     * @param repeatCount           {@code KeyEvent.getRepeatCount()}
     * @param fromSelf              是否本应用自己发的广播
     * @param hasMapping            本机是否已给这个键配了动作
     * @param enabled               方控开关
     * @param appForeground         本应用是否前台
     * @return true 表示<b>转发成功、应当消费这条广播</b>；false 表示放行（不 abort）
     */
    public boolean onMediaKey(int keyCode, int eventAction, int repeatCount,
                              boolean fromSelf, boolean hasMapping,
                              boolean enabled, boolean appForeground) {
        handledCount++;
        int semantic = MediaKeyRelayPolicy.semanticOf(keyCode);
        MediaKeyRelayPolicy.Input input = new MediaKeyRelayPolicy.Input(
                enabled, appForeground, hasMapping, fromSelf, semantic, eventAction,
                repeatCount, false, sinceLastRelayMs(keyCode));
        // 先判「该不该碰」——这一半不需要问系统会话，省掉一次跨进程查询
        if (MediaKeyRelayPolicy.shouldSkip(input)) {
            return false;
        }
        if (link == null || !hasSession(semantic)) {
            return false;       // 没有活跃会话：放行给系统（验收第 2 条）
        }
        if (!relayOnce(semantic)) {
            return false;       // 会话在途中消失 / 系统拒绝：按放行处理（验收第 5 条）
        }
        remember(keyCode);
        relayedCount++;
        return true;
    }

    /**
     * 问一次有没有会话；查询本身失败必须归为「没有」，否则会误吞用户的按键。
     */
    private boolean hasSession(int semantic) {
        try {
            return link.hasExternalSession(semantic);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 真正转发一次；任何异常都归为「没发出去」。
     *
     * <p>为什么同步、不延迟：延迟转发会引入一个待执行队列，连按 10 次就有 10 个
     * 待执行任务——那正是验收第 6 条禁止的「堆积」。同步最坏情况是多花一次
     * binder 调用的时间，而方控按键本来就不是高频事件。
     */
    private boolean relayOnce(int semantic) {
        try {
            return link.relay(semantic);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 距上次转发同一个键过去了多久；从没转过返回 {@link MediaKeyRelayPolicy.Input#NEVER}。 */
    private long sinceLastRelayMs(int keyCode) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < historySize; i++) {
            if (historyCodes[i] == keyCode) {
                long elapsed = now - historyTimes[i];
                return elapsed < 0L ? 0L : elapsed;
            }
        }
        return MediaKeyRelayPolicy.Input.NEVER;
    }

    /** 记账：同一个键只留最新一条，满了整体左移一格丢掉最旧的（与 GlobalKeyRouter 同形）。 */
    private void remember(int keyCode) {
        long now = System.currentTimeMillis();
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

    /** 累计真正转发出去的次数。 */
    int relayedCount() {
        return relayedCount;
    }

    /** 累计处理过的按键次数（含放行与跳过）。 */
    int handledCount() {
        return handledCount;
    }

    /** 记账表当前占用的槽位数——单测断言「连按 100 次仍 ≤ 容量」。 */
    int trackedKeys() {
        return historySize;
    }

    /** 清空记账（单测与「开关关掉再打开」时保证从零开始）。 */
    void resetForTest() {
        historySize = 0;
        relayedCount = 0;
        handledCount = 0;
    }
}
