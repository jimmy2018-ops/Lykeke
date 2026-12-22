package com.lykeke.launcher.hud;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 *
 * <p>{@link HudSettingsStore} 只管「连哪台设备」，本类只管「怎么显示」——
 * 两件事的生命周期完全独立：换设备不该把亮度重置，改亮度也不该动设备地址。
 * 分开还有一层现实原因：{@code HudSettingsStore} 的 {@code save} 是「先全校验、
 * 再统一写」，而可调项是即时生效的（按一下方向键就变），塞进同一个 save 会逼用户
 * 改完亮度再点一次「保存」才生效。
 *
 * <p><b>即时落盘</b>：每次改一个值就同步 {@code commit()}。车机熄火即断电，
 * 攒着写等于「用户调完亮度，熄火，下次上车发现白调了」。
 *
 * <p><b>回读核对</b>：{@code putXxx} 在数据层返回 boolean，本类逐项累积而不是只返回最后一次，
 * 与 {@link HudSettingsStore#save} 同口径 —— 否则亮度写成功、扩展项写失败时，
 * 界面会收到 true 以为什么都成了。
 *
 * <p><b>键名带 {@code hud_} 前缀</b>：与 {@link HudSettings} 的两个地址键同一命名空间，
 * 便于按前缀整体清理，也不与其他模块的键撞名。
 *
 * <p>日志：本类不打日志。可调项不含任何身份信息，但打了也没有排查价值。
 */
public final class HudPrefsStore {

    /** 落盘 key：HUD 亮度（{@link HudPrefs#BRIGHTNESS_DEFAULT}）。 */
    public static final String KEY_BRIGHTNESS = "hud_brightness";
    /** 落盘 key：限速校正（{@link HudPrefs#SPEED_ADJ_DEFAULT}）。 */
    public static final String KEY_SPEED_ADJUST = "hud_speed_adjust";
    /** 落盘 key：是否下发扩展项（默认关）。 */
    public static final String KEY_EXTENDED = "hud_extended";

    private final ISettingsStore storage;

    /**
     * @param storage 配置存取口，不可为 null
     */
    public HudPrefsStore(ISettingsStore storage) {
        if (storage == null) {
            throw new IllegalArgumentException("HUD 可调项需要存储口");
        }
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走 {@link SettingsStores}（底层 {@code commit()} 同步写）。
     *
     * @param context 任意 Context，内部只取应用上下文
     */
    public static HudPrefsStore create(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("HUD 可调项需要 Context");
        }
        return new HudPrefsStore(SettingsStores.get(context));
    }

    /**
     * 读当前可调项。
     *
     * <p>键缺失时取各自默认值（亮度 60 / 校正 0 / 扩展项关）——老用户升级后行为不变。
     * 落盘的脏值（越界、被别处写成负数）由 {@link HudPrefs#of} 钳到边界，读侧不崩。
     *
     * @return 可调项快照，永不返回 null
     */
    public HudPrefs load() {
        return HudPrefs.of(
                storage.getInt(KEY_BRIGHTNESS, HudPrefs.BRIGHTNESS_DEFAULT),
                storage.getInt(KEY_SPEED_ADJUST, HudPrefs.SPEED_ADJ_DEFAULT),
                storage.getBoolean(KEY_EXTENDED, false));
    }

    /**
     * 写一整份可调项并立即落盘。
     *
     * @param prefs 可调项；null 时返回 false 且一个字段都不写
     * @return true 三项全部落盘；false 至少一项写失败
     */
    public boolean save(HudPrefs prefs) {
        if (prefs == null) {
            return false;
        }
        boolean ok = storage.putInt(KEY_BRIGHTNESS, prefs.brightness());
        ok &= storage.putInt(KEY_SPEED_ADJUST, prefs.speedAdjust());
        ok &= storage.putBoolean(KEY_EXTENDED, prefs.extended());
        return ok;
    }

    /**
     * 写一份并回读核对。
     *
     * <p>回读能发现「写盘没成功」与「值被钳掉了」两类失败，两种都不假装成功。
     *
     * @param prefs 可调项；null 时返回 false
     * @return true 落盘后的读数与本份完全一致
     */
    public boolean saveAndVerify(HudPrefs prefs) {
        if (!save(prefs)) {
            return false;
        }
        return prefs.equals(load());
    }

    /** 恢复出厂默认并立即落盘。 */
    public boolean reset() {
        return save(HudPrefs.defaults());
    }
}
