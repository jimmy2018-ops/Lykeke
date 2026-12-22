package com.lykeke.launcher.music;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * {@link KeyValueStore} 的老车机落盘实现：把读写转给 {@link StorageRepository}。
 *
 * <p><b>本包唯一的「介质实现」</b>：{@code music} 包其余业务类一律不碰
 * {@code android.content} / {@code SharedPreferences}，全靠这个类把数据落进偏好文件。
 * 换存储介质（例如将来改成文件或数据库）只改这一个类，收藏 / 歌单 / 队列的业务规则一行不动。
 *
 * <p><b>为什么走 {@link StorageRepository} 而不是自己拿 {@code SharedPreferences}：</b>
 * 那边每次写都是 {@code editor.commit()} 同步落盘——车机熄火即断电，{@code apply()}
 * 的异步写会丢配置。这条「即时落盘」纪律全工程只有一处实现，这里不再复制一份。
 *
 * <p><b>线程</b>：本类是薄壳，不持状态；{@link StorageRepository} 的读写方法自带
 * {@code synchronized}，多个页面同时读也不会读到半更新。
 */
public final class SharedPrefsKeyValueStore implements KeyValueStore {

    private final StorageRepository repository;

    /**
     * @param repository 落盘源，通常是 {@code StorageRepository.getInstance(context)}；不可为 {@code null}
     */
    public SharedPrefsKeyValueStore(StorageRepository repository) {
        if (repository == null) {
            throw new IllegalArgumentException("repository 不能为 null");
        }
        this.repository = repository;
    }

    @Override
    public String get(String key, String defValue) {
        return repository.getString(key, defValue);
    }

    /**
     * 同步写盘。
     *
     * <p>{@code null} 值统一写成空串：{@code SharedPreferences} 收 {@code null} 会删键，
     * 而本工程的调用方（收藏 / 歌单）从不写 {@code null}，把 {@code null} 悄悄变成「删键」
     * 会让「读不到」与「写过空」两种状态混在一起，排查时看不出区别。
     */
    @Override
    public boolean put(String key, String value) {
        if (key == null) {
            return false;
        }
        return repository.putString(key, value == null ? "" : value);
    }
}
