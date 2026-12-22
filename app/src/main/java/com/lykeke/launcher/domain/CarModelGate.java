package com.lykeke.launcher.domain;

/**
 * 车型档门（domain 层）：把「用户选了哪种车机」接进既有的 {@link ICapabilityGate} 判定。
 *
 * <p><b>为什么用装饰器而不是改 {@link CapabilityGate}</b>：{@code CapabilityGate} 的判定
 * 是「版本 + 探针」两条实测量，它是被全工程引用的单例，不该认识一次人工选择。
 * 而能力门的调用点是 {@link ICapabilityGate} 接口，所以在这一层加一个薄装饰器就是
 * 最小改动：被装饰者一行不动，默认档（{@link CarModelTier#AUTO}）时本类只做转发。
 *
 * <p><b>只收窄、不授予</b>：{@link #can(int)} 判的是「被装饰者说能用 <b>且</b> 用户选的档
 * 允许这项平台能力」。用户选错档位顶多把功能置灰，永远不可能点亮一个探针没探到的厂商接口。
 *
 * <p><b>改的是判定，不是行为</b>：本类不缓存、不落盘、不读系统服务；档位变了以后
 * 调 {@link #retier} 换一档，下一次 {@code can()} 立刻按新档答。真正让界面跟着走的动作
 * （清页面缓存、重启装载）由 UI 侧发起，本类不碰。
 */
public final class CarModelGate implements ICapabilityGate {

    /** 被装饰的实测量能力门。 */
    private final ICapabilityGate delegate;

    /** 当前生效的车型档；{@code volatile} 因为它是运行期可换的唯一可变状态。 */
    private volatile CarModelTier tier;

    /**
     * @param delegate 实测量能力门，不可为 null
     * @param tier     当前车型档；null 按 {@link CarModelTier#AUTO}
     */
    public CarModelGate(ICapabilityGate delegate, CarModelTier tier) {
        if (delegate == null) {
            throw new IllegalArgumentException("车型档门需要被装饰的能力门");
        }
        this.delegate = delegate;
        this.tier = tier == null ? CarModelTier.AUTO : tier;
    }

    /**
     * 生产装配：拿进程单例 + 已落盘的档位。
     *
     * @param tier 当前档位，来自 {@link CarModelSettings#load()}
     * @return 车型档门，永不返回 null
     */
    public static CarModelGate of(CarModelTier tier) {
        return new CarModelGate(CapabilityGate.getInstance(), tier);
    }

    /**
     * 换档：下一次判定立刻按新档答。
     *
     * @param next 新档位；null 按 {@link CarModelTier#AUTO}
     */
    public void retier(CarModelTier next) {
        this.tier = next == null ? CarModelTier.AUTO : next;
    }

    /** 当前生效的档位。 */
    public CarModelTier tier() {
        return tier;
    }

    @Override
    public boolean can(int feature) {
        if (!delegate.can(feature)) {
            return false;                       // 实测量说不通，人工选择改不了这件事
        }
        if (!isPlatformFeature(feature)) {
            return true;                        // 版本能力只看系统版本，与车型档无关
        }
        return tier.allowsPlatformFeature(feature);
    }

    /**
     * 是不是平台特有能力（{@link ICapabilityGate#FEATURE_CAR_CONTROL} 等 100 段）。
     *
     * <p>只有这一段受车型档约束；版本能力（白名单那一段）是实测事实，不该被改写。
     * 判定用既有常量而不是写死 100/104：编号区间只有 {@link ICapabilityGate} 一处定义。
     */
    private static boolean isPlatformFeature(int feature) {
        return feature >= ICapabilityGate.FEATURE_CAR_CONTROL
                && feature <= ICapabilityGate.FEATURE_ANDROID_CAR;
    }

    @Override
    public int sdkInt() {
        return delegate.sdkInt();
    }

    @Override
    public String reasonOf(int feature) {
        if (delegate.can(feature) && isPlatformFeature(feature)) {
            return tier.allowsPlatformFeature(feature)
                    ? delegate.reasonOf(feature)
                    : FEATURE_NOT_ON_THIS_MODEL;
        }
        return delegate.reasonOf(feature);
    }

    /** 车型档与实测结果不一致时给用户的那句话：说清是「档位」挡住的，不是接口没有。 */
    public static final String FEATURE_NOT_ON_THIS_MODEL =
            "当前车型档不支持该功能，可在车型设置里调整";

    @Override
    public String unsupportedToast() {
        return delegate.unsupportedToast();
    }
}
