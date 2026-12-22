package com.lykeke.launcher.domain;

import android.content.Context;

/**
 * 屏幕亮度配置落盘（domain 层，只经 {@link ISettingsStore} 读写）。
 *
 * <p><b>只存一个整数</b>：{@link BrightnessPolicy#AUTO} 表示「跟着日夜档走」，
 * 0~100 表示用户手动拧定的百分比。一个键一次 {@code commit()} 写完，
 * 熄火断电不会出现「开关写了、数值没写」的半更新状态。
 *
 * <p><b>为什么不存浮点</b>：{@code LayoutParams.screenBrightness} 虽然是 0~1 的浮点，
 * 但浮点落盘会在反复加减之后攒出 0.8199999 这种值，界面显示与真实窗口对不上。
 * 存整数百分比、只在写窗口那一刻折成浮点（{@link BrightnessPolicy#fraction(int)}），
 * 中间每一层都是精确整数。
 *
 * <p><b>读侧的脏值处理</b>：旧版本残留、手改配置都可能塞进 5 或 900 这种值。
 * 读的时候一律钳进合法区间（{@link BrightnessPolicy#clamp(int)}），
 * 不抛异常、也不静默改回自动档——用户想更暗的意图要保留。
 */
public final class BrightnessSettings {

    /** 落盘键：屏幕亮度百分比（{@link BrightnessPolicy#AUTO} 或 12~100）。 */
    public static final String KEY_SCREEN_PERCENT = "screen_brightness_percent";

    /** 存储口；为 null 时（单测 / 无存储源）全部读写走 {@link #memory}。 */
    private final ISettingsStore storage;

    /** 无存储源时的内存副本，保证读写不抛异常也不留空指针。 */
    private int memory = BrightnessPolicy.AUTO;

    /**
     * @param storage 配置存取口；允许为 null（纯内存，行为一致但不持久）
     */
    public BrightnessSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走数据层，取应用上下文。
     *
     * @param context 任意 Context；为 null 时退回纯内存实现
     */
    public static BrightnessSettings create(Context context) {
        if (context == null) {
            return new BrightnessSettings(null);
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new BrightnessSettings(SettingsStores.get(app));
    }

    /**
     * 读当前落盘的亮度档。
     *
     * @return {@link BrightnessPolicy#AUTO}（默认，跟随日夜）或钳制后的百分比
     */
    public int load() {
        int stored = storage == null ? memory
                : storage.getInt(KEY_SCREEN_PERCENT, BrightnessPolicy.AUTO);
        if (BrightnessPolicy.isAuto(stored)) {
            return BrightnessPolicy.AUTO;
        }
        return BrightnessPolicy.clamp(stored);
    }

    /**
     * 写入亮度档并同步落盘。
     *
     * @param percent {@link BrightnessPolicy#AUTO} 或百分比（越界自动钳制）
     * @return true 表示写盘成功
     */
    public boolean save(int percent) {
        int value = BrightnessPolicy.isAuto(percent)
                ? BrightnessPolicy.AUTO : BrightnessPolicy.clamp(percent);
        if (storage == null) {
            memory = value;
            return true;
        }
        return storage.putInt(KEY_SCREEN_PERCENT, value);
    }

    /** 切回自动档（跟随日夜）；语义与 {@code save(AUTO)} 相同，读起来更明确。 */
    public boolean saveAuto() {
        return save(BrightnessPolicy.AUTO);
    }

    /**
     * 落盘口自证：写进去再读回来对得上才算成功。
     *
     * <p>车机上 {@code commit()} 会因闪存只读 / 空间不足失败，只看返回值不回读，
     * 就会出现「界面说保存了、下次启动又没了」。
     *
     * @param percent 要落盘的档位
     * @return true 表示已落盘且回读一致
     */
    public boolean saveAndVerify(int percent) {
        int expected = BrightnessPolicy.isAuto(percent)
                ? BrightnessPolicy.AUTO : BrightnessPolicy.clamp(percent);
        return save(expected) && load() == expected;
    }
}
