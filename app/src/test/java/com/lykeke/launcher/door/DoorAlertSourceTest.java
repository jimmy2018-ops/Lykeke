package com.lykeke.launcher.door;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.DrivingState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * 车门告警适配器单测（纯 JVM，零 android 依赖）。
 *
 * <p>验四件事：
 * <ol>
 *   <li><b>判级口径</b>：开关开 + 确证行驶 + 有门未关 → {@code warn}，其余一律不浮带；</li>
 *   <li><b>行驶状态拿不到不报</b>：未知行驶态与「门全关」都不许出带，不默认静止；</li>
 *   <li><b>只看门不看窗</b>：窗开不触发本告警；</li>
 *   <li><b>接进聚合器后滞回照旧</b>：行驶停止 / 门关上都要连续两次采样才收起。</li>
 * </ol>
 */
public class DoorAlertSourceTest {

    private FakeDoorSource source;
    private FakeDriving driving;
    private AlertAggregator aggregator;

    @Before
    public void setUp() {
        AlertFeature.setEnabled(true);
        source = new FakeDoorSource();
        driving = new FakeDriving(false);
        aggregator = new AlertAggregator();
    }

    @After
    public void tearDown() {
        AlertFeature.reset();
    }

    private DoorAlertSource adapter(boolean doorEnabled) {
        return new DoorAlertSource(source, doorEnabled, driving, null);
    }

    // ---------------- 触发 ----------------

    @Test
    public void drivingWithOpenDoorRaisesWarn() {
        source.snapshot = new DoorSnapshot(
                new boolean[]{true, false, false, false}, new boolean[4]);
        driving.driving = true;
        aggregator.register(adapter(true));

        AlertState state = aggregator.refresh(1000L);
        assertEquals(AlertState.WARN, state.level());
        assertEquals(DoorAlertSource.ID, state.source());
        assertEquals("有「查看」动作才可获焦", DoorAlertSource.ACTION_OPEN, state.action());
        assertTrue(state.focusable());
    }

    @Test
    public void closedDoorsNeverRaise() {
        source.snapshot = new DoorSnapshot(new boolean[4], new boolean[4]);
        driving.driving = true;
        aggregator.register(adapter(true));

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void disabledSwitchNeverRaises() {
        source.snapshot = new DoorSnapshot(
                new boolean[]{true, true, true, true}, new boolean[4]);
        driving.driving = true;
        aggregator.register(adapter(false));

        assertFalse("开关关着，行驶中开门也不报", aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void drivingUnknownNeverRaises() {
        source.snapshot = new DoorSnapshot(
                new boolean[]{true, true, true, true}, new boolean[4]);
        driving.driving = false;
        aggregator.register(adapter(true));

        assertFalse("行驶状态拿不到就不报，不默认静止", aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void nullDrivingSourceNeverRaises() {
        source.snapshot = new DoorSnapshot(
                new boolean[]{true, false, false, false}, new boolean[4]);
        aggregator.register(new DoorAlertSource(source, true, null, null));

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void unavailableSnapshotNeverRaises() {
        source.snapshot = null;
        driving.driving = true;
        aggregator.register(adapter(true));

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void unavailableDoorCountNeverRaises() {
        source.snapshot = new DoorSnapshot(-1, -1);
        driving.driving = true;
        aggregator.register(adapter(true));

        assertFalse("读数不可用是 -1，不当成「有门未关」", aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void windowsDoNotTriggerTheDoorAlarm() {
        source.snapshot = new DoorSnapshot(
                new boolean[4], new boolean[]{true, true, true, true});
        driving.driving = true;
        aggregator.register(adapter(true));

        assertFalse("设计口径只看门，窗开不触发", aggregator.refresh(1000L).isAlarm());
    }

    // ---------------- 清除 ----------------

    @Test
    public void alarmClearsWhenDrivingStops() {
        source.snapshot = new DoorSnapshot(
                new boolean[]{true, false, false, false}, new boolean[4]);
        driving.driving = true;
        aggregator.register(adapter(true));
        assertEquals(AlertState.WARN, aggregator.refresh(1000L).level());

        driving.driving = false;
        assertEquals("降级第一次不改判", AlertState.WARN, aggregator.refresh(2000L).level());
        assertEquals("降级第二次确认，但 ttl 未满仍保持",
                AlertState.WARN, aggregator.refresh(3000L).level());
        assertFalse("ttl 满后才收起", aggregator.tick(9000L).isAlarm());
    }

    @Test
    public void alarmClearsWhenDoorCloses() {
        source.snapshot = new DoorSnapshot(
                new boolean[]{true, false, false, false}, new boolean[4]);
        driving.driving = true;
        aggregator.register(adapter(true));
        assertEquals(AlertState.WARN, aggregator.refresh(1000L).level());

        source.snapshot = new DoorSnapshot(new boolean[4], new boolean[4]);
        assertEquals("降级第一次不改判", AlertState.WARN, aggregator.refresh(2000L).level());
        assertEquals("降级第二次确认，但 ttl 未满仍保持",
                AlertState.WARN, aggregator.refresh(3000L).level());
        assertFalse("ttl 满后才收起", aggregator.tick(9000L).isAlarm());
    }

    // ---------------- 假实现 ----------------

    /** 内存车门源：只回放预设快照，不读系统。 */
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

    /** 可拨的行驶状态：单测里直接改 {@code driving}。 */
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
