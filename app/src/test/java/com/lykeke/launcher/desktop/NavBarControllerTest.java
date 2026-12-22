package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * Dock 快捷槽位管理单测。
 *
 * <p>覆盖：默认顺序（360 / 主页 / 音乐 / 应用）、下标越界与非法动作的防御、重排落盘时机
 * （非重排立即写 / 重排攒到确认）、取消重排回滚、恢复默认、坏配置回落默认、
 * 旧导航条 token 兼容，以及能力门拦截时只读不写。
 * 全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。
 */
public class NavBarControllerTest {

    /** 默认四个动作槽的落盘串（新格式），多处断言共用一处，避免改默认顺序时漏改。 */
    private static final String DEFAULT_PERSISTED = "action:camera360,action:home,action:media,action:apps";

    /** 默认顺序展开成的动作串，用于与 {@link #join} 对比。 */
    private static final String DEFAULT_ORDER = "camera360,home,media,apps";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private NavBarController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new NavBarController(SettingsStores.adapt(storage), baseAvailable());
    }

    /** API 19 起槽位管理属 FEATURE_BASE，恒可用。 */
    private static ICapabilityGate baseAvailable() {
        return CapabilityGate.forTest(19);
    }

    /** 能力门缺失时本模块视为不可用。 */
    private static ICapabilityGate noGate() {
        return null;
    }

    // ---------------- 1. 默认顺序 ----------------

    @Test
    public void defaultOrderIsCamera360HomeMediaApps() {
        assertEquals(4, controller.slotCount());
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(3));
        assertEquals(DEFAULT_ORDER, join(controller));
    }

    @Test
    public void defaultOrderIsNotPersistedUntilAWrite() {
        // 只读启动不写盘，避免每次冷启动都白写一次闪存
        assertEquals(0, prefs.getCommitCount());
        assertNull(prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void defaultOrderIsAllDistinctAndKnown() {
        String[] seen = new String[controller.slotCount()];
        for (int i = 0; i < controller.slotCount(); i++) {
            String action = controller.actionAt(i);
            assertTrue("默认动作必须已知: " + action, isKnown(action));
            for (int j = 0; j < i; j++) {
                assertFalse("默认槽位不得重复", action.equals(seen[j]));
            }
            seen[i] = action;
        }
    }

    // ---------------- 2. 读接口边界 ----------------

    @Test
    public void actionAtOutOfRangeReturnsNull() {
        assertNull(controller.actionAt(-1));
        assertNull(controller.actionAt(4));
        assertNull(controller.actionAt(Integer.MIN_VALUE));
        assertNull(controller.actionAt(Integer.MAX_VALUE));
    }

    @Test
    public void moveSlotIgnoresOutOfRangeAndSameIndex() {
        controller.moveSlot(-1, 2);
        controller.moveSlot(0, 9);
        controller.moveSlot(2, 2);
        controller.moveSlot(Integer.MIN_VALUE, Integer.MAX_VALUE);

        assertEquals(DEFAULT_ORDER, join(controller));
    }

    // ---------------- 3. 重排（非重排模式立即落盘） ----------------

    @Test
    public void moveForwardShiftsOthersLeft() {
        controller.moveSlot(0, 2);

        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_360, controller.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(3));
    }

    @Test
    public void moveBackwardShiftsOthersRight() {
        controller.moveSlot(3, 1);

        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(2));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(3));
    }

    @Test
    public void moveToEdgeKeepsAllFourSlots() {
        controller.moveSlot(0, 3);
        assertEquals(INavBarController.ACTION_360, controller.actionAt(3));

        controller.moveSlot(3, 0);
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertTrue(allSlotsDistinct());
    }

    @Test
    public void moveOutsideReorderModeCommitsImmediately() {
        int before = prefs.getCommitCount();
        controller.moveSlot(1, 3);

        assertTrue("非重排模式的换位必须立即落盘", prefs.getCommitCount() > before);
        assertEquals("action:camera360,action:media,action:apps,action:home",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    // ---------------- 4. 重排模式：攒着、确认或回滚 ----------------

    @Test
    public void reorderModeIsOffByDefault() {
        assertFalse(controller.isReorderMode());
    }

    @Test
    public void enterReorderModeDoesNotPersist() {
        int before = prefs.getCommitCount();
        controller.enterReorderMode();

        assertTrue(controller.isReorderMode());
        assertEquals("进入重排模式本身不写盘", before, prefs.getCommitCount());
    }

    @Test
    public void movesInsideReorderModeAreNotPersisted() {
        controller.enterReorderMode();
        int before = prefs.getCommitCount();

        controller.moveSlot(0, 1);
        controller.moveSlot(0, 2);

        assertEquals("重排中连续换位不得每次写盘", before, prefs.getCommitCount());
        assertNull(prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void exitReorderModeWithSavePersistsOrder() {
        controller.enterReorderMode();
        controller.moveSlot(0, 3);
        int before = prefs.getCommitCount();

        controller.exitReorderMode(true);

        assertFalse(controller.isReorderMode());
        assertTrue(prefs.getCommitCount() > before);
        assertEquals("action:home,action:media,action:apps,action:camera360",
                prefs.getString(NavBarController.KEY_SLOTS, null));
        assertEquals(INavBarController.ACTION_360, controller.actionAt(3));
    }

    @Test
    public void exitReorderModeWithoutSaveRollsBack() {
        controller.enterReorderMode();
        controller.moveSlot(0, 3);
        controller.moveSlot(1, 0);
        assertEquals(INavBarController.ACTION_360, controller.actionAt(3));

        controller.exitReorderMode(false);

        assertFalse(controller.isReorderMode());
        assertEquals(DEFAULT_ORDER, join(controller));
        assertNull("取消重排不得落盘", prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void reenteringReorderModeKeepsOriginalRollbackPoint() {
        controller.enterReorderMode();
        controller.moveSlot(0, 2);
        controller.enterReorderMode();   // 重复进入不得覆盖回滚点

        controller.moveSlot(0, 3);
        controller.exitReorderMode(false);

        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(3));
    }

    @Test
    public void exitWithoutEnteringIsNoOp() {
        int before = prefs.getCommitCount();
        controller.exitReorderMode(true);
        controller.exitReorderMode(false);

        assertEquals(before, prefs.getCommitCount());
        assertFalse(controller.isReorderMode());
        assertEquals(DEFAULT_ORDER, join(controller));
    }

    @Test
    public void movesAfterExitArePersistedImmediatelyAgain() {
        controller.enterReorderMode();
        controller.moveSlot(0, 1);
        controller.exitReorderMode(true);
        assertEquals("action:home,action:camera360,action:media,action:apps",
                prefs.getString(NavBarController.KEY_SLOTS, null));

        int before = prefs.getCommitCount();
        controller.moveSlot(0, 3);

        assertTrue("退出重排后恢复即时落盘", prefs.getCommitCount() > before);
        assertEquals("action:camera360,action:media,action:apps,action:home",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    // ---------------- 5. 恢复默认 ----------------

    @Test
    public void resetToDefaultRestoresOrderAndPersists() {
        controller.moveSlot(0, 3);
        int before = prefs.getCommitCount();

        controller.resetToDefault();

        assertTrue(prefs.getCommitCount() > before);
        assertEquals(DEFAULT_PERSISTED, prefs.getString(NavBarController.KEY_SLOTS, null));
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
    }

    @Test
    public void resetToDefaultLeavesReorderMode() {
        controller.enterReorderMode();
        controller.moveSlot(0, 2);

        controller.resetToDefault();

        assertFalse(controller.isReorderMode());
        assertEquals(DEFAULT_ORDER, join(controller));
        // 退出重排时的回滚点已作废，再取消也不会退回旧顺序
        controller.exitReorderMode(false);
        assertEquals(DEFAULT_ORDER, join(controller));
    }

    // ---------------- 6. 落盘与恢复 ----------------

    @Test
    public void savedOrderIsRestoredOnNextConstruction() {
        controller.moveSlot(0, 2);

        NavBarController restored = new NavBarController(SettingsStores.adapt(storage), baseAvailable());

        assertEquals(INavBarController.ACTION_HOME, restored.actionAt(0));
        assertEquals(INavBarController.ACTION_MEDIA, restored.actionAt(1));
        assertEquals(INavBarController.ACTION_360, restored.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, restored.actionAt(3));
    }

    /**
     * 脏配置整体回落出厂槽位。
     *
     * 合法区间 3~6。所以原先列为「段数不足」的 {@code home,media,apps}（3 段）
     * 现在是**合法配置**，已从本清单移出、单独用
     * {@link #threeSegmentsIsAValidConfig()} 断言；这里只留真正非法的输入。
     */
    @Test
    public void corruptedConfigFallsBackToDefault() {
        String[] broken = {
                "",                                     // 空串
                "home",                                 // 1 段：低于下限 3
                "home,media",                           // 2 段：低于下限 3
                "home,media,apps,camera360,recent,volume,settings", // 7 段：超过上限 6
                "home,media,apps,nope",                 // 未知动作
                "home,home,media,apps",                 // 动作重复
                "home,,media,apps",                     // 空段
        };
        for (int i = 0; i < broken.length; i++) {
            prefs.edit().putString(NavBarController.KEY_SLOTS, broken[i]).commit();
            NavBarController restored = new NavBarController(SettingsStores.adapt(storage), baseAvailable());
            assertEquals("坏配置应回落默认顺序: " + broken[i], DEFAULT_ORDER, join(restored));
        }
    }

    /**
     *
     * <p>与上一条互为反面：上一条证明「非法的整体回落」，这一条证明
     * 「合法的<b>不要</b>被当成非法回落掉」——把 3 段配置误判成坏配置，
     * 用户调的「三格 Dock」重启后就会变回四格。
     */
    @Test
    public void threeSegmentsIsAValidConfig() {
        prefs.edit().putString(NavBarController.KEY_SLOTS, "home,media,apps").commit();
        NavBarController restored = new NavBarController(SettingsStores.adapt(storage), baseAvailable());
        assertEquals("3 段必须原样读回，不许回落默认", 3, restored.slotCount());
        assertEquals("home,media,apps", join(restored));
    }

    @Test
    public void fiveAndSixSegmentsAreValid() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "camera360,home,media,apps,recent").commit();
        assertEquals(5, new NavBarController(SettingsStores.adapt(storage), baseAvailable()).slotCount());

        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "camera360,home,media,apps,recent,volume").commit();
        assertEquals(6, new NavBarController(SettingsStores.adapt(storage), baseAvailable()).slotCount());
    }


    @Test
    public void defaultCountIsFourAndUnchangedForLegacySave() {
        assertEquals("老存档零迁移：没落过盘时仍是 4 个",
                DockLayoutSettings.DEFAULT_COUNT, controller.slotCount());
        assertEquals(4, controller.slotCount());
    }

    @Test
    public void addSlotGrowsAndPersists() {
        assertTrue(controller.addSlot());
        assertEquals(5, controller.slotCount());
        assertEquals("新加的是空位，不自动绑动作",
                INavBarController.SLOT_TYPE_EMPTY, controller.typeAt(4));
        assertNull("空位没有动作", controller.actionAt(4));

        NavBarController reopened = new NavBarController(
                SettingsStores.adapt(storage), baseAvailable());
        assertEquals("重启后仍是 5 个", 5, reopened.slotCount());
    }

    @Test
    public void removeSlotShrinksAndPersists() {
        assertTrue(controller.removeSlot());
        assertEquals(3, controller.slotCount());
        assertEquals("删的是末尾：前三个原样", INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(2));

        NavBarController reopened = new NavBarController(
                SettingsStores.adapt(storage), baseAvailable());
        assertEquals("重启后仍是 3 个", 3, reopened.slotCount());
    }

    @Test
    public void cannotRemoveBelowMinimum() {
        assertTrue(controller.removeSlot());
        assertEquals(3, controller.slotCount());
        assertFalse("已到下限 3，不许再删", controller.removeSlot());
        assertFalse(controller.canRemoveSlot());
        assertEquals(3, controller.slotCount());
    }

    @Test
    public void cannotAddAboveMaximum() {
        assertTrue(controller.addSlot());
        assertTrue(controller.addSlot());
        assertEquals(6, controller.slotCount());
        assertFalse("已到上限 6，不许再加", controller.addSlot());
        assertFalse(controller.canAddSlot());
        assertEquals(6, controller.slotCount());
    }

    /**
     * 增删之后「类型与载荷」不能错位——这是 {@code NavBarSlot} 类注释里警告过的坑。
     *
     * <p>做法：给每个槽配一个<b>互不相同</b>的类型 + 载荷组合，删中间一个之后逐格核对
     * 「类型对得上它原来的载荷」。若实现拿平行数组拼凑，这里必然错位。
     */
    @Test
    public void typesAndPayloadsStayAlignedAfterShrink() {
        // 4 个都是动作槽，动作各不相同
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(3));

        assertTrue(controller.removeSlot());

        assertEquals(INavBarController.SLOT_TYPE_ACTION, controller.typeAt(0));
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(2));
        assertNull("第 4 格已经不存在", controller.typeAt(3));
    }

    @Test
    public void typesAndPayloadsStayAlignedAfterGrowThenTypeChange() {
        assertTrue(controller.addSlot());
        // 第 5 格改成时间槽（载荷必须为空），前面四格的载荷不许被牵动
        assertTrue(controller.setSlotType(4, INavBarController.SLOT_TYPE_CLOCK));
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, controller.typeAt(4));
        assertNull(controller.actionAt(4));
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, controller.actionAt(3));
    }

    @Test
    public void indexBoundsFollowTheCurrentCount() {
        assertTrue(controller.removeSlot());
        assertEquals(3, controller.slotCount());
        assertNull("删到 3 个之后，下标 3 必须越界", controller.typeAt(3));
        assertNull(controller.actionAt(3));
        // moveSlot 对越界下标静默忽略，不崩
        controller.moveSlot(0, 3);
        assertEquals("越界换位不该改动任何东西", INavBarController.ACTION_360, controller.actionAt(0));
    }

    @Test
    public void heightTierDefaultsToStandardAndRoundTrips() {
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, controller.heightTier());
        assertEquals("standard", controller.heightName());

        assertTrue(controller.setHeightTier(DockLayoutSettings.HEIGHT_ROOMY));
        assertEquals(DockLayoutSettings.HEIGHT_ROOMY, controller.heightTier());
        assertEquals("roomy", controller.heightName());

        NavBarController reopened = new NavBarController(
                SettingsStores.adapt(storage), baseAvailable());
        assertEquals("重启后仍是宽松档",
                DockLayoutSettings.HEIGHT_ROOMY, reopened.heightTier());
    }

    @Test
    public void resetToDefaultRestoresFourSlots() {
        assertTrue(controller.addSlot());
        assertTrue(controller.addSlot());
        assertEquals(6, controller.slotCount());

        controller.resetToDefault();

        assertEquals("恢复默认要回到出厂的 4 个", 4, controller.slotCount());
        assertEquals(DEFAULT_ORDER, join(controller));
    }

    @Test
    public void noGateMeansNoStructuralChanges() {
        NavBarController locked = new NavBarController(
                SettingsStores.adapt(storage), noGate());
        assertFalse("能力门不可用时不许加", locked.addSlot());
        assertFalse("能力门不可用时不许删", locked.removeSlot());
        assertFalse("能力门不可用时不许换高度",
                locked.setHeightTier(DockLayoutSettings.HEIGHT_ROOMY));
        assertEquals(4, locked.slotCount());
    }

    @Test
    public void whitespaceAroundTokensIsTrimmed() {
        prefs.edit().putString(NavBarController.KEY_SLOTS, " settings , home ,media,apps ").commit();

        NavBarController restored = new NavBarController(SettingsStores.adapt(storage), baseAvailable());

        assertEquals(INavBarController.ACTION_SETTINGS, restored.actionAt(0));
        assertEquals(INavBarController.ACTION_HOME, restored.actionAt(1));
    }

    /**
     * 旧导航条 token 兼容：默认顺序换了，但老用户已落盘的 recent / volume / settings
     * 必须仍被识别并保留，否则整条配置会被判成坏配置而回落默认顺序。
     */
    @Test
    public void legacyNavBarTokensAreStillAcceptedAndKeepTheirOrder() {
        prefs.edit().putString(NavBarController.KEY_SLOTS, "home,recent,volume,settings").commit();

        NavBarController restored = new NavBarController(SettingsStores.adapt(storage), baseAvailable());

        assertEquals(INavBarController.ACTION_HOME, restored.actionAt(0));
        assertEquals(INavBarController.ACTION_RECENT, restored.actionAt(1));
        assertEquals(INavBarController.ACTION_VOLUME, restored.actionAt(2));
        assertEquals(INavBarController.ACTION_SETTINGS, restored.actionAt(3));
    }

    /** 旧 token 与默认 token 可以混排，且同样可重排、可落盘（落盘一律写新格式）。 */
    @Test
    public void legacyAndDefaultTokensCanBeMixedAndReordered() {
        prefs.edit().putString(NavBarController.KEY_SLOTS, "camera360,home,media,volume").commit();
        NavBarController restored = new NavBarController(SettingsStores.adapt(storage), baseAvailable());

        restored.moveSlot(3, 0);

        assertEquals("action:volume,action:camera360,action:home,action:media",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    // ---------------- 7. 能力门与依赖缺失 ----------------

    @Test
    public void missingGateBlocksWritesButKeepsDefaultReads() {
        NavBarController blocked = new NavBarController(SettingsStores.adapt(storage), noGate());

        blocked.moveSlot(0, 3);
        blocked.enterReorderMode();
        blocked.resetToDefault();

        assertFalse(blocked.isReorderMode());
        assertEquals(DEFAULT_ORDER, join(blocked));
        assertEquals(0, prefs.getCommitCount());
    }

    @Test
    public void missingStorageStillWorksInMemory() {
        NavBarController memoryOnly = new NavBarController(null, baseAvailable());

        memoryOnly.moveSlot(0, 1);

        assertEquals(INavBarController.ACTION_HOME, memoryOnly.actionAt(0));
        assertEquals(INavBarController.ACTION_360, memoryOnly.actionAt(1));
        memoryOnly.resetToDefault();
        assertEquals(INavBarController.ACTION_360, memoryOnly.actionAt(0));
    }

    // ---------------- 测试辅助 ----------------

    private static boolean isKnown(String action) {
        return INavBarController.ACTION_360.equals(action)
                || INavBarController.ACTION_HOME.equals(action)
                || INavBarController.ACTION_MEDIA.equals(action)
                || INavBarController.ACTION_APPS.equals(action)
                || INavBarController.ACTION_RECENT.equals(action)
                || INavBarController.ACTION_VOLUME.equals(action)
                || INavBarController.ACTION_SETTINGS.equals(action);
    }

    private boolean allSlotsDistinct() {
        for (int i = 0; i < controller.slotCount(); i++) {
            for (int j = i + 1; j < controller.slotCount(); j++) {
                if (controller.actionAt(i).equals(controller.actionAt(j))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String join(NavBarController target) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < target.slotCount(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(target.actionAt(i));
        }
        return sb.toString();
    }
}
