package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;

import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p>覆盖：出厂档、越界回落、写完回读、写盘失败不谎报、脏值读回不崩。
 * 用内存 {@link ISettingsStore} 顶替真实闪存；失败路径用「永远写不进去」的假实现。
 */
public class DesignerPaletteStoreTest {

    /** 内存存储：够用就好，只实现本类用到的 int 读写。 */
    private static final class MemoryStore implements ISettingsStore {

        private final Map<String, Integer> ints = new HashMap<String, Integer>();

        /** true 表示写盘永远失败（模拟闪存只读 / 空间不足）。 */
        private boolean failWrites;

        @Override
        public boolean putString(String key, String value) {
            return !failWrites;
        }

        @Override
        public String getString(String key, String defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            if (failWrites) {
                return false;
            }
            ints.put(key, value);
            return true;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Integer value = ints.get(key);
            return value == null ? defaultValue : value;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            return !failWrites;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            return !failWrites;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean remove(String key) {
            ints.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            ints.clear();
            return true;
        }
    }

    private MemoryStore storage;

    @Before
    public void setUp() {
        storage = new MemoryStore();
    }

    // ---------------- 1. 读 ----------------

    @Test
    public void loadReturnsFactoryDefaultWhenNothingStored() {
        assertEquals(DesignerPalette.DEFAULT_INDEX, new DesignerPaletteStore(storage).load());
    }

    @Test
    public void loadFallsBackOnDirtyValue() {
        storage.putInt(DesignerPaletteStore.KEY_PALETTE_INDEX, 99);
        assertEquals("脏值必须回落出厂档", DesignerPalette.DEFAULT_INDEX,
                new DesignerPaletteStore(storage).load());
        storage.putInt(DesignerPaletteStore.KEY_PALETTE_INDEX, -7);
        assertEquals(DesignerPalette.DEFAULT_INDEX, new DesignerPaletteStore(storage).load());
    }

    @Test
    public void loadWithoutStorageDoesNotThrow() {
        DesignerPaletteStore memoryOnly = new DesignerPaletteStore(null);
        assertEquals(DesignerPalette.DEFAULT_INDEX, memoryOnly.load());
    }

    // ---------------- 2. 写 ----------------

    @Test
    public void saveThenLoadRoundTrips() {
        DesignerPaletteStore store = new DesignerPaletteStore(storage);
        assertTrue(store.save(2));
        assertEquals(2, new DesignerPaletteStore(storage).load());
    }

    @Test
    public void saveClampsOutOfRangeIndex() {
        DesignerPaletteStore store = new DesignerPaletteStore(storage);
        // 越界不写脏值进闪存：按出厂档存
        assertTrue(store.save(999));
        assertEquals(DesignerPalette.DEFAULT_INDEX, store.load());
    }

    @Test
    public void saveAndVerifyIsTrueOnlyWhenReadBackMatches() {
        DesignerPaletteStore store = new DesignerPaletteStore(storage);
        assertTrue(store.saveAndVerify(3));
        assertEquals(3, store.load());

        // 写盘失败：saveAndVerify 必须返回 false，不能谎报
        storage.failWrites = true;
        assertFalse("闪存写不进时必须返回 false", store.saveAndVerify(1));
        assertEquals("写失败之后读到的仍是原来那一档", 3, store.load());
    }

    @Test
    public void memoryOnlyStoreBehavesTheSame() {
        DesignerPaletteStore memoryOnly = new DesignerPaletteStore(null);
        assertTrue(memoryOnly.saveAndVerify(1));
        assertEquals(1, memoryOnly.load());
        assertTrue(memoryOnly.saveAndVerify(999));
        assertEquals(DesignerPalette.DEFAULT_INDEX, memoryOnly.load());
    }
}
