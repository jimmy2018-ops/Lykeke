package com.lykeke.launcher.dockoverlay;

import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.IForegroundProbe;

/**
 * 把「前台应用 + 隐藏名单」按节拍折成状态机的一个布尔（业务领域层，纯 Java 可测）。
 *
 * <p><b>为什么还要一个类</b>：{@link DockOverlayController} 已经在管窗口与定时器，
 * {@link DockOverlayState} 已经在管三态迁移。如果「什么时候去问一次探测器」
 * 也塞进它们任一者，那个类就会同时负责三件事，而且会变得不可单测
 * （探测器要真 Context）。把这一层抽出来之后：
 * <ul>
 *   <li>节拍 → 探测 → 折算 → 喂状态机，四步在本类里串成一条线；</li>
 *   <li>单测注入一个假探测器与一个假时钟，就能验「一秒只问一次」「不可知一律不隐藏」；</li>
 *   <li>真探测器在 {@code data/AndroidForegroundProbe} 一处，本类只在构造时收一个接口。</li>
 * </ul>
 *
 * <hr>
 * <p><b>节拍方案（派单要求说明）</b>
 *
 * <p>工程里现成的节拍源有两个：{@code music/MusicPageController.TICK_INTERVAL_MS}（500ms）
 * 与 {@code music/DesktopLyricController.TICK_INTERVAL_MS}（500ms），二者都只在
 * 「音乐页在播 / 歌词窗口挂着」时才跑，<b>桌面静止时它们不跑</b>。
 * 而 #39 的判据必须在「用户切到导航」那一刻成立，那时音乐页可能早就没在跑。
 * 所以本功能不靠复用它，而是<b>跟着悬浮 Dock 服务自己的现有节拍走</b>：
 * {@link DockOverlayService} 本来就有一个 {@code CLOCK_TICK_MS}（60 秒）的
 * {@code Handler} 节拍，只为刷时间行。本功能在同一个 Handler 上挂
 * <b>一个 2000ms 的节拍</b>（{@link #TICK_MS}），由本类驱动：
 *
 * <ul>
 *   <li><b>只在需要时跑</b>：用户没开「按包名隐藏」或名单为空时，节拍一次都不起
 *       （见 {@link #shouldTick(boolean, boolean)}）——没功能可判就不烧电；</li>
 *   <li><b>频率本身就不高</b>：2 秒一次。探测器内部还有 1 秒的硬节流
 *       （{@link IForegroundProbe#MIN_QUERY_INTERVAL_MS}），两层都写死，谁都翻不了倍；</li>
 *   <li><b>只在「本应用不在前台」时问</b>：自家 Activity 在前台时 Dock 本来就不显示
 *       （{@link DockOverlayState#canShow()} 第二条），那时问前台是谁纯属浪费，
 *       由调用方跳过（{@link #tick(boolean)} 收到 {@code selfForeground = true} 时直接返回）；</li>
 *   <li><b>老车机同样受保护</b>：API 19 走的是 {@code getRunningTasks}，本类对它一视同仁，
 *       一样是 2 秒节拍 + 1 秒节流，不存在「老版本调得更勤」。</li>
 * </ul>
 *
 * <p><b>为什么不是「监听事件驱动」</b>：能监听的东西只有自家 Activity 的起停
 * （{@code DockOverlayForeground}），而它恰恰<b>判不出</b>「盖住我的是导航还是设置页」——
 * 那正是本功能要的信息。别的应用进出前台没有任何零权限广播可听（{@code ACTIVITY_*}
 * 不是公开广播），所以只能定期问。这条约束在差距表 §7.15 写明。
 */
public final class ForegroundHideTicker {

    /**
     * 查询节拍（毫秒）。
     *
     * <p>2 秒 ＝ 探测器 1 秒硬节流的两倍。这个比例是有意的：节拍慢于节流，
     * 于是每一次节拍都真的会产生一次新查询（不会被节流吃掉，也不会白跑一次 Handler）；
     * 反过来（节拍快于节流）才会有「一半的节拍是空转」。
     *
     * <p><b>为什么是 2 秒而不是 1 秒</b>：用户从桌面切到导航，Dock 在两秒内让位，
     * 在车机上完全看不出迟滞（那两秒里 Dock 本来就还在收起态，只是个细横条）。
     * 换来的是一半的系统查询次数——老车机的电池与 CPU 都不宽裕。
     */
    public static final long TICK_MS = 2000L;

    /** 探测器出口；为 null 时一切判定按「不可知」（永远不隐藏）。 */
    private final IForegroundProbe probe;

    /** 落盘配置；为 null 时按「没开这个功能」处理。 */
    private final DockHideSettings settings;

    /** 上一次折叠的结果，供调用方与单测核对。 */
    private boolean hiddenByPackage;

    /** 最近一次拿到的探测结果，供设置页显示「现在判到了什么」。 */
    private ForegroundApp lastResult;

    /**
     * @param probe    前台探测器；可为 null（退化为永不隐藏，不崩）
     * @param settings 落盘配置；可为 null（同上）
     */
    public ForegroundHideTicker(IForegroundProbe probe, DockHideSettings settings) {
        this.probe = probe;
        this.settings = settings;
        this.lastResult = ForegroundApp.unknown();
    }

    /**
     * 这个节拍该不该起。
     *
     * <p>三个条件全部成立才起：功能开着、名单非空、探测器存在。
     * 任何一条不成立都不起——老车机上「什么都不做」是最省电的做法。
     *
     * @param enabled  用户是否开着「按包名隐藏」
     * @param hasItems 隐藏名单是否非空
     * @return true 表示该挂节拍
     */
    public static boolean shouldTick(boolean enabled, boolean hasItems) {
        return enabled && hasItems;
    }

    /**
     * 跑一拍：问一次探测器，折算成「要不要隐藏」，返回折叠结果。
     *
     * @param selfForeground 本应用此刻是否有 Activity 在前台；为 true 时<b>不问探测器</b>
     *                       （那时 Dock 本来就不显示，问了也是浪费），直接返回 false
     * @return 折叠后的「要不要因为包名而隐藏」
     */
    public boolean tick(boolean selfForeground) {
        if (selfForeground) {
            // 自家在前台：Dock 已由 canShow() 的第二条熔断挡住，不必再问一次系统
            hiddenByPackage = false;
            return false;
        }
        if (probe == null || settings == null) {
            hiddenByPackage = false;
            lastResult = ForegroundApp.unknown();
            return false;
        }
        lastResult = probe.current();
        hiddenByPackage = settings.shouldHideFor(lastResult);
        return hiddenByPackage;
    }

    /** 最近一次折叠的结果。 */
    public boolean isHiddenByPackage() {
        return hiddenByPackage;
    }

    /** 最近一次探测结果（四态之一，永不为 null；设置页拿它决定提示哪一句）。 */
    public ForegroundApp lastResult() {
        return lastResult;
    }
}
