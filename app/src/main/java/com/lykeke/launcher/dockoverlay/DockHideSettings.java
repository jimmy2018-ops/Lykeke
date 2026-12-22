package com.lykeke.launcher.dockoverlay;

import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.ForegroundYield;
import com.lykeke.launcher.domain.ISettingsStore;

import java.util.Set;

/**
 * #39 Dock 按包名隐藏的落盘配置（业务领域层，只依赖 {@link ISettingsStore}）。
 *
 * <p><b>存什么</b>：一份包名清单（{@code dock_hide_packages}）与一个总开关
 * （{@code dock_hide_enabled}）。清单为空或开关关掉都等于「不隐藏」。
 *
 * <p><b>为什么清单和开关分成两个键</b>：用户配了一份名单之后临时关掉，
 * 再打开时名单应当还在。合成一个键（比如关了就把清单清空）等于每次开关都让用户重配一遍。
 *
 * <p><b>解析与序列化不在这里</b>：格式的唯一真相是 {@link ForegroundYield#parse} /
 * {@link ForegroundYield#serialize}——那两个方法同时被单测与被这里调用，
 * 别处再写一份格式判断，就会出现「写出来的读不回来」。
 *
 * <p><b>写一律同步落盘</b>：底层是 {@code commit()}，车机熄火即断电，不攒。
 */
public final class DockHideSettings {

    /** 落盘键：按包名隐藏的总开关。 */
    public static final String KEY_ENABLED = "dock_hide_enabled";

    /** 落盘键：隐藏名单（换行分隔的包名）。 */
    public static final String KEY_PACKAGES = "dock_hide_packages";

    /**
     * 落盘键：上一轮实际生效的隐藏方式（{@link #MODE_GLOBAL} / {@link #MODE_PROBE}）。
     *
     * <p><b>为什么要落盘</b>：设置页要能如实写出「本机不支持全局隐藏，已回退到探测模式」，
     * 而这句话在用户下次打开设置页时仍然成立。只把它放在内存里，重启后页面就只能写猜的话。
     * 出厂默认 {@link #MODE_UNKNOWN}——还没试过，什么都不能断言。
     */
    public static final String KEY_MODE = "dock_hide_mode";

    /** 还没试过写系统设置（首次安装 / 开关还没开过）。 */
    public static final int MODE_UNKNOWN = 0;

    /**
     * 全局隐藏生效：由系统自己判定前台，我们不探测、不猜。
     *
     * 于是导航上不隐藏、桌面上反而隐藏」的根因就是自己猜前台，这条路不猜。
     */
    public static final int MODE_GLOBAL = 1;

    /**
     * 回退到探测模式：本机没有 {@code WRITE_SECURE_SETTINGS}，或系统不吃
     * {@code policy_control} 这个键。
     *
     * 它有它已知的缺陷，但<b>比不隐藏更接近用户预期</b>，所以拿它当降级档而不是直接关闭功能。
     */
    public static final int MODE_PROBE = 2;

    /**
     * 出厂档：默认关。
     *
     * <p>理由与 {@code DockOverlaySettings.DEFAULT_ENABLED} 一致——这是新增的、会改变
     * 已有界面的东西（让 Dock 在确定的时候消失），用户没开过就不该自己生效。
     * 更要紧的是：它与「按包名隐藏」这种需要用户逐个点选的功能，默认开也没有意义（名单是空的）。
     */
    public static final boolean DEFAULT_ENABLED = false;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；为 null 时读返回出厂默认、写静默失败（单测 / 无 Context 场景）
     */
    public DockHideSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 用户是否开着按包名隐藏。 */
    public boolean isEnabled() {
        return storage != null && storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下开关并同步落盘。
     *
     * @param enabled true 表示以后要按名单隐藏
     * @return 是否写入成功；写失败时调用方不得改动界面上的内存态
     */
    public boolean setEnabled(boolean enabled) {
        return storage != null && storage.putBoolean(KEY_ENABLED, enabled);
    }

    /** 当前隐藏名单（包名集合，不可修改，永不为 null）。 */
    public Set<String> hiddenPackages() {
        if (storage == null) {
            return ForegroundYield.parse(null);
        }
        return ForegroundYield.parse(storage.getString(KEY_PACKAGES, ""));
    }

    /**
     * 覆写隐藏名单并同步落盘。
     *
     * @param packages 目标名单；null / 空集写成空串（不删键——删键会让下一次读变成默认值，
     *                 而这里的默认值恰好也是空，多一步没有意义）
     * @return 是否写入成功
     */
    public boolean setHiddenPackages(Set<String> packages) {
        return storage != null && storage.putString(KEY_PACKAGES, ForegroundYield.serialize(packages));
    }

    /**
     * 此刻该不该因为前台应用而让位。
     *
     * <p>把「开关 × 名单 × 探测器结果」三件事收成一句，供降级档直接调：
     * 关着时连名单都不读（省一次字符串解析），开着且名单为空时也不隐藏。
     *
     * <p><b>全局隐藏生效时本方法一定返回 false</b>：那一档由系统自己判前台，
     * 这条判断写在这里而不是调用方，是为了让「两条路互斥」只有一处实现。
     *
     * @param probe 探测器结果，可为 null（按不可知处理，不隐藏）
     * @return true 表示该隐藏
     */
    public boolean shouldHideFor(ForegroundApp probe) {
        if (usesGlobalHide() || !isEnabled()) {
            return false;
        }
        return ForegroundYield.shouldYield(probe, hiddenPackages());
    }

    /** 上一轮实际生效的隐藏方式，取值见 {@link #MODE_UNKNOWN} 等。 */
    public int mode() {
        if (storage == null) {
            return MODE_UNKNOWN;
        }
        return storage.getInt(KEY_MODE, MODE_UNKNOWN);
    }

    /**
     * 记下这次实际生效的隐藏方式并同步落盘。
     *
     * @param mode {@link #MODE_GLOBAL} / {@link #MODE_PROBE}
     * @return 是否写入成功
     */
    public boolean setMode(int mode) {
        if (storage == null || mode == MODE_UNKNOWN) {
            return false;
        }
        if (mode() == mode) {
            return true;                    // 同值不写，省一次闪存写入
        }
        return storage.putInt(KEY_MODE, mode);
    }

    /**
     * 全局隐藏此刻是否在生效。
     *
     * <p>判据是<b>上一轮真实的写入结局</b>而不是权限查询：权限声明了而系统没授予，
     * 只有真写一次才知道（见 {@code domain/PolicyControlJournal#apply()}）。
     */
    public boolean usesGlobalHide() {
        return mode() == MODE_GLOBAL;
    }

    /**
     * 本机是不是已经确认「全局隐藏用不了」，退回了探测模式。
     *
     * <p><b>这一档必须在设置页说出来</b>：不说的话，用户会以为功能坏了——
     *
     * <p>与 {@link #MODE_UNKNOWN} 的区别是要紧的：首次装机还没试过，此时任何断言都是猜的，
     * 页面不许出现降级字样。
     */
    public boolean degradedToProbe() {
        return mode() == MODE_PROBE;
    }
}
