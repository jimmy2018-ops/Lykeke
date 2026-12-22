package com.lykeke.launcher.domain.ambient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.KeyPrefixedStore;
import com.lykeke.launcher.domain.StorageSettingsAdapter;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * AmbientLightPrefsImpl 单元测试（ARCHITECTURE.md §2.24.5A）。
 *
 * <p>落地链为生产链：{@code KeyPrefixedStore → StorageSettingsAdapter → StorageRepository}。
 * 原子性用 {@link InMemorySharedPreferences#commitBatches()} / {@code getCommitCount()} 断言
 * （一值一标记一版本必须落在同一次 commit 里），不靠反射探测。
 */
public class AmbientLightPrefsImplTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;
    private AmbientLightPrefsImpl prefsImpl;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);

        prefs.edit().putString("ambient_ambient_registry", "ambient_light").commit();
        prefs.edit().putString("ambient_ambient_schema", "").commit();
        prefs.edit().putLong("ambient_ambient_version", 0L).commit();

        prefsImpl = new AmbientLightPrefsImpl(
                new KeyPrefixedStore(new StorageSettingsAdapter(repository), "ambient_"));
    }

    // ---- Reservation ----

    @Test
    public void saveWithoutReservationFails() {
        assertFalse(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
    }

    @Test
    public void saveAfterReservationSucceeds() {
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
    }

    @Test
    public void saveIsSingleShotAfterReservationUsed() {
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
        assertFalse("一次授权只能用于一次保存",
                prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                        DomainIntValue.ofVerified(0xFF0000)));
    }

    @Test
    public void saveAfterReleaseFails() {
        prefsImpl.reservation();
        prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000));
        prefsImpl.release();
        assertFalse(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
    }

    @Test
    public void releaseIsIdempotent() {
        prefsImpl.release();
        prefsImpl.release();
        prefsImpl.release();
        assertTrue(true);
    }

    @Test
    public void reservationAfterReleaseSucceedsWhileRegistryValid() {
        prefsImpl.release();
        assertTrue(prefsImpl.reservation());
    }

    // ---- 原子 putAll 判据：只认可核实的生产委托链与显式原子契约替身 ----

    @Test
    public void productionDelegateChainIsAccepted() {
        assertTrue("StorageSettingsAdapter 结尾的生产链必须被接受",
                AmbientLightPrefsImpl.supportsAtomicPutAll(
                        new KeyPrefixedStore(new StorageSettingsAdapter(repository), "ambient_")));
        assertTrue("裸 StorageSettingsAdapter 也属已核实原子实现",
                AmbientLightPrefsImpl.supportsAtomicPutAll(new StorageSettingsAdapter(repository)));
    }

    @Test
    public void declaredAtomicTestDoubleIsAccepted() {
        AtomicTestSettingsStore store = new AtomicTestSettingsStore();
        assertTrue("显式声明原子契约的测试替身必须被接受",
                AmbientLightPrefsImpl.supportsAtomicPutAll(store));
    }

    @Test
    public void overrideButPerKeyImplementationIsRejected() {
        // 反例 1：override 了 putAll，但逐个调用单键 default——一值一标记一版本被拆成多次写
        PerKeyOverrideStore store = new PerKeyOverrideStore();
        assertFalse("override 但逐键实现不承诺原子，必须拒绝",
                AmbientLightPrefsImpl.supportsAtomicPutAll(store));
        assertFalse("反例 store 也不得被当成原子实现",
                new AmbientLightPrefsImpl(store).reservation());
    }

    @Test
    public void wrapperOverNonAtomicStoreIsRejected() {
        // 反例 2：KeyPrefixedStore 包裹的是非原子底层（逐键 override）
        PerKeyOverrideStore underlying = new PerKeyOverrideStore();
        ISettingsStore wrapped = new KeyPrefixedStore(underlying, "ambient_");
        assertFalse("包装非原子底层必须拒绝",
                AmbientLightPrefsImpl.supportsAtomicPutAll(wrapped));
        assertFalse(new AmbientLightPrefsImpl(wrapped).reservation());
    }

    @Test
    public void wrapperOverNullDelegateIsRejected() {
        assertFalse("空委托（退化空实现）不承诺原子",
                AmbientLightPrefsImpl.supportsAtomicPutAll(new KeyPrefixedStore(null, "ambient_")));
    }

    @Test
    public void perKeyOverrideStoreRejectsSaveAndClearWithZeroPartialWrites() {
        PerKeyOverrideStore store = new PerKeyOverrideStore();
        AmbientLightPrefsImpl impl = new AmbientLightPrefsImpl(store);

        assertFalse("原子性不可核实：reservation 拒绝", impl.reservation());
        assertFalse("拒写：save 返回 false", impl.save(
                AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
        assertFalse("拒清除：clear 返回 false", impl.clear());
        assertEquals("拒写拒清必须零部分写", 0, store.perKeyWrites);
        assertEquals("零 putAll 调用", 0, store.putAllCalls);
    }

    @Test
    public void wrapperOverNonAtomicStoreRejectsSaveAndClearWithZeroPartialWrites() {
        PerKeyOverrideStore underlying = new PerKeyOverrideStore();
        AmbientLightPrefsImpl impl = new AmbientLightPrefsImpl(
                new KeyPrefixedStore(underlying, "ambient_"));

        assertFalse(impl.reservation());
        assertFalse(impl.save(AmbientFeature.MASTER_POWER, null, Boolean.TRUE));
        assertFalse(impl.clear());
        assertEquals("拒写拒清必须零部分写", 0, underlying.perKeyWrites);
        assertEquals(0, underlying.putAllCalls);
    }

    @Test
    public void declaredAtomicTestDoubleSavesInOneBatch() {
        AtomicTestSettingsStore store = new AtomicTestSettingsStore();
        store.putString(AmbientLightPrefsImpl.KEY_REGISTRY,
                AmbientLightPrefsImpl.VALUE_REGISTRY);
        store.putString(AmbientLightPrefsImpl.KEY_SCHEMA, "");
        store.putLong(AmbientLightPrefsImpl.KEY_VERSION, 0L);

        AmbientLightPrefsImpl impl = new AmbientLightPrefsImpl(store);
        assertTrue(impl.reservation());
        assertTrue(impl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
        assertEquals("显式原子替身：一次保存只允许一个批次", 1, store.batchCount());
        assertTrue("值键必须在同一批", store.keys().contains("color_0x007a"));
        assertTrue("域标记必须在同一批", store.keys().contains("color_0x007a#domain."));
        assertTrue("schema 必须在同一批",
                store.keys().contains(AmbientLightPrefsImpl.KEY_SCHEMA));
        assertTrue("version 必须在同一批",
                store.keys().contains(AmbientLightPrefsImpl.KEY_VERSION));

        assertTrue(impl.reservation());
        assertTrue(impl.clear());
        assertEquals("clear 也必须单次原子提交", 2, store.batchCount());
        assertFalse(store.keys().contains("color_0x007a"));
    }

    /**
     * 反例替身：override 了 {@code putAll}，但逐个调用单键写（等价于继承默认实现）。
     * 只观测写次数，不持有真实存储。
     */
    private static final class PerKeyOverrideStore implements ISettingsStore {

        int perKeyWrites = 0;
        int putAllCalls = 0;

        @Override
        public boolean putAll(Map<String, Object> values) {
            putAllCalls++;
            if (values == null || values.isEmpty()) {
                return false;
            }
            boolean ok = true;
            for (Map.Entry<String, Object> entry : new LinkedHashMap<String, Object>(values).entrySet()) {
                Object v = entry.getValue();
                if (v == null) {
                    ok = remove(entry.getKey()) && ok;
                } else if (v instanceof Boolean) {
                    ok = putBoolean(entry.getKey(), (Boolean) v) && ok;
                } else if (v instanceof Integer) {
                    ok = putInt(entry.getKey(), (Integer) v) && ok;
                } else {
                    ok = putString(entry.getKey(), v.toString()) && ok;
                }
            }
            return ok;
        }

        @Override
        public String getString(String key, String defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putString(String key, String value) {
            perKeyWrites++;
            return true;
        }

        @Override
        public boolean putInt(String key, int value) {
            perKeyWrites++;
            return true;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            perKeyWrites++;
            return true;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            perKeyWrites++;
            return true;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean remove(String key) {
            perKeyWrites++;
            return true;
        }

        @Override
        public boolean clear() {
            return true;
        }
    }

    // ---- registry / schema 校验 ----

    @Test
    public void corruptedRegistryRejected() {
        prefs.edit().putString("ambient_ambient_registry", "wrong_registry").commit();
        prefsImpl.onConnected();
        assertFalse(prefsImpl.reservation());
        assertNull(prefsImpl.snapshot());
    }

    @Test
    public void missingRegistryRejected() {
        prefs.edit().remove("ambient_ambient_registry").commit();
        prefsImpl.onConnected();
        assertFalse(prefsImpl.reservation());
    }

    @Test
    public void missingSchemaRejected() {
        prefs.edit().remove("ambient_ambient_schema").commit();
        prefsImpl.onConnected();
        assertFalse("schema 缺失视为账不完整，必须拒绝", prefsImpl.reservation());
    }

    @Test
    public void validRegistryAccepted() {
        prefs.edit().putString("ambient_ambient_registry", "ambient_light").commit();
        prefsImpl.onConnected();
        assertTrue(prefsImpl.reservation());
    }

    // ---- 原子性（同一次 commit） ----

    @Test
    public void saveWritesValueMarkSchemaAndVersionInOneCommit() {
        int commitsBefore = prefs.getCommitCount();

        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));

        assertEquals("一次保存只允许一次 commit", commitsBefore + 1, prefs.getCommitCount());
        Set<String> batch = prefs.commitBatches().get(prefs.commitBatches().size() - 1);
        assertTrue("值键必须在同一批：" + batch, batch.contains("ambient_color_0x007a"));
        assertTrue("域标记必须在同一批：" + batch,
                batch.contains("ambient_color_0x007a#domain."));
        assertTrue("schema 必须在同一批：" + batch, batch.contains("ambient_ambient_schema"));
        assertTrue("version 必须在同一批：" + batch, batch.contains("ambient_ambient_version"));
    }

    @Test
    public void saveFailsLoudlyWhenStoreDropsTheCommit() {
        prefs.setFrozen(true);
        prefs.setSilentFailure(false);

        assertTrue(prefsImpl.reservation());
        assertFalse("落盘被拒必须明确失败", prefsImpl.save(
                AmbientFeature.COLOR, AmbientZoneId.of("zone1"),
                DomainIntValue.ofVerified(0xFF0000)));
    }

    // ---- clear 只删自有键 ----

    @Test
    public void clearOnlyDeletesOwnKeys() {
        prefs.edit().putInt("some_other_key", 123).commit();
        prefs.edit().putString("another_module_value", "value").commit();

        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(0xFF0000)));

        int commitsBeforeClear = prefs.getCommitCount();
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.clear());

        assertEquals("clear 必须一次 commit", commitsBeforeClear + 1, prefs.getCommitCount());
        assertNull(prefs.getString("ambient_ambient_registry", null));
        assertFalse(prefs.contains("ambient_color_0x0061"));
        assertEquals(123, prefs.getInt("some_other_key", 0));
        assertEquals("value", prefs.getString("another_module_value", null));
    }

    // ---- 分区键编码（UTF-16 code unit） ----

    @Test
    public void zoneKeyUsesUtf16CodeUnit() {
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(0xFF0000)));
        assertEquals(0xFF0000, prefs.getInt("ambient_color_0x0061", -1));

        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("中"),
                DomainIntValue.ofVerified(0x00FF00)));
        assertEquals(0x00FF00, prefs.getInt("ambient_color_0x4e2d", -1));
    }

    @Test
    public void zoneKeysDoNotCollideAcrossZones() {
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(0xFF0000));
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("b"),
                DomainIntValue.ofVerified(0x00FF00));

        assertEquals(DomainIntValue.ofVerified(0xFF0000),
                prefsImpl.read(AmbientFeature.COLOR, AmbientZoneId.of("a")));
        assertEquals(DomainIntValue.ofVerified(0x00FF00),
                prefsImpl.read(AmbientFeature.COLOR, AmbientZoneId.of("b")));
    }

    // ---- 域标记：缺标记一律 unknown ----

    @Test
    public void readWithoutDomainMarkReturnsUnknown() {
        // 直接写值但不写域标记（旧数据 / 被别的地方写脏）
        prefs.edit().putInt("ambient_color_0x0061", 0xFF0000).commit();
        assertEquals(DomainIntValue.unknown(),
                prefsImpl.read(AmbientFeature.COLOR, AmbientZoneId.of("a")));
    }

    @Test
    public void readWithForeignMarkVersionReturnsUnknown() {
        prefs.edit().putInt("ambient_color_0x0061", 0xFF0000).commit();
        prefs.edit().putString("ambient_color_0x0061#domain.", "9:verified").commit();
        assertEquals(DomainIntValue.unknown(),
                prefsImpl.read(AmbientFeature.COLOR, AmbientZoneId.of("a")));
    }

    // ---- version / schema ----

    @Test
    public void versionIncrementsOnSave() {
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(0xFF0000)));
        assertEquals(1L, prefsImpl.version());
    }

    @Test
    public void schemaUpdatesOnNewZone() {
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(0xFF0000));
        assertTrue(prefsImpl.schema().contains("color_0x0061"));
    }

    // ---- 快照 ----

    @Test
    public void snapshotReturnsPreferences() {
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.MASTER_POWER, null, Boolean.TRUE));

        AmbientStateSnapshot.UserPreferences snap = prefsImpl.snapshot();
        assertNotNull(snap);
        assertEquals(Boolean.TRUE, snap.masterOn);
    }

    @Test
    public void snapshotKeepsZonesSeparate() {
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(0xFF0000));
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.COLOR, AmbientZoneId.of("b"),
                DomainIntValue.ofVerified(0x00FF00));

        AmbientStateSnapshot.UserPreferences snap = prefsImpl.snapshot();
        assertEquals(DomainIntValue.ofVerified(0xFF0000), snap.colorOf(AmbientZoneId.of("a")));
        assertEquals(DomainIntValue.ofVerified(0x00FF00), snap.colorOf(AmbientZoneId.of("b")));
        assertEquals(DomainIntValue.unknown(), snap.colorOf(AmbientZoneId.of("c")));
    }

    @Test
    public void snapshotExposesBrightnessAndZonePowerPerZone() {
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.BRIGHTNESS, AmbientZoneId.of("a"),
                DomainIntValue.ofVerified(7));
        assertTrue(prefsImpl.reservation());
        prefsImpl.save(AmbientFeature.ZONE_POWER, AmbientZoneId.of("a"), Boolean.TRUE);

        AmbientStateSnapshot.UserPreferences snap = prefsImpl.snapshot();
        assertEquals(DomainIntValue.ofVerified(7), snap.brightnessOf(AmbientZoneId.of("a")));
        assertEquals(Boolean.TRUE, snap.zonePowerOf(AmbientZoneId.of("a")));
        // 未设置的区返回 unknown / null
        assertEquals(DomainIntValue.unknown(), snap.brightnessOf(AmbientZoneId.of("b")));
        assertNull(snap.zonePowerOf(AmbientZoneId.of("b")));
    }

    @Test
    public void snapshotNullWhenRegistryCorrupted() {
        prefs.edit().putString("ambient_ambient_registry", "wrong").commit();
        assertNull(prefsImpl.snapshot());
    }

    // ---- 分区无关功能 ----

    @Test
    public void masterPowerRejectsZoneArgument() {
        assertTrue(prefsImpl.reservation());
        assertFalse("MASTER_POWER 不接受分区参数",
                prefsImpl.save(AmbientFeature.MASTER_POWER, AmbientZoneId.of("a"),
                        Boolean.TRUE));
    }

    @Test
    public void musicSyncKeyHasNoZoneSuffix() {
        assertTrue(prefsImpl.reservation());
        assertTrue(prefsImpl.save(AmbientFeature.MUSIC_SYNC, null,
                DomainIntValue.ofVerified(1)));
        assertTrue(prefs.contains("ambient_musicSync"));
        assertEquals(DomainIntValue.ofVerified(1),
                prefsImpl.read(AmbientFeature.MUSIC_SYNC, null));
    }
}
