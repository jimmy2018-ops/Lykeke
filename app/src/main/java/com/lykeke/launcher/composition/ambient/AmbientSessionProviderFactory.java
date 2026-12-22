package com.lykeke.launcher.composition.ambient;

import android.content.Context;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.ISettingsStoreProvider;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.ambient.IAmbientSessionProvider;

/**
 * 氛围灯页面会话提供者的生产工厂（composition 层）。
 *
 * <p>本类是 composition/ambient 包中<b>唯一</b>持有 {@link android.content.Context} 引用的地方。
 * 其他所有类（{@link AmbientSessionProviderImpl}、{@link AmbientPageSessionImpl}、
 * {@link AmbientAccessGateImpl}）均不持 Context / Activity / View。
 *
 * <h2>UI 集成人员接线说明</h2>
 * <pre>
 *   // 在 Application.onCreate 中（或 Hilt/Dagger 的 @Singleton 模块中）：
 *   IAmbientSessionProvider provider =
 *       AmbientSessionProviderFactory.createForApplication(getApplicationContext());
 *
 *   // 将 provider 注入给氛围灯页面的 ViewModel（或其直接持有者）：
 *   //   构造器注入：MyAmbientViewModel(IAmbientSessionProvider provider)
 *   // 禁止将 Activity / Fragment 实例传入 provider。
 *
 *   // 在 ViewModel.onCleared() 或等效生命周期回调中关闭当前会话：
 *   session.close();
 *   // （不需要关闭 provider 本身；provider 是进程级单例。）
 * </pre>
 *
 * <h2>准入说明（本轮）</h2>
 * <p>FEATURE_AMBIENT_LIGHT = 1048 本轮尚未向 FeatureFlags 注册，
 * 因此 {@code open()} 会立即回调 {@code DENIED}。
 * UI 集成人员向 FeatureFlags 注册 1048 后此工厂无需改动，行为自动变为 READY。
 *
 * <h2>§2.24.8.1 延迟读盘</h2>
 * <p>{@link #createForApplication} 不调用 {@link SettingsStores#get}，
 * 避免主线程读盘阻塞；实际读盘推迟到后台 construct 时。
 */
public final class AmbientSessionProviderFactory {

    private AmbientSessionProviderFactory() {
    }

    /**
     * 生产入口：由 applicationContext 构造完整的生产 provider。
     *
     * <p>使用 {@link PendingAmbientLightAdapter}（本轮唯一适配器，所有 write* 返回 NOT_IMPLEMENTED），
     * 以及 {@link AmbientAccessGateImpl}（通过 FeatureAccess + EffectiveGate 判断准入）。
     *
     * <p>§2.24.8.1：本方法不调用 {@link SettingsStores#get}，避免主线程读盘；
     * 实际读盘推迟到后台 construct 时，通过 {@link ISettingsStoreProvider} 延迟获取。
     *
     * @param applicationContext 应用级 Context（严禁传 Activity 或 Fragment Context）
     * @return 可供注入的 {@link IAmbientSessionProvider}，永不为 null
     */
    public static IAmbientSessionProvider createForApplication(final Context applicationContext) {
        if (applicationContext == null) throw new NullPointerException("applicationContext");
        return AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                new ISettingsStoreProvider() {
                    private volatile ISettingsStore cached;

                    @Override
                    public ISettingsStore get() {
                        if (cached == null) {
                            synchronized (this) {
                                if (cached == null) {
                                    cached = SettingsStores.get(applicationContext);
                                }
                            }
                        }
                        return cached;
                    }
                },
                new AmbientAccessGateImpl());
    }
}
