package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * 三件事分开测：
 * <ol>
 *   <li><b>写入</b>：开关开着 → 系统里出现 {@code immersive.status=*}，
 *       且导航栏那一条与别人写的块一个字都不许动；</li>
 *   <li><b>恢复</b>：开关关着 / 服务销毁 → 状态栏那一条还原，别块留着；
 *       恢复是幂等的（第二次一次都不写）；</li>
 *   <li><b>三态</b>：还没试过 / 已生效 / 不可用，各自由<b>真实的写入结局</b>决定，
 *       不是由权限查询推断。</li>
 * </ol>
 *
 * <p><b>还有一条与导航栏那半的隔离</b>：两半写同一个系统键、各有各的账。
 * 若账本共用一套键名，后写的一份会把前一份覆盖掉——那就变成「恢复时拿错本钱」，
 * 最坏的结果是其中一条永久留着。本文件末段用同一份存储跑两个开关来钉住这条。
 */
public class StatusBarImmersiveSwitchTest {

    private FakeNavPolicyStore store;

    private InMemorySharedPreferences prefs;

    /** 门开的能力门：模拟 API 28 的车机（这套机制存在）。 */
    private static final ICapabilityGate OPEN_GATE = CapabilityGate.forTest(28);

    @Before
    public void setUp() {
        store = new FakeNavPolicyStore();
        prefs = new InMemorySharedPreferences();
    }

    private ISettingsStore storage() {
        return SettingsStores.adapt(new StorageRepository(prefs));
    }

    private StatusBarImmersiveSwitch switcher() {
        return new StatusBarImmersiveSwitch(store, storage(), OPEN_GATE);
    }

    /** 把开关拨到指定状态（生产里由设置页做，这里直接落盘）。 */
    private void setEnabled(boolean enabled) {
        assertTrue("开关落盘必须成功", new StatusBarHideSettings(storage()).setEnabled(enabled));
    }

    // ---------------- 1. 写入 ----------------

    @Test
    public void enablingWritesTheStatusEntryAndKeepsEveryOtherBlock() {
        store.value = "immersive.navigation=com.navi:";
        setEnabled(true);

        assertEquals("开关开着就必须真的写进系统设置",
                StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());

        assertTrue("我们那一条必须写进去",
                store.value.contains("immersive.status=" + NavImmersivePolicy.WILDCARD));
        assertTrue("同一个串里别人的块一个字都不许动",
                store.value.contains("immersive.navigation=com.navi"));
    }

    @Test
    public void weWriteTheWholeEntryNotASecondStringBuilder() {
        setEnabled(true);
        switcher().sync();

        // 判据是「写出去的字节由 NavImmersivePolicy 决定」：单独拼一份就会与它不一致。
        // 比对**整串里的那一条**（含键名），而不是 valueOf 的返回值——后者只返回值部分。
        assertEquals("写进去的那一条必须与 STATUS_MASK 逐字相同",
                NavImmersivePolicy.STATUS_MASK + ":", store.value);
        assertTrue("STATUS_MASK 必须由键常量拼出来，不许另写字面量",
                NavImmersivePolicy.STATUS_MASK.startsWith(NavImmersivePolicy.KEY_STATUS));
    }

    @Test
    public void theStatusEntryDoesNotTouchTheNavigationEntry() {
        store.value = "immersive.navigation=*:";
        setEnabled(true);
        switcher().sync();

        assertEquals("导航栏那一条必须原样留着（两半是两个独立开关）",
                "*", NavImmersivePolicy.valueOf(store.value, NavImmersivePolicy.KEY_NAVIGATION));
    }

    // ---------------- 2. 恢复 ----------------

    @Test
    public void disablingRestoresTheOriginalValueExactly() {
        store.value = "immersive.status=com.old:immersive.navigation=*:";
        setEnabled(true);
        switcher().sync();

        setEnabled(false);
        assertEquals("关掉开关就必须还原",
                StatusBarImmersiveSwitch.SWITCH_RESTORED, switcher().sync());
        // 比对逐条的值，不比整串的顺序：replaceInto 按「先删后加」实现，我们那一条会排到末尾。
        assertEquals("原值必须一字不差地回来",
                "com.old",
                NavImmersivePolicy.valueOf(store.value, NavImmersivePolicy.KEY_STATUS));
        assertEquals("别块一条都不许少",
                "*", NavImmersivePolicy.valueOf(store.value, NavImmersivePolicy.KEY_NAVIGATION));
    }

    @Test
    public void aKeyThatNeverExistedIsDeletedNotBlanked() {
        assertNull("本来就没有这个键", store.value);
        setEnabled(true);
        switcher().sync();
        assertEquals("写了之后系统里就该有我们那一条",
                "immersive.status=*:", store.value);

        setEnabled(false);
        switcher().sync();
        assertNull("原本没有这个键 → 恢复是删键，不是写空串", store.value);
    }

    @Test
    public void restoreIsIdempotentSoTheDestroyPathCanRunTwice() {
        store.value = "immersive.navigation=*:";
        setEnabled(true);
        switcher().sync();

        setEnabled(false);
        switcher().sync();
        int writesAfterFirst = store.writes;

        assertEquals("第二次同步必须报「没有账」",
                StatusBarImmersiveSwitch.SWITCH_RESTORED, switcher().sync());
        assertEquals("第二次一次写入都不许发（服务销毁路径可能走两遍）",
                writesAfterFirst, store.writes);
        assertEquals("immersive.navigation=*:", store.value);
    }

    @Test
    public void restoringWhileDisabledAndCleanNeverWrites() {
        store.value = "immersive.navigation=*:";
        assertEquals(StatusBarImmersiveSwitch.SWITCH_RESTORED, switcher().sync());
        assertEquals("没开过就同步：一次写入都不许有", 0, store.writes);
        assertEquals("immersive.navigation=*:", store.value);
    }

    // ---------------- 3. 三态 ----------------

    @Test
    public void freshInstallReportsUnknownNotUnavailable() {
        StatusBarImmersiveSwitch fresh = switcher();
        assertEquals("还没试过 → MODE_UNKNOWN（此时任何断言都是猜的）",
                StatusBarHideSettings.MODE_UNKNOWN, fresh.mode());
        assertFalse("首次装机不许出现「不可用」字样", fresh.isUnavailable());
    }

    @Test
    public void aSuccessfulWriteIsRecordedAsApplied() {
        setEnabled(true);
        assertEquals(StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());

        StatusBarImmersiveSwitch after = switcher();
        assertEquals("写成了就如实记成已生效", StatusBarHideSettings.MODE_APPLIED, after.mode());
        assertFalse(after.isUnavailable());
    }

    @Test
    public void aDeniedWriteDegradesToUnavailableInsteadOfPretendingSuccess() {
        store.deny = true;              // 模拟没有 WRITE_SECURE_SETTINGS
        setEnabled(true);

        assertEquals("写不进去必须如实报不可用，不许假装成功",
                StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE, switcher().sync());
        assertTrue("结局要落盘，设置页下次打开还得这么说",
                switcher().isUnavailable());
        assertNull("值一次都没变过", store.value);
    }

    @Test
    public void aFailingStoreNeverThrows() {
        setEnabled(true);
        StatusBarImmersiveSwitch broken = new StatusBarImmersiveSwitch(null, storage(), OPEN_GATE);
        assertEquals("没有 store 时不许崩，也不许当成成功",
                StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE, broken.sync());
    }

    @Test
    public void aNullStorageRefusesToWriteAnything() {
        store.value = "immersive.navigation=*:";
        StatusBarImmersiveSwitch noStorage = new StatusBarImmersiveSwitch(store, null, OPEN_GATE);

        // 没有落盘存储就没有开关的值（读出来是出厂默认「关」），于是这一步只是还原
        assertEquals(StatusBarImmersiveSwitch.SWITCH_RESTORED, noStorage.sync());
        assertEquals("没有账本就不许写系统设置", 0, store.writes);
        assertEquals("immersive.navigation=*:", store.value);
    }

    // ---------------- 4. 四条路径 ----------------

    /**
     * 路径 1（用户拨开关）与路径 2（服务销毁）：反复 sync 必须收敛，不许「先还原再重藏」。
     *
     * <p>没有「已收敛」这条短路的话，服务每次销毁都会让状态栏闪一下，还平白多写闪存。
     */
    @Test
    public void repeatedSyncWhileEnabledConvergesWithoutRewriting() {
        store.value = "immersive.navigation=*:";
        setEnabled(true);
        assertEquals(StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());
        int writesAfterFirst = store.writes;

        assertEquals("再同步一次仍是已生效",
                StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());
        assertEquals("已收敛就必须一次都不再写（否则状态栏会闪、闪存白耗）",
                writesAfterFirst, store.writes);
        assertEquals("immersive.navigation=*:immersive.status=*:", store.value);
    }

    /**
     * 路径 3（进程被杀）与路径 4（熄火断电）：账在盘上，新进程的第一次 sync 必须认领它。
     *
     * <p>这里模拟「开着 → 进程被杀（没走 onDestroy）→ 下次上电（开关仍是开的）→ 后来关掉」。
     * 新进程第一步必须把上一次的账认出来（已收敛就不再重写），此后关开关必须真的还原。
     */
    @Test
    public void aFreshProcessFinishesTheAccountTheDeadProcessLeftBehind() {
        store.value = "immersive.status=com.old:";
        setEnabled(true);
        switcher().sync();
        // 进程在这里被杀了：没有 onDestroy、没有还原

        StatusBarImmersiveSwitch nextProcess = switcher();
        assertEquals("新进程第一件事就是把上一次的账认领掉（已收敛 → 不再重写）",
                StatusBarImmersiveSwitch.SWITCH_APPLIED, nextProcess.sync());
        assertEquals("系统里那一条仍是我们写下的", "*",
                NavImmersivePolicy.valueOf(store.value, NavImmersivePolicy.KEY_STATUS));

        setEnabled(false);
        assertEquals("随后关掉开关，必须真的还原",
                StatusBarImmersiveSwitch.SWITCH_RESTORED, switcher().sync());
        assertEquals("原值必须一字不差地回来", "immersive.status=com.old:", store.value);
    }

    /**
     * 上一轮写入失败（没落地）但留有账时，下一次 sync 必须先把旧账平掉再重新武装。
     *
     * <p><b>顺序不能反</b>：反了新一次快照会把「我们自己上次写的值」当成用户原值。
     */
    @Test
    public void aPreviouslyUnverifiedWriteIsSettledBeforeRearming() {
        store.value = "immersive.navigation=*:";
        store.failReadRightAfterWrite = true;
        setEnabled(true);
        assertEquals("回读确认不了 → 报不可用",
                StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE, switcher().sync());
        assertTrue("但写入确实落地了",
                store.value.contains("immersive.status=" + NavImmersivePolicy.WILDCARD));
        assertTrue("账留着", switcher().isPending());

        store.failReadRightAfterWrite = false;
        assertEquals("读恢复后同步一次必须变成已生效",
                StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());

        setEnabled(false);
        assertEquals("随后还原必须一字不差", StatusBarImmersiveSwitch.SWITCH_RESTORED,
                switcher().sync());
        assertEquals("immersive.navigation=*:", store.value);
    }

    // ---------------- 5. 与导航栏那半的隔离 ----------------

    /**
     * 两半写同一个系统键、各有各的账：谁先谁后都必须能各自还原。
     *
     * <p><b>这条是本轮最重要的隔离断言</b>：账本共用一套键名的话，后写的一份会把前一份覆盖，
     * 结果就是「恢复时拿错本钱」——原值永回不去，状态栏或导航栏永久留着我们写过的值。
     */
    @Test
    public void theTwoHalvesKeepSeparateAccounts() {
        store.value = "immersive.status=com.old-status:immersive.navigation=com.old-nav:";

        PolicyControlJournal nav = new PolicyControlJournal(store, storage(),
                NavImmersivePolicy.KEY_NAVIGATION, NavImmersivePolicy.WILDCARD);
        assertEquals(PolicyControlJournal.APPLY_APPLIED, nav.apply());

        // 状态栏那半（本轮，账在 status_ 前缀）
        setEnabled(true);
        assertEquals(StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());

        assertTrue("两半都该在系统里",
                store.value.contains("immersive.navigation=*"));
        assertTrue(store.value.contains("immersive.status=*"));

        // 先还原状态栏，导航栏那一条一个字都不许动
        setEnabled(false);
        assertEquals(StatusBarImmersiveSwitch.SWITCH_RESTORED, switcher().sync());
        assertEquals("com.old-status", NavImmersivePolicy.valueOf(store.value,
                NavImmersivePolicy.KEY_STATUS));
        assertEquals("导航栏那半仍在生效，不许被连带还原", "*",
                NavImmersivePolicy.valueOf(store.value, NavImmersivePolicy.KEY_NAVIGATION));

        // 再还原导航栏，两半都回到原样
        assertEquals(PolicyControlJournal.RESTORE_DONE, nav.restore());
        assertEquals("com.old-status", NavImmersivePolicy.valueOf(store.value,
                NavImmersivePolicy.KEY_STATUS));
        assertEquals("com.old-nav", NavImmersivePolicy.valueOf(store.value,
                NavImmersivePolicy.KEY_NAVIGATION));
    }

    /**
     * 状态栏那半的账不许写进导航栏那半的键名里。
     *
     * <p>判据是<b>落盘的实际键名</b>，不是读源码行号。
     */
    @Test
    public void theStatusJournalNeverWritesIntoTheNavigationKeys() {
        store.value = "immersive.navigation=*:";
        setEnabled(true);
        switcher().sync();

        assertNull("导航栏那半的原值键必须仍是空的（两笔账不能共用）",
                prefs.getString(PolicyControlJournal.KEY_ORIGINAL, null));
        assertEquals("状态栏那半的账必须落在带前缀的键上", "",
                prefs.getString(StatusBarImmersiveSwitch.JOURNAL_PREFIX
                        + PolicyControlJournal.KEY_ORIGINAL, "missing"));
        assertTrue("状态栏那半必须真的写下了一笔 pending",
                prefs.getBoolean(StatusBarImmersiveSwitch.JOURNAL_PREFIX
                        + PolicyControlJournal.KEY_PENDING, false));
    }

    /**
     * 前缀必须非空。
     *
     * <p>空串就等于又和导航栏共用一套键名，那正是本节要防的事。
     */
    @Test
    public void theJournalPrefixMustNotEmpty() {
        assertFalse("前缀不许是空的",
                StatusBarImmersiveSwitch.JOURNAL_PREFIX == null
                        || StatusBarImmersiveSwitch.JOURNAL_PREFIX.isEmpty());
    }


    /**
     * 门关（API 19，本机没有 {@code policy_control} 机制）：<b>不发起任何新写入</b>。
     *
     * <p>这是 BUG-05 的根因修复——不是「写了再解释没生效」，而是从源头不写。
     * 判据是假设置源的写次数：开关拨到「开」这个动作本身不许让系统键有任何变化。
     */
    @Test
    public void aClosedGateNeverStartsANewWrite() {
        store.value = "immersive.navigation=com.navi:";
        setEnabled(true);                       // 用户拨开了开关

        assertEquals("门关时不许假装成功",
                StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE,
                new StatusBarImmersiveSwitch(store, storage(), CapabilityGate.forTest(19)).sync());
        assertEquals("门关时一次写入都不许发", 0, store.writes);
        assertEquals("系统里那一条一个字都不许动",
                "immersive.navigation=com.navi:", store.value);
    }

    /**
     * 门关时<b>历史留下的账仍要还</b>：不还就是把系统永久留在一个没人读的状态里。
     *
     * 盘上确实可能有一笔 pending。门关只该拦「发起新写入」，不该拦「把旧的交还回去」。
     * 没账时它一次都不写（幂等），有账时它必须原值还回。
     */
    @Test
    public void aClosedGateStillPaysBackTheOldAccount() {
        store.value = "immersive.status=com.old:";
        setEnabled(true);
        assertEquals(StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());
        assertTrue("先确认账真的留下了", switcher().isPending());
        int writesBefore = store.writes;

        setEnabled(false);
        assertEquals("门关时用户关掉开关：仍要如实报不可用",
                StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE,
                new StatusBarImmersiveSwitch(store, storage(), CapabilityGate.forTest(19)).sync());
        assertEquals("原值必须还回去（不然状态栏永久留在我们写过的状态）",
                "com.old", NavImmersivePolicy.valueOf(store.value,
                        NavImmersivePolicy.KEY_STATUS));
        assertFalse("账必须清掉", switcher().isPending());
        assertTrue("是「还账」写了一次，不是又写了一笔新的", store.writes > writesBefore);
    }

    /** 门关且盘上没账时，一次写入都不发（幂等还原不许变成空写）。 */
    @Test
    public void aClosedGateWithNoAccountWritesNothing() {
        store.value = "immersive.navigation=com.navi:";
        assertEquals(StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE,
                new StatusBarImmersiveSwitch(store, storage(), CapabilityGate.forTest(19)).sync());
        assertEquals("没账还的时候一次都不许写", 0, store.writes);
    }

    /**
     * 门开时行为与加门之前完全一致：写入、回读确认、落盘结局都不变。
     *
     * <p>这条守的是「门只是多一道前置判定，不改变门开时的既有语义」。
     */
    @Test
    public void anOpenGateKeepsTheOriginalBehaviour() {
        store.value = "immersive.navigation=com.navi:";
        setEnabled(true);

        assertEquals(StatusBarImmersiveSwitch.SWITCH_APPLIED, switcher().sync());
        assertTrue("我们那一条必须写进去",
                store.value.contains("immersive.status=" + NavImmersivePolicy.WILDCARD));
        assertTrue("同一个串里别人的块一个字都不许动",
                store.value.contains("immersive.navigation=com.navi"));
        assertEquals("写成了就如实记成已生效",
                StatusBarHideSettings.MODE_APPLIED, switcher().mode());
    }

    /** 门关时如实报「本机系统版本没有这个机制」，不拿「版本较低」敷衍。 */
    @Test
    public void aClosedGateReportsTheMissingMechanism() {
        ICapabilityGate closed = CapabilityGate.forTest(19);
        assertFalse("API 19 上这套机制不存在",
                closed.can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
        String reason = closed.reasonOf(ICapabilityGate.FEATURE_IMMERSIVE_POLICY);
        assertTrue("反面文案要如实说机制缺失：" + reason,
                reason.contains("本机系统版本没有这个机制"));
        assertFalse("不许拿「版本较低」当理由：" + reason, reason.contains("版本较低"));
    }

    /** 门开的三档（21 / 22 / 28）都要放行，且给正向文案。 */
    @Test
    public void everyVersionAtOrAboveTheMechanismThresholdIsOpen() {
        for (int sdk : new int[]{21, 22, 28}) {
            ICapabilityGate gate = CapabilityGate.forTest(sdk);
            assertTrue("API " + sdk + " 上这套机制应存在",
                    gate.can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
            assertTrue(gate.reasonOf(ICapabilityGate.FEATURE_IMMERSIVE_POLICY)
                    .contains("支持"));
        }
    }
}
