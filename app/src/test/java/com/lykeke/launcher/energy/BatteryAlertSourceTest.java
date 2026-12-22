package com.lykeke.launcher.energy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardRowMapper;
import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.domain.AlertState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * 电池状态码告警适配器单测（纯 JVM，零 android 依赖）。
 *
 * <p>验三件事：
 * <ol>
 *   <li><b>状态码 → 等级映射</b>：只有 {@code BATTERY_CHARGE_ERROR(5)} → warn，
 *       充电中 / 已充满 / 不可用 / 未知码都不浮带；</li>
 *   <li><b>不编危险档</b>：厂商语义里没有 danger 对应码，映射里不许凭空出现；</li>
 *   <li><b>接进聚合器后滞回照旧</b>：充电异常消失要连续两次采样才收起。</li>
 * </ol>
 */
public class BatteryAlertSourceTest {

    private FakeEnergySource source;
    private AlertAggregator aggregator;

    @Before
    public void setUp() {
        AlertFeature.setEnabled(true);
        source = new FakeEnergySource();
        aggregator = new AlertAggregator();
    }

    @After
    public void tearDown() {
        AlertFeature.reset();
    }

    private BatteryAlertSource adapter() {
        return new BatteryAlertSource(source, null);
    }

    // ---------------- 判级映射 ----------------

    @Test
    public void levelMappingMatchesVendorSemantics() {
        assertEquals(AlertState.WARN,
                BatteryAlertSource.levelOf(CardRowMapper.BATTERY_CHARGE_ERROR));
        assertEquals("充电中不是告警", AlertState.NONE,
                BatteryAlertSource.levelOf(CardRowMapper.BATTERY_CHARGING));
        assertEquals("已充满不是告警", AlertState.NONE,
                BatteryAlertSource.levelOf(CardRowMapper.BATTERY_CHARGE_COMPLETE));
        assertEquals("不可用不是告警", AlertState.NONE,
                BatteryAlertSource.levelOf(EnergySnapshot.UNKNOWN));
        assertEquals("未知码不猜", AlertState.NONE, BatteryAlertSource.levelOf(99));
    }

    // ---------------- 触发 ----------------

    @Test
    public void chargeErrorRaisesWarn() {
        source.snapshot = new EnergySnapshot(CardRowMapper.BATTERY_CHARGE_ERROR,
                EnergySnapshot.UNKNOWN);
        aggregator.register(adapter());

        AlertState state = aggregator.refresh(1000L);
        assertEquals(AlertState.WARN, state.level());
        assertEquals(BatteryAlertSource.ID, state.source());
        assertEquals("有「查看」动作才可获焦", BatteryAlertSource.ACTION_OPEN, state.action());
        assertTrue(state.focusable());
    }

    @Test
    public void chargingAndCompleteNeverRaise() {
        source.snapshot = new EnergySnapshot(CardRowMapper.BATTERY_CHARGING,
                EnergySnapshot.UNKNOWN);
        aggregator.register(adapter());
        assertFalse(aggregator.refresh(1000L).isAlarm());

        source.snapshot = new EnergySnapshot(CardRowMapper.BATTERY_CHARGE_COMPLETE,
                EnergySnapshot.UNKNOWN);
        assertFalse(aggregator.refresh(2000L).isAlarm());
    }

    @Test
    public void unavailableStatusNeverRaises() {
        source.snapshot = new EnergySnapshot(EnergySnapshot.UNKNOWN, EnergySnapshot.UNKNOWN);
        aggregator.register(adapter());

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void unknownCodeNeverRaises() {
        source.snapshot = new EnergySnapshot(99, EnergySnapshot.UNKNOWN);
        aggregator.register(adapter());

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void unavailableSnapshotNeverRaises() {
        source.snapshot = null;
        aggregator.register(adapter());

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void nullSourceIsSilent() {
        aggregator.register(new BatteryAlertSource(null, null));

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    // ---------------- 清除 ----------------

    @Test
    public void alarmClearsWhenChargeErrorClears() {
        source.snapshot = new EnergySnapshot(CardRowMapper.BATTERY_CHARGE_ERROR,
                EnergySnapshot.UNKNOWN);
        aggregator.register(adapter());
        assertEquals(AlertState.WARN, aggregator.refresh(1000L).level());

        source.snapshot = new EnergySnapshot(CardRowMapper.BATTERY_CHARGING,
                EnergySnapshot.UNKNOWN);
        assertEquals("降级第一次不改判", AlertState.WARN, aggregator.refresh(2000L).level());
        assertEquals("降级第二次确认，但 ttl 未满仍保持",
                AlertState.WARN, aggregator.refresh(3000L).level());
        assertFalse("ttl 满后才收起", aggregator.tick(9000L).isAlarm());
    }

    // ---------------- 假实现 ----------------

    /** 内存能量源：只回放预设快照，不读系统、不注册回调。 */
    private static final class FakeEnergySource implements EnergySignalSource {

        private EnergySnapshot snapshot;

        @Override
        public EnergySnapshot readSnapshot() {
            return snapshot;
        }

        @Override
        public String reason() {
            return "";
        }

        @Override
        public void release() {
            // 内存源没有注册任何回调，释放是空操作
        }
    }
}
