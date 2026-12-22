package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.AlertState;

import org.junit.Before;
import org.junit.Test;

/**
 * 告警带显隐时序单测（§4A.6 补出五判据 + §4A.7 显示时长）。
 *
 * <p><b>时间一律显式传</b>：本类不读系统时钟，节拍全由 {@code nowMs} 决定，
 * 所以 3s 边界、补出重置、值变化不重新计时都是可复现的断言，不靠 {@code sleep}。
 *
 * <p><b>五判据逐条</b>（{@code docs/HMI-SmartBar与小窗-两个方向.md} 565~569 行）：
 * <ol>
 *   <li>抑制结束重新读一次源；</li>
 *   <li>抑制期间告警消失 → 不补出；</li>
 *   <li>抑制期间升级 → 补出升级后的那条（状态点取 danger）；</li>
 *   <li>抑制期间新增更高优先级 → 补出新的最高那条；</li>
 *   <li>补出时重新走最短 3s。</li>
 * </ol>
 */
public class AlertBandScheduleTest {

    private static final int OPEN = AlertSuppression.NOT_SUPPRESSED;
    private static final int HOLD = AlertSuppression.SUPPRESSED;

    private AlertBandSchedule schedule;

    @Before
    public void setUp() {
        schedule = new AlertBandSchedule();
    }

    /** 造一条告警；{@code since} 与 {@code nowMs} 无关，身份只看来源 + 等级。 */
    private static AlertState alarm(int level, String source, String title, String detail) {
        return AlertState.of(level, source, title, detail, "open:" + source, 0L,
                AlertState.DEFAULT_TTL_MS);
    }

    private static AlertState warnTire() {
        return alarm(AlertState.WARN, "tire", "1.7 bar", "左前轮 · 胎压 警告");
    }

    private static AlertState dangerTire() {
        return alarm(AlertState.DANGER, "tire", "1.3 bar", "左前轮 · 胎压 危险");
    }

    /** 记录被回读了几次、回读时给什么。 */
    private static final class Probe implements AlertBandSchedule.Resampler {

        AlertState value = AlertState.none();
        int reads;
        long lastNow;

        @Override
        public AlertState read(long nowMs) {
            reads++;
            lastNow = nowMs;
            return value;
        }
    }

    // ---------------- §4A.7 最短 3s ----------------

    @Test
    public void bandStaysForAtLeastThreeSeconds() {
        AlertBandSchedule.Plan first = schedule.tick(OPEN, warnTire(), 1000L, null);
        assertTrue(first.visible);

        // 告警消失，但只过了 1s：仍要显示手上那条（告警未消失不收起 + 不满 3s 不收起）
        AlertBandSchedule.Plan early = schedule.tick(OPEN, AlertState.none(), 2000L, null);
        assertTrue("差 2s 不许收", early.visible);
        assertEquals("显示的仍是那条告警", "1.7 bar", early.state.title());

        assertTrue("差 1ms 也不收", schedule.tick(OPEN, AlertState.none(), 3999L, null).visible);
        assertFalse("满 3s 才收", schedule.tick(OPEN, AlertState.none(), 4000L, null).visible);
        assertFalse(schedule.isVisible());
    }

    @Test
    public void alarmStillPresentIsNeverCleared() {
        schedule.tick(OPEN, warnTire(), 1000L, null);

        // 告警一直没消失，时间过去很久也不收（带是常驻提醒，不是通知横幅）
        assertTrue(schedule.isVisible());
        assertEquals(59000L, schedule.shownForMs(60000L));

        AlertBandSchedule.Plan later = schedule.tick(OPEN, warnTire(), 60000L, null);
        assertTrue("告警还在，带不收起", later.visible);
        assertEquals(59000L, schedule.shownForMs(60000L));
    }

    @Test
    public void valueChangeUpdatesInPlaceWithoutRestartingTheTimer() {
        schedule.tick(OPEN, warnTire(), 1000L, null);

        // 同一告警、读数变了（2.1 → 1.9 那种）：原地更新，计时起点不动
        AlertState updated = alarm(AlertState.WARN, "tire", "1.9 bar", "左前轮 · 胎压 警告");
        AlertBandSchedule.Plan plan = schedule.tick(OPEN, updated, 3000L, null);

        assertTrue(plan.visible);
        assertEquals("数字换成新的", "1.9 bar", plan.state.title());
        assertEquals("计时不重启：仍然是 2000ms", 2000L, schedule.shownForMs(3000L));

        // 于是它能在原来的 3s 边界上被收掉，而不是从 3000 重新数
        assertFalse("按 1000 起算已满 3s", schedule.tick(OPEN, AlertState.none(), 4000L, null).visible);
    }

    @Test
    public void noAlarmMeansNoBand() {
        AlertBandSchedule.Plan plan = schedule.tick(OPEN, AlertState.none(), 1000L, null);

        assertFalse(plan.visible);
        assertFalse(plan.state.isAlarm());
        assertTrue(plan.state == AlertState.none());
    }

    @Test
    public void nullSnapshotIsTreatedAsNoAlarm() {
        assertFalse(schedule.tick(OPEN, null, 1000L, null).visible);
    }

    // ---------------- §4A.6 判据 1：抑制结束回读源 ----------------

    @Test
    public void criterion1ReleaseResamplesInsteadOfReplayingTheOldAlarm() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.tick(HOLD, warnTire(), 2000L, null);       // 进抑制：带收起
        assertFalse(schedule.isVisible());

        Probe probe = new Probe();
        // 回读给的是「已经换过的那一条」——界面手上那份旧值必须不被采用
        probe.value = alarm(AlertState.WARN, "door", "右前门", "右前门未关");

        AlertBandSchedule.Plan plan = schedule.tick(OPEN, warnTire(), 3000L, probe);

        assertEquals("判据 1：抑制结束必须回读一次源", 1, probe.reads);
        assertEquals("回读拿到的时刻是本拍", 3000L, probe.lastNow);
        assertTrue(plan.released);
        assertTrue(plan.visible);
        assertEquals("补出的是回读结果，不是抑制前那条", "door", plan.state.source());
        assertEquals("右前门", plan.state.title());
    }

    @Test
    public void nullResamplerCannotReplayTheOldAlarm() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.tick(HOLD, warnTire(), 2000L, null);

        AlertBandSchedule.Plan plan = schedule.tick(OPEN, warnTire(), 3000L, null);

        assertTrue("确实是补出那一拍", plan.released);
        assertFalse("回读不到 = 没有告警，绝不回放旧那条", plan.visible);
        assertFalse(plan.state.isAlarm());
    }

    // ---------------- §4A.6 判据 2：消失了就不补出 ----------------

    @Test
    public void criterion2GoneWhileSuppressedIsNotReplayed() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.tick(HOLD, warnTire(), 2000L, null);

        Probe probe = new Probe();
        probe.value = AlertState.none();        // 抑制期间告警已经消失

        AlertBandSchedule.Plan plan = schedule.tick(OPEN, warnTire(), 3000L, probe);

        assertEquals(1, probe.reads);
        assertFalse("判据 2：不补出一条已经不存在的东西", plan.visible);
        assertFalse(schedule.isVisible());
    }

    // ---------------- §4A.6 判据 3：升级用升级后的那条 ----------------

    @Test
    public void criterion3UpgradeDuringSuppressionSurfacesTheUpgradedAlarm() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.tick(HOLD, warnTire(), 2000L, null);

        Probe probe = new Probe();
        probe.value = dangerTire();             // warn → danger

        AlertBandSchedule.Plan plan = schedule.tick(OPEN, warnTire(), 3000L, probe);

        assertTrue(plan.visible);
        assertEquals("判据 3：用升级后的那条", AlertState.DANGER, plan.state.level());
        assertEquals("状态点取 danger（AlertBandView 按 level 取 sg_status_danger）",
                AlertState.DANGER, plan.state.level());
    }

    // ---------------- §4A.6 判据 4：新增更高优先级 ----------------

    @Test
    public void criterion4NewHigherPriorityAlarmWins() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.tick(HOLD, warnTire(), 2000L, null);

        Probe probe = new Probe();
        // 聚合器已经按「danger > warn」挑过：回读给的就是当场最高那条
        probe.value = alarm(AlertState.DANGER, "door", "右前门", "右前门未关");

        AlertBandSchedule.Plan plan = schedule.tick(OPEN, warnTire(), 3000L, probe);

        assertTrue(plan.visible);
        assertEquals("判据 4：补出新的最高那条", "door", plan.state.source());
        assertEquals(AlertState.DANGER, plan.state.level());
    }

    // ---------------- §4A.6 判据 5：补出重新走 3s ----------------

    @Test
    public void criterion5ReleaseRestartsTheFullThreeSeconds() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.tick(HOLD, warnTire(), 5000L, null);

        Probe probe = new Probe();
        probe.value = warnTire();
        schedule.tick(OPEN, warnTire(), 9000L, probe);

        assertTrue(schedule.isVisible());
        assertEquals("补出那一刻重新计时", 0L, schedule.shownForMs(9000L));
        assertTrue("差 1ms 不收", schedule.tick(OPEN, AlertState.none(), 11999L, null).visible);
        assertFalse("满 3s（从补出算）才收",
                schedule.tick(OPEN, AlertState.none(), 12000L, null).visible);
    }

    @Test
    public void suppressionRetractsImmediately() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        assertTrue(schedule.isVisible());

        AlertBandSchedule.Plan plan = schedule.tick(HOLD, warnTire(), 1100L, null);

        assertFalse("抑制当拍就收，不等 3s", plan.visible);
        assertFalse(schedule.isVisible());
        assertEquals(0L, schedule.shownForMs(1100L));
    }

    // ---------------- §4A.8.2 BACK 手收 ----------------

    @Test
    public void backRetractsAndTheSameAlarmStaysDown() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        assertTrue("BACK 真的收掉了", schedule.retract());
        assertFalse(schedule.isVisible());

        // 同一条告警还在，下一拍不许自动浮回来（否则 BACK 等于没按）
        AlertBandSchedule.Plan next = schedule.tick(OPEN, warnTire(), 1500L, null);
        assertFalse("手收之后同一条不再自动浮回", next.visible);
    }

    @Test
    public void backThenUpgradeComesBackImmediately() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.retract();

        // 升级是安全变化，不许被一次手收挡住（warn → danger 换了身份）
        AlertBandSchedule.Plan upgraded = schedule.tick(OPEN, dangerTire(), 1500L, null);
        assertTrue(upgraded.visible);
        assertEquals(AlertState.DANGER, upgraded.state.level());
    }

    @Test
    public void backThenDifferentSourceComesBack() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.retract();

        AlertBandSchedule.Plan other = schedule.tick(OPEN,
                alarm(AlertState.WARN, "battery", "11.6 V", "12V 电压偏低"), 1500L, null);
        assertTrue("换成另一条来源是新告警，照常浮起", other.visible);
        assertEquals("battery", other.state.source());
    }

    @Test
    public void backOnAnAbsentBandIsANoop() {
        assertFalse(schedule.retract());
    }

    @Test
    public void alarmClearedAfterBackClearsTheDismissMemory() {
        schedule.tick(OPEN, warnTire(), 1000L, null);
        schedule.retract();

        // 告警真的消失了
        assertFalse(schedule.tick(OPEN, AlertState.none(), 2000L, null).visible);
        // 之后同一条再出现是一次全新的告警：浮起来
        assertTrue(schedule.tick(OPEN, warnTire(), 9000L, null).visible);
    }

    // ---------------- 站数与可获焦 ----------------

    @Test
    public void actionChipIsFocusableOnlyWhileTheBandIsUp() {
        AlertBandSchedule.Plan plan = schedule.tick(OPEN, warnTire(), 1000L, null);
        assertTrue("带上带「查看」→ 第 9 站", plan.actionFocusable());

        schedule.tick(HOLD, warnTire(), 1500L, null);
        assertFalse("收了就没有第 9 站", schedule.shownState().focusable());
    }

    @Test
    public void alarmWithoutActionIsOnlyEightStations() {
        AlertState noAction = AlertState.of(AlertState.WARN, "tire", "1.7 bar", "警告",
                null, 0L, AlertState.DEFAULT_TTL_MS);

        AlertBandSchedule.Plan plan = schedule.tick(OPEN, noAction, 1000L, null);

        assertTrue(plan.visible);
        assertFalse("没有动作 → 带上 0 站（§4A.8.1 ② 无动作 8 站）", plan.actionFocusable());
        assertEquals(8, AlertBandKeyRoute.stationCount(8, plan.actionFocusable()));
    }

    @Test
    public void retractTwiceIsIdempotent() {
        schedule.tick(OPEN, warnTire(), 1000L, null);

        assertTrue(schedule.retract());
        assertFalse("第二次没有东西可收", schedule.retract());
        assertSame(AlertState.none(), schedule.shownState());
    }
}
