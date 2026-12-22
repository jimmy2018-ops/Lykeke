package com.lykeke.launcher.desktop;

import com.lykeke.launcher.domain.AlertState;

/**
 * 告警浮层带的<b>显隐时序</b>（纯逻辑，零 android import，可 JVM 单测）。
 *
 * <p><b>它回答三件事，全部来自规格原文</b>：
 * <ol>
 *   <li><b>§4A.6 补出五判据</b>（{@code docs/HMI-SmartBar与小窗-两个方向.md} 565~569 行）——
 *       抑制结束的瞬间必须<b>回读一次告警源</b>，不许把抑制前那条直接放出来；</li>
 *   <li><b>§4A.7 显示时长</b>——最短 3s、告警未消失不收起、值变化原地更新不重新计时、
 *       收起一步到位无淡出；</li>
 *   <li><b>§4A.8.2 BACK</b>——「先收带」要真的收得掉，下一次采样不许把同一条又放回来。</li>
 * </ol>
 *
 * <p><b>为什么「补出」写成一个回读回调</b>：判据 3（升级）与判据 4（换了更高的那条）
 * 若各自写一段「比较旧与新再挑」，就是两处仲裁；而仲裁的唯一所有者是
 * {@code domain/AlertAggregator}。这里只做一件事：<b>抑制结束这一拍先问源，
 * 然后只认问回来的结果。</b>升级与换人自然就对了。
 *
 * <p><b>线程</b>：不持线程、不排定时器。节拍来自调用方（桌面主线程的告警回调与按键），
 * 时间一律由 {@code nowMs} 入参给，因此 3s 与「不重新计时」都能逐毫秒验。
 */
public final class AlertBandSchedule {

    /**
     * 抑制刚结束那一拍，回读一次告警源的出口。
     *
     * <p>生产实现是 {@code AlertAggregator#refresh(long)}；单测塞记录型假实现，
     * 于是「有没有真的回读」可以被断言，而不是靠读代码相信。
     */
    public interface Resampler {

        /**
         * 读一次源。
         *
         * @param nowMs 本次采样时刻
         * @return 此刻应显示的那一条；没有告警用 {@link AlertState#none()}
         */
        AlertState read(long nowMs);
    }

    /** 一拍的结果（不可变）。 */
    public static final class Plan {

        /** 带此刻是否应该在屏上。 */
        public final boolean visible;

        /** 在屏上时显示的那一条；不在屏上时是 {@link AlertState#none()}。 */
        public final AlertState state;

        /** 这一拍是不是「抑制结束的补出」（判据 1 生效的那一拍）。 */
        public final boolean released;

        Plan(boolean visible, AlertState state, boolean released) {
            this.visible = visible;
            this.state = state;
            this.released = released;
        }

        /** 「查看」动作片此刻可不可获焦（§4A.8.1：有动作才是第 9 站）。 */
        public boolean actionFocusable() {
            return visible && state.isAlarm() && state.focusable();
        }
    }

    /** 当前是否在屏上。 */
    private boolean visible;

    /** 本段显示的开始时刻（补出或首次出现时重置；值变化不动它）。 */
    private long shownAtMs;

    /** 当前显示的那一条；不在屏上时是 {@link AlertState#none()}。 */
    private AlertState shown = AlertState.none();

    /** 上一拍的抑制结论。 */
    private int lastVerdict = AlertSuppression.NOT_SUPPRESSED;

    /**
     * 被 BACK 主动收掉的那一条（来源 + 等级）。
     *
     * <p><b>为什么需要它</b>：§4A.7 说「告警未消失，带不收起」，§4A.8.2 又要求 BACK「先收带」。
     * 两条要同时成立，只能让手收起有一个记忆：同一条告警（来源与等级都没变）在它消失之前
     * 不再自动浮回来，否则 BACK 那一按等于没按。告警升级（warn→danger）或换成另一条来源时，
     * 记忆立即失效——安全相关的变化不许被一次手收挡住。
     */
    private String dismissedKey;

    /**
     * 跑一拍。
     *
     * @param suppression 本拍六场景合成的抑制结论（{@link AlertSuppression} 的三档之一）
     * @param read        本拍界面手上的告警快照（生产路径是 {@code AlertAggregator#current()}）
     * @param nowMs       本拍时刻
     * @param resampler   抑制结束那一拍用来回读源的出口；null 时按「回读不到 = 没有告警」处置
     *                    （判据 2：不许把抑制前那条放出来）
     * @return 本拍计划；永不为 null
     */
    public Plan tick(int suppression, AlertState read, long nowMs, Resampler resampler) {
        int verdict = normalize(suppression);
        AlertState fresh = read == null ? AlertState.none() : read;
        boolean released = AlertSuppression.shouldResample(lastVerdict, verdict);
        if (released) {
            // 判据 1：抑制结束的瞬间重新读一次源——不是把抑制前那条直接放出来。
            fresh = resampler == null ? AlertState.none() : resampler.read(nowMs);
            if (fresh == null) {
                fresh = AlertState.none();
            }
        }
        lastVerdict = verdict;
        if (verdict == AlertSuppression.SUPPRESSED) {
            // §4A.6：抑制时带必须不在——它浮在别人的层上就是在抢位。
            retractNow();
            return new Plan(false, AlertState.none(), released);
        }
        // 判据 2：抑制期间告警已消失 → 不补出。下面这段「读到 none 就不显示」同时管
        // 首次出现与被抑制后补出两条路；判据 3 / 4 也走这里——回读出来的就是当场最高那条。
        if (!fresh.isAlarm()) {
            dismissedKey = null;        // 告警真的消失了：手收记忆随之失效
            if (visible && !ttlElapsed(nowMs)) {
                // §4A.7：收起要「告警消失」与「已显示满 3s」两条同时成立。
                // 只满足前一条时带留在原地，这一拍不改任何状态。
                return new Plan(true, shown, released);
            }
            retractNow();
            return new Plan(false, AlertState.none(), released);
        }
        if (sameAlert(dismissedKey, fresh)) {
            // 被 BACK 收掉的那条还在，且没有安全变化（等级 / 来源都没动）：保持收起。
            retractNow();
            return new Plan(false, AlertState.none(), released);
        }
        if (!visible) {
            // 判据 5：补出时重新走最短 3s，不因为「刚才被抑制过」就缩短。
            show(fresh, nowMs);
            return new Plan(true, fresh, released);
        }
        // §4A.7：同一告警的值变化 → 原地更新数字，不重新计时（shownAtMs 一个字节都不动）。
        shown = fresh;
        return new Plan(true, fresh, released);
    }

    /**
     * BACK 收带（§4A.8.2「带先收起」）。
     *
     * <p>只收一次、不排队；同一条告警在它消失或升级之前不会被自动放回来。
     *
     * @return true 表示本来就在屏上、这次真的收掉了
     */
    public boolean retract() {
        if (!visible) {
            return false;
        }
        dismissedKey = keyOf(shown);
        retractNow();
        return true;
    }

    /** 当前是否在屏上。 */
    public boolean isVisible() {
        return visible;
    }

    /** 当前显示的那一条；不在屏上时是 {@link AlertState#none()}。 */
    public AlertState shownState() {
        return shown;
    }

    /** 本段显示已持续多久（毫秒）；不在屏上时为 0。 */
    public long shownForMs(long nowMs) {
        return visible ? Math.max(0L, nowMs - shownAtMs) : 0L;
    }

    /** 被收起的状态一律还原成「什么都没有」：不占位、不留残影。 */
    private void retractNow() {
        visible = false;
        shown = AlertState.none();
        shownAtMs = 0L;
    }

    private void show(AlertState state, long nowMs) {
        visible = true;
        shown = state;
        shownAtMs = nowMs;
    }

    /** 3s（用那一条自己的 ttl，缺省 {@link AlertState#DEFAULT_TTL_MS}）。 */
    private boolean ttlElapsed(long nowMs) {
        long ttl = shown.isAlarm() ? shown.ttl() : AlertState.DEFAULT_TTL_MS;
        if (ttl <= 0L) {
            ttl = AlertState.DEFAULT_TTL_MS;
        }
        return nowMs - shownAtMs >= ttl;
    }

    /** 三档归一：只认明确的两档，其余按「不抑制」（与 {@link AlertSuppression.Inputs} 同口径）。 */
    private static int normalize(int verdict) {
        if (verdict == AlertSuppression.SUPPRESSED || verdict == AlertSuppression.UNKNOWN) {
            return verdict;
        }
        return AlertSuppression.NOT_SUPPRESSED;
    }

    /** 告警身份：来源 + 等级。值变不算换人（§4A.7：值变化原地更新）。 */
    private static String keyOf(AlertState state) {
        if (state == null || !state.isAlarm()) {
            return null;
        }
        return state.source() + '/' + state.level();
    }

    private static boolean sameAlert(String key, AlertState state) {
        return key != null && key.equals(keyOf(state));
    }
}
