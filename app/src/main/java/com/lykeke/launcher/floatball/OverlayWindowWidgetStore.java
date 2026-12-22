package com.lykeke.launcher.floatball;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.widget.WidgetProvider;

/**
 *
 * <hr>
 * 平台签名 + API 21+。API 19 的老车机上三档判定落在「建不了屏」，整块窗就只剩
 * 一句灰字 + 一个「整屏打开」——<b>等于白占一个功能位</b>。用户的原话是：
 * 「改成悬浮窗挂第三方小部件，不就行了吗，功能都有，大家都能用，不要老是想着功能取消」。
 * 所以建不了屏时改挂第三方小部件：它就是个普通 View，任何车机都画得出来。
 *
 * <p><b>只管一件事</b>：记住用户选中的那个小部件的包名 / 类名 / 显示名，读时原样给出。
 * 不查包管理器、不认识 {@code AppWidgetHostView}、不分配绑定号——那是
 * {@code widget/AppWidgetHostController} 与 {@code widget/AppWidgetPlatform} 的事。
 * 因此本类可 JVM 单测直验。
 *
 * <p><b>落盘口径</b>：三个键都在既有前缀 {@code overlay_window_} 之下，所以既有
 * 「恢复出厂」的按前缀清理（{@code domain/FactoryResetPlan} 的 {@code overlay_window_}）
 * 会自动带上它们，不必再改那张表。键名里刻意不带 {@code appwidget_}：那是桌面绑定的键
 * （{@code AppWidgetHostController#KEY_BINDINGS}），两者生命周期不同——桌面那份是
 * 「挂在哪块磁贴上」，这份是「浮窗里挂哪个」。
 *
 * <p><b>断电安全</b>：每次写都走 {@link ISettingsStore#putString}，
 * 底层实现同步 {@code commit()}（车机熄火即断电，配置不能攒）。
 *
 * <p><b>空值是合法出厂态</b>：没选过 / 用户清掉，两者都返回 null，浮窗据此显示
 * 「点『选小部件』在这儿挂一个桌面小部件」，不回落任何默认提供方——替用户瞎挑一个，
 * 会在没装它的车机上留一个永远建不出来的空框。
 */
public final class OverlayWindowWidgetStore {

    /** 落盘键：小部件提供方包名。 */
    public static final String KEY_PACKAGE = "overlay_window_widget_pkg";

    /** 落盘键：小部件提供方全限定类名（同一个 App 可能带好几个小部件）。 */
    public static final String KEY_CLASS = "overlay_window_widget_cls";

    /** 落盘键：显示名（提供方被卸载后仍能显示一行字，不至于回到空白框）。 */
    public static final String KEY_LABEL = "overlay_window_widget_label";

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口，可为 null（纯内存态：读恒为空、写静默不动）
     */
    public OverlayWindowWidgetStore(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 当前挂的小部件；没选过时为 null（<b>不是</b>一个空对象——界面靠 null 判空态）。
     *
     * @return 提供方；没选过 / 存档坏掉时 null
     */
    public WidgetProvider current() {
        if (storage == null) {
            return null;
        }
        String pkg = storage.getString(KEY_PACKAGE, "");
        String cls = storage.getString(KEY_CLASS, "");
        if (pkg.isEmpty() || cls.isEmpty()) {
            return null;
        }
        return new WidgetProvider(pkg, cls, storage.getString(KEY_LABEL, ""));
    }

    /**
     * 换挂的小部件并立刻落盘。
     *
     * <p>传 null 表示「清掉」，三个键一起删——闪存里不该留一条半截记录
     * （有类名没包名会让界面画出一个建不出来的空框）。
     *
     * @param provider 目标提供方；null 视为清空
     * @return true 表示写盘成功（无存储源时恒 false，但内存态不受影响）
     */
    public boolean commit(WidgetProvider provider) {
        if (storage == null) {
            return false;
        }
        if (provider == null || provider.packageName().isEmpty()
                || provider.className().isEmpty()) {
            storage.remove(KEY_PACKAGE);
            storage.remove(KEY_CLASS);
            storage.remove(KEY_LABEL);
            return false;
        }
        boolean written = storage.putString(KEY_PACKAGE, provider.packageName());
        storage.putString(KEY_CLASS, provider.className());
        storage.putString(KEY_LABEL, provider.label());
        return written;
    }
}