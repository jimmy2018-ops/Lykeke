package com.lykeke.launcher.domain;

/**
 * 「能不能自己把自己设成默认桌面」的判定（domain 层，零 Android import，可 JVM 单测）。
 *
 * <p><b>它为什么不是一个布尔</b>：这一档的真实结局有四种，其中三种都是「退回引导页」，
 * 但退回的原因完全不同，用户能做的事也不同：
 * <table>
 *   <tr><th>结局</th><th>含义</th><th>用户还能做什么</th></tr>
 *   <tr><td>{@link #OUTCOME_OK}</td><td>代设成功，且解析复核也指到自己</td><td>什么都不用做</td></tr>
 *   <tr><td>{@link #OUTCOME_NO_PRIVILEGE}</td><td>没有平台签名授权</td>
 *       <td>走引导页那条现成路径（系统设置 / chooser / 文字路径）</td></tr>
 *   <tr><td>{@link #OUTCOME_REFUSED}</td><td>有授权，但系统拒了这一改（或被别的优先项压住）</td>
 *       <td>同上——引导页仍然有效</td></tr>
 *   <tr><td>{@link #OUTCOME_UNSUPPORTED}</td><td>这个版本上没有可用的调用形态（反射参数对不上）</td>
 *       <td>同上</td></tr>
 * </table>
 * 后三种都必须能退回引导页，<b>绝不能出现「原来的桌面没了、我们的也没设上」</b>。
 *
 * <hr>
 * <p><b>两条硬红线（在实现里也要重复一遍，那是它真正生效的地方）</b>
 * <ol>
 *   <li><b>不许</b> {@code setComponentEnabledSetting(COMPONENT_ENABLED_STATE_DISABLED)}
 *       去禁用别的桌面。禁用是<b>全局且持久</b>的：一旦我们的 {@code replacePreferredActivity}
 *       没成（被策略拒、被 package verifier 拦、参数对不上），用户就落到
 *       「一个桌面都没有」——车机上这等于按 HOME 没反应。而且禁用别人的组件不该由本应用做。</li>
 *   <li><b>不许</b> {@code clearPackagePreferredActivities} 清掉用户原来的选择。
 *       那是先把用户的桌面砸掉再指望我们补上，同样是不可逆操作，且同样不归本应用做。</li>
 * </ol>
 * 本工程只做「把自己加成首选」这一件加法，别的桌面保持原样。
 */
public final class DefaultHomeGrant {

    /** 代设成功，且解析复核确实指到本应用。 */
    public static final int OUTCOME_OK = 0;

    /** 没有 {@code SET_PREFERRED_APPLICATIONS}（非平台签名），一步系统调用都不要发。 */
    public static final int OUTCOME_NO_PRIVILEGE = 1;

    /** 有授权，但系统拒了这一次改（{@code SecurityException} / 参数被策略挡下 / 复核没通过）。 */
    public static final int OUTCOME_REFUSED = 2;

    /** 这个版本上没有可用的调用形态（反射拿不到方法 / 参数对不上）。 */
    public static final int OUTCOME_UNSUPPORTED = 3;

    private DefaultHomeGrant() {
    }

    /**
     * 这次调用之后该报什么。
     *
     * <p><b>判据的顺序不能反</b>：先看有没有授权（没授权就一步都不该走），再看调用有没有抛，
     * 最后看复核结果。<b>只信复核</b>——{@code replacePreferredActivity} 返回 void，
     * 它不报成功也不报失败；系统也可能「接受了但没生效」（别的桌面有更高优先级的
     * persistent preferred，或被 verifier 拦下）。所以唯一的成功证据是
     * 「再解析一次 HOME 意图，拿到的还是自己」。
     *
     * @param hasPrivilege 能力门 {@code FEATURE_DEFAULT_HOME} 的结论
     * @param invoked      这一次系统调用有没有真的发出去且没抛异常
     * @param resolvedSelf 复核：{@code resolveActivity(MAIN + CATEGORY_HOME)} 是不是解析到自己
     * @return {@link #OUTCOME_OK} / {@link #OUTCOME_NO_PRIVILEGE} /
     *         {@link #OUTCOME_REFUSED} / {@link #OUTCOME_UNSUPPORTED}
     */
    public static int outcomeOf(boolean hasPrivilege, boolean invoked, boolean resolvedSelf) {
        if (!hasPrivilege) {
            return OUTCOME_NO_PRIVILEGE;
        }
        if (!invoked) {
            // 有授权却连调用都没发出去：反射形态对不上，不是权限的事
            return OUTCOME_UNSUPPORTED;
        }
        return resolvedSelf ? OUTCOME_OK : OUTCOME_REFUSED;
    }

    /**
     * 这个结局要不要退回既有引导页。
     *
     * <p>只有 {@link #OUTCOME_OK} 不用退；其余三种一律退。写成方法而不是让调用方自己写
     * {@code if (outcome != OK)}，是为了让「成功只有一种、失败有三种」这件事在代码里可数。
     *
     * @param outcome {@link #outcomeOf} 的返回值
     * @return true 表示必须走引导页
     */
    public static boolean needsGuideFallback(int outcome) {
        return outcome != OUTCOME_OK;
    }

    /**
     * 给用户看的那一句（{@link #OUTCOME_OK} 时为空串——成功不需要解释）。
     *
     * <p><b>三种失败各说各话</b>：都写「设置失败」等于把「换个签名重装」与
     * 「系统这次不认」混成一句，用户不知道该不该再试。
     *
     * @param outcome {@link #outcomeOf} 的返回值
     * @return 人话；成功时空串
     */
    public static String reasonOf(int outcome) {
        switch (outcome) {
            case OUTCOME_OK:
                return "";
            case OUTCOME_NO_PRIVILEGE:
                return "本应用没有平台签名授权，只能请你在系统设置里手动选择";
            case OUTCOME_REFUSED:
                return "系统没有接受这次修改，请按下面的路径手动选择";
            case OUTCOME_UNSUPPORTED:
                return "本车机系统不支持自动设置默认桌面，请按下面的路径手动选择";
            default:
                return "设置默认桌面没有成功，请按下面的路径手动选择";
        }
    }
}
