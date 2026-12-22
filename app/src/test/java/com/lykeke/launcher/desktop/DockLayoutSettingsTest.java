package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>覆盖：数量区间边界（3 / 6 是合法端点，2 与 7 不是）、增删的端点钳制、
 * 高度档三档的夹取与落盘往返、以及「数量没有独立落盘 key」这条设计约束的反向验证。
 */
public class DockLayoutSettingsTest {

    private InMemorySharedPreferences prefs;
    private DockLayoutSettings.Store store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = DockLayoutSettings.real(SettingsStores.adapt(new StorageRepository(prefs)));
    }

    // ---------------- 数量区间 ----------------

    @Test
    public void countRangeIsThreeToSix() {
        assertEquals(3, DockLayoutSettings.MIN_COUNT);
        assertEquals(6, DockLayoutSettings.MAX_COUNT);
        assertEquals("出厂仍是 4，老存档零迁移", 4, DockLayoutSettings.DEFAULT_COUNT);
    }

    @Test
    public void validCountBoundariesAreInclusive() {
        assertTrue(DockLayoutSettings.isValidCount(3));
        assertTrue(DockLayoutSettings.isValidCount(4));
        assertTrue(DockLayoutSettings.isValidCount(5));
        assertTrue(DockLayoutSettings.isValidCount(6));
        assertFalse("2 段低于下限", DockLayoutSettings.isValidCount(2));
        assertFalse("7 段超过上限", DockLayoutSettings.isValidCount(7));
        assertFalse(DockLayoutSettings.isValidCount(0));
        assertFalse(DockLayoutSettings.isValidCount(-1));
    }

    @Test
    public void clampCountPullsIntoRange() {
        assertEquals(3, DockLayoutSettings.clampCount(0));
        assertEquals(3, DockLayoutSettings.clampCount(1));
        assertEquals(4, DockLayoutSettings.clampCount(4));
        assertEquals(6, DockLayoutSettings.clampCount(9));
    }

    @Test
    public void nextCountUpStopsAtMaximum() {
        assertEquals(4, DockLayoutSettings.nextCountUp(3));
        assertEquals(5, DockLayoutSettings.nextCountUp(4));
        assertEquals(6, DockLayoutSettings.nextCountUp(5));
        assertEquals("到顶就原地不动", 6, DockLayoutSettings.nextCountUp(6));
        assertEquals("越界也不许再加出去", 6, DockLayoutSettings.nextCountUp(9));
    }

    @Test
    public void nextCountDownStopsAtMinimum() {
        assertEquals(5, DockLayoutSettings.nextCountDown(6));
        assertEquals(4, DockLayoutSettings.nextCountDown(5));
        assertEquals(3, DockLayoutSettings.nextCountDown(4));
        assertEquals("到底就原地不动", 3, DockLayoutSettings.nextCountDown(3));
        assertEquals("越界也不许再减出去", 3, DockLayoutSettings.nextCountDown(1));
    }

    /**
     * 数量<b>没有</b>独立落盘 key：唯一真相是槽位串里的段数。
     *
     * <p>这条是把设计约束钉死。多一个 key 就多一份可能与串不一致的真值，
     * 车机断电时两次 commit 之间断掉就会留下「数量说 5、串里 4 段」。
     */
    @Test
    public void thereIsNoSeparateCountKey() {
        store.setHeightTier(DockLayoutSettings.HEIGHT_ROOMY);
        assertFalse("数量不该单独落盘",
                prefs.contains("nav_bar_slot_count"));
        assertEquals("只有高度档落盘", 1, prefs.getCommitCount());
    }

    // ---------------- 高度档 ----------------

    @Test
    public void heightDefaultsToStandard() {
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, DockLayoutSettings.DEFAULT_HEIGHT);
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, store.heightTier());
    }

    @Test
    public void heightRoundTrips() {
        assertTrue(store.setHeightTier(DockLayoutSettings.HEIGHT_COMPACT));
        assertEquals(DockLayoutSettings.HEIGHT_COMPACT, store.heightTier());
        assertTrue(store.setHeightTier(DockLayoutSettings.HEIGHT_ROOMY));
        assertEquals(DockLayoutSettings.HEIGHT_ROOMY, store.heightTier());
        assertTrue(store.setHeightTier(DockLayoutSettings.HEIGHT_STANDARD));
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, store.heightTier());
    }

    @Test
    public void unknownHeightFallsBackToStandard() {
        assertTrue(store.setHeightTier(99));
        assertEquals("不认识的值按标准档",
                DockLayoutSettings.HEIGHT_STANDARD, store.heightTier());
    }

    @Test
    public void heightTiersAreInOrder() {
        assertEquals(3, DockLayoutSettings.HEIGHT_TIERS.length);
        assertEquals(DockLayoutSettings.HEIGHT_COMPACT, DockLayoutSettings.HEIGHT_TIERS[0]);
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, DockLayoutSettings.HEIGHT_TIERS[1]);
        assertEquals(DockLayoutSettings.HEIGHT_ROOMY, DockLayoutSettings.HEIGHT_TIERS[2]);
    }

    @Test
    public void heightNamesAreStable() {
        assertEquals("compact", DockLayoutSettings.heightName(DockLayoutSettings.HEIGHT_COMPACT));
        assertEquals("standard", DockLayoutSettings.heightName(DockLayoutSettings.HEIGHT_STANDARD));
        assertEquals("roomy", DockLayoutSettings.heightName(DockLayoutSettings.HEIGHT_ROOMY));
        assertEquals("不认识的值报 standard",
                "standard", DockLayoutSettings.heightName(42));
    }

    @Test
    public void clampHeightAcceptsOnlyKnownTiers() {
        assertEquals(DockLayoutSettings.HEIGHT_COMPACT,
                DockLayoutSettings.clampHeight(DockLayoutSettings.HEIGHT_COMPACT));
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, DockLayoutSettings.clampHeight(-1));
        assertEquals(DockLayoutSettings.HEIGHT_STANDARD, DockLayoutSettings.clampHeight(7));
    }

    @Test
    public void nullStorageNeverCrashes() {
        DockLayoutSettings.Store bare = DockLayoutSettings.real(null);
        assertEquals(DockLayoutSettings.DEFAULT_HEIGHT, bare.heightTier());
        assertFalse(bare.setHeightTier(DockLayoutSettings.HEIGHT_ROOMY));
    }
}
