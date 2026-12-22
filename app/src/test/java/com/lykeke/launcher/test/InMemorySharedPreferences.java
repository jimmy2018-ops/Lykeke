package com.lykeke.launcher.test;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JVM 单元测试使用的轻量内存 SharedPreferences 模拟实现。
 *
 * <p>除读写语义外，它还承担两件观测职责：{@link #getCommitCount()}（落盘次数）与
 * {@link #commitBatches()}（每一次落盘写了哪些键）。后者是「一组键必须原子写完」这类
 * 断言的唯一凭据——不许靠读源码行号来假装验证。
 */
public class InMemorySharedPreferences implements SharedPreferences {

    private final Map<String, Object> values = new HashMap<String, Object>();
    private final List<Set<String>> commitBatches = new ArrayList<Set<String>>();
    private int commitCount = 0;
    private boolean frozen = false;
    private boolean silentFailure = true;

    public int getCommitCount() {
        return commitCount;
    }

    /**
     * 每一次 {@code commit()} 各写了哪些键（按发生顺序，只含**写**的键，删除也记）。
     *
     * <p>断电模式（{@link #setFrozen(boolean)}）下也照记：那一批的键集合是调用方**以为**
     * 自己写进去的东西，正是断言「这几个键是不是同一次落盘」要看的。
     *
     * @return 批次清单的副本，调用方改动它不影响内部记录
     */
    public List<Set<String>> commitBatches() {
        List<Set<String>> out = new ArrayList<Set<String>>();
        for (Set<String> batch : commitBatches) {
            out.add(new HashSet<String>(batch));
        }
        return out;
    }

    /**
     * 模拟断电：置为 true 后所有 {@code commit()} 都不再落盘（返回 true 但不写入）。
     *
     * <p>用来验「写系统之后、记账之前掉电」这条窗口——真实设备上
     * {@code StorageRepository.putString()} 的 {@code commit()} 返回 false 是被丢弃的，
     * 落盘失败是静默的。
     */
    public void setFrozen(boolean value) {
        this.frozen = value;
    }

    /**
     * 冻结时 {@code commit()} 是否「报成功但没落盘」。
     *
     * <p>{@code true}（默认）模拟断电：调用方无从得知写失败了。
     * {@code false} 模拟真实的 {@code commit()} 返回 false —— 调用方**能**发现。
     * 两者要分开验：前者只能靠「写系统之前先落盘」防，后者可以当场放弃写入。
     */
    public void setSilentFailure(boolean value) {
        this.silentFailure = value;
    }

    @Override
    public Map<String, ?> getAll() {
        return new HashMap<String, Object>(values);
    }

    @Override
    public String getString(String key, String defValue) {
        Object val = values.get(key);
        return val instanceof String ? (String) val : defValue;
    }

    @Override
    public Set<String> getStringSet(String key, Set<String> defValues) {
        return defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        Object val = values.get(key);
        return val instanceof Integer ? (Integer) val : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        Object val = values.get(key);
        return val instanceof Long ? (Long) val : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        Object val = values.get(key);
        return val instanceof Float ? (Float) val : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        Object val = values.get(key);
        return val instanceof Boolean ? (Boolean) val : defValue;
    }

    @Override
    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @Override
    public Editor edit() {
        return new InMemoryEditor();
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    private class InMemoryEditor implements Editor {
        private final Map<String, Object> temp = new HashMap<String, Object>();
        private final java.util.Set<String> removed = new java.util.HashSet<String>();
        private boolean clear = false;

        @Override
        public Editor putString(String key, String value) {
            removed.remove(key);
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putStringSet(String key, Set<String> values) {
            return this;
        }

        @Override
        public Editor putInt(String key, int value) {
            removed.remove(key);
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putLong(String key, long value) {
            removed.remove(key);
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putFloat(String key, float value) {
            removed.remove(key);
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putBoolean(String key, boolean value) {
            removed.remove(key);
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor remove(String key) {
            removed.add(key);
            temp.remove(key);
            return this;
        }

        @Override
        public Editor clear() {
            clear = true;
            return this;
        }

        @Override
        public boolean commit() {
            commitCount++;
            Set<String> batch = new HashSet<String>(temp.keySet());
            batch.addAll(removed);
            commitBatches.add(batch);
            if (frozen) {
                // 断电：盘上什么都没变。silentFailure 决定它是否如实报告失败。
                // 如实报告失败 = commit() 返回 false；静默失败 = 谎报成功。
                return silentFailure;
            }
            if (clear) {
                values.clear();
            }
            for (String k : removed) {
                values.remove(k);
            }
            values.putAll(temp);
            return true;
        }

        @Override
        public void apply() {
            commit();
        }
    }
}
