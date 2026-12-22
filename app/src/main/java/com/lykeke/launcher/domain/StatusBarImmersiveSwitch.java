package com.lykeke.launcher.domain;

/**
 * 「隐藏状态栏」这一条（{@code immersive.status}）的开关 × 记账 × 恢复（业务领域层，
 * 纯 Java，零 android import）。
 *
 * <hr>
 * <p><b>它就是把三件现成的东西接起来</b>，一行新判定都不发明：
 *
 * <table border="1">
 *   <caption>三件事各自的落点</caption>
 *   <tr><th>事</th><th>谁做</th><th>本类只负责</th></tr>
 *   <tr><td>策略串怎么拼、怎么只替换一条</td><td>{@link NavImmersivePolicy}</td>
 *       <td>把 {@link NavImmersivePolicy#KEY_STATUS} 传进去</td></tr>
 *   <tr><td>快照 / 写入 / 回读 / 回滚 / 幂等恢复</td><td>{@link PolicyControlJournal}</td>
 *       <td>决定什么时候调 {@code apply()} 与 {@code restore()}</td></tr>
 *   <tr><td>用户开关与「上次到底成没成」</td><td>{@link StatusBarHideSettings}</td>
 *       <td>根据开关决定要不要写、并把结局如实记回去</td></tr>
 * </table>
 *
 * <p><b>为什么账本要加前缀</b>：{@link PolicyControlJournal} 把账记在四个固定名字的键上。
 * 覆盖掉——恢复时就会拿错本钱去还债，最坏的结果是状态栏或导航栏永久留在隐藏态。
 * 所以本类把落盘账放进 {@link #JOURNAL_PREFIX} 这一段命名空间里
 * （见 {@link KeyPrefixedStore}），journal 本身一个字节都不用改。
 *
 * <hr>
 * <p><b>四条硬规则，与导航栏那一半同源</b>：
 * <ol>
 *   <li><b>开关关着也要还账</b>：用户关掉开关、进程随即被杀的情况下那笔账还在盘上。
 *       还账不能等「开关开着」才做，所以关着那一档直接走 journal 的幂等恢复；</li>
 *   <li><b>要重新武装就先还旧账</b>：开关开着而上次没成时，必须先
 *       {@code restoreIfPending()} 再 {@code apply()}。顺序反了，新一次快照会把
 *       「我们自己上次写的值」当成用户原值记下来，恢复时就永远回不到原样；</li>
 *   <li><b>已收敛就不重写</b>：开关开着、上次写入成功、账还挂着，这是 journal 的正常稳态
 *       （那笔账正是用来在下次进入时还原原值的）。此时重写等于「先还原再重藏」，
 *       状态栏会当场闪一下，还平白多两次闪存写入；</li>
 *   <li><b>结局如实落盘</b>：写没写成由 journal 的回读确认给出，不是由「权限查到了」推断。
 *       设置页那一句「本机不支持」读的就是这里记下的结局。</li>
 * </ol>
 *
 * <p><b>为什么开关关着时「还账」与「恢复」是同一件事</b>：还账（{@code restoreIfPending}）
 * 还不掉只有一个原因——账本里根本没账（那就没什么可还的）。所以关掉开关这一档
 * 直接走 journal 的幂等恢复即可，不需要第二套判断。
 *
 * <p><b>本类不碰 {@code android.*}</b>：写系统设置由 {@link INavPolicyStore} 的实现承担
 * （生产实现是 {@code data/NavPolicySettings}），落盘由 {@link ISettingsStore} 承担。
 * 于是「开关三态 / 写入 / 恢复 / 幂等 / 跨进程补账」这一整套能在 JVM 上一次跑完。
 */
public final class StatusBarImmersiveSwitch {

    /** 结局：这次真的把状态栏藏了（写入且回读确认）。 */
    public static final int SWITCH_APPLIED = 0;

    /** 结局：开关关着，且系统里那一条已还原（或本来就没有我们写的条目）。 */
    public static final int SWITCH_RESTORED = 1;

    /** 结局：开关开着但写不进去（没有 {@code WRITE_SECURE_SETTINGS}，或系统不吃这个键）。 */
    public static final int SWITCH_UNAVAILABLE = 2;

    /**
     * 落盘账本的键名前缀。
     *
     * <p>四个账本键（{@code nav_policy_pending} 等）加上这一段之后与导航栏那一半完全分开，
     * 两笔账互不覆盖。前缀必须<b>不空</b>——空串就等于又和导航栏共用一套键名。
     */
    public static final String JOURNAL_PREFIX = "status_";

    private final PolicyControlJournal journal;

    private final StatusBarHideSettings settings;

    /**
     * 本机有没有 {@code policy_control} 这套机制（{@link ICapabilityGate#FEATURE_IMMERSIVE_POLICY}）。
     *
     * 门关时 {@link #sync()} 不发起任何新写入（历史残留的账仍会还掉），界面那一侧据此置灰。
     */
    private final ICapabilityGate gate;

    /**
     * @param store   系统设置 {@code policy_control} 的读写口；null 时 {@link #sync()} 恒不可用
     * @param storage 落盘存储（开关与账本都写这里）；null 时拒绝写入
     * @param gate    能力门；门关时（本机没有这套机制）一次写入都不发
     */
    public StatusBarImmersiveSwitch(INavPolicyStore store, ISettingsStore storage,
                                    ICapabilityGate gate) {
        this.settings = new StatusBarHideSettings(storage);
        this.gate = gate;
        this.journal = new PolicyControlJournal(store,
                storage == null ? null : new KeyPrefixedStore(storage, JOURNAL_PREFIX),
                NavImmersivePolicy.KEY_STATUS,
                NavImmersivePolicy.WILDCARD);
    }

    /**
     * 进入时同步一次：让系统里那一条<b>收敛到开关的状态</b>。
     *
     * <p><b>这是唯一入口</b>。所有会改变这个系统键的时刻（进程启动、用户拨开关、
     * 服务销毁、熄火后上电）都调它，于是任何时刻系统里那一条的状态都能由「开关的值」解释，
     * 没有第三种可能。
     *
     * <p><b>四种进入路径各自走到哪一步</b>：
     * <ol>
     *   <li><b>本机没有这套机制</b>（{@link ICapabilityGate#FEATURE_IMMERSIVE_POLICY} 关，
     *       实测 API 19）→ <b>不发起任何新写入</b>，只把历史留下的账幂等还掉，如实报不可用。
     *       这是 BUG-05 的根因修复：写了没人读的假绿灯从源头不写；</li>
     *   <li><b>已经收敛</b>（开关开着 ＋ 上次写入成功 ＋ 账还挂着）→ 直接返回，
     *       <b>一次都不写</b>。这一档是稳态：{@code PolicyControlJournal} 的模型里
     *       「应用着且 pending 为真」本来就是正常状态（那笔账正是用来在下次进入时还原原值的）。
     *       少了这条短路，服务每次销毁都要「先还原再重藏」——状态栏会当场闪一下，
     *       还平白多两次闪存写入；</li>
     *   <li><b>开关关着</b> → 幂等还原。没有账时 {@code restore()} 返回
     *       {@link PolicyControlJournal#RESTORE_NONE} 且一次都不写；</li>
     *   <li><b>开关开着但上次没成</b>（降级 / 有陈旧不一致的账）→ 先把旧账平掉，
     *       再重新快照并写入。<b>顺序不能反</b>：反了新一次快照会把
     *       「我们自己上次写的值」当成用户原值，恢复时就永远回不到原样。</li>
     * </ol>
     *
     * @return {@link #SWITCH_APPLIED} / {@link #SWITCH_RESTORED} / {@link #SWITCH_UNAVAILABLE}
     */
    public int sync() {
        if (!policyMechanismAvailable()) {
            // 门关：本机系统版本没有 policy_control 机制（API 19）——**不发起新写入**。
            // 但「不发新写入」不等于「什么都不做」：旧版本的包可能已经把这个键写进去过
            // 留在一个我们写过的状态里，而这个功能在本机根本没人读——那是最坏的一档：
            // 用户看不见效果，系统却被改了。所以这里走一遍**幂等还原**（没有账时一次都不写）。
            journal.restore();
            return SWITCH_UNAVAILABLE;
        }
        if (!settings.isEnabled()) {
            // 用户没开（或刚关掉）：确保系统里那一条回到原样，然后什么都不写。
            // journal 的恢复是幂等的，重复进入不会多写一次闪存。
            journal.restore();
            return SWITCH_RESTORED;
        }
        if (journal.isPending() && settings.isApplied()) {
            // 已收敛：系统里那一条就是本轮按开关写下的值，账也还挂着（正常稳态）。
            // 不重写——重写等于「先还原再重藏」，状态栏会闪一下，还多两次闪存写入。
            return SWITCH_APPLIED;
        }
        // 旧账先平掉（规则 1、2）：上一次进程留下的改动必须先落地，再谈新一轮快照。
        journal.restoreIfPending();
        int outcome = journal.apply();
        boolean applied = outcome == PolicyControlJournal.APPLY_APPLIED;
        // 结局如实落盘：设置页要靠它写出「本机支持 / 不支持」，而不是靠查权限名单。
        settings.setMode(applied
                ? StatusBarHideSettings.MODE_APPLIED : StatusBarHideSettings.MODE_UNAVAILABLE);
        return applied ? SWITCH_APPLIED : SWITCH_UNAVAILABLE;
    }

    /**
     * 本机系统版本有没有 {@code policy_control} 这套机制。
     *
     * <p><b>门关时不发起任何新写入</b>（见 {@link #sync()}）：这是 BUG-05 的根因修复——
     * 不是「写了再解释没生效」，而是从源头不写。历史留下的账仍要走幂等还原，
     * 那是「把系统交还回去」，与「往系统里写新的」是两件事。
     *
     * @return true 表示这套机制在本机存在
     */
    private boolean policyMechanismAvailable() {
        return gate != null && gate.can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY);
    }

    /**
     * 无条件恢复：把状态栏那一条还原成我们动它之前的样子。
     *
     * <p>与 {@link #sync()} 的区别只有一处——本方法<b>不重新武装</b>，不管开关的值。
     * 它用在「用户明确要求还原」的那一档（关掉开关、以及服务销毁时的兜底还账）。
     *
     * <p><b>幂等</b>：没有账时返回 {@link PolicyControlJournal#RESTORE_NONE} 且一次都不写。
     *
     * @return 结局，取值见 {@link PolicyControlJournal#RESTORE_DONE} 等
     */
    public int restore() {
        return journal.restore();
    }

    /** 盘上有没有一笔「改了还没恢复」的账。 */
    public boolean isPending() {
        return journal.isPending();
    }

    /** 上一次真实的写入结局，取值见 {@link StatusBarHideSettings#MODE_UNKNOWN} 等。 */
    public int mode() {
        return settings.mode();
    }

    /** 本机是不是已经确认「隐藏状态栏用不了」（上一次真实写入没成）。 */
    public boolean isUnavailable() {
        return settings.isUnavailable();
    }
}
