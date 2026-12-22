package com.lykeke.launcher.domain;

/**
 * 设置存储提供者契约（延迟获取，不在主线程阻塞读盘）。
 *
 * <p>§2.24.8.1：composition 后台构造时调用 {@link #get()}，
 * 而非在 Factory.createForApplication 主线程同步调用。
 * 本接口替代 API24 的 {@code java.util.function.Supplier<ISettingsStore>}，
 * 确保 API19 兼容。
 */
public interface ISettingsStoreProvider {
    /**
     * 获取设置存储实例（可能首次调用时读盘，后续复用）。
     *
     * @return 非 null 的 {@link ISettingsStore} 实例
     */
    ISettingsStore get();
}
