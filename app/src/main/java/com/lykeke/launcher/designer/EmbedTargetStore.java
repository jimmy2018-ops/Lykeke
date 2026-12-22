package com.lykeke.launcher.designer;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p><b>只管一件事</b>：记住用户挑中的那个应用的包名，读时原样给出。
 * 不查包管理器、不认识 {@code Rect}、不判断版本能不能嵌——那是
 * {@code pip/EmbedWindowController} 的事。这样本类可 JVM 单测直验。
 *
 * <p><b>落盘口径</b>：只存一个 {@code embed_target_pkg} 字符串，
 * 不存图标、不存 {@code Intent}、不存任何定位 / 车架号 / 账号字段。
 *
 * <p><b>断电安全</b>：每次写都走 {@link ISettingsStore#putString}，
 * 底层实现同步 {@code commit()}（车机熄火即断电，配置不能攒着）。
 *
 * <p><b>空值是合法出厂态</b>：没有存过 / 用户清空，两者都返回空串，
 * 卡片据此显示「还没有选应用」，不回落任何默认包名——凭空替用户挑一个应用
 * 等于替他做决定，还会在没装那个应用的车机上留一个永远点不开的格子。
 */
public final class EmbedTargetStore {

    /** 落盘 key：目标应用包名。 */
    public static final String KEY_EMBED_TARGET = "embed_target_pkg";

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口，可为 null（纯内存态：读恒为空、写静默不动）
     */
    public EmbedTargetStore(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 当前目标应用包名。
     *
     * @return 包名；没有配置过时为空串（不返回 null，调用方可直接判 {@code isEmpty}）
     */
    public String packageName() {
        String value = storage == null ? null : storage.getString(KEY_EMBED_TARGET, "");
        return value == null ? "" : value.trim();
    }

    /**
     * 换目标应用并立刻落盘。
     *
     * <p>传空串 / null 表示「清掉」，写盘时把这个键删掉而不是留一条空值——
     * 闪存里不该出现没有意义的一项。
     *
     * @param packageName 目标包名；空白视为清空
     * @return true 表示写盘成功（无存储源时恒 false，但内存态不受影响）
     */
    public boolean commit(String packageName) {
        if (storage == null) {
            return false;
        }
        if (packageName == null || packageName.trim().isEmpty()) {
            return storage.remove(KEY_EMBED_TARGET);
        }
        return storage.putString(KEY_EMBED_TARGET, packageName.trim());
    }
}
