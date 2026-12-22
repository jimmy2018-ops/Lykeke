package com.lykeke.launcher.composition.ambient;

import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;

/**
 * 生产准入门：检查 FeatureAccess.canOpen(FEATURE_AMBIENT_LIGHT, EffectiveGate.get())。
 *
 * <p>ARCHITECTURE.md §2.24.8：FEATURE_AMBIENT_LIGHT = 1048，本轮尚未向 FeatureFlags 注册，
 * 因此本轮准入默认 false（DENIED）；UI 集成人员注册功能号后此门自动放行。
 * <br>本类纯 Java，无 Context / View / Activity 引用。
 */
public final class AmbientAccessGateImpl implements IAmbientAccessGate {

    /**
     * 氛围灯页面功能号（§2.24.8）。
     * 本轮未向 FeatureFlags 注册——由 UI 集成人员在 FeatureFlags 加入后此常量立即生效。
     */
    static final int FEATURE_AMBIENT_LIGHT = 1048;

    @Override
    public boolean canOpen() {
        return FeatureAccess.canOpen(FEATURE_AMBIENT_LIGHT, EffectiveGate.get());
    }
}
