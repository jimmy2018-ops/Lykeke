package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
 * Dock 槽位「类型 + 载荷」体系与落盘格式兼容单测。
 *
 * <p>覆盖派单书 §6.1 的行为验收 1~7：
 * <ol>
 *   <li>老格式 {@code camera360,home,media,apps} 解析成 4 个动作槽，界面与升级前一致；</li>
 *   <li>新格式 {@code action:camera360,clock:,action:media,lyric:} 解析成动作 / 时间 / 动作 / 歌词；</li>
 *   <li>各类脏配置<b>整体</b>回落默认，绝不出现半新半旧混合态；</li>
 *   <li>setSlotType 超限返回 false 且数据不变；</li>
 *   <li>maxCountOf / countOf / canAdd 三者自洽；</li>
 *   <li>改成动作类型时绑定的动作不与其它动作槽重复；</li>
 *   <li>重排模式中改类型不写盘，取消时类型与动作一起回滚。</li>
 * </ol>
 *
 * <p>纯 JVM 测试：只验证纯数据与落盘串，不实例化 View（老车机 API 19 上没有 Robolectric）。
 */
public class NavBarSlotTypeTest {

    /** 新格式的默认落盘串：4 个纯动作槽，老用户升级后界面不变靠的就是它。 */
    private static final String DEFAULT_PERSISTED =
            "action:camera360,action:home,action:media,action:apps";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private NavBarController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = newController();
    }

    private NavBarController newController() {
        return new NavBarController(SettingsStores.adapt(storage), gate());
    }

    /** API 19 起槽位管理属 FEATURE_BASE，恒可用。 */
    private static ICapabilityGate gate() {
        return CapabilityGate.forTest(19);
    }

    // ---------------- 1. 老配置零丢失 ----------------

    @Test
    public void legacyFormatParsesToFourActionSlots() {
        prefs.edit().putString(NavBarController.KEY_SLOTS, "camera360,home,media,apps").commit();

        NavBarController restored = newController();

        assertEquals(4, restored.slotCount());
        for (int i = 0; i < restored.slotCount(); i++) {
            assertEquals("老格式的每一段都必须是动作槽",
                    INavBarController.SLOT_TYPE_ACTION, restored.typeAt(i));
        }
        assertEquals(INavBarController.ACTION_360, restored.actionAt(0));
        assertEquals(INavBarController.ACTION_HOME, restored.actionAt(1));
        assertEquals(INavBarController.ACTION_MEDIA, restored.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, restored.actionAt(3));
    }

    /** 老配置读出来与「从未落盘过」的出厂态逐槽相等：升级后界面不变。 */
    @Test
    public void legacyFormatMatchesFactorySlotsExactly() {
        NavBarController factory = newController();
        prefs.edit().putString(NavBarController.KEY_SLOTS, "camera360,home,media,apps").commit();
        NavBarController upgraded = newController();

        for (int i = 0; i < factory.slotCount(); i++) {
            assertEquals(factory.typeAt(i), upgraded.typeAt(i));
            assertEquals(factory.actionAt(i), upgraded.actionAt(i));
        }
    }

    /** 老配置不动的话不写盘（避免每次冷启动白写一次闪存）；一旦写就升级成新格式。 */
    @Test
    public void legacyFormatIsUpgradedToNewFormatOnFirstWrite() {
        prefs.edit().putString(NavBarController.KEY_SLOTS, "camera360,home,media,apps").commit();
        NavBarController restored = newController();
        assertEquals("只读启动不得改写老配置", "camera360,home,media,apps",
                prefs.getString(NavBarController.KEY_SLOTS, null));

        restored.moveSlot(0, 1);

        assertEquals("action:home,action:camera360,action:media,action:apps",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void newFormatParsesToActionClockActionLyric() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "action:camera360,clock:,action:media,lyric:").commit();

        NavBarController restored = newController();

        assertEquals(INavBarController.SLOT_TYPE_ACTION, restored.typeAt(0));
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, restored.typeAt(1));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, restored.typeAt(2));
        assertEquals(INavBarController.SLOT_TYPE_LYRIC, restored.typeAt(3));
        assertEquals(INavBarController.ACTION_360, restored.actionAt(0));
        assertEquals(INavBarController.ACTION_MEDIA, restored.actionAt(2));
    }

    /** 时间槽与歌词槽没有可执行动作：actionAt 必须是 null，否则 ui 会拿空载荷去执行动作。 */
    @Test
    public void clockAndLyricSlotsHaveNoAction() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "clock:,action:home,lyric:,action:apps").commit();

        NavBarController restored = newController();

        assertNull(restored.actionAt(0));
        assertNull(restored.actionAt(2));
        assertEquals(INavBarController.ACTION_HOME, restored.actionAt(1));
        assertEquals(INavBarController.ACTION_APPS, restored.actionAt(3));
    }

    // ---------------- 2. 脏配置整体回落默认 ----------------

    @Test
    public void corruptedConfigsFallBackToDefaultWholesale() {
        String[] broken = {
                "",                                         // 空串
                "camera360",                                // 1 段：低于下限 3
                "camera360,home",                           // 2 段：低于下限 3
                "camera360,home,media,apps,clock:,lyric:,action:recent",
                "foo:x,action:home,action:media,action:apps",   // 未知类型
                "action:nope,action:home,action:media,action:apps", // 未知动作
                "action:home,action:home,action:media,action:apps", // 动作重复
                "clock:,clock:,action:media,action:apps",    // 两个时间槽
                "lyric:,lyric:,action:media,action:apps",    // 两个歌词槽
                "clock:x,action:home,action:media,action:apps", // 时间槽带载荷
                "lyric:x,action:home,action:media,action:apps", // 歌词槽带载荷
                "action:,action:home,action:media,action:apps", // 动作槽空载荷
        };
        for (int i = 0; i < broken.length; i++) {
            prefs.edit().putString(NavBarController.KEY_SLOTS, broken[i]).commit();
            NavBarController restored = newController();
            assertEquals("脏配置必须整体回落默认: " + broken[i], DEFAULT_PERSISTED,
                    persistOf(restored));
        }
    }

    /**
     *
     * <p>与上一条互为反面：上一条证明非法的整体回落，这一条证明
     * 「合法的 3 段<b>不许</b>被当成非法回落掉」——否则用户调的三格 Dock 重启就变四格。
     */
    @Test
    public void threeSegmentsIsValidNotCorrupt() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "action:home,action:media,action:apps").commit();
        NavBarController restored = newController();
        assertEquals(3, restored.slotCount());
        assertEquals("action:home,action:media,action:apps", persistOf(restored));
    }

    /** 只要有一段坏，整条都不能用：坏段之后的合法段也不许被保留（无半新半旧混合态）。 */
    @Test
    public void oneBadSegmentDiscardsTheWholeConfig() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "clock:,lyric:,action:media,action:nope").commit();

        NavBarController restored = newController();

        assertEquals(DEFAULT_PERSISTED, persistOf(restored));
        assertEquals("坏配置不得留下时间槽", 0,
                restored.countOf(INavBarController.SLOT_TYPE_CLOCK));
        assertEquals("坏配置不得留下歌词槽", 0,
                restored.countOf(INavBarController.SLOT_TYPE_LYRIC));
    }

    // ---------------- 3. 限数与自洽 ----------------

    @Test
    public void maxCountFollowsTypeRules() {
        assertEquals(4, controller.maxCountOf(INavBarController.SLOT_TYPE_ACTION));
        assertEquals(1, controller.maxCountOf(INavBarController.SLOT_TYPE_CLOCK));
        assertEquals(1, controller.maxCountOf(INavBarController.SLOT_TYPE_LYRIC));
        assertEquals(0, controller.maxCountOf("foo"));
        assertEquals(0, controller.maxCountOf(null));
        assertEquals(0, controller.maxCountOf(""));
    }

    @Test
    public void countAndCanAddAgreeWithMaxCount() {
        String[] types = {
                INavBarController.SLOT_TYPE_ACTION, INavBarController.SLOT_TYPE_CLOCK,
                INavBarController.SLOT_TYPE_LYRIC, "foo",
        };
        for (String type : types) {
            int count = controller.countOf(type);
            int max = controller.maxCountOf(type);
            assertEquals("canAdd 必须等于 count < max: " + type, count < max,
                    controller.canAdd(type));
        }
        assertEquals(0, controller.countOf("foo"));
        assertFalse(controller.canAdd("foo"));
    }

    @Test
    public void countsTrackTheActualSlots() {
        assertTrue(controller.setSlotType(1, INavBarController.SLOT_TYPE_CLOCK));

        assertEquals(3, controller.countOf(INavBarController.SLOT_TYPE_ACTION));
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_CLOCK));
        assertFalse("已有一个时间槽就不能再加", controller.canAdd(INavBarController.SLOT_TYPE_CLOCK));
        assertTrue("动作槽还有空位", controller.canAdd(INavBarController.SLOT_TYPE_ACTION));
    }

    // ---------------- 4. setSlotType：超限与非法参数 ----------------

    @Test
    public void secondClockIsRejectedWithoutTouchingData() {
        assertTrue(controller.setSlotType(1, INavBarController.SLOT_TYPE_CLOCK));
        String before = persistOf(controller);
        int commits = prefs.getCommitCount();

        assertFalse(controller.setSlotType(2, INavBarController.SLOT_TYPE_CLOCK));

        assertEquals(INavBarController.SLOT_TYPE_ACTION, controller.typeAt(2));
        assertEquals(INavBarController.ACTION_MEDIA, controller.actionAt(2));
        assertEquals("被拒绝时不得写盘", commits, prefs.getCommitCount());
        assertEquals("被拒绝时不得改数据", before, persistOf(controller));
    }

    @Test
    public void secondLyricIsRejected() {
        assertTrue(controller.setSlotType(3, INavBarController.SLOT_TYPE_LYRIC));

        assertFalse(controller.setSlotType(0, INavBarController.SLOT_TYPE_LYRIC));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, controller.typeAt(0));
    }

    @Test
    public void outOfRangeAndUnknownTypeAreRejected() {
        assertFalse(controller.setSlotType(-1, INavBarController.SLOT_TYPE_CLOCK));
        assertFalse(controller.setSlotType(4, INavBarController.SLOT_TYPE_CLOCK));
        assertFalse(controller.setSlotType(0, "foo"));
        assertFalse(controller.setSlotType(0, null));
        assertFalse(controller.setSlotType(0, ""));

        assertEquals(DEFAULT_PERSISTED, persistOf(controller));
        assertEquals(0, prefs.getCommitCount());
    }

    @Test
    public void typeAtOutOfRangeReturnsNull() {
        assertNull(controller.typeAt(-1));
        assertNull(controller.typeAt(4));
        assertNull(controller.typeAt(Integer.MIN_VALUE));
        assertNull(controller.typeAt(Integer.MAX_VALUE));
    }

    @Test
    public void setSlotTypePersistsImmediatelyOutsideReorderMode() {
        int before = prefs.getCommitCount();

        assertTrue(controller.setSlotType(2, INavBarController.SLOT_TYPE_CLOCK));

        assertTrue("非重排模式改类型必须立即落盘", prefs.getCommitCount() > before);
        assertEquals("action:camera360,action:home,clock:,action:apps",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    // ---------------- 5. 改成动作类型时动作不重复 ----------------

    @Test
    public void switchingBackToActionBindsAnUnusedAction() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "clock:,action:home,lyric:,action:apps").commit();
        NavBarController restored = newController();

        assertTrue(restored.setSlotType(0, INavBarController.SLOT_TYPE_ACTION));

        String bound = restored.actionAt(0);
        assertTrue("必须真的绑上一个动作", bound != null && bound.length() > 0);
        assertFalse("不得与槽位 1 重复", INavBarController.ACTION_HOME.equals(bound));
        assertFalse("不得与槽位 3 重复", INavBarController.ACTION_APPS.equals(bound));
    }

    @Test
    public void actionSlotsNeverDuplicateAcrossAnyTypeChange() {
        controller.setSlotType(0, INavBarController.SLOT_TYPE_CLOCK);
        controller.setSlotType(1, INavBarController.SLOT_TYPE_LYRIC);
        controller.setSlotType(0, INavBarController.SLOT_TYPE_ACTION);
        controller.setSlotType(1, INavBarController.SLOT_TYPE_ACTION);

        for (int i = 0; i < controller.slotCount(); i++) {
            for (int j = i + 1; j < controller.slotCount(); j++) {
                String a = controller.actionAt(i);
                String b = controller.actionAt(j);
                if (a != null && b != null) {
                    assertNotEquals("动作槽不得重复: " + i + " / " + j, a, b);
                }
            }
        }
    }

    /** 类型没变时保留原动作绑定，不做无谓的重新挑选。 */
    @Test
    public void settingSameTypeKeepsTheExistingAction() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_ACTION));

        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
    }

    // ---------------- 6. 重排模式：改类型不写盘、取消一起回滚 ----------------

    @Test
    public void typeChangeInsideReorderModeIsNotPersisted() {
        controller.enterReorderMode();
        int before = prefs.getCommitCount();

        assertTrue(controller.setSlotType(1, INavBarController.SLOT_TYPE_CLOCK));

        assertEquals(INavBarController.SLOT_TYPE_CLOCK, controller.typeAt(1));
        assertEquals("重排模式中改类型不得写盘", before, prefs.getCommitCount());
        assertNull(prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void exitReorderModeWithSavePersistsTheNewType() {
        controller.enterReorderMode();
        controller.setSlotType(1, INavBarController.SLOT_TYPE_CLOCK);
        int before = prefs.getCommitCount();

        controller.exitReorderMode(true);

        assertTrue(prefs.getCommitCount() > before);
        assertEquals("action:camera360,clock:,action:media,action:apps",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    /** 取消重排必须把类型与动作一起回滚：只回滚顺序会留下半新半旧状态。 */
    @Test
    public void exitReorderModeWithoutSaveRollsBackTypeAndAction() {
        controller.enterReorderMode();
        controller.setSlotType(1, INavBarController.SLOT_TYPE_CLOCK);
        controller.setSlotType(3, INavBarController.SLOT_TYPE_LYRIC);
        controller.moveSlot(0, 2);

        controller.exitReorderMode(false);

        assertEquals("取消后必须回到出厂槽位", DEFAULT_PERSISTED, persistOf(controller));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, controller.typeAt(1));
        assertEquals(INavBarController.ACTION_HOME, controller.actionAt(1));
        assertEquals(INavBarController.ACTION_360, controller.actionAt(0));
        assertNull("取消重排不得落盘", prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    @Test
    public void typeChangeSurvivesReloadAfterSave() {
        controller.enterReorderMode();
        controller.setSlotType(2, INavBarController.SLOT_TYPE_CLOCK);
        controller.exitReorderMode(true);

        NavBarController reloaded = newController();

        assertEquals(INavBarController.SLOT_TYPE_CLOCK, reloaded.typeAt(2));
        assertEquals(INavBarController.ACTION_360, reloaded.actionAt(0));
        assertNull(reloaded.actionAt(2));
    }

    // ---------------- 7. 恢复默认与能力门 ----------------

    @Test
    public void resetToDefaultClearsClockAndLyricSlots() {
        controller.setSlotType(0, INavBarController.SLOT_TYPE_CLOCK);
        controller.setSlotType(3, INavBarController.SLOT_TYPE_LYRIC);

        controller.resetToDefault();

        assertEquals(DEFAULT_PERSISTED, prefs.getString(NavBarController.KEY_SLOTS, null));
        assertEquals(0, controller.countOf(INavBarController.SLOT_TYPE_CLOCK));
        assertEquals(0, controller.countOf(INavBarController.SLOT_TYPE_LYRIC));
    }

    @Test
    public void missingGateBlocksTypeChange() {
        NavBarController blocked = new NavBarController(SettingsStores.adapt(storage), null);

        assertFalse(blocked.setSlotType(0, INavBarController.SLOT_TYPE_CLOCK));

        assertEquals(INavBarController.SLOT_TYPE_ACTION, blocked.typeAt(0));
        assertEquals(DEFAULT_PERSISTED, persistOf(blocked));
        assertEquals(0, prefs.getCommitCount());
    }

    // ---------------- 测试辅助 ----------------

    /** 把控制器的当前槽位拼回落盘串，用于「数据一点没变」这类断言。 */
    private static String persistOf(NavBarController target) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < target.slotCount(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String type = target.typeAt(i);
            sb.append(type).append(':');
            String action = target.actionAt(i);
            sb.append(action == null ? "" : action);
        }
        return sb.toString();
    }
}
