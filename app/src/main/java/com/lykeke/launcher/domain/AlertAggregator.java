package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 告警浮层的唯一聚合者（domain 层，纯 Java，零 android import）。
 *
 * <p>契约来源：{@code docs/告警源盘点与仲裁契约.md} §2。四条规则只在本类实现一次，
 * 视图与各 Host 都不许自己判「浮不浮」——那是 §2.5 的单一所有者。
 *
 * <ol>
 *   <li><b>优先级</b>：{@code danger > warn}；同级先按来源表（{@code tire > door >
 *       battery > speed > 其它}），再按 {@code since} 早者优先。来源表只在这里定义。</li>
 *   <li><b>滞回</b>：升级立即生效（不等确认）；降级需连续 {@link #DOWNGRADE_CONFIRMATIONS}
 *       次采样确认。判的是<b>等级</b>不是瞬时读数，所以阈值附近的抖动不会让带闪。</li>
 *   <li><b>清除</b>：条件消失 <b>且</b> 已显示满 {@link AlertState#ttl()}（默认 3s），
 *       两条同时满足才收起。告警没消失就不收起——带是常驻提醒，不是通知横幅。</li>
 *   <li><b>不新增轮询</b>：本类不持线程、不持 Handler。节拍来自各来源自己的推送回调
 *       （胎压 5s 一轮），调用方在回调里调一次 {@link #refresh(long)} 即可。</li>
 * </ol>
 *
 * <p><b>为什么 {@code none()} 而不是 {@code null}</b>：空引用会让每个消费方多一条分支；
 * 这里把「没有带」表达成一个正常取值，消费方只判 {@link AlertState#isAlarm()}。
 *
 * <p>线程：模型回调来自 OBD 轮询线程，界面读在主线程，因此对外方法一律 {@code synchronized}；
 * 监听回调在调用方线程上触发，接入方自己切主线程（与 {@code tire/TireModel} 同一口径）。
 */
public final class AlertAggregator {

    /** 降级要连续几次采样确认（§2.3）。定成常量而不是入参：这是安全口径，不许各个调用点各说各话。 */
    public static final int DOWNGRADE_CONFIRMATIONS = 2;

    /** 来源优先级（数值越小越优先）。表里没有的源排在 {@link #PRIORITY_OTHER}。 */
    private static final String SOURCE_TIRE = "tire";

    private static final int PRIORITY_TIRE = 0;
    private static final int PRIORITY_DOOR = 1;
    private static final int PRIORITY_BATTERY = 2;
    private static final int PRIORITY_SPEED = 3;
    private static final int PRIORITY_OTHER = 4;

    private static volatile AlertAggregator shared;

    private final Map<String, Track> tracks = new LinkedHashMap<String, Track>();
    private final List<AlertSource> sources = new CopyOnWriteArrayList<AlertSource>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /** 当前应显示的告警；{@link AlertState#none()} 表示带不存在。 */
    private AlertState current = AlertState.none();

    /** 普通构造：单测与多实例场景用（各自独立状态，互不影响）。 */
    public AlertAggregator() {
    }

    /**
     * 进程内单例（§2.5「唯一聚合点」）。
     *
     * <p>单例只承载「本进程此刻的告警真值」，与 {@code VehicleSignalSources} 同一口径：
     * 谁需要就取，取到的是同一份。
     *
     * @return 进程内唯一实例
     */
    public static AlertAggregator shared() {
        if (shared == null) {
            synchronized (AlertAggregator.class) {
                if (shared == null) {
                    shared = new AlertAggregator();
                }
            }
        }
        return shared;
    }

    // ---------------- 登记 ----------------

    /**
     * 登记一个告警来源（按 {@link AlertSource#id()} 去重）。
     *
     * @param source 来源；null 忽略
     */
    public synchronized void register(AlertSource source) {
        if (source == null || source.id() == null) {
            return;
        }
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).id().equals(source.id())) {
                sources.set(i, source);
                return;
            }
        }
        sources.add(source);
    }

    /**
     * 注销一个告警来源，并丢掉它未完成的确认状态。
     *
     * <p>来源撤走时它的告警必须跟着消失，否则会留下一条谁也更新不了的带。
     *
     * @param id 来源标识
     * @return true 表示原本登记着
     */
    public synchronized boolean unregister(String id) {
        if (id == null) {
            return false;
        }
        boolean removed = false;
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).id().equals(id)) {
                sources.remove(i);
                removed = true;
                break;
            }
        }
        tracks.remove(id);
        return removed;
    }

    /** 已登记来源数量（供接线自检）。 */
    public synchronized int sourceCount() {
        return sources.size();
    }

    /**
     * 注册状态变化监听者。
     *
     * @param listener 监听者；null 忽略
     */
    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /** 注销监听者，与 {@link #addListener} 配对（视图销毁必须调，否则被聚合器拖住）。 */
    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    // ---------------- 采样 ----------------

    /**
     * 采一轮样并给出当前应显示的那一条。
     *
     * <p>各来源的推送回调（胎压 5s 一轮）在这里调一次；本方法自己不排任何节拍。
     *
     * @param nowMs 本次采样时刻（{@code System.currentTimeMillis()}）
     * @return 当前应显示的告警；{@link AlertState#none()} 表示带不存在
     */
    public synchronized AlertState refresh(long nowMs) {
        if (!AlertFeature.enabled()) {
            return publish(AlertState.none());
        }
        List<AlertSource> snapshot = new ArrayList<AlertSource>(sources);
        for (int i = 0; i < snapshot.size(); i++) {
            sampleOne(snapshot.get(i), nowMs);
        }
        return publish(resolve(nowMs));
    }

    /**
     * 不重新采样，只把「已经消失但还没满最短显示」的那条按时收掉。
     *
     * <p>为什么需要它：告警条件消失之后来源可能不再推送（用户退出车辆模式、OBD 断开），
     * 若只靠 {@link #refresh(long)}，那条带会永远停在最后一份快照上。本方法只做
     * 「用现在的时间比一次 ttl」，不读来源、不排线程，界面在下一次渲染时顺手调一次即可。
     *
     * @param nowMs 当前时刻
     * @return 当前应显示的告警
     */
    public synchronized AlertState tick(long nowMs) {
        if (!AlertFeature.enabled()) {
            return publish(AlertState.none());
        }
        return publish(resolve(nowMs));
    }

    /** 当前应显示的告警（只读，不再计算）。 */
    public synchronized AlertState current() {
        return current;
    }

    /** 某来源已确认的等级（排障用；界面不许拿它自己判浮不浮）。 */
    public synchronized int confirmedLevel(String id) {
        Track track = tracks.get(id);
        return track == null ? AlertState.NONE : track.confirmed;
    }

    // ---------------- 内部：采样与确认 ----------------

    /** 采一个来源：拿到候选等级后交给确认状态机，并记住最近一份带文案的快照。 */
    private void sampleOne(AlertSource source, long nowMs) {
        String id = source.id();
        AlertState sample;
        try {
            sample = source.sample(nowMs);
        } catch (RuntimeException e) {
            // 来源坏了按「这一来源没有告警」参与仲裁：宁可少一条带，也不许把异常抛给调用方
            // （调用方在 OBD 轮询线程上，抛出去会杀掉整条读数链路）。
            sample = AlertState.none();
        }
        if (sample == null) {
            sample = AlertState.none();
        }
        Track track = trackOf(id);
        applyConfirmation(track, sample.level(), nowMs);
        // 快照只在「采样等级 == 已确认等级」时更新：降级还在等确认的那几轮里，
        // 带显示的是旧等级的结论，文案必须跟着旧等级，不能半新半旧
        // （带写着 danger、数字却已是 warn 档，就是一条自相矛盾的带）。
        if (sample.level() == track.confirmed) {
            track.lastAlarm = sample.isAlarm() ? sample : null;
        }
    }

    /**
     * 等级确认状态机：升级立即、降级两次。
     *
     * @param track 该来源的确认状态
     * @param level 本轮候选等级
     * @param nowMs 本轮时刻
     */
    private static void applyConfirmation(Track track, int level, long nowMs) {
        if (level == track.confirmed) {
            track.pending = level;
            track.pendingCount = 0;
            return;
        }
        if (level > track.confirmed) {
            track.confirmed = level;
            track.pending = level;
            track.pendingCount = 0;
            if (track.since == 0L) {
                track.since = nowMs;
            }
            return;
        }
        if (track.pending == level) {
            track.pendingCount++;
        } else {
            track.pending = level;
            track.pendingCount = 1;
        }
        if (track.pendingCount >= DOWNGRADE_CONFIRMATIONS) {
            track.confirmed = level;
            track.pending = level;
            track.pendingCount = 0;
            if (level == AlertState.NONE) {
                track.since = 0L;
                track.lastAlarm = null;
            }
        }
    }

    // ---------------- 内部：仲裁与显示 ----------------

    /** 按「等级 → 来源表 → since 早」从已确认状态里选出唯一一条，并套用最短显示时长。 */
    private AlertState resolve(long nowMs) {
        AlertState winner = pickWinner();
        if (winner.isAlarm()) {
            return winner;
        }
        // 告警已经消失：满 ttl 才收起，不满就保持原地不动（§4A.7）
        if (current.isAlarm() && !current.ttlElapsedAt(nowMs)) {
            return current;
        }
        return AlertState.none();
    }

    /** 已确认等级里的最高一条（同级按来源表、再按 since 早）。 */
    private AlertState pickWinner() {
        AlertState winner = AlertState.none();
        for (Track track : tracks.values()) {
            if (track.confirmed == AlertState.NONE || track.lastAlarm == null) {
                continue;
            }
            AlertState candidate = AlertState.of(track.confirmed, track.lastAlarm.source(),
                    track.lastAlarm.title(), track.lastAlarm.detail(), track.lastAlarm.action(),
                    track.since, track.lastAlarm.ttl());
            if (isBetter(candidate, winner)) {
                winner = candidate;
            }
        }
        return winner;
    }

    /** 仲裁比较：等级高者优先 → 来源表靠前者优先 → since 早者优先 → id 字典序（只为结果稳定）。 */
    private static boolean isBetter(AlertState candidate, AlertState winner) {
        if (!winner.isAlarm()) {
            return true;
        }
        if (candidate.level() != winner.level()) {
            return candidate.level() > winner.level();
        }
        int candidateRank = priorityOf(candidate.source());
        int winnerRank = priorityOf(winner.source());
        if (candidateRank != winnerRank) {
            return candidateRank < winnerRank;
        }
        if (candidate.since() != winner.since()) {
            return candidate.since() < winner.since();
        }
        return candidate.source().compareTo(winner.source()) < 0;
    }

    /** 来源优先级表——全工程唯一一处（界面不认这张表）。 */
    private static int priorityOf(String source) {
        if (SOURCE_TIRE.equals(source)) {
            return PRIORITY_TIRE;
        }
        if ("door".equals(source)) {
            return PRIORITY_DOOR;
        }
        if ("battery".equals(source)) {
            return PRIORITY_BATTERY;
        }
        if ("speed".equals(source)) {
            return PRIORITY_SPEED;
        }
        return PRIORITY_OTHER;
    }

    /** 变则通知：内容没变不发，避免视图被无意义的回调反复唤配。 */
    private AlertState publish(AlertState next) {
        if (next == null) {
            next = AlertState.none();
        }
        if (next.equals(current)) {
            return current;
        }
        current = next;
        notifyListeners(next);
        return current;
    }

    private void notifyListeners(AlertState state) {
        for (int i = 0; i < listeners.size(); i++) {
            listeners.get(i).onAlertChanged(state);
        }
    }

    private Track trackOf(String id) {
        Track track = tracks.get(id);
        if (track == null) {
            track = new Track();
            tracks.put(id, track);
        }
        return track;
    }

    /** 告警状态变化回调。 */
    public interface Listener {

        /**
         * 当前应显示的告警变了。
         *
         * @param state 新状态；{@link AlertState#none()} 表示带该消失了
         */
        void onAlertChanged(AlertState state);
    }

    /** 单个来源的确认状态（升级立即、降级两次、since 只在该源归零时清）。 */
    private static final class Track {

        /** 已确认等级。 */
        private int confirmed;

        /** 待确认等级。 */
        private int pending;

        /** 待确认等级已连续出现几次。 */
        private int pendingCount;

        /** 本来源本条告警的起始时刻；0 表示当前没有告警。 */
        private long since;

        /** 最近一份带文案的快照（降级待确认期间靠它把带冻住）。 */
        private AlertState lastAlarm;
    }
}
