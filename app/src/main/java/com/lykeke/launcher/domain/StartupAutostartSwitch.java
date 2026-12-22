package com.lykeke.launcher.domain;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <hr>
 * <p><b>为什么需要一个新类：先把「现在到底有几个开关」查清楚</b>
 *
 * <p>本轮要补的能力是「用户可切的开机自启」。本工程在此之前<b>并没有</b>
 * 一个叫这个名字的开关，只有两件相邻的事：
 * <ol>
 *   <li>{@code keepalive/KeepAliveSettings} 的 {@code keepalive_enabled}——保活总开关。
 *       它管的是「熄火再上电之后常驻服务要不要自己回来」，<b>不是</b>「开机时要不要
 *       把桌面拉到前台」。两者恰好都能让本应用在开机后活着，但语义不是一件事：
 *       用户完全可以想要「桌面开机就出来」而不想要一颗常驻通知。</li>
 *   <li>系统的「默认桌面」。它是 {@code PackageManager} 的解析结果，不是本应用能写的
 *       （API 19 拿不到 {@code SET_PREFERRED_APPLICATIONS}，见 {@code HomeSettingsLauncher}）。
 *       本类不碰它，也不假装能改。</li>
 * </ol>
 *
 * <p><b>本轮的选择：一个开关，不是两个</b>。理由三条：
 * <ol>
 *   <li><b>车机只有一块屏、用户只有一次开机</b>。「保活」和「自启」在车主心里是同一件事
 *       （上电之后我的桌面还在不在），拆成两个开关只会让人不知道该关哪个；</li>
 *   <li><b>两条独立的开机通路会抢时机</b>。{@code KeepAliveReceiver} /
 *       {@code ScheduledTaskReceiver} / {@code DayNightReceiver} 三个接收器已经都在
 *       {@code BOOT_COMPLETED} 上干活，再加一个「自启拉起」的接收器就是第四个抢十秒窗口的
 *       人；</li>
 *   <li><b>落盘键只能有一个</b>。两份存储必然各说各话——用户在 A 页关掉、B 页还写着「已开启」，
 *       这是本工程反复修过的一类缺陷（见 {@code HomeGuidePage} 类头对「同一条真值来源」的说明）。</li>
 * </ol>
 *
 * <p>所以本类是 {@code keepalive_enabled} 的<b>唯一读写口</b>，而不是第二个键。
 * 它<b>不新建存储</b>，只把既有那个键包成「开机自启」这一个语义，并在这里集中处理
 * 三条边界：写盘失败不许改内存态、没有权限时如实降级、被系统挡住时给得出原因。
 *
 * <hr>
 * <p><b>熄火即断电</b>：所有写入都经 {@link ISettingsStore}（实现层同步 {@code commit()}），
 * 一次用户操作对应一次闪存写入。本类<b>不做缓存</b>——缓存会让「刚关掉、马上再读」
 * 拿到旧值，而那正是断电前最后一刻最容易发生的操作序列。
 *
 * <p><b>分层</b>：本类在 domain 层，不 import {@code storage/}，也不碰
 * {@code SharedPreferences}。它认识的是 {@link ISettingsStore} 与{@link Source} 两个契约。
 */
public final class StartupAutostartSwitch {

    private static final String TAG = "StartupAutostart";

    /**
     * 落盘键：开机自启。
     *
     * <p><b>值与既有保活总开关逐字相同，这不是巧合</b>——它就是同一个键。
     * 新增一个 {@code boot_autostart} 会立刻造出第二份真值，本类存在的意义正是
     * 不让那件事发生。回归由 {@code StartupAutostartSwitchTest} 钉住。
     */
    public static final String KEY_AUTOSTART = "keepalive_enabled";

    /** 出厂默认：开。理由与 {@code KeepAliveSettings} 同一条——本应用是桌面，被回收代价最高。 */
    public static final boolean DEFAULT_ENABLED = true;

    /**
     * 降级原因码：落盘失败。
     *
     * <p>车机上 {@code commit()} 会因闪存只读、空间不足、被厂商服务占用而失败。
     * 界面必须能区分「改了但没写进去」与「根本不让改」，所以原因码单独一档。
     */
    public static final int REASON_WRITE_FAILED = 0;

    /** 降级原因码：本机收不到开机广播（权限被固件裁掉 / 用户禁用）。 */
    public static final int REASON_NO_BOOT_PERMISSION = 1;

    /** 降级原因码：写入成功，但系统侧确认开机不会拉起（不是默认桌面）。 */
    public static final int REASON_NOT_DEFAULT_HOME = 2;

    /** 降级原因码：无原因（开关处于可用状态）。 */
    public static final int REASON_NONE = 3;

    /**
     * 平台侧的事实来源（由调用方注入，domain 层不认识 {@code PackageManager}）。
     *
     * <p>为什么不把这些直接读进本类：{@code ActivityManager} / {@code PackageManager}
     * 在 JVM 单测里造不出来，而「没有权限时怎么降级」恰恰是最需要逐条钉死的分支。
     * 抽成接口之后，生产实现只有 {@code data/BootAutostartProbe} 一处，测试里传假值。
     */
    public interface Source {

        /** 本机此刻能不能收到 {@code BOOT_COMPLETED}（权限在位且该广播没被裁掉）。 */
        boolean canReceiveBoot();

        /**
         * 用户按下这个开关之后，系统开机时到底会不会把本应用拉起来。
         *
         * <p>与 {@link #canReceiveBoot()} 是两件事：能收到开机广播，也只代表「开机后能跑一段代码」，
         * 不代表「用户看到的是本桌面」。后者只由「是不是默认桌面」决定，
         * 判据与 {@code DefaultHomeState} 同源。
         */
        boolean willLaunchOnBoot();
    }

    private final ISettingsStore storage;

    /** 无存储源时的内存副本（单测 / 演示态）。与存储互斥使用，不同时生效。 */
    private Boolean memory;

    /**
     * @param storage 存储口；为 null 时退化为纯内存（不落盘，行为一致，任何路径都不抛异常）
     */
    public StartupAutostartSwitch(ISettingsStore storage) {
        this.storage = storage;
    }

    // ---------------- 读写 ----------------

    /**
     * 开关当前值。
     *
     * @return 已落盘的值；从未设置过时返回 {@link #DEFAULT_ENABLED}
     */
    public boolean isEnabled() {
        if (storage == null) {
            return memory != null ? memory.booleanValue() : DEFAULT_ENABLED;
        }
        return storage.getBoolean(KEY_AUTOSTART, DEFAULT_ENABLED);
    }

    /**
     * 写入开关并<b>立刻落盘</b>，成功后回读校验。
     *
     * <p><b>为什么要回读</b>：只看 {@code commit()} 的返回值不够——某些车机固件在闪存
     * 只读时会返回 true 却什么都没写。回读一次是唯一能证明「重进还读得到」的办法，
     * 而这条正是派单验收的第 1 条。
     *
     * <p><b>写失败不改内存态</b>：宁可保持原状，也不能让界面显示一个闪存里不存在的值——
     * 熄火后会变成「明明开着却又关了」，用户无法理解。
     *
     * @param enabled 目标状态
     * @return true 表示已落盘且回读一致
     */
    public boolean setEnabled(boolean enabled) {
        if (storage == null) {
            memory = Boolean.valueOf(enabled);
            return true;
        }
        if (!storage.putBoolean(KEY_AUTOSTART, enabled)) {
            AppLog.w(TAG, "开机自启开关写盘失败，保持原值");
            return false;
        }
        return isEnabled() == enabled;
    }

    /**
     * 取反并落盘。
     *
     * @return 写入后的状态；写失败时返回写入<b>前</b>的状态（界面据此回弹）
     */
    public boolean toggle() {
        boolean target = !isEnabled();
        return setEnabled(target) ? target : !target;
    }

    // ---------------- 降级判定 ----------------

    /**
     * 这个开关此刻能不能真的生效，不能的话原因是什么。
     *
     * <p><b>顺序不可调换</b>：先看能不能写（写不进去后面的判断都没有意义），
     * 再看有没有开机广播权限（没有的话「开机自启」这个词本身就不成立），
     * 最后才看系统会不会拉起（那是「能收到广播但用户看不到桌面」的中间态）。
     *
     * @param source 平台事实来源；null 时按「两件都判不出来」处理，如实报权限缺失
     * @return 取值见本类 {@code REASON_*} 常量
     */
    public int stateOf(Source source) {
        if (source == null) {
            return REASON_NO_BOOT_PERMISSION;
        }
        if (!source.canReceiveBoot()) {
            return REASON_NO_BOOT_PERMISSION;
        }
        if (isEnabled() && !source.willLaunchOnBoot()) {
            return REASON_NOT_DEFAULT_HOME;
        }
        return REASON_NONE;
    }

    /**
     * 关闭开关并落盘，用于界面上的「知道了，别自启」一键降级。
     *
     * <p>单独一个方法而不是让界面自己调 {@code setEnabled(false)}：降级路径要能在日志里
     * 区分开「用户主动关」与「系统挡住了所以关」，否则排查时看不出是哪种。
     *
     * @return true 表示已成功关闭
     */
    public boolean disable() {
        boolean ok = setEnabled(false);
        if (ok) {
            AppLog.w(TAG, "开机自启已关闭（用户主动或被系统挡住后降级）");
        }
        return ok;
    }

    /**
     * 原因码 → 一句人话（界面直接显示，不含技术术语）。
     *
     * @param reason 取值见本类 {@code REASON_*} 常量；未登记的值按「判不出来」处理
     * @return 永不为 null 的一句话
     */
    public static String describe(int reason) {
        switch (reason) {
            case REASON_WRITE_FAILED:
                return "这台车机没能写入设置，开关可能不生效";
            case REASON_NO_BOOT_PERMISSION:
                return "这台车机收不到开机广播，开关先留着，重启后需要手动打开";
            case REASON_NOT_DEFAULT_HOME:
                return "开关已打开，但本应用还不是默认桌面，开机后进的是系统桌面";
            default:
                return "开机自启可用";
        }
    }

    /**
     * 该不该在界面提示用户「这只是留着，实际没生效」。
     *
     * @param reason {@link #stateOf(Source)} 的结果
     * @return true 表示要提示
     */
    public static boolean needsWarning(int reason) {
        return reason != REASON_NONE;
    }
}
