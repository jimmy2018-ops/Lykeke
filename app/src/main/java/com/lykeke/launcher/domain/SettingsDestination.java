package com.lykeke.launcher.domain;

import com.lykeke.launcher.R;

/**
 * 系统设置直达的五个常用目标（domain 层，纯数据 + 纯判定）。
 *
 * <p><b>补的是差距表 #154「系统设置直达」</b>。原来全工程只有一个入口
 * （{@code QuickActions.launchSystemSettings}）打开 {@code Settings.ACTION_SETTINGS}
 * 首页，用户还得自己在车机固件那棵层次不一的设置树里翻——而车机的设置首页
 * 与手机完全不是一回事，很多固件根本没有「默认桌面」「未知来源」这两个词。
 *
 * （那要系统签名，本工程没有）」。那句话在真机权限表取到之后被推翻了——
 * {@code WRITE_SECURE_SETTINGS} 的保护级别是 {@code signature|privileged|development|installer|role}，
 * 平台签名即可命中 signature 分支（证据见 {@code docs/平台签名权限取证.md}）。
 * 所以本轮新增第六项 {@link #ADB}，它是五项目的地里<b>唯一</b>在 AOSP 上真有一个
 * 可写 0/1 键的那一项；「能不能直改」与「改完算不算成」的判定全部收在
 * {@link SystemSwitch}，本枚举只登记「叫什么、为什么要它、手动怎么走」。</p>
 *
 * <p>本类仍然只回答两件事：<b>这个目的地叫什么</b>、<b>本机大概率能不能打开</b>。</p>
 *
 * <p><b>能不能打开由平台层实测</b>：{@link Presence} 只是「按系统版本先猜一次」的
 * 静态判据，真正能不能开由 {@code data/SettingsDestinationLauncher} 用
 * {@code PackageManager.resolveActivity} 现场问一次。猜错了不要紧——界面以实测为准，
 * 打不开就置灰并写清原因与手动路径。
 *
 * <p><b>为什么是这五项</b>：车主在车上真正会去改的只有这五件。
 * 每一项都对应一个「车上没人改过、但一改就能用上」的具体后果，
 * 理由写在各自的 {@code whyRes} 上，界面直接显示，用户不必猜。
 */
public enum SettingsDestination {

    /**
     * 默认桌面（HOME）。
     *
     * <p>{@code ACTION_HOME_SETTINGS} 是 API 21 才有的常量，低版本走「HOME 选择器」
     * （{@code data/HomeSettingsLauncher} 的既有三段降级）。所以本项在 API 19 上
     * 也可能打得开，只是走的不是同一个页面。
     */
    HOME(R.string.settings_direct_home, R.string.settings_direct_home_why, Presence.MAYBE),

    /**
     * 无障碍。
     *
     * <p>{@code ACTION_ACCESSIBILITY_SETTINGS} 自 API 3 起就有，任何固件都不该缺——
     * 它是「方控码值诊断」与全局方控全键通道的唯一授权入口。
     */
    ACCESSIBILITY(R.string.settings_direct_accessibility,
            R.string.settings_direct_accessibility_why, Presence.LIKELY),

    /**
     * 未知来源安装。
     *
     * <p>API 26 起是「按应用授权」（{@code ACTION_MANAGE_UNKNOWN_APP_SOURCES}），
     * 之前是「全局开关」{@code ACTION_SECURITY_SETTINGS}。两者对应不同的页面，
     * 由平台层按系统版本选路。
     */
    UNKNOWN_SOURCES(R.string.settings_direct_unknown_sources,
            R.string.settings_direct_unknown_sources_why, Presence.MAYBE),

    /**
     * 通知。
     *
     * <p>{@code ACTION_NOTIFICATION_LISTENER_SETTINGS}（「通知使用权」）只在 API 22+
     * 有专页；低版本要用户自己去应用详情里的「通知」勾上。所以这一项在 API 19 上
     * 大概率打不开，界面必须置灰并给出手动路径。
     */
    NOTIFICATIONS(R.string.settings_direct_notifications,
            R.string.settings_direct_notifications_why, Presence.VERSIONED),

    /**
     * 存储。
     *
     * <p>{@code ACTION_INTERNAL_STORAGE_SETTINGS} 自 API 3 起就有。U 盘读不到、
     * 日志导不出来时，车主第一个要看的就是这一页。
     */
    STORAGE(R.string.settings_direct_storage, R.string.settings_direct_storage_why,
            Presence.LIKELY),

    /**
     *
     * <p><b>它是六项里唯一能「直接改」的那一项</b>：AOSP 上就是一个
     * {@code Settings.Global.ADB_ENABLED} 的 0/1 键，写它需要 {@code WRITE_SECURE_SETTINGS}。
     * 有钥匙时按钮直接改开关并回读确认；没钥匙时与其余五项一样只打开系统页面。
     * 走哪条路由 {@link SystemSwitch#modeOf} 判，本枚举不重复一份。
     *
     * <p><b>为什么要它</b>：ADB 开关是车主「让人远程帮我看下车机」的唯一入口，
     * 而它在各家固件里的位置差得很远（有的在开发者选项里，有的藏在工程模式）。
     */
    ADB(R.string.settings_direct_adb, R.string.settings_direct_adb_why,
            Presence.MAYBE);

    /** 「本机大概率能不能打开」的三档先验，仅用于界面在实测之前给一句提示。 */
    public enum Presence {
        /** 几乎所有固件都有。 */
        LIKELY,
        /** 有版本前提，低版本上很可能没有。 */
        VERSIONED,
        /** 各家固件裁过，开不开得碰运气。 */
        MAYBE
    }

    private final int labelRes;
    private final int whyRes;
    private final Presence presence;

    SettingsDestination(int labelRes, int whyRes, Presence presence) {
        this.labelRes = labelRes;
        this.whyRes = whyRes;
        this.presence = presence;
    }

    /** 目的地名字（按钮 / 列表行上的字）。 */
    public int labelRes() {
        return labelRes;
    }

    /** 「改了它有什么用」的一句话（不是技术说明，是车主语言）。 */
    public int whyRes() {
        return whyRes;
    }

    /** 版本先验，仅用于实测之前的一句话提示。 */
    public Presence presence() {
        return presence;
    }

    /**
     * 这一项是否需要 API 22+ 才有专页。
     *
     * <p>只用于「低版本上先别点亮」的提示，真正的判定仍在平台层实测——
     * 本方法<b>不</b>代表「本机能不能打开」。
     *
     * @return true 表示低于 API 22 时本项大概率没有专页
     */
    public boolean needsApi22Page() {
        return this == NOTIFICATIONS;
    }
}
