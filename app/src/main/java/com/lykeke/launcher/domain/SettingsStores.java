package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * 设置存取工厂（domain 层）：UI 侧拿到 {@link ISettingsStore} 的唯一出口。
 *
 * <p>把 {@code StorageRepository.getInstance(context)} 这一句收在这里，
 * UI 层就不再 {@code import com.lykeke.launcher.storage.*}。
 * 实现仍由数据层提供（{@link StorageRepository}，内部 {@code commit()} 同步写闪存），
 * 本类只做「接口 → 实现」的绑定，是这一层存在的唯一理由。
 *
 * <p><b>单例语义不变</b>：每次返回的是同一个底层实例（{@link StorageRepository} 自己是进程单例），
 * 因此读写落在同一份 {@code SharedPreferences} 上，不会出现「两个存储源互相看不见」的问题。
 */
public final class SettingsStores {

    private static volatile ISettingsStore instance;

    /** 别名表的进程单例：抽屉（写）与 {@code LauncherManager}（读）必须是同一个实例。 */
    private static volatile AppAliasStore aliasStore;

    /** 最近任务历史的进程单例：{@code launchApp}（写）与最近任务页（读）必须是同一个实例。 */
    private static volatile RecentAppHistory recentStore;

    private SettingsStores() {
    }

    /**
     * 进程级设置存取口。
     *
     * @param context 任意 Context；内部取应用上下文
     * @return 设置存取实现，永不为 null
     */
    public static ISettingsStore get(Context context) {
        if (instance == null) {
            synchronized (SettingsStores.class) {
                if (instance == null) {
                    instance = adapt(StorageRepository.getInstance(context));
                }
            }
        }
        return instance;
    }

    /**
     * 单测入口：把一个现成的实现包成接口（内存 SharedPreferences 走这条路）。
     *
     * @param repository 数据层实现；允许为 null，此时所有读返回默认值、写静默失败
     */
    public static ISettingsStore adapt(StorageRepository repository) {
        return new StorageSettingsAdapter(repository);
    }

    /**
     *
     * <p><b>为什么必须是单例</b>：改名页写、{@code LauncherManager} 读，两个地方若各拿一个
     * {@link AppAliasStore}，写完不重建就读到旧表——抽屉里点了保存却还是旧名字。
     *
     * @param context 任意 Context；内部取应用上下文
     * @return 别名表，永不为 null（没有存储源时退化成纯内存表）
     */
    public static AppAliasStore aliases(Context context) {
        if (aliasStore == null) {
            synchronized (SettingsStores.class) {
                if (aliasStore == null) {
                    aliasStore = new AppAliasStore(
                            context == null ? null : StorageRepository.getInstance(context));
                }
            }
        }
        return aliasStore;
    }

    /**
     * 单测入口：用现成的存储源造一张独立的别名表（不碰进程单例）。
     *
     * @param repository 存储源；允许为 null（纯内存模式）
     */
    public static AppAliasStore aliasesOf(StorageRepository repository) {
        return new AppAliasStore(repository);
    }

    /**
     *
     * <p><b>为什么必须是单例</b>：{@code LauncherManager.launchApp} 是记录点，最近任务页是读点，
     * 两处若各拿一个 {@link RecentAppHistory}，从抽屉打开一个应用之后进最近任务页会看不到它——
     * 写的那份和读的那份不是同一个表。
     *
     * @param context 任意 Context；内部取应用上下文
     * @return 历史表，永不为 null（没有存储源时退化成纯内存表）
     */
    public static RecentAppHistory recentHistory(Context context) {
        if (recentStore == null) {
            synchronized (SettingsStores.class) {
                if (recentStore == null) {
                    recentStore = new RecentAppHistory(
                            context == null ? null : StorageRepository.getInstance(context));
                }
            }
        }
        return recentStore;
    }

    /**
     * 单测入口：用现成的存储源造一份独立的历史表（不碰进程单例）。
     *
     * @param repository 存储源；允许为 null（纯内存模式）
     * @param clock      时间源；允许为 null（用系统时钟）
     */
    public static RecentAppHistory recentHistoryOf(StorageRepository repository,
                                                   RecentAppHistory.Clock clock) {
        return new RecentAppHistory(repository, clock);
    }
}
