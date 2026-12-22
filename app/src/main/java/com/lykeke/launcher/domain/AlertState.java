package com.lykeke.launcher.domain;

/**
 * 告警浮层的一条状态快照（domain 层，纯 Java，零 android import）。
 *
 * <p>字段口径钉死在 {@code docs/告警源盘点与仲裁契约.md} §2.1：八个字段、不可变、
 * 无 setter。告警是<b>判出来的结论</b>，不是原始读数——视图只渲染这一份，不回头查来源。
 *
 * <p><b>为什么 {@code NONE} 也要有对象而不是返回 null</b>：聚合器里「没有告警」是一个
 * 正常取值，让它到处散落 {@code null} 检查会让每个消费方都要判两次（空对象 / 空引用）。
 * 「没有告警」统一用 {@link #none()}，{@code null} 只留给「聚合器还没被问过」这一种情形。
 *
 * <p><b>{@code focusable} 不是独立入参</b>：契约写死「仅当 {@code action != null} 为 true」。
 * 让它跟着 {@code action} 派生，就不存在「有动作但不可获焦」这种自相矛盾的组合。
 */
public final class AlertState {

    /** 无告警：带根本不存在，不占位、不画残影。 */
    public static final int NONE = 0;

    /** 警告级：不看会出事，但还没到「立即停车」。 */
    public static final int WARN = 1;

    /** 危险级：压过一切同级告警，立即生效、不等确认。 */
    public static final int DANGER = 2;

    /** 最短显示时长（§4A.7：3s）。收起必须同时满足「告警消失」与「已显示满 ttl」。 */
    public static final long DEFAULT_TTL_MS = 3000L;

    private static final AlertState NONE_STATE =
            new AlertState(NONE, "", "", "", null, 0L, 0L);

    private final int level;
    private final String source;
    private final String title;
    private final String detail;
    private final String action;
    private final long since;
    private final long ttl;
    private final boolean focusable;

    private AlertState(int level, String source, String title, String detail, String action,
                       long since, long ttl) {
        this.level = level;
        this.source = source;
        this.title = title;
        this.detail = detail;
        this.action = action;
        this.since = since;
        this.ttl = ttl;
        this.focusable = action != null;
    }

    /**
     * 无告警（带不存在）。
     *
     * <p>同一个不可变实例反复返回：它没有可变状态，没必要每次都新建一个。
     *
     * @return {@link #NONE} 级的空状态
     */
    public static AlertState none() {
        return NONE_STATE;
    }

    /**
     * 造一条告警。
     *
     * <p>入参一律做防御归一：级别夹到 {@code 0..2}，文案 {@code null} 变空串（契约要求非 null），
     * {@code ttl <= 0} 回落到 {@link #DEFAULT_TTL_MS}（「不设最短时长」不是一个合法取值，
     * 那等于允许带闪一下就消失）。归一后若级别是 {@link #NONE}，直接返回 {@link #none()}——
     * 「没有告警却带着 since 与文案」这种半截对象不许存在。
     *
     * @param level  等级：{@link #NONE} / {@link #WARN} / {@link #DANGER}
     * @param source 来源标识（稳定枚举串，如 {@code tire}）
     * @param title  主文案
     * @param detail 一句人话
     * @param action 「查看」动作标识；{@code null} 表示无动作，带不可获焦
     * @param since  本条告警开始时刻（{@code System.currentTimeMillis()}）
     * @param ttl    最短显示时长（毫秒）
     * @return 不可变状态
     */
    public static AlertState of(int level, String source, String title, String detail,
                                String action, long since, long ttl) {
        int clamped = clamp(level);
        if (clamped == NONE) {
            return NONE_STATE;
        }
        return new AlertState(clamped, text(source), text(title), text(detail), action,
                Math.max(0L, since), ttl > 0L ? ttl : DEFAULT_TTL_MS);
    }

    /** 等级：{@link #NONE} / {@link #WARN} / {@link #DANGER}。 */
    public int level() {
        return level;
    }

    /** 来源标识；无告警时是空串。 */
    public String source() {
        return source;
    }

    /** 主文案（浮层大数字那一位）；无告警时是空串。 */
    public String title() {
        return title;
    }

    /** 一句人话；无告警时是空串。 */
    public String detail() {
        return detail;
    }

    /** 「查看」动作标识；{@code null} 表示无动作。 */
    public String action() {
        return action;
    }

    /** 本条告警开始时刻；无告警时为 0。 */
    public long since() {
        return since;
    }

    /** 最短显示时长；无告警时为 0。 */
    public long ttl() {
        return ttl;
    }

    /** 是否可获焦：仅当有「查看」动作为 true（§4A.8 带默认不进主焦点链）。 */
    public boolean focusable() {
        return focusable;
    }

    /** 是不是一条真告警（不是 {@link #NONE}）。 */
    public boolean isAlarm() {
        return level != NONE;
    }

    /** 从出现到现在是否已经满最短显示时长；无告警时恒为 true。 */
    public boolean ttlElapsedAt(long nowMs) {
        return !isAlarm() || nowMs - since >= ttl;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AlertState)) {
            return false;
        }
        AlertState that = (AlertState) other;
        return level == that.level
                && since == that.since
                && ttl == that.ttl
                && focusable == that.focusable
                && source.equals(that.source)
                && title.equals(that.title)
                && detail.equals(that.detail)
                && (action == null ? that.action == null : action.equals(that.action));
    }

    @Override
    public int hashCode() {
        int hash = level;
        hash = hash * 31 + source.hashCode();
        hash = hash * 31 + title.hashCode();
        hash = hash * 31 + detail.hashCode();
        hash = hash * 31 + (action == null ? 0 : action.hashCode());
        hash = hash * 31 + (int) (since ^ (since >>> 32));
        hash = hash * 31 + (int) (ttl ^ (ttl >>> 32));
        hash = hash * 31 + (focusable ? 1 : 0);
        return hash;
    }

    @Override
    public String toString() {
        if (!isAlarm()) {
            return "AlertState{none}";
        }
        return "AlertState{" + source + '/' + level + " '" + title + "' '" + detail
                + "' action=" + action + " since=" + since + " ttl=" + ttl + '}';
    }

    private static int clamp(int level) {
        if (level < NONE) {
            return NONE;
        }
        return level > DANGER ? DANGER : level;
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
