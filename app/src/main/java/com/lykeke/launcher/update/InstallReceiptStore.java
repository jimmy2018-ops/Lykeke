package com.lykeke.launcher.update;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 *
 * <hr>
 * <b>为什么必须有这一层</b>
 *
 * <p>Android 唯一的「本包安装成功」信号是 {@code ACTION_MY_PACKAGE_REPLACED}：
 * 系统在新版本装好、首次拉起新进程时下发它。这条广播是<b>可靠的正向证据</b>——
 * 收到即证明安装真的成功了。但它有个根本限制：<b>它只能在「新版本已经跑起来」之后才算数</b>，
 * 那一刻用户看到的更新页其实已经是最新版了，页面自己不会再说「刚装好」。
 *
 * <p>所以「装成功了」这件事必须<b>记在盘上</b>：新版本一启动就记一笔，
 * 下次打开更新页时读出来，写一句「上次更新已装好，现在是 X 版本」。
 * 用户因此能确认「点了安装、也确实装上了」，而不是只看到一句「已是最新版本」
 * 就怀疑自己上次到底装没装。
 *
 * <p><b>与 {@link InstallResultTracker} 分工</b>：那个管「这一次在安装器里成没成」
 * （进程内记账、靠 {@code lastUpdateTime} 比对）；本类管「历史上有一次真的装成功了」
 * （落盘、靠系统广播）。两者互不替代：没有广播时靠比对推断，有广播时靠事实记账。
 *
 * <p><b>落盘语义</b>：写走 {@link ISettingsStore}（实现层 {@code commit()} 同步写）。
 * 这一笔写在「新版本刚启动」那一刻，车机随时可能熄火断电，异步写会丢。
 */
public final class InstallReceiptStore {

    /** 落盘键：最近一次成功安装进来的版本号。 */
    public static final String KEY_INSTALLED_VERSION = "update.installed_version";

    /** 落盘键：那次安装被系统确认的时刻（毫秒，系统时间，只用于显示）。 */
    public static final String KEY_INSTALLED_AT = "update.installed_at";

    /** 没有记录时的空串。 */
    public static final String NONE = "";

    private final ISettingsStore storage;

    /**
     * @param storage 落盘口；null 时读返回空、写恒失败（纯内存降级）
     */
    public InstallReceiptStore(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 生产装配。
     *
     * @param context 任意 Context；null 时退化成纯内存（读空、写失败）
     */
    public static InstallReceiptStore create(Context context) {
        if (context == null) {
            return new InstallReceiptStore(SettingsStores.adapt(null));
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new InstallReceiptStore(SettingsStores.get(app));
    }

    /**
     * 记一笔「新版本已装上」。
     *
     * <p>由 {@code keepalive/PackageReplacedReceiver} 在收到
     * {@code ACTION_MY_PACKAGE_REPLACED} 时调用——那是系统给的、唯一可靠的成功信号。
     *
     * @param versionName 当前（刚装上的）版本名；null / 空串时不写，避免记下一条空记录
     * @param nowMs       记录时刻（毫秒）
     * @return true 表示两笔都写成功
     */
    public boolean markInstalled(String versionName, long nowMs) {
        if (versionName == null || versionName.trim().isEmpty()) {
            return false;
        }
        boolean version = storage.putString(KEY_INSTALLED_VERSION, versionName.trim());
        boolean stamp = storage.putLong(KEY_INSTALLED_AT, nowMs);
        return version && stamp;
    }

    /** 最近一次被系统确认装上的版本号；没有记录返回 {@link #NONE}。 */
    public String installedVersion() {
        String value = storage.getString(KEY_INSTALLED_VERSION, NONE);
        return value == null ? NONE : value.trim();
    }

    /** 那次安装被确认的时刻（毫秒）；没有记录返回 0。 */
    public long installedAtMs() {
        return storage.getLong(KEY_INSTALLED_AT, 0L);
    }

    /** 有没有一条成功安装记录。 */
    public boolean hasReceipt() {
        return !installedVersion().isEmpty();
    }

    /** 清掉记录（仅「忽略此版本 / 换发布源」这类重置路径用；正常路径不该清）。 */
    public boolean clear() {
        boolean version = storage.remove(KEY_INSTALLED_VERSION);
        boolean stamp = storage.remove(KEY_INSTALLED_AT);
        return version && stamp;
    }
}
