package com.lykeke.launcher.domain.ambient;

/**
 * 域标记（段值）：{@code "<schemaVersion>:<被写状态>"}。
 *
 * <p>持久化的整数**不**能在读取时直接包装成 {@link DomainIntValue#ofVerified}：
 * 必须同时有域验证标记与版本，标记缺失 / 未知 / 版本不兼容时一律恢复
 * {@link DomainIntValue#unknown()}（ARCHITECTURE.md §2.24.5A）。
 *
 * <p>被写状态：
 * <ul>
 *   <li>{@link #STATE_VERIFIED}：写入时该值的域已核实（VERIFIED）。</li>
 *   <li>{@link #STATE_UNVERIFIED}：写入时域未核实 / 不支持（只有「不值」本身，值不可用）。</li>
 * </ul>
 *
 * <p>标记只说明「当初存进去的值可不可信」，**不**代表真车认证，也**不**构成重放
 * 或写入的理由——每次写入仍要重新校验当前 capability / domain。
 */
public final class AmbientDomainMark {

    /** 当前标记格式版本；与 {@code IAmbientLightPrefs.SCHEMA_VERSION} 同步。 */
    public static final long MARK_SCHEMA_VERSION = 1L;

    /** 状态：写入时该值域已核实。 */
    public static final String STATE_VERIFIED = "verified";
    /** 状态：写入时该值域未核实（值本身不可信）。 */
    public static final String STATE_UNVERIFIED = "unverified";

    private AmbientDomainMark() {
    }

    /** 由域值生成标记；null / unknown → unverified。 */
    public static String of(DomainIntValue value) {
        return format(value != null && value.isWritable() ? STATE_VERIFIED : STATE_UNVERIFIED);
    }

    /** 由布尔意图生成标记：显式 true/false 视为已核实，null（未设置）→ unverified。 */
    public static String ofBoolean(Boolean value) {
        return format(value != null ? STATE_VERIFIED : STATE_UNVERIFIED);
    }

    private static String format(String state) {
        return MARK_SCHEMA_VERSION + ":" + state;
    }

    /**
     * 标记是否意味着「值可读为 VERIFIED」。
     *
     * @param mark 存储里的标记原文（可为 null / 空 / 任意脏串）
     */
    public static boolean denotesVerified(String mark) {
        return mark != null && mark.equals(format(STATE_VERIFIED));
    }
}
