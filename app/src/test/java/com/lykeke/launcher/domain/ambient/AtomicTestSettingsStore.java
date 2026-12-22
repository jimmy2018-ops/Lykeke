package com.lykeke.launcher.domain.ambient;

import com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl;
import com.lykeke.launcher.domain.ISettingsStore;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 显式承诺原子契约的测试替身（§2.24.5A「测试替身显式实现全有全无语义」）。
 *
 * <p>它实现 {@link AmbientLightPrefsImpl.AtomicPutAllStore} 标记接口来声明
 * {@code putAll(m)} 具备单次同步原子提交语义：整批要么全部写入，要么（批次含
 * {@code null} 键时）整批不写并返回 false——不会出现半截账。
 *
 * <p>只用于 JVM 单测；生产装配点不出现该类。
 */
public final class AtomicTestSettingsStore
        implements AmbientLightPrefsImpl.AtomicPutAllStore {

    private final Map<String, Object> values = new LinkedHashMap<String, Object>();

    /** 收到的每一次 putAll 批次（按发生顺序）。 */
    private final java.util.List<Map<String, Object>> batches =
            new java.util.ArrayList<Map<String, Object>>();

    @Override
    public boolean putAll(Map<String, Object> batch) {
        if (batch == null || batch.isEmpty()) {
            return false;
        }
        batches.add(new LinkedHashMap<String, Object>(batch));
        for (Map.Entry<String, Object> entry : batch.entrySet()) {
            if (entry.getKey() == null) {
                return false; // 全有全无：整批不写
            }
        }
        for (Map.Entry<String, Object> entry : batch.entrySet()) {
            if (entry.getValue() == null) {
                values.remove(entry.getKey());
            } else {
                values.put(entry.getKey(), entry.getValue());
            }
        }
        return true;
    }

    @Override
    public String getString(String key, String defaultValue) {
        Object v = values.get(key);
        return v instanceof String ? (String) v : defaultValue;
    }

    @Override
    public boolean putString(String key, String value) {
        values.put(key, value);
        return true;
    }

    @Override
    public boolean putInt(String key, int value) {
        values.put(key, Integer.valueOf(value));
        return true;
    }

    @Override
    public int getInt(String key, int defaultValue) {
        Object v = values.get(key);
        return v instanceof Integer ? (Integer) v : defaultValue;
    }

    @Override
    public boolean putBoolean(String key, boolean value) {
        values.put(key, Boolean.valueOf(value));
        return true;
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        Object v = values.get(key);
        return v instanceof Boolean ? (Boolean) v : defaultValue;
    }

    @Override
    public boolean putLong(String key, long value) {
        values.put(key, Long.valueOf(value));
        return true;
    }

    @Override
    public long getLong(String key, long defaultValue) {
        Object v = values.get(key);
        return v instanceof Long ? (Long) v : defaultValue;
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

    /** 批次总数（观测原子提交次数）。 */
    public int batchCount() {
        return batches.size();
    }

    /** 是否收到过批次。 */
    public boolean sawBatch(int index) {
        return index >= 0 && index < batches.size();
    }

    /** 当前落盘的键集合（只读副本）。 */
    public java.util.Set<String> keys() {
        return new java.util.LinkedHashSet<String>(values.keySet());
    }
}
