package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 *
 * <p><b>这一组测试守的是「导航栏不能永久消失」</b>，也就是本轮最重要的一条。
 * 覆盖五件事：
 * <ol>
 *   <li><b>快照与恢复</b>：原值有 / 无两种情况都要还原成原样，不许写空串；</li>
 *   <li><b>幂等</b>：连调两次 restore，第二次一次都不写；</li>
 *   <li><b>降级</b>：写不进去的假设置源走进 fallback，不抛异常、不假装成功；</li>
 *   <li><b>不越界</b>：同一个键里别人写的块，写入与恢复都不许动；</li>
 *   <li><b>跨进程补账</b>：换一个 journal 实例（模拟进程重启）也能把账还上。</li>
 * </ol>
 *
 * <p>假设置源在 {@link FakeNavPolicyStore}（单独一个文件，免得用例类被替身撑破门槛）。
 */
public class PolicyControlJournalTest {

    private static final String KEY = NavImmersivePolicy.KEY_NAVIGATION;

    private FakeNavPolicyStore store;
    private InMemorySharedPreferences prefs;

    @Before
    public void setUp() {
        store = new FakeNavPolicyStore();
        prefs = new InMemorySharedPreferences();
    }

    private PolicyControlJournal journal() {
        return new PolicyControlJournal(store, SettingsStores.adapt(new StorageRepository(prefs)),
                KEY, NavImmersivePolicy.WILDCARD);
    }

    private PolicyControlJournal journalForDesired(String desired) {
        return new PolicyControlJournal(store, SettingsStores.adapt(new StorageRepository(prefs)),
                KEY, desired);
    }

    /**
     * 恢复失败留账之后，用户改了名单并重新应用成功，再恢复必须是「还原」而不是「判成外来配置」。
     *
     * {@code takeSnapshot()}，而候选集合只在快照里刷新，于是新值没有记进账本；
     * 恢复时拿旧值比对当前值，把自家仍在生效的条目误判成别人接管，清账跳过 →
     * {@code policy_control} 永久改着不还原。
     */
    @Test
    public void restoreAfterAFailedRestoreAndAChangedDesiredValueStillRestores() {
        store.value = "immersive.status=x:";
        assertTrue("第一次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);
        assertTrue("写入后系统里应有我们那一条",
                store.value.contains("immersive.navigation=" + NavImmersivePolicy.WILDCARD));

        store.deny = true;
        assertEquals("写不回去 → 报失败",
                PolicyControlJournal.RESTORE_FAILED,
                journalForDesired(NavImmersivePolicy.WILDCARD).restore());
        assertTrue("账留着，下次启动再补",
                journalForDesired(NavImmersivePolicy.WILDCARD).isPending());

        store.deny = false;
        assertTrue("改名单后重新应用成功",
                journalForDesired("com.a").apply() == PolicyControlJournal.APPLY_APPLIED);

        assertEquals("再恢复必须真的还原，不能判成外来配置后清账跳过",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("com.a").restore());
        assertEquals("原值必须一字不差地回来", "immersive.status=x:", store.value);
    }

    /**
     * 重新应用**写入也失败**时，账本记的必须是系统真实值，而不是「打算写」的值。
     *
     * 若这次写入被拒、rollback 也写不回去，账本里就留下一个**从没进过系统**的值。
     * 下次恢复拿它比对当前值 → 判成外来接管 → 清账跳过 → 原值永远回不去。
     */
    @Test
    public void failedReapplyWithFailedRollbackStillRestoresOriginal() {
        store.value = "immersive.status=x:";
        assertTrue("首次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);

        store.deny = true;
        assertEquals("恢复被拒 → 报失败",
                PolicyControlJournal.RESTORE_FAILED,
                journalForDesired(NavImmersivePolicy.WILDCARD).restore());
        assertTrue("账留着", journalForDesired(NavImmersivePolicy.WILDCARD).isPending());

        assertEquals("改名单后重新应用，这次写入同样被拒",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired("com.a").apply());
        assertTrue("回滚也写不回去 → 账仍留着",
                journalForDesired("com.a").isPending());

        store.deny = false;
        assertEquals("再恢复必须真的还原，不能因为账本记了个没写进去的值就判成外来配置",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("com.a").restore());
        assertEquals("原值必须一字不差地回来", "immersive.status=x:", store.value);
    }

    /**
     * 失败后账本必须退回「本次尝试之前」的值，**不能采纳系统当前值** ——
     * 那个值可能已经是别人写的，采纳了就会在恢复时把别人的配置覆盖掉。
     *
     * 于是「恢复失败 → 别人改了这条 → 重新应用又失败」这条路上，恢复会把外来值当自家值，
     * 直接写回原值，抹掉别人的配置。
     */
    @Test
    public void failedReapplyAfterForeignTakeoverDoesNotOverwriteTheForeignValue() {
        store.value = "immersive.status=x:";
        assertTrue("首次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);

        store.deny = true;
        assertEquals("恢复被拒 → 报失败",
                PolicyControlJournal.RESTORE_FAILED,
                journalForDesired(NavImmersivePolicy.WILDCARD).restore());
        assertTrue("账留着", journalForDesired(NavImmersivePolicy.WILDCARD).isPending());

        store.deny = false;
        store.value = "immersive.status=x:immersive.navigation=com.other:";

        store.deny = true;
        assertEquals("改名单后重新应用，写入被拒",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired("com.a").apply());

        store.deny = false;
        assertEquals("别人已经接管这一条 → 恢复必须跳过，不许覆盖",
                PolicyControlJournal.RESTORE_SKIPPED_FOREIGN,
                journalForDesired("com.a").restore());
        assertEquals("别人的配置必须原样留着",
                "immersive.status=x:immersive.navigation=com.other:", store.value);
    }

    // ---------------- 1. 快照与恢复 ----------------

    @Test
    public void snapshotNullRestoresToDeletedKey() {
        assertNull("本来就没有这个键", store.value);

        PolicyControlJournal journal = journal();
        assertEquals(PolicyControlJournal.APPLY_APPLIED, journal.apply());
        assertEquals("写了之后系统里就该有我们那一条",
                "immersive.navigation=*:", store.value);
        assertTrue(journal.isPending());

        assertEquals(PolicyControlJournal.RESTORE_DONE, journal.restore());
        assertNull("原值不存在 → 恢复是删键，不是写空串", store.value);
        assertFalse(journal.isPending());
    }

    @Test
    public void snapshotWithValueRestoresTheOriginalValue() {
        store.value = "immersive.status=com.navi:";

        PolicyControlJournal journal = journal();
        assertEquals(PolicyControlJournal.APPLY_APPLIED, journal.apply());
        assertEquals("我们那一条应被追加进去，别块留着",
                "immersive.status=com.navi:immersive.navigation=*:", store.value);

        assertEquals(PolicyControlJournal.RESTORE_DONE, journal.restore());
        assertEquals("恢复必须写回原值，且别块一条不少",
                "immersive.status=com.navi:", store.value);
    }

    @Test
    public void snapshotOfAnExistingEntryIsRestoredNotDeleted() {
        store.value = "immersive.navigation=com.old:";

        PolicyControlJournal journal = journal();
        assertEquals(PolicyControlJournal.APPLY_APPLIED, journal.apply());
        assertEquals("immersive.navigation=*:", store.value);

        assertEquals(PolicyControlJournal.RESTORE_DONE, journal.restore());
        assertEquals("原来那一条有值，恢复要写回那个值，不许删掉",
                "immersive.navigation=com.old:", store.value);
    }

    // ---------------- 2. 幂等 ----------------

    @Test
    public void restoreIsIdempotent() {
        store.value = "immersive.status=x:";
        PolicyControlJournal journal = journal();
        journal.apply();

        assertEquals(PolicyControlJournal.RESTORE_DONE, journal.restore());
        int writesAfterFirst = store.writes;

        assertEquals("第二次恢复必须报「没有账」",
                PolicyControlJournal.RESTORE_NONE, journal.restore());
        assertEquals("第二次恢复一次写入都不许发", writesAfterFirst, store.writes);
        assertEquals("immersive.status=x:", store.value);
    }

    @Test
    public void restoreOnACleanStateNeverWrites() {
        store.value = "immersive.status=x:";
        PolicyControlJournal journal = journal();

        assertEquals(PolicyControlJournal.RESTORE_NONE, journal.restore());
        assertEquals("没写过就恢复：一次写入都不许有", 0, store.writes);
        assertEquals("immersive.status=x:", store.value);
    }

    @Test
    public void applyTwiceDoesNotOverwriteTheSnapshotWithOurOwnValue() {
        store.value = "immersive.navigation=com.old:";
        PolicyControlJournal journal = journal();

        assertEquals(PolicyControlJournal.APPLY_APPLIED, journal.apply());
        assertEquals(PolicyControlJournal.APPLY_APPLIED, journal.apply());
        assertEquals(PolicyControlJournal.RESTORE_DONE, journal.restore());

        assertEquals("第二次 apply 不许把「我们自己写的值」当原值记下来，"
                        + "否则恢复时永远回不到用户原来的样子",
                "immersive.navigation=com.old:", store.value);
    }

    // ---------------- 3. 权限失败要诚实降级 ----------------

    @Test
    public void writeDeniedDegradesWithoutThrowing() {
        store.deny = true;              // 模拟没有 WRITE_SECURE_SETTINGS

        PolicyControlJournal journal = journal();
        assertEquals("写不进去必须如实报降级，不许假装成功",
                PolicyControlJournal.APPLY_DEGRADED, journal.apply());
        assertFalse(journal.isGlobalHideEffective());
        assertTrue("回滚也写不进去，账要留着等下次启动补", journal.isPending());
        assertNull("值一次都没变过", store.value);
    }

    @Test
    public void readFailureMeansWeMustNotWrite() {
        store.failRead = true;

        PolicyControlJournal journal = journal();
        assertEquals("读不出原值就不许写（否则恢复时会把别人的配置抹掉）",
                PolicyControlJournal.APPLY_UNAVAILABLE, journal.apply());
        assertEquals("一个字节都没写", 0, store.writes);
    }

    @Test
    public void silentRevertIsCaughtByReadBack() {
        store.acceptButIgnore = true;   // 系统接受了写入，但值没落地

        PolicyControlJournal journal = journal();
        assertEquals("写返回 true 但回读不符 → 判降级（只认回读）",
                PolicyControlJournal.APPLY_DEGRADED, journal.apply());
        assertFalse(journal.isGlobalHideEffective());
    }

    @Test
    public void nullStoreNeverThrows() {
        PolicyControlJournal journal = new PolicyControlJournal(
                null, SettingsStores.adapt(new StorageRepository(prefs)),
                KEY, NavImmersivePolicy.WILDCARD);
        assertEquals(PolicyControlJournal.APPLY_UNAVAILABLE, journal.apply());
        assertEquals(PolicyControlJournal.RESTORE_NONE, journal.restore());
        assertFalse(journal.isPending());
    }

    @Test
    public void journallessInstanceRefusesToWrite() {
        store.value = "immersive.status=x:";
        PolicyControlJournal journal = new PolicyControlJournal(
                store, null, KEY, NavImmersivePolicy.WILDCARD);
        assertEquals("没有账本就不写：写了以后恢复时拿不出原值，等于把导航栏交给我们却还不回去",
                PolicyControlJournal.APPLY_UNAVAILABLE, journal.apply());
        assertEquals("一个字节都没写", 0, store.writes);
        assertEquals("immersive.status=x:", store.value);
        assertEquals(PolicyControlJournal.RESTORE_NONE, journal.restore());
    }

    // ---------------- 4. 不越界：别块原样 ----------------

    @Test
    public void otherBlocksSurviveApplyAndRestore() {
        store.value = "immersive.status=com.navi:";
        PolicyControlJournal journal = journal();
        journal.apply();
        assertTrue("别块必须还在", store.value.contains("immersive.status=com.navi"));
        journal.restore();
        assertTrue("恢复后别块仍必须还在", store.value.contains("immersive.status=com.navi"));
    }

    @Test
    public void foreignChangeIsNotOverwrittenOnRestore() {
        store.value = "immersive.status=x:";
        PolicyControlJournal journal = journal();
        journal.apply();

        // 另一个应用在我们之后接管了这一条
        store.value = "immersive.status=x:immersive.navigation=com.other:";
        assertEquals("这一条已经被别人改过 → 跳过写回，账清掉",
                PolicyControlJournal.RESTORE_SKIPPED_FOREIGN, journal.restore());
        assertEquals("不许抹掉别人的配置",
                "immersive.status=x:immersive.navigation=com.other:", store.value);
        assertFalse(journal.isPending());
    }

    // ---------------- 5. 跨进程补账 ----------------

    @Test
    public void aFreshInstanceFinishesTheRestoreTheDeadProcessLeftBehind() {
        store.value = "immersive.status=x:";
        PolicyControlJournal first = journal();
        first.apply();
        // 进程在这里被杀了：没有 onDestroy、没有 restore

        PolicyControlJournal nextProcess = journal();
        assertEquals("新进程第一件事就是补账",
                PolicyControlJournal.RESTORE_DONE, nextProcess.restoreIfPending());
        assertEquals("immersive.status=x:", store.value);
        assertFalse(nextProcess.isPending());
    }

    @Test
    public void pendingSurvivesEvenWhenTheValueWasAlreadyRevertedByTheSystem() {
        store.value = "immersive.status=x:";
        journal().apply();
        // 系统自己把值改回去了，但账还在
        store.value = "immersive.status=x:";

        PolicyControlJournal nextProcess = journal();
        assertEquals("这一条已经不是我们写的了 → 跳过写回（不改别人），账清掉",
                PolicyControlJournal.RESTORE_SKIPPED_FOREIGN, nextProcess.restoreIfPending());
        assertEquals("immersive.status=x:", store.value);
    }

    @Test
    public void restoreFailureKeepsThePendingFlagForTheNextLaunch() {
        store.value = "immersive.status=x:";
        PolicyControlJournal journal = journal();
        journal.apply();

        store.deny = true;
        assertEquals("写不回去 → 报失败", PolicyControlJournal.RESTORE_FAILED, journal.restore());
        assertTrue("账要留着，下次启动再补", journal.isPending());

        store.deny = false;
        assertEquals("下一次能写了就补上", PolicyControlJournal.RESTORE_DONE, journal.restore());
        assertEquals("immersive.status=x:", store.value);
    }

    /**
     * 写入调用成功、但回读读不出时，**不能**当成「没落地」去回滚（4①）。
     */
    @Test
    public void writeLandedButUnverifiableStillRestoresLater() {
        store.value = "immersive.status=x:";
        store.failReadRightAfterWrite = true;

        assertEquals("回读确认不了 → 只报降级",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());
        assertTrue("写入确实落地了",
                store.value.contains("immersive.navigation=" + NavImmersivePolicy.WILDCARD));
        assertTrue("账必须留着",
                journalForDesired(NavImmersivePolicy.WILDCARD).isPending());

        store.failReadRightAfterWrite = false;
        assertEquals("读恢复后必须能正常还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired(NavImmersivePolicy.WILDCARD).restore());
        assertEquals("原值必须一字不差地回来", "immersive.status=x:", store.value);
    }

    /**
     * 回滚时别人已经改了这一条 → 不许按原值盖上去（4②，规则 5）。
     */
    @Test
    public void rollbackDoesNotOverwriteAForeignValue() {
        store.value = "immersive.status=x:immersive.navigation=com.orig:";
        assertTrue("首次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);

        store.denyRemaining = 1;
        store.value = "immersive.status=x:immersive.navigation=com.other:";
        assertEquals("写入被拒 → 降级",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired("com.a").apply());
        assertEquals("别人的配置必须原样留着，回滚不许覆盖",
                "immersive.status=x:immersive.navigation=com.other:", store.value);
    }

    /**
     * 上一轮已成功应用、本轮写入被接受却没落地且回读失败时，系统里是**上一轮**的值。
     * 恢复必须认得它，不能判成外来接管（第五处绕过）。
     */
    @Test
    public void reapplyUnverifiedAfterAPreviousApplyStillRestores() {
        store.value = "immersive.navigation=com.old:";
        assertTrue("第一次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);
        assertEquals("系统已是 *", "immersive.navigation=*:", store.value);

        // 第二次：写入被接受但没落地（值不变），且写后回读失败
        store.acceptButIgnore = true;
        store.failReadRightAfterWrite = true;
        assertEquals("确认不了 → 降级",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired("com.a").apply());
        assertTrue("账留着", journalForDesired("com.a").isPending());
        store.acceptButIgnore = false;
        store.failReadRightAfterWrite = false;
        int r = journalForDesired("com.a").restore();
        assertEquals("系统里是我们上一轮的值，必须正常还原，不能判外来",
                PolicyControlJournal.RESTORE_DONE, r);
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);
    }

    /**
     * 连续两次「落地未确认」且 desired 不同时，真值不能被后一轮挤掉（第七轮绕过 A）。
     *
     * <p>根因：候选值只有一个槽位，第二次未确认时把第一次的候选覆盖掉了。
     * 而第一次那个值恰恰可能才是系统里真正的值。
     */
    @Test
    public void twoUnverifiedAppliesInARowKeepEveryCandidate() {
        store.value = "immersive.navigation=com.old:";
        assertTrue("第一次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);

        // 两轮「写被接受但没落地、且回读失败」，desired 各不相同
        store.acceptButIgnore = true;
        store.failReadRightAfterWrite = true;
        assertEquals("第一轮未确认",
                PolicyControlJournal.APPLY_DEGRADED, journalForDesired("com.a").apply());
        assertEquals("第二轮未确认",
                PolicyControlJournal.APPLY_DEGRADED, journalForDesired("com.b").apply());
        assertEquals("系统里始终是上一轮的值", "immersive.navigation=*:", store.value);

        store.acceptButIgnore = false;
        store.failReadRightAfterWrite = false;
        assertEquals("两个候选都认得，必须正常还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("com.b").restore());
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);
    }

    /**
     * 确认落地之后，陈旧的候选必须收窄掉，否则会把真正的外来接管误认成自家
     * （第七轮绕过 B —— 这条比漏恢复更严重，它会抹掉别人的配置，违反规则 5）。
     */
    @Test
    public void aConfirmedApplyDropsStaleCandidatesSoForeignTakeoverIsRespected() {
        store.value = "immersive.navigation=com.old:";
        assertTrue("第一次应用成功",
                journalForDesired(NavImmersivePolicy.WILDCARD).apply()
                        == PolicyControlJournal.APPLY_APPLIED);

        // 第二轮：写被接受但没落地、回读失败 → 候选集合里多出 com.a
        store.acceptButIgnore = true;
        store.failReadRightAfterWrite = true;
        assertEquals("未确认 → 降级",
                PolicyControlJournal.APPLY_DEGRADED, journalForDesired("com.a").apply());

        // 第三轮：写成功且确认落地 → 候选必须收窄成 com.b
        store.acceptButIgnore = false;
        store.failReadRightAfterWrite = false;
        assertEquals("确认落地",
                PolicyControlJournal.APPLY_APPLIED, journalForDesired("com.b").apply());
        assertEquals("系统已是 com.b", "immersive.navigation=com.b:", store.value);

        // 别人后来把这一条改成了 *（正是第一轮的旧候选值）
        store.value = "immersive.navigation=*:";
        assertEquals("陈旧候选已被收窄，* 属于外来接管，必须跳过",
                PolicyControlJournal.RESTORE_SKIPPED_FOREIGN,
                journalForDesired("com.b").restore());
        assertEquals("别人的配置必须原样留着", "immersive.navigation=*:", store.value);
    }

    /**
     * 写入系统成功、但候选集合落盘失败（熄火断电 / commit 返回 false）时，
     * 盘上不能出现「pending 为真、候选为空」——那会让恢复把自家写入判成外来接管
     * （第八轮绕过的主场）。
     *
     * <p>关键在**顺序**：候选集合必须在写系统之前就落盘，而且必须预先含「写前旧值」。
     */
    @Test
    public void candidatesArePersistedBeforeTheSystemWriteSoAPowerCutStillRestores() {
        store.value = "immersive.navigation=com.old:";
        // 写入系统**之后**立刻断电：此后任何落盘都不生效
        store.onWrite = new Runnable() {
            @Override
            public void run() {
                prefs.setFrozen(true);
            }
        };

        assertEquals("写调用本身是成功的",
                PolicyControlJournal.APPLY_APPLIED,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());
        assertEquals("系统已被改成 *", "immersive.navigation=*:", store.value);

        // 断电恢复：盘上此刻是「写系统之前」那一份
        prefs.setFrozen(false);
        assertEquals("候选集合在写之前就落了盘，必须能正常还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired(NavImmersivePolicy.WILDCARD).restore());
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);
    }

    /**
     * 名单全部非法时 {@code valueOf} 返回空串，写出去就是 {@code key=:}。
     * 空串候选不能被当成「集合为空」而丢掉（第八轮绕过第二现场）。
     */
    @Test
    public void anEmptyValueIsARealCandidateNotAnEmptySet() {
        store.value = "immersive.status=x:immersive.navigation=com.old:";

        assertEquals("空串也是合法写入",
                PolicyControlJournal.APPLY_APPLIED,
                journalForDesired("").apply());
        assertEquals("系统里那一条成了空值",
                "immersive.status=x:immersive.navigation=:", store.value);

        assertEquals("空串候选必须认得，能正常还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("").restore());
        assertEquals("原值必须一字不差地回来",
                "immersive.status=x:immersive.navigation=com.old:", store.value);
    }

    /**
     * 读不出系统状态时，候选集合**不许被收窄**（第十处）。
     *
     * <p>{@code writeEntry} 的首读失败原本返回「确认没落地」，调用方据此把候选清空。
     * 但那一刻什么都没写、也什么都没证明：系统里可能仍是我们上一轮写的值。
     * 清空后恢复把它判成外来接管，原值永久丢失。
     */
    @Test
    public void aFailedReadBeforeWritingMustNotNarrowTheCandidates() {
        store.value = "immersive.navigation=com.old:";
        assertEquals("第一轮成功",
                PolicyControlJournal.APPLY_APPLIED,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());
        assertEquals("系统里是我们写的 *", "immersive.navigation=*:", store.value);

        // 这一轮所有读都失败：状态不明，什么都没写成
        store.failRead = true;
        assertEquals("读不出 → 降级",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired("com.a").apply());
        assertEquals("系统一个字都没动", "immersive.navigation=*:", store.value);

        store.failRead = false;
        assertEquals("候选没被收窄，* 仍认作自家 → 必须还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("com.a").restore());
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);
    }

    /**
     * 候选集合必须**一次**落盘。分两次写的话，断电落在两次 commit 之间，
     * 盘上只剩一半，写前旧值丢失（第九轮复核发现的第二个窗口）。
     */
    @Test
    public void theCandidateSetIsPersistedInASingleCommit() {
        store.value = "immersive.navigation=com.old:";
        assertEquals("第一轮成功",
                PolicyControlJournal.APPLY_APPLIED,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());

        // 第二轮：写系统成功那一刻断电，盘上必须已经是**完整**的候选集合
        store.onWrite = new Runnable() {
            @Override
            public void run() {
                prefs.setFrozen(true);
            }
        };
        journalForDesired("com.a").apply();
        prefs.setFrozen(false);
        store.onWrite = null;

        // 写系统之后、收窄之前，盘上必须同时有旧值与本轮新值 —— 一次 commit 写完
        assertEquals("旧值与新值必须在同一次落盘里",
                "*\ncom.a", prefs.getString("nav_policy_applied_candidates", ""));
        assertEquals("断电后仍能还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("com.a").restore());
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);
    }

    /**
     * 清账的两个键必须落在**同一次**落盘里（第十二处）。
     *
     * <p>{@code clearPending()} 原先写两次：先 {@code putBoolean(KEY_PENDING,false)}、
     * 再 {@code putString(KEY_APPLIED_CANDIDATES,"")}，与 {@code takeSnapshot()} 的
     * 「一次 putAll 写完」自相矛盾。断电落在两次 {@code commit()} 之间，盘上就只剩一半：
     * 只剩 pending=false 加旧候选，下一轮 {@code apply()} 会把旧候选当成自己写过的值，
     * 恢复时据此跳过真正的外来接管。
     *
     * <p>判据是<b>落盘批次</b>，不是读源码行号：替身按每次 {@code commit()} 记下这一批写了哪些键，
     * 两个键出现在同一批里才算原子。拆成两次写就会得到两批、本用例变红。
     */
    @Test
    public void clearingTheBooksPersistsBothKeysInASingleCommit() {
        store.value = "immersive.navigation=com.old:";
        assertEquals("第一轮成功",
                PolicyControlJournal.APPLY_APPLIED,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());

        int batchesBefore = prefs.commitBatches().size();
        assertEquals("恢复成功即清账",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired(NavImmersivePolicy.WILDCARD).restore());
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);

        List<Set<String>> batches = prefs.commitBatches();
        assertEquals("清账只允许一次落盘（拆成两次就留下半截账）",
                batchesBefore + 1, batches.size());
        Set<String> cleared = batches.get(batches.size() - 1);
        assertTrue("pending 与候选集合必须在同一批里写完，实际只写了 " + cleared,
                cleared.containsAll(Arrays.asList(PolicyControlJournal.KEY_PENDING,
                        PolicyControlJournal.KEY_APPLIED_CANDIDATES)));
        assertFalse("清完之后账上不该还留着 pending",
                journalForDesired(NavImmersivePolicy.WILDCARD).isPending());
        assertEquals("候选集合也要一起作废", "",
                prefs.getString(PolicyControlJournal.KEY_APPLIED_CANDIDATES, ""));
    }

    /**
     * 只有「写前那次读」失败时，也不许清空候选（第十一处，真 bug、可达）。
     *
     * <p><b>为什么只需一次失败读</b>：第二轮 {@code apply()} 时盘上 pending 已为真，
     * {@code takeSnapshot()} 被 {@code !isPending()} 短路跳过，于是 {@code store.read()}
     * 的**第一次**调用就是 {@code apply()} 里取「写前旧值」那一次。它失败 →
     * {@code oldValue = OLD_UNKNOWN}；随后的写入被拒 → {@code WRITE_NOT_LANDED}。
     * 这一刻什么都没证明，候选不许清空。
     *
     * <p>曾经这条用例多置了一次「下一次读也失败」：那会让 {@code writeEntry()} 的首读
     * 也失败、返回 {@code WRITE_STATE_UNKNOWN} 提前返回，用例实际守的是那条早退分支，
     */
    @Test
    public void aFailedReadBeforeTheWriteMustNotBeTreatedAsAForeignValue() {
        store.value = "immersive.navigation=com.old:";
        assertEquals("第一轮成功",
                PolicyControlJournal.APPLY_APPLIED,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());
        assertEquals("系统里是我们写的 *", "immersive.navigation=*:", store.value);

        // 只让「写前那次读」失败，之后的读正常；写入被拒。
        store.failNextRead = true;
        store.deny = true;
        assertEquals("写被拒 → 降级",
                PolicyControlJournal.APPLY_DEGRADED,
                journalForDesired("com.a").apply());
        assertEquals("系统一个字都没动", "immersive.navigation=*:", store.value);
        assertEquals("读不出时**不许**把已有候选清空：* 是我们上一轮写的",
                "*\ncom.a",
                prefs.getString(PolicyControlJournal.KEY_APPLIED_CANDIDATES, ""));

        store.deny = false;
        assertEquals("读不出不等于「不是我们的」，* 仍在候选里 → 必须还原",
                PolicyControlJournal.RESTORE_DONE,
                journalForDesired("com.a").restore());
        assertEquals("原值必须一字不差地回来", "immersive.navigation=com.old:", store.value);
    }

    /**
     * 账没落成盘时**不许**写系统。
     *
     * <p>{@code KEY_PENDING} 没写进去而系统已经被改了，就等于改动无人认领：
     * 进程被杀后再没人知道该恢复什么，导航栏永久消失。
     */
    @Test
    public void aFailedJournalWriteMustAbortBeforeTouchingTheSystem() {
        store.value = "immersive.navigation=com.old:";
        prefs.setFrozen(true);          // 账本一次都写不进去
        prefs.setSilentFailure(false);  // 且如实报告失败（真实的 commit 返回 false）

        assertEquals("账落不了盘 → 放弃本次写入",
                PolicyControlJournal.APPLY_UNAVAILABLE,
                journalForDesired(NavImmersivePolicy.WILDCARD).apply());
        assertEquals("系统必须一个字都没动", "immersive.navigation=com.old:", store.value);
        assertEquals("一次写入都不该发出", 0, store.writes);
        assertEquals("也不该留下 pending", false,
                journalForDesired(NavImmersivePolicy.WILDCARD).isPending());
    }
}
