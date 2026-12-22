package com.lykeke.launcher.camera360;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 *
 * <p>形状照 {@code hud/HudSettingsStore}：只经 {@link ISettingsStore} 读写，
 * <b>不 import {@code storage/}</b>，落盘仍由数据层 {@code commit()} 同步写，
 * 熄火断电不丢配置。
 *
 * <p><b>五个键，一个都不改名</b>：既有键 {@code camera360_auto_trigger_enabled}
 * 由 {@link Camera360Controller#KEY_AUTO_TRIGGER} 定义并沿用，其余四个是本轮新增。
 * 键名逐字固定——PM 会用 grep 直验，改名等于把用户已存的配置丢掉。
 *
 * <p><b>save() 逐键落盘</b>：五个 {@code putXxx} 各自可能失败，必须逐项累积而不是
 * 只返回最后一次，否则「开关写成功、延时写失败」时界面会收到 true 而状态是旧的。
 */
public final class Camera360SettingsStore implements ICamera360Settings {

    /** 新增键：挂 D 档自动开。 */
    public static final String KEY_OPEN_ON_D = "camera360_open_on_d";

    /** 新增键：挂 N / P 档自动关。 */
    public static final String KEY_CLOSE_ON_NP = "camera360_close_on_np";

    /** 新增键：雷达图形出现自动开。 */
    public static final String KEY_OPEN_ON_RADAR = "camera360_open_on_radar";

    /** 新增键：触发延时（毫秒）。 */
    public static final String KEY_TRIGGER_DELAY_MS = "camera360_trigger_delay_ms";

    /**
     *
     * <p><b>键名固定、不许改名</b>：改名等于把用户已存的选择丢掉。本机读不到转向灯信号时
     * 这个值照样读写——<b>用户意愿保留</b>，只是不生效；界面据信号源可用性置灰并说明，
     * 而不是把开关和已存的值一起抹掉。
     */
    public static final String KEY_OPEN_ON_TURN_SIGNAL = "camera360_open_on_turn_signal";

    /** 默认延时：沿用既有 R 档防抖的 300ms，用户不进来改就是老行为。 */
    public static final int DEFAULT_TRIGGER_DELAY_MS = 300;

    /** 四个新增开关默认关：老用户升级后不会凭空多出自动动作。 */
    private static final boolean DEFAULT_OPEN_ON_D = false;
    private static final boolean DEFAULT_CLOSE_ON_NP = false;
    private static final boolean DEFAULT_OPEN_ON_RADAR = false;
    private static final boolean DEFAULT_OPEN_ON_TURN_SIGNAL = false;

    private final ISettingsStore storage;

    /**
     * @param storage 配置存取口，不可为 null
     */
    public Camera360SettingsStore(ISettingsStore storage) {
        if (storage == null) {
            throw new IllegalArgumentException("360 触发配置需要存储口");
        }
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走数据层，取应用上下文。
     *
     * @param context 任意 Context
     */
    public static ICamera360Settings create(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("360 触发配置需要 Context");
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new Camera360SettingsStore(SettingsStores.get(app));
    }

    // ---------------- 读写 ----------------

    @Override
    public Camera360Config load() {
        // R 档开关的默认值必须与既有 Camera360Controller 一致（缺键按 true），
        // 否则老用户升级后「R 档自动开」会从开变成关
        return new Camera360Config(
                storage.getBoolean(Camera360Controller.KEY_AUTO_TRIGGER, true),
                storage.getBoolean(KEY_OPEN_ON_D, DEFAULT_OPEN_ON_D),
                storage.getBoolean(KEY_CLOSE_ON_NP, DEFAULT_CLOSE_ON_NP),
                storage.getBoolean(KEY_OPEN_ON_RADAR, DEFAULT_OPEN_ON_RADAR),
                storage.getInt(KEY_TRIGGER_DELAY_MS, DEFAULT_TRIGGER_DELAY_MS),
                storage.getBoolean(KEY_OPEN_ON_TURN_SIGNAL, DEFAULT_OPEN_ON_TURN_SIGNAL));
    }

    @Override
    public boolean save(Camera360Config config) {
        if (config == null) {
            return false;
        }
        // 逐项累积：任一键失败都返回 false，调用方据此告知用户，不能当成功
        boolean ok = storage.putBoolean(Camera360Controller.KEY_AUTO_TRIGGER,
                config.autoTriggerEnabled);
        ok &= storage.putBoolean(KEY_OPEN_ON_D, config.openOnD);
        ok &= storage.putBoolean(KEY_CLOSE_ON_NP, config.closeOnNp);
        ok &= storage.putBoolean(KEY_OPEN_ON_RADAR, config.openOnRadar);
        ok &= storage.putInt(KEY_TRIGGER_DELAY_MS,
                TriggerDelay.valueAt(TriggerDelay.indexOf(config.triggerDelayMs)));
        // 将来接上信号源，这份选择立刻生效（见 TurnSignalSource 的类注释）。
        ok &= storage.putBoolean(KEY_OPEN_ON_TURN_SIGNAL, config.openOnTurnSignal);
        return ok;
    }

    @Override
    public void clear() {
        // 只删这 6 个键，不动别人的键
        storage.remove(Camera360Controller.KEY_AUTO_TRIGGER);
        storage.remove(KEY_OPEN_ON_D);
        storage.remove(KEY_CLOSE_ON_NP);
        storage.remove(KEY_OPEN_ON_RADAR);
        storage.remove(KEY_TRIGGER_DELAY_MS);
        storage.remove(KEY_OPEN_ON_TURN_SIGNAL);
    }
}
