package com.lykeke.launcher.domain;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.Map;

/**
 * {@link ISettingsStore} 的数据层适配器：把 {@link StorageRepository} 包成接口。
 *
 * <p>为什么单独一个类而不是匿名内部类：十个方法摊在一个方法体里会直接把
 * 单函数 50 行门槛撑破（匿名实现也算函数体）。拆出来后每个方法都只有一行，
 * 且这个类是全工程唯一 {@code import com.lykeke.launcher.storage} 的 domain 类。
 *
 * <p>实现可空：传 null 时所有读返回默认值、写静默失败，
 * 让「没有存储源」的老车机路径不至于 NPE。
 */
public final class StorageSettingsAdapter implements ISettingsStore {

    private final StorageRepository repository;

    public StorageSettingsAdapter(StorageRepository repository) {
        this.repository = repository;
    }

    @Override
    public boolean putString(String key, String value) {
        return repository != null && repository.putString(key, value);
    }

    @Override
    public boolean putAll(Map<String, Object> values) {
        return repository != null && repository.putAll(values);
    }

    @Override
    public String getString(String key, String defaultValue) {
        return repository == null ? defaultValue : repository.getString(key, defaultValue);
    }

    @Override
    public boolean putInt(String key, int value) {
        return repository != null && repository.putInt(key, value);
    }

    @Override
    public int getInt(String key, int defaultValue) {
        return repository == null ? defaultValue : repository.getInt(key, defaultValue);
    }

    @Override
    public boolean putBoolean(String key, boolean value) {
        return repository != null && repository.putBoolean(key, value);
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        return repository == null ? defaultValue : repository.getBoolean(key, defaultValue);
    }

    @Override
    public boolean putLong(String key, long value) {
        return repository != null && repository.putLong(key, value);
    }

    @Override
    public long getLong(String key, long defaultValue) {
        return repository == null ? defaultValue : repository.getLong(key, defaultValue);
    }

    @Override
    public boolean remove(String key) {
        return repository != null && repository.remove(key);
    }

    @Override
    public boolean clear() {
        return repository != null && repository.clear();
    }
}
