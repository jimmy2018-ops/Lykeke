package com.lykeke.launcher.domain;

/**
 * 车型档（domain 层，纯数据）：把用户能选的车机型号与 {@link PlatformType} 对齐。
 *
 * <p><b>补的是差距表 #164「车型设置 → 无对应类」</b>。工程本来就有一套四车机分档
 * （CS11 / E03 / 820A / E01，见 {@link PlatformType} 与 {@link CapabilityGate}），
 * 但用户<b>没有任何入口</b>能告诉应用「我现在装在哪种车机上」——判定全靠
 * {@code IPlatformProbe} 猜。本枚举就是把那套既有分档变成一份用户可选项。
 *
 * <p><b>本枚举不参与能力判定，只提供选择项</b>：能力判定仍只能按 API 版本 +
 * 接口探测（{@code docs/平台分档架构改造.md} §5.2 规则 4），本类一个判定分支都没有。
 * 「用户选了哪一档」这件事由 {@link CarModelSettings} 落盘，再作为
 * {@link CarModelGate} 的<b>输入</b>参与判定。
 */
public enum CarModelTier {

    /** 未指定：一切判定走探针实测结果，与加本功能之前完全一致。 */
    AUTO(PlatformType.UNKNOWN),

    /** CS11 安卓车机（IMX6，本项目的硬件下限）。 */
    CS11(PlatformType.CS11),

    /** E03 车机（联发科架构）。 */
    E03(PlatformType.E03),

    /** 820A 车机（高通骁龙 820A）。 */
    A820A(PlatformType.A820A),

    /** E01 车机。 */
    E01(PlatformType.E01);

    private final PlatformType platform;

    CarModelTier(PlatformType platform) {
        this.platform = platform;
    }

    /**
     * 该档对应的平台类型（仅用于写给人看的文案，不参与判定）。
     *
     * @return 平台类型；{@link #AUTO} 返回 {@link PlatformType#UNKNOWN}
     */
    public PlatformType platform() {
        return platform;
    }

    /**
     * 用户是否真的指定了机型。
     *
     * @return true 表示这一档会参与判定；{@link #AUTO} 返回 false
     */
    public boolean isExplicit() {
        return this != AUTO;
    }

    /**
     * 该车型档是否允许某项<b>平台能力</b>（{@link ICapabilityGate#FEATURE_CAR_CONTROL} 等）。
     *
     * <p><b>依据是既有能力矩阵</b>（{@code docs/平台分档架构改造.md} §6）里那一列 ✅/❌：
     * 820A 有三项、E03 有一项、CS11 与 E01 五项全无。本方法只把它写成可单测的判断，
     * 不新造任何结论。
     *
     * <p><b>只收窄、不授予</b>：本方法返回 true 也只是一道「准入门」，最终仍要
     * {@code IPlatformProbe} 在同一台车上探测到接口才算可用。所以用户选错档位
     * 顶多把功能置灰，绝不会凭空点亮某个厂商接口——这条是安全上的必要条件。
     *
     * <p>版本能力（{@link ICapabilityGate#FEATURE_BASE} 等 1~13）<b>不看本档</b>：
     * 那些能力由系统版本决定，是实测事实，不该被一次人工选择改写。
     *
     * @param feature {@link ICapabilityGate} 的平台能力常量（100 段）
     * @return true 表示该档允许这项能力继续走探针判定
     */
    public boolean allowsPlatformFeature(int feature) {
        switch (this) {
            case A820A:
                return feature == ICapabilityGate.FEATURE_CAR_CONTROL
                        || feature == ICapabilityGate.FEATURE_DASHBOARD_CAST
                        || feature == ICapabilityGate.FEATURE_NAVI_BINDER;
            case E03:
                return feature == ICapabilityGate.FEATURE_OPEN_SERVICE;
            case AUTO:
                return true;          // 未指定：判定权全交探针，与加本功能之前一字不差
            default:
                return false;         // CS11 / E01：矩阵里五项全无
        }
    }

    /**
     * 落盘用的稳定标识。
     *
     * <p><b>不用 {@code ordinal()}</b>：枚举顺序以后一改，用户已存的档位就会错位。
     * 标识一旦发布就不再改动。
     *
     * @return 形如 {@code cs11} 的小写标识
     */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 按落盘标识还原档位；认不出的一律回到 {@link #AUTO}。
     *
     * <p>「认不出就回到出厂行为」是这里唯一正确的降级：宁可让用户重新选一次，
     * 也不能拿一个猜出来的档位去改判能力。
     *
     * @param id 落盘标识，可为 null
     * @return 对应档位，永不返回 null
     */
    public static CarModelTier fromId(String id) {
        if (id == null) {
            return AUTO;
        }
        for (CarModelTier tier : values()) {
            if (tier.id().equals(id)) {
                return tier;
            }
        }
        return AUTO;
    }

    /**
     *
     * <p>只回答「这一次改档，哪些能力从「准」变「不准」或反过来」——
     * 这是用户按完确认键之后最想知道的一句话，比「已保存」有用得多。
     * 返回值是 {@link ICapabilityGate} 的平台能力常量，按固定顺序（车控 → 仪表投屏 → 导航）。
     *
     * <p><b>与 {@link #allowsPlatformFeature} 同源</b>：本方法逐个调它，
     * 不另写一份矩阵——两处各写一遍迟早分叉，而分叉的后果是
     * 「说明写着能用车控、实际判定是关的」。
     *
     * @return 该档允许的能力常量，可能为空数组（表示什么都不放开）
     */
    public int[] allowedPlatformFeatures() {
        int[] all = {
                ICapabilityGate.FEATURE_CAR_CONTROL,
                ICapabilityGate.FEATURE_DASHBOARD_CAST,
                ICapabilityGate.FEATURE_NAVI_BINDER,
                ICapabilityGate.FEATURE_OPEN_SERVICE,
        };
        int count = 0;
        for (int feature : all) {
            if (allowsPlatformFeature(feature)) {
                count++;
            }
        }
        int[] out = new int[count];
        int at = 0;
        for (int feature : all) {
            if (allowsPlatformFeature(feature)) {
                out[at++] = feature;
            }
        }
        return out;
    }

    /**
     *
     * <p>返回的每一项都是 {@link Delta}：一个能力 + 它在新旧档位下分别是准还是不准。
     * 只列出<b>真的变了</b>的能力；没变的不出现，界面上就不会出现一堆「没变化」的噪音。
     *
     * <p>为什么返回数组而不是两个 {@code int[]}：界面要按能力逐条渲染一行
     * 「车控：放开 / 收回」，把「哪一项、变成什么」绑在一起才不会错位。
     *
     * @param from 改之前的档位；null 按 {@link #AUTO} 处理
     * @param to   改之后的档位；null 按 {@link #AUTO} 处理
     * @return 发生变化的项，顺序同 {@link #allowedPlatformFeatures()}；没有任何变化时为空数组
     */
    public static Delta[] diff(CarModelTier from, CarModelTier to) {
        CarModelTier before = from == null ? AUTO : from;
        CarModelTier after = to == null ? AUTO : to;
        int[] candidates = {
                ICapabilityGate.FEATURE_CAR_CONTROL,
                ICapabilityGate.FEATURE_DASHBOARD_CAST,
                ICapabilityGate.FEATURE_NAVI_BINDER,
                ICapabilityGate.FEATURE_OPEN_SERVICE,
        };
        int count = 0;
        for (int feature : candidates) {
            if (before.allowsPlatformFeature(feature) != after.allowsPlatformFeature(feature)) {
                count++;
            }
        }
        Delta[] out = new Delta[count];
        int at = 0;
        for (int feature : candidates) {
            boolean wasOn = before.allowsPlatformFeature(feature);
            boolean isOn = after.allowsPlatformFeature(feature);
            if (wasOn != isOn) {
                out[at++] = new Delta(feature, wasOn, isOn);
            }
        }
        return out;
    }

    /**
     *
     * <p>纯值对象，只回答「哪一项、原来准不准、现在准不准」；
     * 文案由界面按 {@link #feature} 取资源，本枚举不 import {@code R}（保持零资源依赖）。
     */
    public static final class Delta {

        /** {@link ICapabilityGate} 的平台能力常量。 */
        public final int feature;

        /** 改之前是否放行。 */
        public final boolean wasAllowed;

        /** 改之后是否放行。 */
        public final boolean nowAllowed;

        Delta(int feature, boolean wasAllowed, boolean nowAllowed) {
            this.feature = feature;
            this.wasAllowed = wasAllowed;
            this.nowAllowed = nowAllowed;
        }

        /** true 表示这次改档把该能力<b>放开</b>了（从准不了变成准）。 */
        public boolean isUnlocked() {
            return nowAllowed && !wasAllowed;
        }
    }
}
