package com.lykeke.launcher.theme;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 *
 * <p><b>只存一个整数</b>：色板索引。一个键一次 {@code commit()} 写完，
 * 熄火断电不会出现「索引写进去了、档位没写」这种半更新状态——这里本来也只有一项。
 *
 * <p><b>读写都不抛异常</b>：存储口为 null（纯 JVM 单测 / 无存储源）时退化成内存副本，
 * 行为一致但不持久；配置被手改坏（比如写成 999）时读回默认档，
 * 不崩也不会返回一支没登记的颜色。
 *
 * <p><b>为什么落盘不放 {@link ThemeApplier}</b>：应用器是无状态的纯计算
 * （「哪一档 + 哪个色板 → 哪套色」），把它变成持存储的对象会让单测必须造一个
 * {@code SharedPreferences}。落盘单独一个类，应用器只收一个索引入参。
 */
public final class ThemePaletteStore {

    /** 落盘键：色板索引（0 ~ {@link ThemePalette#size()}-1）。 */
    public static final String KEY_PALETTE_INDEX = "theme_palette_index";

    /** 存储口；为 null 时全部读写走 {@link #memory}。 */
    private final ISettingsStore storage;

    /** 无存储源时的内存副本，保证读写不抛异常也不留空指针。 */
    private int memory = ThemePalette.DEFAULT_INDEX;

    /**
     * @param storage 配置存取口；允许为 null（纯内存，行为一致但不持久）
     */
    public ThemePaletteStore(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走数据层，取应用上下文。
     *
     * @param context 任意 Context；为 null 时退回纯内存实现
     */
    public static ThemePaletteStore create(Context context) {
        if (context == null) {
            return new ThemePaletteStore(null);
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new ThemePaletteStore(SettingsStores.get(app));
    }

    /**
     * 读当前色板索引。
     *
     * @return 合法索引；越界 / 脏值回落 {@link ThemePalette#DEFAULT_INDEX}
     */
    public int load() {
        int stored = storage == null ? memory
                : storage.getInt(KEY_PALETTE_INDEX, ThemePalette.DEFAULT_INDEX);
        return ThemePalette.normalize(stored);
    }

    /**
     * 写入色板索引并同步落盘。
     *
     * @param index 色板索引；越界按默认档存（不写脏值进闪存）
     * @return true 表示写盘成功
     */
    public boolean save(int index) {
        int value = ThemePalette.normalize(index);
        if (storage == null) {
            memory = value;
            return true;
        }
        return storage.putInt(KEY_PALETTE_INDEX, value);
    }

    /**
     * 写进去再读回来对得上才算成功。
     *
     * <p>车机上 {@code commit()} 会因闪存只读 / 空间不足失败，只看返回值不回读，
     * 就会出现「界面说换色了、重启又回出厂档」。
     *
     * @param index 要落盘的索引
     * @return true 表示已落盘且回读一致
     */
    public boolean saveAndVerify(int index) {
        int expected = ThemePalette.normalize(index);
        return save(expected) && load() == expected;
    }
}
