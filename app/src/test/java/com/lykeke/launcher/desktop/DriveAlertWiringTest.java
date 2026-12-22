package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.door.DoorAlertSource;
import com.lykeke.launcher.door.DoorSignalSource;
import com.lykeke.launcher.door.DoorSnapshot;
import com.lykeke.launcher.drive.DriveWarnSettings;
import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.DrivingState;
import com.lykeke.launcher.energy.BatteryAlertSource;
import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.energy.EnergySnapshot;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>它守的不是「判定函数对不对」</b>（那是 {@code DoorAlertSourceTest} /
 * {@code BatteryAlertSourceTest} 的事），而是<b>接线链本身</b>：
 * {@code DriveAlertWiring} 建源 → 登记进聚合器 → {@code refresh} 时聚合器真的采到这条事件。
 * 「注册之后确实能收到车门 / 电池事件」。
 *
 * <p>四条断言对应四条用户可见事实：
 * <ol>
 *   <li>车门开关开 + 行驶 + 有门未关 → 聚合器浮出车门告警；</li>
 *   <li>用户改车门开关后<b>不必重启</b>，下一次 refresh 就按新值生效；</li>
 *   <li>电池充电异常 → 聚合器浮出电池告警；</li>
 *   <li>告警机制关着时不登记任何来源（对现有行为零影响）。</li>
 * </ol>
 */
public class DriveAlertWiringTest {

    private FakeDoorSource door;
    private FakeEnergySource energy;
    private FakeDriving driving;
    private DriveWarnSettings warnSettings;
    private AlertAggregator aggregator;

    @Before
    public void setUp() {
        AlertFeature.setEnabled(true);
        door = new FakeDoorSource();
        energy = new FakeEnergySource();
        driving = new FakeDriving(true);
        warnSettings = new DriveWarnSettings(
                new StorageRepository(new InMemorySharedPreferences()));
        aggregator = new AlertAggregator();
    }

    @After
    public void tearDown() {
        AlertFeature.reset();
    }

    private DriveAlertWiring wiring() {
        return DriveAlertWiring.attach(aggregator, door, energy, warnSettings, driving, null);
    }

    // ---------------- 1. 车门事件 ----------------

    @Test
    public void registeredDoorSourceReceivesDoorEvent() {
        warnSettings.setDoorEnabled(true);
        door.snapshot = new DoorSnapshot(
                new boolean[]{true, false, false, false}, new boolean[4]);
        driving.driving = true;
        DriveAlertWiring wiring = wiring();

        assertNotNull("接线后必须登记了车门来源", wiring.doorSource());
        AlertState state = wiring.refresh(1000L);

        assertEquals(AlertState.WARN, state.level());
        assertEquals(DoorAlertSource.ID, state.source());
    }

    // ---------------- 2. 开关变化即时生效（不必重启） ----------------

    @Test
    public void doorSwitchChangeTakesEffectOnNextRefresh() {
        warnSettings.setDoorEnabled(false);
        door.snapshot = new DoorSnapshot(
                new boolean[]{true, false, false, false}, new boolean[4]);
        driving.driving = true;
        DriveAlertWiring wiring = wiring();

        assertFalse("开关关着时不报", wiring.refresh(1000L).isAlarm());

        // 用户在驾驶模式页把开关打开：下一次 refresh 就该按新值报，不需要重启接线。
        warnSettings.setDoorEnabled(true);
        AlertState state = wiring.refresh(2000L);
        assertEquals("改完开关下一次采样就生效", AlertState.WARN, state.level());
        assertEquals(DoorAlertSource.ID, state.source());
    }

    // ---------------- 3. 电池事件 ----------------

    @Test
    public void registeredBatterySourceReceivesChargeError() {
        energy.snapshot = new EnergySnapshot(
                com.lykeke.launcher.desktop.CardRowMapper.BATTERY_CHARGE_ERROR,
                EnergySnapshot.UNKNOWN);
        DriveAlertWiring wiring = wiring();

        AlertState state = wiring.refresh(1000L);
        assertEquals(AlertState.WARN, state.level());
        assertEquals(BatteryAlertSource.ID, state.source());
    }

    // ---------------- 4. 机制关着时零登记 ----------------

    @Test
    public void disabledFeatureRegistersNothing() {
        AlertFeature.setEnabled(false);

        DriveAlertWiring wiring = DriveAlertWiring.attach(aggregator, door, energy,
                warnSettings, driving, null);

        assertEquals("机制关着时一个来源都不许登记", 0, aggregator.sourceCount());
        wiring.refresh(1000L);
        assertEquals("空壳 refresh 不登记来源", 0, aggregator.sourceCount());
        assertFalse(aggregator.current().isAlarm());
    }

    // ---------------- 假实现 ----------------

    private static final class FakeDoorSource implements DoorSignalSource {

        private DoorSnapshot snapshot;

        @Override
        public DoorSnapshot readSnapshot() {
            return snapshot;
        }

        @Override
        public String reason() {
            return "";
        }
    }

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
        }
    }

    private static final class FakeDriving implements DrivingState {

        private boolean driving;

        FakeDriving(boolean driving) {
            this.driving = driving;
        }

        @Override
        public boolean isDriving() {
            return driving;
        }
    }
}
