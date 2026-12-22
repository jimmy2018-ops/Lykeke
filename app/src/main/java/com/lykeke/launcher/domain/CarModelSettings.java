package com.lykeke.launcher.domain;

import android.content.Context;

/**
 * 车型档落盘（domain 层，只经 {@link ISettingsStore} 读写）。
 *
 * <p><b>只存一个键</b>：用户选了哪一档。落盘走数据层 {@code commit()} 同步写，
 * 车机熄火即断电也不丢；本类不 import {@code storage/}，也不碰
 * {@code SharedPreferences}——与 {@code camera360/Camera360SettingsStore} 同一口径。
 *
 * <p><b>出厂态不写盘</b>：没选过就是 {@link CarModelTier#AUTO}，也就是「交给探针实测」，
 * 与加本功能之前的行为完全一致。老用户升级后判定一个字都不变。
 */
public final class CarModelSettings {

    /** 落盘键：用户选定的车型档标识（值为 {@link CarModelTier#id()}）。 */
    public static final String KEY_CAR_MODEL_TIER = "car_model_tier";

    private final ISettingsStore storage;

    /**
     * @param storage 配置存取口，不可为 null
     */
    public CarModelSettings(ISettingsStore storage) {
        if (storage == null) {
            throw new IllegalArgumentException("车型档需要存储口");
        }
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走数据层，取应用上下文。
     *
     * @param context 任意 Context；为 null 时退回纯内存实现（读默认、写失败）
     */
    public static CarModelSettings create(Context context) {
        if (context == null) {
            return new CarModelSettings(SettingsStores.adapt(null));
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new CarModelSettings(SettingsStores.get(app));
    }

    /**
     * 读当前档位。
     *
     * @return 已落盘的档位；没存过或值认不出来时返回 {@link CarModelTier#AUTO}
     */
    public CarModelTier load() {
        return CarModelTier.fromId(storage.getString(KEY_CAR_MODEL_TIER, null));
    }

    /**
     * 写入档位并同步落盘。
     *
     * <p>{@link CarModelTier#AUTO} 走 {@code remove}：出厂态就该是「没有这个键」，
     * 而不是「键存在且值为 auto」——后者会让以后加档位时多一种要兼容的旧状态。
     *
     * @param tier 目标档位；为 null 按 {@link CarModelTier#AUTO} 处理
     * @return true 表示写盘成功
     */
    public boolean save(CarModelTier tier) {
        CarModelTier target = tier == null ? CarModelTier.AUTO : tier;
        if (target == CarModelTier.AUTO) {
            return storage.remove(KEY_CAR_MODEL_TIER);
        }
        return storage.putString(KEY_CAR_MODEL_TIER, target.id());
    }

    /**
     * 落盘口自证：写进去再读回来对得上才算成功。
     *
     * <p>车机上的 {@code commit()} 会因闪存只读、空间不足等原因失败，
     * 只看返回值而不回读，就会出现「界面说保存了、下次启动又没了」。
     *
     * @param tier 要落盘的档位；为 null 按 {@link CarModelTier#AUTO} 处理
     * @return true 表示已落盘且回读一致
     */
    public boolean saveAndVerify(CarModelTier tier) {
        CarModelTier target = tier == null ? CarModelTier.AUTO : tier;
        return save(target) && load() == target;
    }
}
