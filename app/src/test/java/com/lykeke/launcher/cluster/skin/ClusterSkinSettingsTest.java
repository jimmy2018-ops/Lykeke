package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link ClusterSkinSettings} 的开关语义：出厂关、读写落同一个键、写失败不假装成功、同值不重写。
 *
 * <p>为什么单测不碰 {@code Context}：本类真正要做的事只有「一条布尔落盘 + 出厂默认」，
 * 真实语境（{@code SettingsStores} → {@code StorageRepository} → {@code commit()}）由
 * {@code SettingsStoresTest} 一族覆盖。这里注入内存实现，就能逐条钉住「写失败返回 false」
 * 这种只靠真机断电才看得见的路径。
 */
public class ClusterSkinSettingsTest {

    @Test
    public void defaultIsOffWhenNothingWasEverWritten() {
        MemoryStore store = new MemoryStore();
        ClusterSkinSettings settings = new ClusterSkinSettings(store);
        assertFalse("皮肤出厂必须关着", settings.isEnabled());
        assertFalse(ClusterSkinSettings.DEFAULT_ENABLED);
        assertTrue(store.values.isEmpty());
    }

    @Test
    public void toggleRoundTripsThroughTheSameKey() {
        MemoryStore store = new MemoryStore();
        ClusterSkinSettings settings = new ClusterSkinSettings(store);

        assertTrue(settings.setEnabled(true));
        assertTrue(settings.isEnabled());
        assertEquals(Boolean.TRUE, store.values.get(ClusterSkinSettings.KEY_ENABLED));

        // 新实例读同一份存储：证明状态真在落盘层，不在对象里
        assertTrue(new ClusterSkinSettings(store).isEnabled());

        assertTrue(settings.setEnabled(false));
        assertFalse(settings.isEnabled());
        assertEquals(Boolean.FALSE, store.values.get(ClusterSkinSettings.KEY_ENABLED));
    }

    @Test
    public void nullStorageReadsDefaultAndRefusesToWrite() {
        ClusterSkinSettings settings = new ClusterSkinSettings(null);
        assertFalse(settings.isEnabled());
        assertFalse("没有落盘出口时不许假装写成功", settings.setEnabled(true));
        assertFalse(settings.isEnabled());
    }

    @Test
    public void failedWriteIsReportedAndDoesNotChangeThePersistedValue() {
        MemoryStore store = new MemoryStore();
        ClusterSkinSettings settings = new ClusterSkinSettings(store);
        assertTrue(settings.setEnabled(true));

        store.failWrites = true;
        assertFalse("落盘失败必须让调用方知道", settings.setEnabled(false));
        assertTrue("写失败时落盘值不许变", settings.isEnabled());
    }

    @Test
    public void writingTheSameValueDoesNotTouchTheStoreAgain() {
        MemoryStore store = new MemoryStore();
        ClusterSkinSettings settings = new ClusterSkinSettings(store);
        assertTrue(settings.setEnabled(true));
        int writes = store.writes;

        assertTrue(settings.setEnabled(true));
        assertEquals("同值不重写：老车机闪存写入寿命有限", writes, store.writes);
    }

    @Test
    public void keyIsNamespacedAwayFromExistingSettings() {
        assertEquals("cluster_skin_enabled", ClusterSkinSettings.KEY_ENABLED);
        assertFalse(ClusterSkinSettings.KEY_ENABLED.contains("status_hide"));
        assertFalse(ClusterSkinSettings.KEY_ENABLED.contains("dock_hide"));
    }

    /** 内存存储：只实现本类用到的布尔读写，带「写失败」与「写次数」两个探针。 */
    private static final class MemoryStore implements ISettingsStore {

        final Map<String, Object> values = new HashMap<String, Object>();
        boolean failWrites;
        int writes;

        @Override
        public boolean putString(String key, String value) {
            return put(key, value);
        }

        @Override
        public String getString(String key, String defaultValue) {
            Object val = values.get(key);
            return val instanceof String ? (String) val : defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            return put(key, value);
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Object val = values.get(key);
            return val instanceof Integer ? (Integer) val : defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            return put(key, value);
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            Object val = values.get(key);
            return val instanceof Boolean ? (Boolean) val : defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            return put(key, value);
        }

        @Override
        public long getLong(String key, long defaultValue) {
            Object val = values.get(key);
            return val instanceof Long ? (Long) val : defaultValue;
        }

        @Override
        public boolean remove(String key) {
            values.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            values.clear();
            return true;
        }

        private boolean put(String key, Object value) {
            if (failWrites) {
                return false;
            }
            writes++;
            values.put(key, value);
            return true;
        }
    }
}
