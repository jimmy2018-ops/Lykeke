package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.music.source.SourceLibrary;
import com.lykeke.launcher.music.source.SourceStores;
import com.lykeke.launcher.storage.StorageRepository;

/**
 * 音乐收藏 / 歌单 / 最近播放的工厂（业务层给 UI 的唯一出口）。
 *
 * <p><b>为什么需要这一层</b>：{@code domain/ISettingsStore} 的注释写明「UI 只认接口 + domain 工厂」，
 * UI 层不许 {@code import com.lykeke.launcher.storage.StorageRepository}——那是数据层的落盘源。
 * 但收藏页 / 歌单页 / 队列页确实需要各自的 {@link FavoriteStore} / {@link PlaylistStore} / {@link RecentStore}，
 * 于是把「{@code StorageRepository.getInstance(context)} → {@link SharedPrefsKeyValueStore} → Store」
 * 这三步收在这里，与 {@code domain/SettingsStores} 同一形状。UI 只 import 本类，不碰 storage 包。
 *
 * <p><b>为什么必须是进程单例</b>：三个 Store 内部都有「存储串变了才重解析」的缓存。
 * 两个实例指向同一份偏好时虽然会各自重读而保持一致，但 {@link PlaylistStore} 每次
 * {@code playlists()} 都要现读一遍收藏，而最近播放的<b>写入方</b>（队列）与<b>读出方</b>（曲库的
 * 「最近」页签）若各持一个实例，刚播的那首就要等下次冷启动才看得见。全进程各一个实例，
 * 写一次所有人立刻看见。
 *
 * <p><b>context 为 null 时返回 null</b>：没有 Context 就拿不到落盘源，造一个纯内存 Store
 * 会让用户点完收藏、下次进页面就没了——那比「显示错误态」更坏。调用方判空后显示错误态。
 *
 * <p><b>线程</b>：三个出口都是 {@code volatile} + 双检锁，UI 与扫盘回调同时首次调用也只有一个实例。
 */
public final class MusicStores {

    private static volatile FavoriteStore favorites;
    private static volatile PlaylistStore playlists;
    private static volatile RecentStore recentStore;

    private MusicStores() {
    }

    /**
     * 最近播放的真相，进程单例。
     *
     * <p><b>为什么也要单例</b>：与收藏 / 歌单同一口径——两个实例指向同一份偏好时，
     * 各自的「内容没变就不重解析」缓存会各看各的，写盘时刻对不上；
     * 全进程一个实例，写一次所有人立刻看见。
     *
     * <p><b>谁在用</b>：起播记录走 {@link QueueHolder}（控制器构造时注入），
     * 展示走曲库页的「最近」页签，两边拿到的是<b>同一个</b>实例——
     * 否则刚播的那首要等下次冷启动才出现在最近列表里。
     *
     * @param context 任意 Context；内部经 {@link StorageRepository} 取应用上下文
     * @return 最近播放；{@code context} 为 {@code null} 时返回 {@code null}（调用方显示错误态）
     */
    public static RecentStore recent(Context context) {
        if (context == null) {
            return null;
        }
        if (recentStore == null) {
            synchronized (MusicStores.class) {
                if (recentStore == null) {
                    recentStore = new RecentStore(media(context));
                }
            }
        }
        return recentStore;
    }

    /**
     *
     * <p>留着只为不改动界面层的那两处调用；两者取到的是<b>同一个对象</b>，
     * 不存在两份缓存。界面下次动到时一并收成 {@link #recent}，这里再做删除。
     *
     * @param context 任意 Context
     * @return 与 {@link #recent(Context)} 完全相同
     */
    public static RecentStore recents(Context context) {
        return recent(context);
    }

    /**
     * 收藏（含「喜欢」歌单的曲目来源），进程单例。
     *
     * @param context 任意 Context；内部经 {@link StorageRepository} 取应用上下文
     * @return 收藏；{@code context} 为 {@code null} 时返回 {@code null}（调用方显示错误态）
     */
    public static FavoriteStore favorites(Context context) {
        if (context == null) {
            return null;
        }
        if (favorites == null) {
            synchronized (MusicStores.class) {
                if (favorites == null) {
                    favorites = new FavoriteStore(media(context));
                }
            }
        }
        return favorites;
    }

    /**
     * 歌单集合（含内置「喜欢」），进程单例。
     *
     * @param context 任意 Context；内部经 {@link StorageRepository} 取应用上下文
     * @return 歌单集合；{@code context} 为 {@code null} 时返回 {@code null}（调用方显示错误态）
     */
    public static PlaylistStore playlists(Context context) {
        if (context == null) {
            return null;
        }
        if (playlists == null) {
            synchronized (MusicStores.class) {
                if (playlists == null) {
                    // 内置「喜欢」的曲目由收藏提供，走同一个单例，绝不另建第二个
                    playlists = new PlaylistStore(media(context), favorites(context));
                }
            }
        }
        return playlists;
    }

    /**
     *
     * <p><b>为什么放在这里而不是让页面自己调 {@code SourceStores}</b>：
     * 与收藏 / 歌单 / 最近同一口径——「添加来源页写完 → 曲库页要立刻看到」
     * 这条路径若各持一个实例，用户加完 NAS 回到曲库页还得等下次冷启动。
     *
     * <p>{@code SourceStores.of} 本身已经是进程单例，这里只是把
     * 「UI 层不许 import {@code music.source} 的实现细节」这条纪律守住：
     * UI 只认 {@code MusicStores} 这一处出口。
     *
     * @param context 任意 Context；内部经 {@code StorageRepository} 取应用上下文
     * @return 远端来源门面；{@code context} 为 {@code null} 时返回 {@code null}（调用方显示错误态）
     */
    public static SourceLibrary sources(Context context) {
        if (context == null) {
            return null;
        }
        // 这里再存一个引用只会多一处「两份可能不一致」的真相。
        return SourceStores.of(media(context));
    }

    /**
     * 单测入口：用现成的介质造一套<b>独立</b>的 Store（不碰进程单例，也不碰 Android）。
     *
     * <p>生产路径用不到它；它存在的理由是「单例的接线」本身要能在 JVM 上验一遍
     * （见 {@code MusicStoresTest}），而 {@code StorageRepository} 在单测里拿不到。
     *
     * @param store 落盘介质
     * @return 一对 Store，收藏与歌单共用同一介质（歌单的「喜欢」也来自这一份收藏）
     */
    static Bundle of(KeyValueStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        FavoriteStore favoriteStore = new FavoriteStore(store);
        return new Bundle(favoriteStore, new PlaylistStore(store, favoriteStore));
    }

    /** 共享同一介质的收藏 + 歌单（单测用）。 */
    static final class Bundle {
        final FavoriteStore favorites;
        final PlaylistStore playlists;

        Bundle(FavoriteStore favorites, PlaylistStore playlists) {
            this.favorites = favorites;
            this.playlists = playlists;
        }
    }

    /** 落盘介质：与播放器 / 设置同一份偏好文件，熄火断电由 {@link StorageRepository} 的 commit 兜住。 */
    private static KeyValueStore media(Context context) {
        return new SharedPrefsKeyValueStore(StorageRepository.getInstance(context));
    }
}
