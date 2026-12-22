package com.lykeke.launcher.tire;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>用内存 {@code SharedPreferences} 走真实的 {@link StorageRepository}，
 * 这样测的是「写进去、读回来」这条真链路，而不是一个替身的假结论。
 * 不需要 {@code Context}：本类走的是包私有的 {@code unitOf} / {@code writeUnit}，
 * 与公共入口是同一条逻辑（公共入口只多一句「从 Context 取存储源」）。
 *
 * <p><b>守的关键点</b>：
 * <ul>
 *   <li><b>出厂默认 bar</b>：没存过时读到的必须是 bar——老用户升级后数字一位不变；</li>
 *   <li><b>写盘走 {@code commit()}</b>：车机熄火即断电，异步写会丢配置；</li>
 *   <li><b>存坏了回退 bar</b>：越界整数不许让界面崩，也不许把非法值原样交出去；</li>
 *   <li><b>非法值整笔丢弃</b>：写不进盘，免得「界面变了、盘上没变」。</li>
 * </ul>
 */
public class TireSettingsUnitTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = new StorageRepository(prefs);
    }

    // ---------------- 1. 出厂态 ----------------

    /**
     * <b>核心断言：没存过时是 bar。</b>
     *
     * <p>这一条等于「老用户零变化」：出厂盘上没有 {@code tire_unit} 这个键，
     * 读到的就是 {@link CardStateMapper#UNIT_BAR}，与加本功能之前逐位相同。
     */
    @Test
    public void freshInstallReadsBar() {
        assertEquals(CardStateMapper.UNIT_BAR, TireSettings.unitOf(store));
        assertFalse("出厂态不该已经落过盘", prefs.contains(TireSettings.KEY_UNIT));
    }

    /** 存储源缺席（null）时也必须是 bar，不许抛。 */
    @Test
    public void missingStoreReadsBar() {
        assertEquals(CardStateMapper.UNIT_BAR, TireSettings.unitOf(null));
        assertFalse(TireSettings.writeUnit(null, CardStateMapper.UNIT_PSI));
    }

    // ---------------- 2. 写盘与回读 ----------------

    /** 三档都能写进去、读回来一致（真的落盘，不是只在内存里改）。 */
    @Test
    public void everyUnitSurvivesARoundTrip() {
        int[] units = {CardStateMapper.UNIT_PSI, CardStateMapper.UNIT_KPA, CardStateMapper.UNIT_BAR};
        for (int unit : units) {
            assertTrue("单位 " + unit + " 没写成功", TireSettings.writeUnit(store, unit));
            assertEquals("单位 " + unit + " 回读不一致", unit, TireSettings.unitOf(store));
        }
    }

    /** 写 bar 也要留下这个键：用户显式选过 bar，与「从没选过」在盘上是两件事。 */
    @Test
    public void writingBarLandsTheKey() {
        assertTrue(TireSettings.writeUnit(store, CardStateMapper.UNIT_BAR));
        assertTrue(prefs.contains(TireSettings.KEY_UNIT));
        assertEquals(CardStateMapper.UNIT_BAR, TireSettings.unitOf(store));
    }

    /** 同一档写两次结果相同：重复按不会有第二个状态。 */
    @Test
    public void writingTheSameUnitTwiceIsIdempotent() {
        TireSettings.writeUnit(store, CardStateMapper.UNIT_KPA);
        TireSettings.writeUnit(store, CardStateMapper.UNIT_KPA);
        assertEquals(CardStateMapper.UNIT_KPA, TireSettings.unitOf(store));
    }

    /** 写盘之后「另取一个存储源读同一份文件」也能读到：证明落在盘上而非某个实例里。 */
    @Test
    public void valueIsVisibleThroughASecondRepositoryOverTheSamePrefs() {
        TireSettings.writeUnit(store, CardStateMapper.UNIT_PSI);
        StorageRepository reopened = new StorageRepository(prefs);
        assertEquals(CardStateMapper.UNIT_PSI, TireSettings.unitOf(reopened));
    }

    // ---------------- 3. 坏数据不崩 ----------------

    /** 存了越界整数（比如以后删档位留下的旧值）：读回来必须是 bar，不是越界值。 */
    @Test
    public void outOfRangeStoredValueFallsBackToBar() {
        assertEquals(CardStateMapper.UNIT_BAR, readAfterStoring(99));
        assertEquals(CardStateMapper.UNIT_BAR, readAfterStoring(-1));
        assertEquals(CardStateMapper.UNIT_BAR, readAfterStoring(Integer.MAX_VALUE));
    }

    /** 合法值上下文里出现坏值：只要不是三档之一就回退，不当成「第四档」。 */
    @Test
    public void onlyTheThreeKnownUnitsAreAccepted() {
        int[] bogus = {3, 4, 100, -100};
        for (int value : bogus) {
            assertEquals("值 " + value + " 不该被当成合法单位", CardStateMapper.UNIT_BAR,
                    readAfterStoring(value));
        }
    }

    /** 非法单位整笔丢弃：写不进去，盘上也不该多出一个键。 */
    @Test
    public void illegalUnitIsNotPersisted() {
        assertFalse(TireSettings.writeUnit(store, -1));
        assertFalse(TireSettings.writeUnit(store, 99));
        assertFalse("非法单位不许落盘", prefs.contains(TireSettings.KEY_UNIT));
    }

    // ---------------- 工具 ----------------

    /** 先塞一个裸整数再读，模拟「盘上是坏值」。 */
    private int readAfterStoring(int raw) {
        store.putInt(TireSettings.KEY_UNIT, raw);
        return TireSettings.unitOf(store);
    }
}
