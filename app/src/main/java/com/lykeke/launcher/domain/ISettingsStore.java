package com.lykeke.launcher.domain;

/**
 * 设置存取契约（domain 层）：UI 侧碰配置的唯一出口。
 *
 * <p><b>为什么要有这一层</b>：架构文档 §1.2 禁止 UI 直接操作存储。
 * 但桌面里有四个类（{@code LauncherManager} / {@code NavBarController} /
 * {@code WallpaperBackdropView} / {@code WallpaperModeView}）
 * 直接 {@code import com.lykeke.launcher.storage.StorageRepository} 并自己
 * {@code getInstance()}，等于 UI 层直连数据层。本批只做**断直连**：
 * 把「读写哪几个原语」抽成这个接口，UI 只认接口 + domain 层的 {@link SettingsStores} 工厂，
 * 落盘实现（{@code commit()} 同步写闪存）仍留在数据层，一行没改。
 *
 * <p><b>只暴露原语，不暴露实现细节</b>：键值对读写、删除、清空。
 * 不暴露 {@code SharedPreferences}、不暴露文件名、不暴露 {@code commit()} 与
 * {@code apply()} 的区别——那是数据层的事。
 *
 * <p><b>断电安全语义不变</b>：实现方必须同步落盘（车机熄火即断电）。
 * 这条要求写在实现类上，调用方不必也不该关心用哪种写入方式。
 */
public interface ISettingsStore {

    /** 写字符串并同步落盘。 */
    boolean putString(String key, String value);

    /**
     * 一次事务里写多个键，只落盘一次。
     *
     * <p>为什么需要：熄火即断电的车机上，一组必须同时成立的键（如「原值 + 是否存在 + pending」）
     * 拆成多次写，断电落在中间就留下半截账 —— 账不完整比没账更危险，恢复会据此做出错误判断。
     *
     * <p>默认实现逐个调用单键接口，只为兼容既有实现类；落盘实现必须覆盖它，
     * 否则就退化成多次写盘，本方法要防的那个窗口依然存在。
     *
     * @param values 键值表，值可以是 {@link String} / {@link Boolean} / {@link Integer} / {@link Long}
     * @return true 表示全部写盘成功
     */
    default boolean putAll(java.util.Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            return false;
        }
        boolean ok = true;
        for (java.util.Map.Entry<String, Object> entry : values.entrySet()) {
            Object value = entry.getValue();
            if (value == null) {
                ok = remove(entry.getKey()) && ok;
            } else if (value instanceof Boolean) {
                ok = putBoolean(entry.getKey(), (Boolean) value) && ok;
            } else if (value instanceof Integer) {
                ok = putInt(entry.getKey(), (Integer) value) && ok;
            } else if (value instanceof Long) {
                ok = putLong(entry.getKey(), (Long) value) && ok;
            } else {
                ok = putString(entry.getKey(), value.toString()) && ok;
            }
        }
        return ok;
    }

    /** 读字符串；键不存在时返回默认值。 */
    String getString(String key, String defaultValue);

    /** 写整数并同步落盘。 */
    boolean putInt(String key, int value);

    /** 读整数；键不存在时返回默认值。 */
    int getInt(String key, int defaultValue);

    /** 写布尔并同步落盘。 */
    boolean putBoolean(String key, boolean value);

    /** 读布尔；键不存在时返回默认值。 */
    boolean getBoolean(String key, boolean defaultValue);

    /** 写长整数并同步落盘。 */
    boolean putLong(String key, long value);

    /** 读长整数；键不存在时返回默认值。 */
    long getLong(String key, long defaultValue);

    /** 删除一个键并同步落盘。 */
    boolean remove(String key);

    /** 清空全部配置并同步落盘。 */
    boolean clear();
}
