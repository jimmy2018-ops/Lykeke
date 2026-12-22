package com.lykeke.launcher.data.ambient;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.KeyPrefixedStore;
import com.lykeke.launcher.domain.StorageSettingsAdapter;
import com.lykeke.launcher.domain.ambient.AmbientDomainMark;
import com.lykeke.launcher.domain.ambient.AmbientDomainStatus;
import com.lykeke.launcher.domain.ambient.AmbientFeature;
import com.lykeke.launcher.domain.ambient.AmbientLightPrefsKey;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.DomainIntValue;
import com.lykeke.launcher.domain.ambient.IAmbientLightPrefs;
import com.lykeke.launcher.domain.ambient.ZoneKeyEncoder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 氛围灯偏好实现（{@link IAmbientLightPrefs}）。
 *
 * <p>存储链（已核实原子性）：{@code StorageSettingsAdapter → StorageRepository.putAll}
 * （一个 editor / 一次 commit）。{@code KeyPrefixedStore} 只做前缀委托，不破坏原子性。
 * 原子性按<b>可核实的委托链</b>判定（见 {@link #supportsAtomicPutAll}）：只认
 * {@code StorageSettingsAdapter} 结尾的生产链，以及显式声明原子契约的测试替身
 * {@link AtomicPutAllStore}；其余一律按「不保证原子」拒绝写入与清除。
 *
 * <p>关键约束（ARCHITECTURE.md §2.24.5A）：
 * <ul>
 *   <li>值键 + 域标记 + {@code KEY_SCHEMA} + {@code KEY_VERSION} 在同一次 {@code putAll} 落盘。</li>
 *   <li>registry / schema 损坏 → 写入与清除一律拒绝（明确 false），不静默成功。</li>
 *   <li>整数域读取必须校验域标记：缺 / 未知 / 版本不兼容 → {@link DomainIntValue#unknown()}。</li>
 *   <li>{@link #clear()} 只删自有键，单次 {@code putAll(null)}，绝不调全局 clear。</li>
 *   <li>拒绝不承诺原子契约的 store（构造时判定一次）：既不接受继承逐键 default
 *       {@code putAll} 的实现，也不接受「override 了但逐键调用」或「包裹非原子底层」的实现。</li>
 * </ul>
 *
 * <p>线程模型：本类不做内部同步；调用方（controller 私有短时状态锁）串行保护
 * 授权类调用，同步读写不在锁内做。
 */
public final class AmbientLightPrefsImpl implements IAmbientLightPrefs {

    /** 域标记键的前缀（与数据键分离，见 {@link #dataKeyName}）。 */
    private static final String MARK_PREFIX = "domain.";

    private final ISettingsStore store;

    /**
     * 显式声明「{@code putAll} 是单次同步原子提交」的测试替身契约。
     *
     * <p>只有实现方主动声明（而不是「看起来 override 了」）才被本类接受。
     * 生产实现不实现本接口，走 {@link StorageSettingsAdapter} 委托链核实。
     */
    public interface AtomicPutAllStore extends ISettingsStore {
        // 标记接口：声明 putAll 具备全有全无的单次原子语义
    }

    /** 单次原子 putAll 能力（构造时判定一次）。 */
    private final boolean atomicPutAll;

    /** 一次性保存授权。 */
    private boolean reserved = false;

    /** schema 缓存（数据键列表，不含固定键）。 */
    private List<String> schemaKeys = Collections.emptyList();

    /** 固定键（不可变常量，避免匿名子类列表）。 */
    private static final List<String> FIXED_KEYS = Collections.unmodifiableList(
            java.util.Arrays.asList(KEY_REGISTRY, KEY_SCHEMA, KEY_VERSION));

    public AmbientLightPrefsImpl(ISettingsStore store) {
        this.store = store;
        this.atomicPutAll = supportsAtomicPutAll(store);
        loadSchemaAndVersion();
    }

    // =========================================================
    // 原子 putAll 能力判定
    // =========================================================

    /**
     * 判定 store 是否真的具备单次同步原子 {@code putAll} 语义。
     *
     * <p><b>判据是「可核实的委托链」，不是「override 了 putAll」</b>：覆盖了方法体
     * 只说明实现方写了点东西，可能仍在逐键调用 default（一值一标记一版本被拆成多次落盘，
     * 断电就留下半截账），也可能把调用转给一个非原子的底层。因此本方法只接受两条
     * 可核实的来源：
     * <ol>
     *   <li><b>生产委托链</b>：{@link StorageSettingsAdapter} 结尾（其 {@code putAll}
     *       委托 {@code StorageRepository.putAll} 的单 editor / 单 commit 路径）；
     *       外面套的 {@link KeyPrefixedStore} 只转一次 {@code putAll} 并逐层校验前缀，
     *       故沿 {@code delegate} 递归核实，链尾不是已核实实现即拒绝。</li>
     *   <li><b>测试替身</b>：实现方显式声明原子契约（{@link AtomicPutAllStore}）。</li>
     * </ol>
     *
     * <p>不靠空 map 探测，也不靠反射看 {@code putAll} 的声明类：两者都无法区分
     * 「真原子」与「逐键实现」。委托引用只读，不修改被检查对象。
     */
    public static boolean supportsAtomicPutAll(ISettingsStore store) {
        if (store == null) {
            return false;
        }
        if (store instanceof AtomicPutAllStore) {
            return true;
        }
        if (store instanceof KeyPrefixedStore) {
            return supportsAtomicPutAll(prefixedDelegate(store));
        }
        return store instanceof StorageSettingsAdapter;
    }

    /**
     * 取 {@link KeyPrefixedStore} 的下游存储口。
     *
     * <p>该类是 {@code final} 且下游引用 {@code private final}，没有公开访问器；
     * 这里只读该字段用于递归核实委托链，字段不可读时按「无法核实」处理（拒绝）。
     */
    private static ISettingsStore prefixedDelegate(ISettingsStore store) {
        try {
            Field f = KeyPrefixedStore.class.getDeclaredField("delegate");
            f.setAccessible(true);
            Object delegate = f.get(store);
            return delegate instanceof ISettingsStore ? (ISettingsStore) delegate : null;
        } catch (NoSuchFieldException e) {
            return null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    // =========================================================
    // registry / schema 载入与校验
    // =========================================================

    void loadSchemaAndVersion() {
        String registry = store == null ? null : store.getString(KEY_REGISTRY, null);
        if (!Objects.equals(VALUE_REGISTRY, registry)) {
            schemaKeys = Collections.emptyList();
            return;
        }
        String schemaStr = store.getString(KEY_SCHEMA, null);
        if (schemaStr == null) {
            schemaKeys = Collections.emptyList();
            return;
        }
        schemaKeys = parseSchema(schemaStr);
    }

    private static List<String> parseSchema(String schemaStr) {
        if (schemaStr.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String k : schemaStr.split(",")) {
            String t = k.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(out));
    }

    private boolean registryValid() {
        return store != null && Objects.equals(VALUE_REGISTRY, store.getString(KEY_REGISTRY, null));
    }

    /**
     * 整体有效性：registry 有效、schema 键存在且可解析（损坏的 schema 不是空 schema）。
     *
     * <p>schema 为空串是合法的「刚初始化、尚无数据键」；schema 键缺失或为 null
     * 视为损坏（保存时曾承诺 schema 与值同批落盘，缺失即账不完整）。
     */
    boolean isValid() {
        if (!registryValid()) {
            return false;
        }
        String schemaStr = store.getString(KEY_SCHEMA, null);
        return schemaStr != null;
    }

    // =========================================================
    // 授权
    // =========================================================

    @Override
    public boolean reservation() {
        if (reserved) {
            return true;
        }
        if (!isValid() || !atomicPutAll) {
            return false;
        }
        reserved = true;
        return true;
    }

    @Override
    public void release() {
        reserved = false;
    }

    // =========================================================
    // 键名与值类型
    // =========================================================

    /** 功能 × 分区 → 存储键；参数非法（如 COLOR 无 zone、MASTER_POWER 带 zone）返回 null。 */
    static String keyOf(AmbientFeature feature, AmbientZoneId zoneOrNull) {
        if (feature == null) {
            return null;
        }
        try {
            switch (feature) {
                case MASTER_POWER:
                    return AmbientLightPrefsKey.masterPowerKey(zoneOrNull);
                case MUSIC_SYNC:
                    return AmbientLightPrefsKey.musicSyncKey(zoneOrNull);
                default:
                    return keyOfZoned(feature, zoneOrNull);
            }
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String keyOfZoned(AmbientFeature feature, AmbientZoneId zoneOrNull) {
        if (zoneOrNull == null) {
            return null;
        }
        if (feature == AmbientFeature.COLOR) {
            return AmbientLightPrefsKey.colorKey(zoneOrNull);
        }
        if (feature == AmbientFeature.BRIGHTNESS) {
            return AmbientLightPrefsKey.brightnessKey(zoneOrNull);
        }
        if (feature == AmbientFeature.ZONE_POWER) {
            return AmbientLightPrefsKey.zonePowerKey(zoneOrNull);
        }
        return null;
    }

    /** 域标记键：数据键加 {@code #domain.} 后缀，与数据键同批落盘。 */
    static String dataKeyName(String key) {
        return key + "#" + MARK_PREFIX;
    }

    /** 功能是否布尔域（其余是整数域）。 */
    private static boolean isBooleanFeature(AmbientFeature feature) {
        return feature == AmbientFeature.MASTER_POWER || feature == AmbientFeature.ZONE_POWER;
    }

    // =========================================================
    // 读
    // =========================================================

    @Override
    public Object read(AmbientFeature feature, AmbientZoneId zoneOrNull) {
        if (!registryValid()) {
            return null;
        }
        String key = keyOf(feature, zoneOrNull);
        if (key == null) {
            return null;
        }
        if (isBooleanFeature(feature)) {
            return readBoolean(key);
        }
        return readDomainInt(key);
    }

    private Boolean readBoolean(String key) {
        String mark = store.getString(dataKeyName(key), null);
        if (!AmbientDomainMark.denotesVerified(mark)) {
            return null;
        }
        return store.getBoolean(key, false) ? Boolean.TRUE : Boolean.FALSE;
    }

    private DomainIntValue readDomainInt(String key) {
        String mark = store.getString(dataKeyName(key), null);
        if (!AmbientDomainMark.denotesVerified(mark)) {
            return DomainIntValue.unknown();
        }
        return DomainIntValue.ofVerified(store.getInt(key, 0));
    }

    // =========================================================
    // 写
    // =========================================================

    @Override
    public boolean save(AmbientFeature feature, AmbientZoneId zoneOrNull, Object value) {
        if (!reserved || !isValid() || !atomicPutAll) {
            return false;
        }
        String key = keyOf(feature, zoneOrNull);
        if (key == null || !valueFitsFeature(feature, value)) {
            release();
            return false;
        }
        Map<String, Object> updates = buildSaveUpdates(feature, key, value);
        boolean ok = store.putAll(updates);
        if (ok) {
            applySavedSchema(key);
        }
        release();
        return ok;
    }

    private Map<String, Object> buildSaveUpdates(
            AmbientFeature feature, String key, Object value) {
        Map<String, Object> updates = new LinkedHashMap<>();
        String mark = isBooleanFeature(feature)
                ? AmbientDomainMark.ofBoolean((Boolean) value)
                : AmbientDomainMark.of(castDomainValue(value));
        updates.put(key, normalizeValue(value));
        updates.put(dataKeyName(key), mark);
        List<String> newSchema = withSchemaKey(key);
        if (newSchema != schemaKeys) {
            updates.put(KEY_SCHEMA, buildSchemaString(newSchema));
        }
        updates.put(KEY_VERSION, version() + 1L);
        updates.put(KEY_REGISTRY, VALUE_REGISTRY);
        return updates;
    }

    private static DomainIntValue castDomainValue(Object value) {
        if (value instanceof DomainIntValue) {
            return (DomainIntValue) value;
        }
        if (value instanceof Integer) {
            return DomainIntValue.ofVerified((Integer) value);
        }
        return DomainIntValue.unknown();
    }

    private static boolean valueFitsFeature(AmbientFeature feature, Object value) {
        if (value == null) {
            return false;
        }
        if (isBooleanFeature(feature)) {
            return value instanceof Boolean;
        }
        return value instanceof Integer || value instanceof DomainIntValue;
    }

    private List<String> withSchemaKey(String key) {
        if (schemaKeys.contains(key)) {
            return schemaKeys;
        }
        List<String> next = new ArrayList<>(schemaKeys);
        next.add(key);
        return Collections.unmodifiableList(next);
    }

    private void applySavedSchema(String key) {
        schemaKeys = withSchemaKey(key);
    }

    private static Object normalizeValue(Object value) {
        if (value instanceof DomainIntValue) {
            DomainIntValue d = (DomainIntValue) value;
            return d.isWritable() ? Integer.valueOf(d.readValue()) : null;
        }
        return value;
    }

    private static String buildSchemaString(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    // =========================================================
    // 清除
    // =========================================================

    @Override
    public boolean clear() {
        if (!reserved || !isValid() || !atomicPutAll) {
            return false;
        }
        Map<String, Object> updates = new LinkedHashMap<>();
        for (String k : FIXED_KEYS) {
            updates.put(k, null);
        }
        for (String dataKey : schemaKeys) {
            updates.put(dataKey, null);
            updates.put(dataKeyName(dataKey), null);
        }
        boolean ok = store.putAll(updates);
        if (ok) {
            schemaKeys = Collections.emptyList();
        }
        release();
        return ok;
    }

    // =========================================================
    // 只读视图
    // =========================================================

    @Override
    public long version() {
        return store == null ? 0L : store.getLong(KEY_VERSION, 0L);
    }

    @Override
    public List<String> schema() {
        return schemaKeys;
    }

    @Override
    public List<String> ownKeys() {
        if (!registryValid()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>(FIXED_KEYS);
        out.addAll(schemaKeys);
        return Collections.unmodifiableList(out);
    }

    @Override
    public AmbientStateSnapshot.UserPreferences snapshot() {
        if (!isValid()) {
            return null;
        }
        Boolean masterOn = readBooleanOrNull("masterPower");
        Map<AmbientZoneId, DomainIntValue> colors =
                readZoneIntMap(AmbientFeature.COLOR, AmbientLightPrefsKey.PREFIX_COLOR);
        Map<AmbientZoneId, DomainIntValue> brightnesses =
                readZoneIntMap(AmbientFeature.BRIGHTNESS, AmbientLightPrefsKey.PREFIX_BRIGHTNESS);
        Map<AmbientZoneId, Boolean> zonePowers =
                readZoneBoolMap(AmbientLightPrefsKey.PREFIX_ZONE_POWER);
        Object music = read(AmbientFeature.MUSIC_SYNC, null);
        DomainIntValue musicSync = music instanceof DomainIntValue
                ? (DomainIntValue) music : DomainIntValue.unknown();
        return new AmbientStateSnapshot.UserPreferences(
                masterOn, colors, brightnesses, zonePowers, musicSync);
    }

    private Boolean readBooleanOrNull(String key) {
        String mark = store.getString(dataKeyName(key), null);
        if (mark == null) {
            return null;
        }
        return store.getBoolean(key, false) ? Boolean.TRUE : Boolean.FALSE;
    }

    private Map<AmbientZoneId, DomainIntValue> readZoneIntMap(
            AmbientFeature feature, String prefix) {
        Map<AmbientZoneId, DomainIntValue> out = new LinkedHashMap<>();
        for (String dataKey : schemaKeys) {
            if (!dataKey.startsWith(prefix)) {
                continue;
            }
            AmbientZoneId zone = zoneOfEncoded(dataKey.substring(prefix.length()));
            if (zone != null) {
                out.put(zone, (DomainIntValue) read(feature, zone));
            }
        }
        return out;
    }

    private Map<AmbientZoneId, Boolean> readZoneBoolMap(String prefix) {
        Map<AmbientZoneId, Boolean> out = new LinkedHashMap<>();
        for (String dataKey : schemaKeys) {
            if (!dataKey.startsWith(prefix)) {
                continue;
            }
            AmbientZoneId zone = zoneOfEncoded(dataKey.substring(prefix.length()));
            if (zone != null) {
                out.put(zone, (Boolean) read(AmbientFeature.ZONE_POWER, zone));
            }
        }
        return out;
    }

    private static AmbientZoneId zoneOfEncoded(String encoded) {
        try {
            return AmbientZoneId.of(ZoneKeyEncoder.decode(encoded));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public void onConnected() {
        loadSchemaAndVersion();
    }
}
