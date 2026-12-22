package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 改 {@code policy_control} 这件事的记账与恢复状态机（业务领域层，纯 Java，零 android import）。
 *
 * <hr>
 * <p><b>本类存在的唯一理由：导航栏不能永久消失。</b>
 *
 * <p>{@code policy_control} 是<b>系统级全局设置</b>：写进去以后它不属于我们任何一个窗口。
 * 熄火断电、进程被杀、用户拔掉启动器（改回系统桌面）——这些情况下我们都收不到
 * {@code onDestroy}。如果只在服务销毁时恢复，那么「强制停止应用」就等于
 * <b>把车机的系统导航栏永久删掉</b>。
 *
 * <p>所以恢复必须能<b>跨进程存活</b>：快照与「我正在生效」这件事在<b>写之前</b>就落盘
 * （{@link ISettingsStore} 的实现是同步 {@code commit()}），下次进程启动时
 * {@link #restoreIfPending()} 把上一次没来得及恢复的补回去。这就是「进程级 finally」的落地形态：
 * 不是 {@code try/finally} 语法，而是「写前记账、启动补账、销毁时也记一遍」。
 *
 * <p><b>五条硬规则，破一条都会出事</b>：
 * <ol>
 *   <li><b>读不出原值就不写</b>。读失败说明系统那边状态不明，此时快照成 null 再写，
 *       恢复时就会把别人写的配置抹掉。宁可这次不隐藏，也不能抹别人的设置；</li>
 *   <li><b>写后必回读</b>。{@code putString} 返回 true 只代表「这次写被接受」，
 *       有些固件会在上层策略里立刻改回去。只有回读确认了才算生效；</li>
 *   <li><b>写了没生效要立刻回滚</b>。半截状态（账已落盘、值其实没变）会让下次启动
 *       平白多写一次系统设置；</li>
 *   <li><b>恢复只发生一次</b>。pending 在恢复成功后清掉，重入直接返回
 *       {@link #RESTORE_NONE}，一次都不再写；</li>
 *   <li><b>只动我们那一条</b>。这个键里可能还有别人写的块，写入与恢复都走
 *       {@link NavImmersivePolicy#replaceInto}，别块原样保留。</li>
 * </ol>
 *
 * <p><b>本类不碰 {@code android.*}</b>：写系统设置由 {@link INavPolicyStore} 的实现承担，
 * 落盘由 {@link ISettingsStore} 承担。于是「快照 / 写入 / 回读确认 / 回滚 / 幂等恢复」
 * 这一整套能在 JVM 上一次跑完，不用模拟器。
 */
public final class PolicyControlJournal {

    /** 写入并回读确认成功——本机支持全局隐藏。 */
    public static final int APPLY_APPLIED = 0;

    /** 系统不接受这次写入（没有 {@code WRITE_SECURE_SETTINGS}）——必须降级到探测模式。 */
    public static final int APPLY_DEGRADED = 1;

    /** 读不出原值，为安全起见<b>没有写</b>——同样降级。 */
    public static final int APPLY_UNAVAILABLE = 2;

    /** 写入调用成功且回读确认——系统里确实已经是我们要的值。 */
    private static final int WRITE_CONFIRMED = 0;

    /** 确认系统**没变**：写入被拒，或回读和期望不符。只有这一态才允许回滚、才敢收窄候选。 */
    private static final int WRITE_NOT_LANDED = 1;

    /** 写入调用成功，但回读读不出 —— **系统可能已经变了**，不能当没落地处理。 */
    private static final int WRITE_LANDED_UNVERIFIED = 2;

    /**
     * 读不出系统当前状态，**什么都没写，也什么都没证明**。
     *
     * <p>这一档必须与 {@link #WRITE_NOT_LANDED} 分开：那个说的是「确认没变」，这个说的是
     * 「不知道变没变」。混在一起会让调用方去收窄候选集合，而系统里可能仍是我们上一轮写的值 ——
     * 收窄成空就把自家值判成外来接管，原值永久丢失（第九轮复核发现的绕过）。
     */
    private static final int WRITE_STATE_UNKNOWN = 3;

    /** 恢复：这次真的写回了原值（或按原样删掉了这一条）。 */
    public static final int RESTORE_DONE = 0;

    /** 恢复：没有待恢复的改动。第一次以外的每一次调用都落到这一档。 */
    public static final int RESTORE_NONE = 1;

    /** 恢复：写了但没写进去（回读不符 / 系统拒绝），账留着等下次启动再补。 */
    public static final int RESTORE_FAILED = 2;

    /** 恢复：这一条已经被别人改过，跳过写回（不抹别人的配置），账清掉。 */
    public static final int RESTORE_SKIPPED_FOREIGN = 3;

    /** 落盘键：有没有一笔「改了还没恢复」的账。 */
    public static final String KEY_PENDING = "nav_policy_pending";

    /** 落盘键：改动前 {@code policy_control} 的整串原值。 */
    public static final String KEY_ORIGINAL = "nav_policy_original";

    /** 落盘键：改动前那个键到底存在不存在（用来区分「原值是空串」与「原值不存在」）。 */
    public static final String KEY_ORIGINAL_PRESENT = "nav_policy_original_present";


    /**
     * 落盘键：**此刻可能还留在系统里的那些值**，一行一个。
     *
     * <p>「写入被接受、但回读确认不了」不是**一个**状态，它是一个**值不确定**的区间：
     * 系统里可能已经是本轮的值，也可能还是上一轮的值，还可能仍是原值。
     * 所以候选必须按**集合**记，不能只留一个槽位——
     *
     * <ul>
     *   <li>只记本轮的值 → 上一轮的值被误判成外来接管，原值永不回写；
     *   <li>只记单个「上一轮的值」→ 连续两轮未确认时，真值被后一轮挤掉；
     *   <li>确认落地后不收窄 → 陈旧候选一直挂着，把**真正的外来接管**误认成自家，
     *       按原值盖回去，抹掉别人的配置（违反规则 5）。
     * </ul>
     *
     * <p>三种结局各自把集合收成什么样：确认落地 → 只留本轮的值；确认没落地 → 集合不变；
     * 落地未确认 → 本轮的值**并进**已有集合。
     */
    public static final String KEY_APPLIED_CANDIDATES = "nav_policy_applied_candidates";

    /** 写前旧值：读成功，且本来就在候选集合里 —— 是上一轮我们写的。 */
    private static final int OLD_OURS = 0;

    /** 写前旧值：读成功，但不在候选集合里 —— 系统里是别人的值，不许认。 */
    private static final int OLD_NOT_OURS = 1;

    /** 写前旧值：读失败 —— **什么都没证明**，既不能说它是我们的，也不能说不是。 */
    private static final int OLD_UNKNOWN = 2;

    /** 候选集合里代表「这一条在系统里不存在」的记号。真实值只会是 {@code *} 或包名清单。 */
    private static final String CANDIDATE_ABSENT = "\u0000";

    /** 候选集合里代表「这一条存在但是空串」的记号。真实值域里空串确实可能出现。 */
    private static final String CANDIDATE_EMPTY = "\u0001";

    /** 候选集合的分隔符。真实值只含 {@code *}、包名、逗号，不会出现换行。 */
    private static final String CANDIDATE_SEP = "\n";

    /** 落盘键：我们写进我们那一条的值（恢复时用来判断这一条还是不是我们写的）。 */

    private final INavPolicyStore store;

    private final ISettingsStore journal;

    /** 区域键（{@code immersive.navigation}）。 */
    private final String key;

    /** 我们写进这一条的值（{@code *} 或包名清单）。 */
    private final String desiredValue;

    /** 最近一次 {@link #apply()} 的结局，取值见 {@code APPLY_*}。 */
    private int lastApplyOutcome = APPLY_UNAVAILABLE;

    /** 最近一次 {@link #restore()} 的结局，取值见 {@code RESTORE_*}。 */
    private int lastRestoreOutcome = RESTORE_NONE;

    /**
     * @param store   系统设置的读写口；null 时 {@link #apply()} 恒不可用
     * @param journal 落盘账本（同步 {@code commit()}）；null 时本类<b>拒绝写入</b>——
     *                没有账本就恢复不了，那种「暂时先写上」的妥协正是导航栏永久消失的来历
     * @param key     区域键，取 {@link NavImmersivePolicy#KEY_NAVIGATION} 等
     * @param desiredValue 写进这一条的值，通常是 {@link NavImmersivePolicy#WILDCARD}
     */
    public PolicyControlJournal(INavPolicyStore store, ISettingsStore journal,
                                String key, String desiredValue) {
        this.store = store;
        this.journal = journal;
        this.key = key;
        this.desiredValue = desiredValue;
    }

    // ---------------- 应用 ----------------

    /**
     * 快照原值、写入我们那一条、回读确认。
     *
     * <p><b>落盘顺序是硬的</b>：原值 → pending → 写入。反过来的话，写完到落盘之间断电，
     * 就留下一笔没人认领的改动，导航栏再也不会自己回来。
     *
     * @return {@link #APPLY_APPLIED} / {@link #APPLY_DEGRADED} / {@link #APPLY_UNAVAILABLE}
     */
    public int apply() {
        if (store == null || journal == null || key == null || desiredValue == null) {
            // 没有账本就**不写**：写了以后恢复时拿不出原值，等于把导航栏交给我们却还不回去。
            // 这一档与「读不出原值」是同一个道理，结局也归到同一档。
            lastApplyOutcome = APPLY_UNAVAILABLE;
            return lastApplyOutcome;
        }
        if (!isPending() && !takeSnapshot()) {
            lastApplyOutcome = APPLY_UNAVAILABLE;
            return lastApplyOutcome;
        }
        // 候选集合必须在**写系统之前**落盘。
        //
        // 写入系统那一刻起到回读确认为止，系统里可能是「写之前的旧值」，也可能是「本轮的新值」。
        // 这段窗口里断电 / 落盘失败，盘上就只剩这一份候选。若等到 writeEntry 之后再记，
        // 窗口里丢一次就是「pending 为真、候选为空」——恢复时 isOurValue 恒 false，
        // 把自家写入判成外来接管、清账跳过，原值永久丢失（第八轮复核发现的绕过）。
        //
        // 所以这里是**并集**，不是重建：把本轮新值并进已有候选，已有的一条都不丢。
        // 读不出系统当前值时就只并入新值 —— 原有候选仍然成立（系统可能还没变），
        // 若此时重建集合，就会把上一轮我们写的值弄丢，恢复时判成外来接管（第十处）。
        // 写前旧值有三种来历，必须分开：
        //   OLD_OURS      —— 读成功，且它本来就在候选集合里 → 它是上一轮我们写的，要保留
        //   OLD_NOT_OURS  —— 读成功，但它不在候选集合里     → 系统里是别人的值，不许认
        //   OLD_UNKNOWN   —— 读失败                          → **什么都没证明**
        //
        // 第三种绝不能当成第二种：读不出时系统里可能仍是我们上一轮写的值，
        // 若按「不是我们的」去清空候选，恢复就会把自家值判成外来接管，原值永久丢失
        // （第十轮复核发现的绕过）。这与 writeEntry 首读失败必须单独成一档是同一个道理。
        String currentEntryBeforeWrite = null;
        int oldValue = OLD_UNKNOWN;
        if (isPending()) {
            String before = NavImmersivePolicy.valueOf(store.read(), key);
            if (store.lastReadSucceeded()) {
                currentEntryBeforeWrite = before;
                oldValue = isOurValue(before) ? OLD_OURS : OLD_NOT_OURS;
            }
        }
        boolean oldValueIsOurs = oldValue == OLD_OURS;
        // **一次写完**：候选集合若分两次落盘，断电落在两次 commit 之间，
        // 盘上就只有后写的那一半，写前旧值丢失 —— 系统里可能仍是那个旧值，
        // 恢复就会把自家值判成外来接管（第九轮复核发现的第二个窗口）。
        List<String> candidates = readCandidates();
        if (!candidates.contains(encode(desiredValue))) {
            candidates.add(encode(desiredValue));
        }
        if (oldValueIsOurs && !candidates.contains(encode(currentEntryBeforeWrite))) {
            candidates.add(encode(currentEntryBeforeWrite));
        }
        if (!writeCandidates(candidates)) {
            // 候选没落成盘就不许写系统：否则系统被改了、盘上却没有认领它的记录，
            // 恢复时会把自家值判成外来接管，原值永久丢失。
            lastApplyOutcome = APPLY_UNAVAILABLE;
            return lastApplyOutcome;
        }

        int writeOutcome = writeEntry(desiredValue, desiredValue);
        if (writeOutcome == WRITE_LANDED_UNVERIFIED || writeOutcome == WRITE_STATE_UNKNOWN) {
            // 前者：写调用成功但回读读不出，系统**可能已经变了**，绝不能按「没落地」回滚。
            // 后者：连写之前的系统状态都读不出，**什么都没写、也什么都没证明**。
            // 两档都不许动候选集合 —— 它已含「本轮新值 + 已有候选」，足够覆盖这两种可能。
            lastApplyOutcome = APPLY_DEGRADED;
            return lastApplyOutcome;
        }
        if (writeOutcome == WRITE_NOT_LANDED) {
            narrowCandidatesAfterNoLanding(oldValue, currentEntryBeforeWrite);
            lastApplyOutcome = APPLY_DEGRADED;
            return lastApplyOutcome;
        }
        // 确认落地：系统里只可能是本轮这一个值，候选集合收窄成它。
        // **必须收窄**，否则上一轮遗留的陈旧候选会一直挂着，把后来的真正外来接管
        // 误认成自家、按原值盖回去，抹掉别人的配置（规则 5）。
        setCandidates(desiredValue);
        lastApplyOutcome = APPLY_APPLIED;
        return lastApplyOutcome;
    }

    /**
     * 确认系统**没变**之后的收尾：先回滚，再按「写前旧值」的三态决定候选集合怎么收窄。
     *
     * <p>回滚没成功时账本还留着。系统确认没变，所以写前旧值一定成立、本轮新值一定不成立
     * —— 收窄回写前旧值。
     *
     * <p>只有<b>读成功且确认旧值不是我们的</b>才清空候选：那时系统里确实是别人的值，
     * 恢复判 {@code SKIPPED_FOREIGN} 正是对的。读不出时不下这个结论，保留原候选
     * （{@link #OLD_UNKNOWN}，与第十处同源）。这是第十一处的落点，判定必须由三态决定，
     * 不能压成布尔。
     *
     * @param oldValue                 写前旧值所属的三态之一
     * @param currentEntryBeforeWrite  写前我们那一条的实际值（仅 {@link #OLD_OURS} 时有意义）
     */
    private void narrowCandidatesAfterNoLanding(int oldValue, String currentEntryBeforeWrite) {
        rollback();
        if (!isPending()) {
            return;
        }
        if (oldValue == OLD_OURS) {
            setCandidates(currentEntryBeforeWrite);
        } else if (oldValue == OLD_NOT_OURS) {
            clearCandidates();
        }
    }

    /**
     * 快照原值并落盘 pending。
     *
     * <p><b>记的是我们那一条的值，不是整串</b>：恢复时只需把我们这一条还原成原样，
     * 别块由 {@link NavImmersivePolicy#replaceInto} 原样保留——那样即使别的应用
     * 在这段时间里往同一个键里写过东西，我们也不会把它们抹掉。
     *
     * <p><b>三个键的落盘结果必须检查</b>：{@code KEY_PENDING} 没落成盘而系统已经被改了，
     * 就等于「改动无人认领」—— 进程被杀后再也没人知道该恢复什么，导航栏永久消失。
     * 落盘失败是静默的（{@code commit()} 返回 false），不检查就发现不了。
     *
     * @return false 表示读不出原值、或账没落成盘 —— 调用方必须放弃本次写入（规则 1）
     */
    private boolean takeSnapshot() {
        String original = store.read();
        if (!store.lastReadSucceeded()) {
            return false;
        }
        String originalEntry = NavImmersivePolicy.valueOf(original, key);
        if (journal == null) {
            return true;
        }
        // **一次写完**：三个键必须同时成立。分三次写的话，断电落在中间就留下半截账
        // （原值有了、pending 没有），恢复读不到 pending 就当没这回事，原值永久丢失。
        // 落盘失败同样要如实返回 —— 账没落成而系统已被改动，等于改动无人认领。
        Map<String, Object> snapshot = new LinkedHashMap<String, Object>();
        snapshot.put(KEY_ORIGINAL, originalEntry == null ? "" : originalEntry);
        snapshot.put(KEY_ORIGINAL_PRESENT, Boolean.valueOf(originalEntry != null));
        snapshot.put(KEY_PENDING, Boolean.TRUE);
        return journal.putAll(snapshot);
    }

    /**
     * 把我们那一条改成 {@code valueToSet}，随后回读确认。
     *
     * <p><b>回读确认的是我们那一条，不是整串</b>：系统可能在同一个键里还留着别的块，
     * 比对整串会把「我们这一条其实生效了」误判成失败。
     *
     * <p><b>写与确认必须成对出现</b>：{@code putString} 返回 true 只说明「这次写被接受」，
     * 有的固件会在上层策略里立刻把值改回去。只认回读。
     *
     * @param valueToSet    要写进我们那一条的值；null 表示删掉这一条
     * @param expectedValue 回读时我们那一条应当等于的值；null 表示应当不存在
     * @return true 仅当系统接受写入<b>且</b>回读一致
     */
    /**
     * 写入并回读确认。返回值区分**三态**：
     *
     * <ul>
     *   <li>{@link #WRITE_NOT_LANDED} —— 确认系统**没变**（读不出、被拒、或回读不符）；
     *   <li>{@link #WRITE_LANDED_UNVERIFIED} —— 写入调用成功，但回读读不出，**系统可能已经变了**；
     *   <li>{@link #WRITE_CONFIRMED} —— 写入成功且回读确认。
     * </ul>
     *
     * <p>中间那一态必须单独存在：把「落地但确认不了」当成「没落地」会去回滚一个
     * 已经生效的改动，等于把我们自己写进去的值抹掉、还让账本退回「没认领」，
     * 下次恢复就会把自己的值判成外来接管、清账跳过 —— 导航栏再也回不来。
     */
    private int writeEntry(String valueToSet, String expectedValue) {
        String current = store.read();
        if (!store.lastReadSucceeded()) {
            // 状态不明就不写（与规则 1 同一条理）。这里是「不知道变没变」，
            // **不是**「确认没变」—— 调用方不得据此收窄候选集合。
            return WRITE_STATE_UNKNOWN;
        }
        String target = NavImmersivePolicy.replaceInto(current, key, valueToSet);
        if (!store.write(target)) {
            return WRITE_NOT_LANDED;          // 系统明确拒绝，确认没落地
        }
        String readBack = store.read();
        if (!store.lastReadSucceeded()) {
            // 写调用成功了，但确认不了。**不能**当没落地：系统很可能已经变了，
            // 此时回滚等于抹掉我们自己刚写进去的值。
            return WRITE_LANDED_UNVERIFIED;
        }
        String got = NavImmersivePolicy.valueOf(readBack, key);
        boolean ok = expectedValue == null ? got == null : expectedValue.equals(got);
        return ok ? WRITE_CONFIRMED : WRITE_NOT_LANDED;
    }

    // ---------------- 恢复 ----------------

    /**
     * 把 {@code policy_control} 恢复成我们动它之前的样子。
     *
     * <p><b>幂等</b>：pending 清掉之后，后续每一次调用都返回 {@link #RESTORE_NONE} 且
     * <b>一次都不写</b>。服务销毁路径可能被走两遍（{@code onDestroy} 之后再被
     * {@code onStartCommand} 的停止路径走一次），这一条是那两遍共存的前提。
     *
     * @return {@link #RESTORE_DONE} / {@link #RESTORE_NONE} /
     *         {@link #RESTORE_SKIPPED_FOREIGN} / {@link #RESTORE_FAILED}
     */
    public int restore() {
        if (!isPending()) {
            lastRestoreOutcome = RESTORE_NONE;
            return lastRestoreOutcome;
        }
        lastRestoreOutcome = restoreInternal();
        return lastRestoreOutcome;
    }

    /**
     * 启动补账：上一次进程没来得及恢复的改动，这一次启动时补回去。
     *
     * <p>与 {@link #restore()} 是同一套逻辑——账在盘上，所以「补」不需要任何内存状态。
     * 单独留一个名字是为了让调用点读起来就是它该干的事（服务 {@code onCreate} / 进程启动）。
     *
     * @return 结局，取值同 {@link #restore()}
     */
    public int restoreIfPending() {
        return restore();
    }

    /** 真正的恢复动作；只有 {@link #restore()} 在确认有账之后才调它。 */
    private int restoreInternal() {
        if (store == null) {
            return RESTORE_FAILED;
        }
        String current = store.read();
        if (!store.lastReadSucceeded()) {
            return RESTORE_FAILED;          // 读不出现在是什么，就不许写
        }
        String currentEntry = NavImmersivePolicy.valueOf(current, key);
        // 这一条还算不算我们写的？只有「当前值在本轮认领过的候选集合里」才算。
        // 集合之外的一律当外来接管，绝不按原值盖回去（规则 5）。
        if (!isOurValue(currentEntry)) {
            clearPending();
            return RESTORE_SKIPPED_FOREIGN;
        }
        boolean present = journal != null && journal.getBoolean(KEY_ORIGINAL_PRESENT, false);
        String originalEntry = present ? journal.getString(KEY_ORIGINAL, "") : null;
        if (writeEntry(originalEntry, originalEntry) != WRITE_CONFIRMED) {
            return RESTORE_FAILED;          // 账留着，下次启动再补
        }
        clearPending();
        return RESTORE_DONE;

    }
    /**
     * 写入失败后的回滚：把我们那一条还原，不留半截。
     *
     * <p><b>写回之前必须查外来接管</b>，与 {@link #restoreInternal()} 同一套判定：
     * 当前值既不是我们刚想写的、也不是我们的原值时，说明别人在这中间改过这一条，
     * 此时再按原值盖上去就是抹掉别人的配置（规则 5）。放弃回写、保留账本。
     */
    private void rollback() {
        if (store == null) {
            return;
        }
        boolean present = journal != null && journal.getBoolean(KEY_ORIGINAL_PRESENT, false);
        String originalEntry = present ? journal.getString(KEY_ORIGINAL, "") : null;
        String current = store.read();
        if (!store.lastReadSucceeded()) {
            return;                     // 状态不明就不写，账留着下次再说
        }
        String currentEntry = NavImmersivePolicy.valueOf(current, key);
        boolean stillOurs = originalEntry == null ? currentEntry == null : originalEntry.equals(currentEntry);
        if (!stillOurs) {
            // 别人在这中间改过这一条：不覆盖，账本原样留着（下次恢复会判 SKIPPED_FOREIGN）
            return;
        }
        if (writeEntry(originalEntry, originalEntry) == WRITE_CONFIRMED) {
            clearPending();
        }
    }

    // ---------------- 状态查询 ----------------

    /** 盘上有没有一笔「改了还没恢复」的账。 */
    public boolean isPending() {
        return journal != null && journal.getBoolean(KEY_PENDING, false);
    }

    /** 最近一次 {@link #apply()} 的结局。 */
    public int lastApplyOutcome() {
        return lastApplyOutcome;
    }

    /** 最近一次 {@link #restore()} 的结局。 */
    public int lastRestoreOutcome() {
        return lastRestoreOutcome;
    }

    /**
     * 本机能不能用全局隐藏这条路。
     *
     * <p>设置页拿它决定写「本机不支持全局隐藏，已回退到探测模式」还是「全局隐藏已生效」。
     * 判据是<b>一次真实的写入尝试</b>（{@link #apply()} 的结局），不是查权限名单——
     * 权限声明了但系统没授予，只有真写一次才知道。
     *
     * @return true 表示上一次 {@link #apply()} 真的生效了
     */
    public boolean isGlobalHideEffective() {
        return lastApplyOutcome == APPLY_APPLIED;
    }

    /**
     * 清账：把 pending 与候选集合**一起**作废。
     *
     * <p>候选集合只在「这次改动还没恢复」期间有意义，账清掉就必须同时清它。
     * 留着会让下一轮恢复把上一轮的旧值当成本轮的认领值，进而覆盖外来接管。
     *
     * <p><b>两个键必须落在同一次落盘里</b>：分两次写的话，断电落在两次 {@code commit()} 之间，
     * 盘上就只剩后写的那一半。只剩 pending=false 加旧候选，下一轮 {@code apply()} 会把旧候选
     * 当成自己写过的值（{@link #isOurValue} 照旧认它），恢复时据此跳过外来接管；
     * 只剩候选为空、pending 仍真，则下一次恢复把自家值判成外来接管。
     * 与 {@link #takeSnapshot()} 的「一次 putAll 写完」是同一条规矩（第十二处）。
     */
    private void clearPending() {
        if (journal == null) {
            return;
        }
        Map<String, Object> cleared = new LinkedHashMap<String, Object>();
        cleared.put(KEY_PENDING, Boolean.FALSE);
        cleared.put(KEY_APPLIED_CANDIDATES, "");
        journal.putAll(cleared);
    }

    // ---------------- 候选集合 ----------------

    /**
     * 当前值算不算「我们写的」。
     *
     * <p>判据是<b>候选集合</b>，不是单个值：写入被接受却确认不了时，系统里可能是本轮的值、
     * 上一轮的值、或原值，这三种都是我们自己造成的，必须都认。
     */
    private boolean isOurValue(String currentEntry) {
        if (journal == null) {
            // 没有账本时无从比对，沿用旧口径：只认 desiredValue。
            return desiredValue.equals(currentEntry);
        }
        for (String candidate : readCandidates()) {
            if (CANDIDATE_ABSENT.equals(candidate) ? currentEntry == null
                    : CANDIDATE_EMPTY.equals(candidate) ? "".equals(currentEntry)
                    : candidate.equals(currentEntry)) {
                return true;
            }
        }
        return false;
    }

    /** 把候选集合收窄成唯一一个值（确认落地后调用）。 */
    private void setCandidates(String value) {
        if (journal == null) {
            return;
        }
        List<String> one = new ArrayList<String>();
        one.add(encode(value));
        writeCandidates(one);
    }

    /**
     * 一次 {@code commit()} 写完整个候选集合。
     *
     * <p><b>必须一次写完</b>：分两次写的话，断电落在两次 commit 之间，盘上就只有一半，
     * 而系统里可能仍是没记进去的那个值 —— 恢复时查不到它，就会把自家值判成外来接管。
     */
    private boolean writeCandidates(List<String> candidates) {
        if (journal == null) {
            return true;
        }
        StringBuilder joined = new StringBuilder();
        for (String one : candidates) {
            if (joined.length() > 0) {
                joined.append(CANDIDATE_SEP);
            }
            joined.append(one);
        }
        return journal.putString(KEY_APPLIED_CANDIDATES, joined.toString());
    }

    /** 清空候选集合：确认系统里是我们之外的某个值时用（此时一条都不该认）。 */
    private void clearCandidates() {
        if (journal == null) {
            return;
        }
        journal.putString(KEY_APPLIED_CANDIDATES, "");
    }

    private List<String> readCandidates() {
        List<String> out = new ArrayList<String>();
        if (journal == null) {
            return out;
        }
        String raw = journal.getString(KEY_APPLIED_CANDIDATES, "");
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String part : raw.split(CANDIDATE_SEP, -1)) {
            out.add(part);
        }
        return out;
    }

    /**
     * 把值编成候选集合里的一个记号。
     *
     * <p>{@code null} 与空串必须各有一个**非空**记号：{@link NavImmersivePolicy#valueOf}
     * 在名单全部非法时真的会返回空串，若直接把它写进集合，盘上就是一个空字符串——
     * 与「集合为空」不可区分，恢复时查不到任何候选，把自家写入判成外来接管。
     */
    private static String encode(String value) {
        if (value == null) {
            return CANDIDATE_ABSENT;
        }
        return value.isEmpty() ? CANDIDATE_EMPTY : value;
    }
}
