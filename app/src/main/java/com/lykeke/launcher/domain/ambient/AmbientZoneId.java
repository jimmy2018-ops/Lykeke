package com.lykeke.launcher.domain.ambient;

/**
 * 分区身份：结构化身份标识，由经证据验证的适配器给出键。
 *
 * <p><b>不写死 ZONE_1 / ZONE_2 / ZONE_3</b>：分区集合由
 * {@link AmbientCapabilities#zones()} 给出，可为空（未知）、可为 1 个、可为 N 个；
 * 不预设「全平台都是三区」。参见 ARCHITECTURE.md §2.24.3。
 *
 * <p><b>不出现物理名称</b>：「前排 / 中部 / 后排」等物理映射未确认（§2.24.5 R3），
 * 等真车 C7 验证后才允许写入资源，本类不内置任何物理含义。
 *
 * <p>相等性只按 {@code key} 判定。
 */
public final class AmbientZoneId {

    /** 由经证据验证的适配器给出的键（例如样本 ManagerId 后缀）。 */
    public final String key;

    private AmbientZoneId(String key) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("AmbientZoneId key must not be null or empty");
        }
        this.key = key;
    }

    /** 构造一个分区身份；key 由适配器给出，不得为空。 */
    public static AmbientZoneId of(String key) {
        return new AmbientZoneId(key);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AmbientZoneId)) return false;
        return key.equals(((AmbientZoneId) o).key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "AmbientZoneId{" + key + "}";
    }
}
