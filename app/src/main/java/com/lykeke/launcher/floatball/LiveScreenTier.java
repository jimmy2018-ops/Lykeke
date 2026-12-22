package com.lykeke.launcher.floatball;

import com.lykeke.launcher.pip.VirtualDisplayTier;

/**
 *
 * <hr>
 * <p><b>它补的是哪一段</b>：{@link VirtualDisplayTier} 只按版本号回答「建得出屏 / 装得进别人」
 * 两件事，它<b>不认识平台签名</b>——而本轮用户给出的关键事实是
 * 「我有平台公签（{@code signing/platform/platform.p12}，与领克 / 吉利平台同一把）」。
 * 于是同一句「系统版本够」在两种包上会落到两种完全不同的结论：
 * <ul>
 *   <li><b>有平台签名</b>：把目标应用起在虚拟屏上，画面真出现在浮窗里；</li>
 *   <li><b>没有平台签名</b>（模拟器 / {@code -Pflavor=release} 出的包）：
 *       系统不会让第三方 Activity 落到非默认显示上，起屏的那一刻就失败。</li>
 * </ul>
 * 把这两件事混成一句「本机不支持」，用户就会对着一个「其实换个签名就能用」的窗口干瞪眼。
 * 所以本类把版本档位 + 平台特权合成<b>一句人话 + 一个动作</b>。
 *
 * <p><b>为什么这一层不放在 {@code pip} 包里</b>：{@code pip} 回答的是「这台机器能建多深」，
 * 那是平台事实；本类回答的是「这个浮窗此刻该显示什么、关掉之后用户还能怎么用」，
 * 那是浮窗这件事的编排。放两处会让「档位」有两个真相源（{@code 项目约定} §4 的版本分档口径：
 * 业务层要分档时把结论当入参注入，不自己读版本）。
 *
 * <p><b>三档与它们的出口</b>：
 * <table>
 *   <tr><th>档</th><th>用户看到</th><th>下一步</th></tr>
 *   <tr><td>{@link #TIER_LIVE}</td><td>浮窗里是活的应用画面；能点则点得动</td>
 *       <td>直接在窗里操作</td></tr>
 *   <tr><td>{@link #TIER_TOO_OLD}</td><td><b>改成挂第三方小部件</b>（活的，时钟会走）；
 *       本机一个可挂的都没有时才显示「系统版本太低，建不了屏」</td>
 *       <td>「选小部件」；挂不上时退回「整屏打开」</td></tr>
 *   <tr><td>{@link #TIER_NO_PRIVILEGE}</td><td>同上——<b>先挂小部件</b>，
 *       挂不了才显示「没有平台签名授权」</td>
 *       <td>「选小部件」；挂不上时退回「整屏打开」</td></tr>
 * </table>
 *
 * 「整屏打开」按钮，API 19 老车机上<b>等于白占一个功能位</b>。用户的原话是
 * 「改成悬浮窗挂第三方小部件，不就行了吗，功能都有，大家都能用，不要老是想着功能取消」。
 * 档位判定本身<b>一个字节都没改</b>（谁行谁不行仍由这里说），改的只是「不行之后干什么」。
 *
 * <p><b>零 Android import</b>：入参全是布尔与整数，所以这一整套判定能在 JVM 上
 * 把三档逐条钉住，不需要真屏幕、真签名。
 */
public final class LiveScreenTier {

    /** 能将目标应用的真画面放进浮窗（版本够 + 能力门放行 + 平台签名在）。 */
    public static final int TIER_LIVE = 0;

    /** 系统版本太低：连一块能跟着变尺寸的虚拟屏都建不出来。 */
    public static final int TIER_TOO_OLD = 1;

    /** 版本够，但这个包没有平台签名授权：起不到虚拟屏上。 */
    public static final int TIER_NO_PRIVILEGE = 2;

    private LiveScreenTier() {
    }

    /**
     * 判定此刻这个浮窗该走哪一档。
     *
     * <p><b>顺序即优先级，四条各有理由</b>：
     * <ol>
     *   <li><b>版本先判</b>：19~20 上 {@code VirtualDisplay#resize} 都不存在，
     *       有没有签名都建不出能用的屏。先报「版本太低」才是诚实的——报成「差授权」
     *       会让用户在老车机上白找一遍签名；</li>
     *   <li><b>再判「装不装得进他 App」</b>：21~25 建得出屏，但
     *       {@code ActivityOptions#setLaunchDisplayId} 是 <b>26</b> 才有，
     *       那两档无论如何都放不进别人的画面。报「版本太低，建不了屏」是事实错误，
     *       所以它归到「放不进」那一档，由调用方取 {@code VirtualDisplayTier.reasonOf}
     *       里那句现成的人话（「能把画面投到虚拟屏，但装不进别的应用」）；</li>
     *   <li><b>再判能力门</b>：门关着时（例如用户在车型设置里收窄了这一档）按
     *       「没授权」报，因为那是用户唯一能自己改的一档；</li>
     *   <li><b>最后看平台特权</b>：版本够、门也放行，只差签名。</li>
     * </ol>
     *
     * <p><b>「还没选应用」不单独成一档</b>：那时窗里显示的是引导语而不是黑框，
     * 与本方法的三档是两件事（档位回答「这台机器行不行」，空态回答「用户选了没」）。
     * 所以本方法<b>不看</b>有没有选目标——把两件事混进来会让「选了应用」这个动作
     * 反过来改变「这台车能不能活画面」的结论。
     *
     * @param virtualDisplayTier {@link VirtualDisplayTier#of(int)} 的三档值（只认版本）
     * @param gateAllows         能力门 105（{@code FEATURE_VIRTUAL_DISPLAY}）是否放行
     * @param holdsPlatformKey   本包是否带平台签名（能力门 107 的结论）
     * @return {@link #TIER_LIVE} / {@link #TIER_TOO_OLD} / {@link #TIER_NO_PRIVILEGE}
     */
    public static int of(int virtualDisplayTier, boolean gateAllows, boolean holdsPlatformKey) {
        if (virtualDisplayTier == VirtualDisplayTier.TIER_UNSUPPORTED) {
            return TIER_TOO_OLD;
        }
        if (!VirtualDisplayTier.canEmbedAppOf(virtualDisplayTier)) {
            return TIER_NO_PRIVILEGE;
        }
        if (!gateAllows) {
            return TIER_NO_PRIVILEGE;
        }
        return holdsPlatformKey ? TIER_LIVE : TIER_NO_PRIVILEGE;
    }

    /**
     * 这一档能不能真的显示活画面。
     *
     * @param tier 档位
     * @return true 仅当 {@link #TIER_LIVE}
     */
    public static boolean isLive(int tier) {
        return tier == TIER_LIVE;
    }

    /**
     * 这一档失败后，用户还能走的那条路是不是「整屏打开」。
     *
     * <p>两档都不是「什么都做不了」——本轮硬要求是「不许假装」，同样也不许
     * 「点了没反应」。两种降级都退回到同一条既有出口：整屏打开选中的那个应用。
     *
     * {@code LiveScreenPresenter.WidgetFallback}——它接手了（窗里换成活的小部件）
     * 才是真正「能用」的那一档；它说接不了（能力门关着 / 本机一个小部件都没有）
     * 才落到这里。所以本方法<b>不是</b>「唯一的下一步」，语义改成
     * 「这条退路该不该亮着」——判据没变，仍然两档都为 true。
     *
     * @param tier 档位
     * @return true 表示失败后应亮出「整屏打开」这条退路
     */
    public static boolean fallsBackToFullScreen(int tier) {
        return tier != TIER_LIVE;
    }

    /**
     *
     * <p><b>为什么两档都能挂</b>：小部件是别人的 {@code RemoteViews}，只要本机
     * {@code android.appwidget} 机制在（API 3 起就有），「有没有平台签名」「建不建得出
     * 虚拟屏」都与它无关。因此这条降级对 {@link #TIER_TOO_OLD} 与
     * {@link #TIER_NO_PRIVILEGE} <b>一律适用</b>——正是用户要的「功能都有，大家都能用」。
     *
     * <p><b>真正能不能挂还要看两条运行期事实</b>（本纯函数判不了，由调用方判）：
     * 能力门 1023 是否放行、本机有没有可挂的提供方。这里只回答「档位允不允许」。
     *
     * @param tier 档位
     * @return true 仅当不是 {@link #TIER_LIVE}（活画面档本来就不需要它）
     */
    public static boolean canFallBackToWidget(int tier) {
        return tier != TIER_LIVE;
    }

    /**
     * 档位对应的稳定标识（日志与单测用，不含用户数据）。
     *
     * @param tier 档位；越界值按 {@link #TIER_TOO_OLD} 报
     * @return 恒定的英文短名
     */
    public static String nameOf(int tier) {
        switch (tier) {
            case TIER_LIVE:
                return "live";
            case TIER_NO_PRIVILEGE:
                return "no_privilege";
            case TIER_TOO_OLD:
            default:
                return "too_old";
        }
    }
}
