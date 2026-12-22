package com.lykeke.launcher.designer;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 *
 * <p><b>只存一个整数</b>：预设索引。一个键一次 {@code commit()} 写完，
 * 熄火断电不会留下半更新状态——这里本来也只有一项。
 *
 * <p><b>写完立刻回读</b>：车机上 {@code commit()} 会因闪存只读 / 空间不足失败，
 * 只看返回值就会出现「界面说换了色、重启又回出厂档」。{@link #saveAndVerify(int)}
 * 与 {@link com.lykeke.launcher.theme.ThemePaletteStore} 同一套做法：
 * 写进去 + 读回来对得上才算成功，调用方据此在状态条上给出「已保存 / 保存失败」。
 *
 * <p><b>读写都不抛异常</b>：存储口为 null（纯 JVM 单测 / 无存储源）时退化成内存副本，
 * 行为一致但不持久；配置被手改坏（写成 99）时读回出厂档，不崩也不会返回一套没登记的色。
 *
 * <p>分层：只经 {@link ISettingsStore} 读写，不碰 {@code android.view} 与 {@code R.*}。
 */
public final class DesignerPaletteStore {

    /** 落盘键：角色色板预设索引（0 ~ {@link DesignerPalette#size()}-1）。 */
    public static final String KEY_PALETTE_INDEX = "designer_palette_index";

    /** 存储口；为 null 时全部读写走 {@link #memory}。 */
    private final ISettingsStore storage;

    /** 无存储源时的内存副本，保证读写不抛异常也不留空指针。 */
    private int memory = DesignerPalette.DEFAULT_INDEX;

    /**
     * @param storage 配置存取口；允许为 null（纯内存，行为一致但不持久）
     */
    public DesignerPaletteStore(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走数据层，取应用上下文。
     *
     * @param context 任意 Context；为 null 时退回纯内存实现
     */
    public static DesignerPaletteStore create(Context context) {
        if (context == null) {
            return new DesignerPaletteStore(null);
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new DesignerPaletteStore(SettingsStores.get(app));
    }

    /**
     * 读当前预设索引。
     *
     * @return 合法索引；越界 / 脏值回落 {@link DesignerPalette#DEFAULT_INDEX}
     */
    public int load() {
        int stored = storage == null ? memory
                : storage.getInt(KEY_PALETTE_INDEX, DesignerPalette.DEFAULT_INDEX);
        return DesignerPalette.normalize(stored);
    }

    /**
     * 写入预设索引并同步落盘。
     *
     * @param index 预设索引；越界按出厂档存（不写脏值进闪存）
     * @return true 表示写盘成功
     */
    public boolean save(int index) {
        int value = DesignerPalette.normalize(index);
        if (storage == null) {
            memory = value;
            return true;
        }
        return storage.putInt(KEY_PALETTE_INDEX, value);
    }

    /**
     * 写进去再读回来对得上才算成功。
     *
     * @param index 要落盘的索引
     * @return true 表示已落盘且回读一致
     */
    public boolean saveAndVerify(int index) {
        int expected = DesignerPalette.normalize(index);
        return save(expected) && load() == expected;
    }
}
