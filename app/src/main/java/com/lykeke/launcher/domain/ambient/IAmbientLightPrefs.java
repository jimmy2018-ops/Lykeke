package com.lykeke.launcher.domain.ambient;

import java.util.List;

/**
 * 氛围灯偏好契约（纯 Java 接口，domain 层）。
 *
 * <p>职责与硬约束（ARCHITECTURE.md §2.24.5A）：
 * <ul>
 *   <li>只保存「用户明确请求且适配器同步回执 {@code ACCEPTED}」的意图，绝不保存 observed。</li>
 *   <li>落地只经 {@code ISettingsStore} 契约表达，domain 不依赖 data。</li>
 *   <li>固定键 registry / schema / version 与域标记，必须与值在**同一次** {@code putAll} 写入。</li>
 *   <li>registry / schema 损坏或未知时拒绝写入与清除，并明确失败。</li>
 *   <li>{@link #clear()} 只删自有键（一次 {@code putAll(null)}），绝不调用全局 clear。</li>
 *   <li>保存前必须有 reservation；release 后拒绝保存 / 清除。</li>
 *   <li>分区键 = feature 前缀 + UTF-16 code unit 的 4 位小写 hex，可逆无碰撞。</li>
 * </ul>
 *
 * <p>线程模型：实现方不做内部同步；调用方（controller 私有短时状态锁）负责串行保护
 * 决定类调用（reservation / release / 快照更新），同步读写本身不在锁内做。
 */
public interface IAmbientLightPrefs {

    // ---- 固定键（由架构定义） ----
    String KEY_REGISTRY = "ambient_registry";
    String KEY_SCHEMA = "ambient_schema";
    String KEY_VERSION = "ambient_version";

    /** registry 固定值。 */
    String VALUE_REGISTRY = "ambient_light";

    /** 当前 schema 版本（与域标记版本同源）。 */
    long SCHEMA_VERSION = 1L;

    // ---- 保存授权 ----

    /**
     * 预留一次性保存权限。
     *
     * <p>每次 {@link #save} / {@link #clear} 之前必须先成功 reservation；保存或清除后
     * 自动消耗掉该预留（单次有效）。registry / schema 无效时返回 false。
     *
     * @return true 若预留成功
     */
    boolean reservation();

    /** 释放预留（幂等）。调用后 save / clear 一律拒绝，直到下次成功 reservation。 */
    void release();

    // ---- 读写 ----

    /**
     * 读取某个偏好意图。
     *
     * <p>返回值语义：整数域返回 {@link DomainIntValue}（缺标记 / 不兼容 → unknown）；
     * 布尔域返回 {@link Boolean}（未设置 → null）；无该键或存储不可用 → null。
     *
     * @param feature    功能
     * @param zoneOrNull 分区（MASTER_POWER / MUSIC_SYNC 必须为 null）
     */
    Object read(AmbientFeature feature, AmbientZoneId zoneOrNull);

    /**
     * 原子写入一条偏好意图。
     *
     * <p>单次 {@code putAll} 内写入：值键 + 域标记 + （新增键时）{@code KEY_SCHEMA} +
     * {@code KEY_VERSION}。值键 / 标记 / 版本 / schema 必须同一次落盘，断电不留在半截账。
     *
     * <p>拒绝条件：未 reservation、registry / schema 损坏、参数非法、
     * {@code putAll} 失败或存储不支持单次原子 putAll。
     *
     * @return true 若整批写盘成功
     */
    boolean save(AmbientFeature feature, AmbientZoneId zoneOrNull, Object value);

    /**
     * 清除本模块自有键（registry 枚举 + schema），单次 {@code putAll(null)}；不碰其他设置。
     *
     * @return true 若整批删除成功
     */
    boolean clear();

    // ---- 只读视图 ----

    /** 当前版本号（每成功 save 一次 +1）。 */
    long version();

    /** 当前 schema（自有数据键列表，不可变）。 */
    List<String> schema();

    /** 本模块 own keys（固定键 + schema 内数据键），不可变。 */
    List<String> ownKeys();

    /** 当前偏好快照（不可变）；registry / schema 损坏时为 null。 */
    AmbientStateSnapshot.UserPreferences snapshot();

    /** 会话开始（连接 / 新 session）：只读刷新，不清空意图、不重放写入。 */
    void onConnected();
}
