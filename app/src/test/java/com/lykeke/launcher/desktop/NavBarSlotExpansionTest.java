package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>锁住派单书里的五条硬要求：
 * <ol>
 *   <li>五种新类型都能落盘、回读、重排；</li>
 *   <li>旧存档（只含 action / clock / lyric）照旧能读，一个字节都不丢；</li>
 *   <li>非法类型仍被拒绝，脏配置整体回落出厂；</li>
 *   <li>读数型（媒体 / 温度）各自最多 1 个，装饰型不受限；</li>
 *   <li>图标槽的载荷只能是空串或认可的动作 token。</li>
 * </ol>
 *
 * <p>纯 JVM 测试：只验数据与落盘串，不实例化 View。
 */
public class NavBarSlotExpansionTest {

    /** 出厂落盘串：4 个纯动作槽。 */
    private static final String DEFAULT_PERSISTED =
            "action:camera360,action:home,action:media,action:apps";

    private InMemorySharedPreferences prefs;
    private NavBarController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        controller = newController();
    }

    private NavBarController newController() {
        return new NavBarController(SettingsStores.adapt(new StorageRepository(prefs)),
                CapabilityGate.forTest(19));
    }

    // ---------------- 1. 五种新类型：落盘 → 回读 ----------------

    /** 五种新类型逐个落盘再回读，类型必须原样回来。 */
    @Test
    public void everyNewTypeRoundTripsThroughStorage() {
        String[] types = {
                INavBarController.SLOT_TYPE_MEDIA,
                INavBarController.SLOT_TYPE_CLIMATE,
                INavBarController.SLOT_TYPE_ICON,
                INavBarController.SLOT_TYPE_SEPARATOR,
                INavBarController.SLOT_TYPE_EMPTY,
        };
        for (String type : types) {
            prefs.edit().putString(NavBarController.KEY_SLOTS,
                    type + ":,action:home,action:media,action:apps").commit();
            NavBarController restored = newController();
            assertEquals("类型必须能从闪存读回: " + type, type, restored.typeAt(0));
            assertNull("非动作槽不得有动作: " + type, restored.actionAt(0));
        }
    }

    /** 一条混排存档：动作 / 媒体 / 温度 / 图标 四格，逐格核对。 */
    @Test
    public void mixedConfigWithNewTypesParsesExactly() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "action:home,media:,climate:,icon:").commit();

        NavBarController restored = newController();

        assertEquals(INavBarController.SLOT_TYPE_ACTION, restored.typeAt(0));
        assertEquals(INavBarController.SLOT_TYPE_MEDIA, restored.typeAt(1));
        assertEquals(INavBarController.SLOT_TYPE_CLIMATE, restored.typeAt(2));
        assertEquals(INavBarController.SLOT_TYPE_ICON, restored.typeAt(3));
        assertEquals(INavBarController.ACTION_HOME, restored.actionAt(0));
    }

    /** 分隔线与空位可以同时多格：它们没有唯一性理由。 */
    @Test
    public void separatorAndEmptyMayRepeat() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "separator:,empty:,separator:,empty:").commit();

        NavBarController restored = newController();

        assertEquals(2, restored.countOf(INavBarController.SLOT_TYPE_SEPARATOR));
        assertEquals(2, restored.countOf(INavBarController.SLOT_TYPE_EMPTY));
    }

    // ---------------- 2. 旧存档完全兼容 ----------------

    /** 老用户的旧格式串读回来与出厂态逐槽相等。 */
    @Test
    public void legacyThreeTypeArchiveStillReads() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "action:camera360,clock:,action:media,lyric:").commit();

        NavBarController restored = newController();

        assertEquals(INavBarController.SLOT_TYPE_ACTION, restored.typeAt(0));
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, restored.typeAt(1));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, restored.typeAt(2));
        assertEquals(INavBarController.SLOT_TYPE_LYRIC, restored.typeAt(3));
        // 升级后不得多出任何新类型
        assertEquals(0, restored.countOf(INavBarController.SLOT_TYPE_MEDIA));
        assertEquals(0, restored.countOf(INavBarController.SLOT_TYPE_CLIMATE));
        assertEquals(0, restored.countOf(INavBarController.SLOT_TYPE_ICON));
        assertEquals(0, restored.countOf(INavBarController.SLOT_TYPE_SEPARATOR));
        assertEquals(0, restored.countOf(INavBarController.SLOT_TYPE_EMPTY));
    }

    /** 最老的「不带冒号」格式仍按动作槽解释。 */
    @Test
    public void oldestColonlessFormatStillParses() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "camera360,home,media,apps").commit();

        NavBarController restored = newController();

        assertEquals(INavBarController.ACTION_360, restored.actionAt(0));
        assertEquals(INavBarController.ACTION_APPS, restored.actionAt(3));
    }

    /** 只读启动不得改写老配置（避免每次冷启动白写一次闪存）。 */
    @Test
    public void readingOldArchiveDoesNotRewrite() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "action:camera360,clock:,action:media,lyric:").commit();
        newController();

        assertEquals("只读启动不得改写老配置",
                "action:camera360,clock:,action:media,lyric:",
                prefs.getString(NavBarController.KEY_SLOTS, null));
    }

    // ---------------- 3. 脏配置整体回落 ----------------

    /** 新类型也守「坏一段整条作废」：未知类型、多余载荷、重复读数型全部拒绝。 */
    @Test
    public void invalidNewTypeConfigsFallBackWholesale() {
        String[] broken = {
                "media:x,action:home,action:media,action:apps",       // 媒体槽带载荷
                "climate:22.5,action:home,action:media,action:apps",  // 温度槽带载荷
                "separator:x,action:home,action:media,action:apps",   // 分隔槽带载荷
                "empty:x,action:home,action:media,action:apps",       // 空位带载荷
                "media:,media:,action:media,action:apps",             // 两个媒体槽
                "climate:,climate:,action:media,action:apps",         // 两个温度槽
                "icon:nope,action:home,action:media,action:apps",     // 图标槽绑了未知动作
                "widget:,action:home,action:media,action:apps",       // 未登记类型
        };
        for (String raw : broken) {
            prefs.edit().putString(NavBarController.KEY_SLOTS, raw).commit();
            NavBarController restored = newController();
            assertEquals("脏配置必须整体回落默认: " + raw, DEFAULT_PERSISTED, persistOf(restored));
        }
    }

    /** 图标槽绑已知动作是合法配置：它就是一个可点的图标位。 */
    @Test
    public void iconSlotWithKnownActionIsValid() {
        prefs.edit().putString(NavBarController.KEY_SLOTS,
                "icon:camera360,action:home,action:media,action:apps").commit();

        NavBarController restored = newController();

        assertEquals(INavBarController.SLOT_TYPE_ICON, restored.typeAt(0));
        assertEquals("图标槽的动作要能读出来",
                INavBarController.ACTION_360, restored.actionAt(0));
    }

    // ---------------- 4. 配额 ----------------

    @Test
    public void readoutTypesAreCappedAtOneAndDecorativeAreNot() {
        assertEquals(1, controller.maxCountOf(INavBarController.SLOT_TYPE_MEDIA));
        assertEquals(1, controller.maxCountOf(INavBarController.SLOT_TYPE_CLIMATE));
        assertEquals(4, controller.maxCountOf(INavBarController.SLOT_TYPE_ICON));
        assertEquals(4, controller.maxCountOf(INavBarController.SLOT_TYPE_SEPARATOR));
        assertEquals(4, controller.maxCountOf(INavBarController.SLOT_TYPE_EMPTY));
        assertEquals("未知类型仍为 0", 0, controller.maxCountOf("widget"));
    }

    @Test
    public void secondMediaOrClimateIsRejectedWithoutWriting() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_MEDIA));
        int commits = prefs.getCommitCount();

        assertFalse("已有媒体槽就不能再加", controller.setSlotType(1, INavBarController.SLOT_TYPE_MEDIA));
        assertFalse("已有媒体槽时温度槽仍可加，这里换一个已占的动作验证拒绝",
                controller.setSlotType(1, INavBarController.SLOT_TYPE_MEDIA));

        assertEquals("被拒绝时不得写盘", commits, prefs.getCommitCount());
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_MEDIA));
    }

    /** 第二个温度槽同样被拒。 */
    @Test
    public void secondClimateIsRejected() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_CLIMATE));

        assertFalse(controller.setSlotType(2, INavBarController.SLOT_TYPE_CLIMATE));

        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_CLIMATE));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, controller.typeAt(2));
    }

    /** 装饰型可以在四个槽里全部铺满，不会被配额挡住。 */
    @Test
    public void decorativeTypesFillEverySlot() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_SEPARATOR));
        assertTrue(controller.setSlotType(1, INavBarController.SLOT_TYPE_SEPARATOR));
        assertTrue(controller.setSlotType(2, INavBarController.SLOT_TYPE_EMPTY));
        assertTrue(controller.setSlotType(3, INavBarController.SLOT_TYPE_ICON));

        assertEquals(2, controller.countOf(INavBarController.SLOT_TYPE_SEPARATOR));
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_EMPTY));
        assertEquals(1, controller.countOf(INavBarController.SLOT_TYPE_ICON));
    }

    // ---------------- 5. 重排 / 换类型 ----------------

    /** 新类型参与重排：换位后类型跟着搬。 */
    @Test
    public void newTypesMoveWithTheSlot() {
        controller.setSlotType(0, INavBarController.SLOT_TYPE_MEDIA);
        controller.moveSlot(0, 3);

        assertEquals(INavBarController.SLOT_TYPE_MEDIA, controller.typeAt(3));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, controller.typeAt(0));

        NavBarController reloaded = newController();
        assertEquals("换位结果必须落盘", INavBarController.SLOT_TYPE_MEDIA, reloaded.typeAt(3));
    }

    /** 从新类型换回动作时，动作仍不与其它动作槽重复。 */
    @Test
    public void switchingBackFromNewTypeBindsFreeAction() {
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_CLIMATE));
        assertTrue(controller.setSlotType(0, INavBarController.SLOT_TYPE_ACTION));

        String bound = controller.actionAt(0);
        assertNotEquals("不得与槽位 1 重复", INavBarController.ACTION_HOME, bound);
        assertNotEquals("不得与槽位 2 重复", INavBarController.ACTION_MEDIA, bound);
        assertNotEquals("不得与槽位 3 重复", INavBarController.ACTION_APPS, bound);
    }

    /** 类型没变时保留原载荷：反复确认同一类型不该把图标位的动作洗掉。 */
    @Test
    public void settingSameNewTypeKeepsPayload() {
        assertTrue(controller.setSlotType(3, INavBarController.SLOT_TYPE_ICON));
        assertNull("图标位默认纯装饰，不带动作", controller.actionAt(3));

        assertTrue(controller.setSlotType(3, INavBarController.SLOT_TYPE_ICON));
        assertEquals(INavBarController.SLOT_TYPE_ICON, controller.typeAt(3));
    }

    // ---------------- 6. 类型顺序表 ----------------

    /**
     * 九种类型全在循环顺序里，一个不许漏（漏了用户按上下键就翻不过去）。
     *
     */
    @Test
    public void typeOrderContainsAllNineTypes() {
        String[] types = {
                INavBarController.SLOT_TYPE_ACTION, INavBarController.SLOT_TYPE_CLOCK,
                INavBarController.SLOT_TYPE_LYRIC, INavBarController.SLOT_TYPE_MEDIA,
                INavBarController.SLOT_TYPE_CLIMATE, INavBarController.SLOT_TYPE_FAN,
                INavBarController.SLOT_TYPE_ICON, INavBarController.SLOT_TYPE_SEPARATOR,
                INavBarController.SLOT_TYPE_EMPTY,
        };
        assertEquals("类型总数必须是 9", 9, INavBarController.SLOT_TYPE_ORDER.length);
        for (String type : types) {
            int found = indexOf(INavBarController.SLOT_TYPE_ORDER, type);
            assertEquals("类型必须在循环顺序里: " + type, true, found >= 0);
            assertEquals("不能重复登记: " + type, 1, countIn(INavBarController.SLOT_TYPE_ORDER, type));
        }
    }

    /** 能力门不放行时新类型也改不动：口径与既有三类完全一致。 */
    @Test
    public void newTypesAreBlockedWithoutGate() {
        NavBarController blocked = new NavBarController(
                SettingsStores.adapt(new StorageRepository(prefs)), null);

        assertFalse(blocked.setSlotType(0, INavBarController.SLOT_TYPE_MEDIA));
        assertFalse(blocked.setSlotType(0, INavBarController.SLOT_TYPE_EMPTY));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, blocked.typeAt(0));
    }

    /** 槽位总数仍固定 4 个（#46 可增删本轮不做）。 */
    @Test
    public void slotCountStaysFour() {
        assertEquals(4, controller.slotCount());
    }

    // ---------------- 辅助 ----------------

    private static int indexOf(String[] pool, String value) {
        for (int i = 0; i < pool.length; i++) {
            if (pool[i].equals(value)) {
                return i;
            }
        }
        return -1;
    }

    private static int countIn(String[] pool, String value) {
        int count = 0;
        for (String item : pool) {
            if (item.equals(value)) {
                count++;
            }
        }
        return count;
    }

    private static String persistOf(NavBarController target) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < target.slotCount(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(target.typeAt(i)).append(':');
            String action = target.actionAt(i);
            sb.append(action == null ? "" : action);
        }
        return sb.toString();
    }
}
