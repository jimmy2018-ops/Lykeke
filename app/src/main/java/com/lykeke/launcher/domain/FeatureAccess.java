package com.lykeke.launcher.domain;

/**
 * 入口能不能开、开不了说什么（domain 层）。
 *
 * <p>所有页面入口必须先过这里：把业务功能点翻译成所需系统能力，再交
 * {@link ICapabilityGate} 判定。UI 层禁止自己 import android.os.Build，也禁止
 * 把「不可用」写成静默失灵——要么能用，要么给出 {@link #reasonOf} 的文案。
 *
 * <p>分层红线：本类只做纯映射与转发，不读任何系统服务、不落盘。
 */
public final class FeatureAccess {

    /** 入口置灰时的透明度（统一值，避免各页面各写一个）。 */
    public static final float DISABLED_ALPHA = 0.4f;

    private FeatureAccess() {
    }

    /**
     * 当前车机能否打开该业务功能点。
     *
     * @param businessFeature {@link FeatureFlags} 里的业务功能点常量
     * @param gate            能力门；传 null 视为一律不可用，防止漏注入时误开功能
     * @return true 表示可以进入该页面
     */
    public static boolean canOpen(int businessFeature, ICapabilityGate gate) {
        if (gate == null) {
            return false;
        }
        return gate.can(FeatureFlags.capabilityOf(businessFeature));
    }

    /**
     * 能力缺失时给用户的说明文案。
     *
     * @param businessFeature 业务功能点常量
     * @param gate            能力门；传 null 返回统一低版本提示
     * @return 已本地化的文案，不返回 null
     */
    public static String reasonOf(int businessFeature, ICapabilityGate gate) {
        if (gate == null) {
            return "";
        }
        String reason = gate.reasonOf(FeatureFlags.capabilityOf(businessFeature));
        return reason != null ? reason : gate.unsupportedToast();
    }
}
