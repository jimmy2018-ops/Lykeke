package com.lykeke.launcher.domain.ambient;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 本机氛围灯能力描述：不可变，由经证据验证的适配器在构造时给出。
 *
 * <p>能力按 (功能 × 操作) 分别描述，读与写独立；分区集合为动态集合，
 * 不预设三个。待适配时返回 {@link #EMPTY}（所有能力未知，分区空集）。
 * 参见 ARCHITECTURE.md §2.24.2 / §2.24.3。
 */
public final class AmbientCapabilities {

    /** 无能力描述（PENDING 适配器使用）。 */
    public static final AmbientCapabilities EMPTY = new AmbientCapabilities(
            Collections.<AmbientZoneId>emptySet(),
            Collections.<FeatureOpKey, Availability>emptyMap(),
            Collections.<FeatureZoneKey, AmbientDomainStatus>emptyMap());

    private final Set<AmbientZoneId> zones;
    private final Map<FeatureOpKey, Availability> availability;
    private final Map<FeatureZoneKey, AmbientDomainStatus> domainStatuses;

    private AmbientCapabilities(
            Set<AmbientZoneId> zones,
            Map<FeatureOpKey, Availability> availability,
            Map<FeatureZoneKey, AmbientDomainStatus> domainStatuses) {
        this.zones = Collections.unmodifiableSet(new HashSet<>(zones));
        this.availability = Collections.unmodifiableMap(new HashMap<>(availability));
        this.domainStatuses = Collections.unmodifiableMap(new HashMap<>(domainStatuses));
    }

    /** 已确认存在的分区集合；可为空（未知），不假定有三个。 */
    public Set<AmbientZoneId> zones() {
        return zones;
    }

    /**
     * 某功能在某操作方向上的可用性。缺项表示 {@link Availability#UNKNOWN}。
     */
    public Availability availability(AmbientFeature feature, AmbientOperation operation) {
        Availability a = availability.get(new FeatureOpKey(feature, operation));
        return a != null ? a : Availability.UNKNOWN;
    }

    /**
     * 域状态：某功能（可选分区）的值含义是否已核实。
     * zoneOrNull 为 null 表示查整个功能的全局域状态。
     * 缺项表示 {@link AmbientDomainStatus#UNKNOWN}。
     */
    public AmbientDomainStatus domainStatus(AmbientFeature feature, AmbientZoneId zoneOrNull) {
        AmbientDomainStatus s = domainStatuses.get(new FeatureZoneKey(feature, zoneOrNull));
        return s != null ? s : AmbientDomainStatus.UNKNOWN;
    }

    // ---- Builder ----

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Set<AmbientZoneId> zones = new HashSet<>();
        private final Map<FeatureOpKey, Availability> avail = new HashMap<>();
        private final Map<FeatureZoneKey, AmbientDomainStatus> domain = new HashMap<>();

        public Builder addZone(AmbientZoneId zone) {
            zones.add(zone);
            return this;
        }

        public Builder setAvailability(
                AmbientFeature feature, AmbientOperation op, Availability availability) {
            avail.put(new FeatureOpKey(feature, op), availability);
            return this;
        }

        public Builder setDomainStatus(
                AmbientFeature feature, AmbientZoneId zoneOrNull,
                AmbientDomainStatus status) {
            domain.put(new FeatureZoneKey(feature, zoneOrNull), status);
            return this;
        }

        public AmbientCapabilities build() {
            return new AmbientCapabilities(zones, avail, domain);
        }
    }

    // ---- Key types (package-private) ----

    private static final class FeatureOpKey {
        final AmbientFeature feature;
        final AmbientOperation operation;

        FeatureOpKey(AmbientFeature feature, AmbientOperation operation) {
            this.feature = feature;
            this.operation = operation;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof FeatureOpKey)) return false;
            FeatureOpKey k = (FeatureOpKey) o;
            return feature == k.feature && operation == k.operation;
        }

        @Override
        public int hashCode() {
            return 31 * feature.hashCode() + operation.hashCode();
        }
    }

    private static final class FeatureZoneKey {
        final AmbientFeature feature;
        final AmbientZoneId zoneOrNull;

        FeatureZoneKey(AmbientFeature feature, AmbientZoneId zoneOrNull) {
            this.feature = feature;
            this.zoneOrNull = zoneOrNull;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof FeatureZoneKey)) return false;
            FeatureZoneKey k = (FeatureZoneKey) o;
            if (feature != k.feature) return false;
            if (zoneOrNull == null) return k.zoneOrNull == null;
            return zoneOrNull.equals(k.zoneOrNull);
        }

        @Override
        public int hashCode() {
            return 31 * feature.hashCode() + (zoneOrNull != null ? zoneOrNull.hashCode() : 0);
        }
    }

    // ---- Availability ----

    public enum Availability {
        /** 已有该 (功能 × 操作) 的验证过的接口。 */
        AVAILABLE,
        /** 有实测证据表明该平台/该适配器无此。 */
        UNAVAILABLE,
        /** 未核实（默认）。 */
        UNKNOWN
    }
}
