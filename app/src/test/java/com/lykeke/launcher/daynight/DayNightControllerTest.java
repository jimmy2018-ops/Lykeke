package com.lykeke.launcher.daynight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * 日夜模式调度单元测试（P6，对应 docs/ARCHITECTURE.md 2.8 节）。
 *
 * <p>覆盖接线关心的五件事：
 * <ol>
 *   <li>按配置时间算模式，含跨零点窗口与默认 06:00/18:00 口径；</li>
 *   <li>下一次切换点严格晚于当前时刻、且不超过 24 小时；</li>
 *   <li>手动切换与调度模式切换都会同步落盘，重启后能读回；</li>
 *   <li>非法入参走 onError，不改现状、不落盘；</li>
 *   <li>传感器档在无光感时降级为定时并明确告知，不静默失灵。</li>
 * </ol>
 *
 * <p>单测跑在 JVM 上，没有 Context、没有光感，所以控制器走「无系统交互」分支：
 * 时间判定、落盘、回调照常工作，闹钟与传感器被安全跳过。
 */
public class DayNightControllerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DayNightSettings settings;
    private RecordingListener listener;
    private long nowMillis;

    /** 记录全部回调，断言顺序与次数。 */
    private static final class RecordingListener implements IDayNightController.Listener {
        final List<Integer> modes = new ArrayList<Integer>();
        final List<String> errors = new ArrayList<String>();

        @Override
        public void onModeChanged(int newMode) {
            modes.add(newMode);
        }

        @Override
        public void onError(String reason) {
            errors.add(reason);
        }
    }

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        settings = new DayNightSettings(storage);
        listener = new RecordingListener();
        nowMillis = at(12, 0);
    }

    private DayNightController controller() {
        return new DayNightController(null, settings, null,
                CapabilityGate.forTest(19), new DayNightController.TimeSource() {
                    @Override
                    public long nowMillis() {
                        return nowMillis;
                    }
                });
    }

    /** 用日历算一个绝对时刻，避免手算时间戳出错。 */
    private static long at(int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** 明天的 hour:minute；走日历加法，夏令时切换日也不会差一小时。 */
    private static long atTomorrow(int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(at(hour, minute));
        c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    // ---------------- 时间判定 ----------------

    @Test
    public void modeAt_defaultWindowMatchesHelper() {
        DayNightController c = controller();
        // 默认 06:00~18:00 必须与老 DayNightHelper 完全同口径，不能出现两套默认值
        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(5, 59));
        assertEquals(DayNightHelper.MODE_DAY, c.modeAt(6, 0));
        assertEquals(DayNightHelper.MODE_DAY, c.modeAt(17, 59));
        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(18, 0));
        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(0, 0));
    }

    @Test
    public void modeAt_customWindowApplies() {
        settings.saveSwitchTime(8, 30, 20, 15);
        DayNightController c = controller();

        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(8, 29));
        assertEquals(DayNightHelper.MODE_DAY, c.modeAt(8, 30));
        assertEquals(DayNightHelper.MODE_DAY, c.modeAt(20, 14));
        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(20, 15));
    }

    /** 跨零点：20:00 起日间、08:00 起夜间，22:00 与 03:00 都算日间。 */
    @Test
    public void modeAt_crossMidnightWindow() {
        settings.saveSwitchTime(20, 0, 8, 0);
        DayNightController c = controller();

        assertEquals(DayNightHelper.MODE_DAY, c.modeAt(22, 0));
        assertEquals(DayNightHelper.MODE_DAY, c.modeAt(3, 0));
        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(8, 0));
        assertEquals(DayNightHelper.MODE_NIGHT, c.modeAt(19, 59));
    }

    @Test
    public void isInDayWindow_handlesNormalAndWrapped() {
        assertTrue(DayNightWindow.isInDayWindow(12 * 60, 6 * 60, 18 * 60));
        assertFalse(DayNightWindow.isInDayWindow(18 * 60, 6 * 60, 18 * 60));
        assertTrue(DayNightWindow.isInDayWindow(22 * 60, 20 * 60, 8 * 60));
        assertTrue(DayNightWindow.isInDayWindow(1 * 60, 20 * 60, 8 * 60));
        assertFalse(DayNightWindow.isInDayWindow(9 * 60, 20 * 60, 8 * 60));
    }

    // ---------------- 下一次切换点 ----------------

    @Test
    public void nextSwitchAt_picksNearestFuturePoint() {
        DayNightController c = controller();
        // 12:00 → 下一次是 18:00 夜间
        assertEquals(at(18, 0), c.nextSwitchAt(at(12, 0)));
        // 20:00 → 下一次是次日 06:00 日间
        assertEquals(atTomorrow(6, 0), c.nextSwitchAt(at(20, 0)));
        // 05:00 → 下一次是 06:00
        assertEquals(at(6, 0), c.nextSwitchAt(at(5, 0)));
    }

    @Test
    public void nextSwitchAt_isStrictlyFutureAtBoundary() {
        DayNightController c = controller();
        long next = c.nextSwitchAt(at(18, 0));
        assertTrue("到点后必须排到下一次，否则会原地重复触发",
                next > at(18, 0));
        assertEquals(atTomorrow(6, 0), next);
    }

    @Test
    public void nextSwitchAt_customTimeRespected() {
        settings.saveSwitchTime(7, 0, 19, 30);
        DayNightController c = controller();
        // 06:00 还没到今天的 07:00，排今天
        assertEquals(at(7, 0), c.nextSwitchAt(at(6, 0)));
        assertEquals(at(19, 30), c.nextSwitchAt(at(8, 0)));
        // 21:00 之后下一次是次日 07:00
        assertEquals(atTomorrow(7, 0), c.nextSwitchAt(at(21, 0)));
    }

    // ---------------- 启动与查询 ----------------

    @Test
    public void start_pushesCurrentModeToNewListener() {
        DayNightController c = controller();
        c.start(listener);

        assertEquals(1, listener.modes.size());
        assertEquals(DayNightHelper.MODE_DAY, (int) listener.modes.get(0));
        assertEquals(DayNightHelper.MODE_DAY, c.currentMode());
        assertTrue(listener.errors.isEmpty());
    }

    @Test
    public void start_isIdempotentForSameListener() {
        DayNightController c = controller();
        c.start(listener);
        c.start(listener);
        assertEquals(1, listener.modes.size());
    }

    @Test
    public void currentMode_beforeStart_usesPersistedOrTime() {
        assertEquals(DayNightHelper.MODE_DAY, controller().currentMode());

        settings.saveLastMode(DayNightHelper.MODE_NIGHT);
        assertEquals(DayNightHelper.MODE_NIGHT, controller().currentMode());
    }

    @Test
    public void stop_silencesCallbacks() {
        DayNightController c = controller();
        c.start(listener);
        c.stop();

        c.setManualMode(DayNightHelper.MODE_NIGHT);
        assertEquals(1, listener.modes.size());
    }

    // ---------------- 手动切换 ----------------

    @Test
    public void setManualMode_appliesAndPersists() {
        DayNightController c = controller();
        c.start(listener);

        c.setManualMode(DayNightHelper.MODE_NIGHT);
        assertEquals(DayNightHelper.MODE_NIGHT, c.currentMode());
        assertEquals(DayNightHelper.MODE_NIGHT, (int) listener.modes.get(listener.modes.size() - 1));
        // 熄火断电不丢：新实例从同一份闪存读回来
        assertEquals(DayNightHelper.MODE_NIGHT, new DayNightController(null, settings, null,
                CapabilityGate.forTest(19), null).currentMode());
    }

    @Test
    public void setManualMode_sameModeDoesNotRepeatCallback() {
        DayNightController c = controller();
        c.start(listener);
        int before = listener.modes.size();

        c.setManualMode(DayNightHelper.MODE_DAY);
        assertEquals(before, listener.modes.size());
    }

    @Test
    public void setManualMode_rejectsIllegalValue() {
        DayNightController c = controller();
        c.start(listener);

        c.setManualMode(7);
        assertFalse(listener.errors.isEmpty());
        assertEquals(DayNightHelper.MODE_DAY, c.currentMode());
    }

    // ---------------- 调度模式 ----------------

    @Test
    public void scheduleMode_defaultsToTimedAndPersists() {
        DayNightController c = controller();
        assertEquals(IDayNightController.SCHEDULE_TIMED, c.scheduleMode());

        c.setScheduleMode(IDayNightController.SCHEDULE_MANUAL);
        assertEquals(IDayNightController.SCHEDULE_MANUAL, c.scheduleMode());
        assertEquals(IDayNightController.SCHEDULE_MANUAL, settings.scheduleMode());
    }

    @Test
    public void setScheduleMode_rejectsIllegalValue() {
        DayNightController c = controller();
        c.start(listener);

        c.setScheduleMode(9);
        assertFalse(listener.errors.isEmpty());
        assertEquals(IDayNightController.SCHEDULE_TIMED, c.scheduleMode());
    }

    /** 手动档：启动时认落盘的手动模式，不被当前时间覆盖。 */
    @Test
    public void manualSchedule_keepsPersistedMode() {
        settings.saveScheduleMode(IDayNightController.SCHEDULE_MANUAL);
        settings.saveLastMode(DayNightHelper.MODE_NIGHT);

        DayNightController c = controller();
        c.start(listener);
        assertEquals(DayNightHelper.MODE_NIGHT, c.currentMode());
    }

    /** 无光感时必须降级为定时并说明原因，不能让用户以为选上了却不动。 */
    @Test
    public void sensorSchedule_degradesWithoutSensor() {
        DayNightController c = controller();
        c.start(listener);

        c.setScheduleMode(IDayNightController.SCHEDULE_SENSOR);

        assertEquals(IDayNightController.SCHEDULE_TIMED, c.scheduleMode());
        assertEquals(1, listener.errors.size());
        assertTrue(listener.errors.get(0).contains("光感"));
    }

    @Test
    public void sensorFollowAvailable_falseWithoutContext() {
        assertFalse(controller().sensorFollowAvailable());
    }

    // ---------------- 切换时间 ----------------

    @Test
    public void setSwitchTime_persistsAndRecomputes() {
        DayNightController c = controller();
        c.start(listener);
        int before = listener.modes.size();

        // 12:00 现在落在「夜间」窗口里（日间改为 20:00~08:00）
        c.setSwitchTime(20, 0, 8, 0);

        assertEquals(20, settings.dayHour());
        assertEquals(0, settings.dayMinute());
        assertEquals(8, settings.nightHour());
        assertEquals(0, settings.nightMinute());
        assertEquals(DayNightHelper.MODE_NIGHT, c.currentMode());
        assertEquals(before + 1, listener.modes.size());
    }

    @Test
    public void setSwitchTime_rejectsIllegalAndKeepsState() {
        DayNightController c = controller();
        c.start(listener);

        c.setSwitchTime(24, 0, 18, 0);
        c.setSwitchTime(6, 60, 18, 0);
        c.setSwitchTime(6, 0, 6, 0);

        assertEquals(3, listener.errors.size());
        assertEquals(6, settings.dayHour());
        assertEquals(18, settings.nightHour());
    }

    // ---------------- 设置持久化 ----------------

    @Test
    public void settings_surviveReload() {
        settings.saveSwitchTime(7, 15, 19, 45);
        settings.saveScheduleMode(IDayNightController.SCHEDULE_MANUAL);
        settings.saveLastMode(DayNightHelper.MODE_NIGHT);

        DayNightSettings reloaded = new DayNightSettings(storage);
        assertEquals(7, reloaded.dayHour());
        assertEquals(15, reloaded.dayMinute());
        assertEquals(19, reloaded.nightHour());
        assertEquals(45, reloaded.nightMinute());
        assertEquals(IDayNightController.SCHEDULE_MANUAL, reloaded.scheduleMode());
        assertEquals(DayNightHelper.MODE_NIGHT, reloaded.lastMode());
    }

    @Test
    public void settings_commitEveryWrite() {
        int before = prefs.getCommitCount();
        settings.saveSwitchTime(7, 0, 19, 0);
        assertTrue("切换时间必须同步落盘，熄火即断电", prefs.getCommitCount() > before);

        before = prefs.getCommitCount();
        settings.saveLastMode(DayNightHelper.MODE_NIGHT);
        assertTrue(prefs.getCommitCount() > before);
    }

    @Test
    public void settings_rejectIllegalTimeAndMode() {
        assertFalse(settings.saveSwitchTime(-1, 0, 18, 0));
        assertFalse(settings.saveSwitchTime(6, 0, 6, 0));
        assertFalse(settings.saveScheduleMode(5));
        assertFalse(settings.saveLastMode(-1));

        assertEquals(DayNightSettings.DEFAULT_SCHEDULE_MODE, settings.scheduleMode());
        assertEquals(DayNightHelper.MODE_UNSET, settings.lastMode());
    }

    @Test
    public void settings_nullStorageDoesNotCrash() {
        DayNightSettings memoryOnly = new DayNightSettings(null);
        assertTrue(memoryOnly.saveSwitchTime(7, 0, 19, 0));
        // 没有落盘源时退化为纯内存：本实例内读得到，但不能跨实例持久
        assertEquals(7, memoryOnly.dayHour());
        assertEquals(19, memoryOnly.nightHour());
        assertEquals(6, new DayNightSettings(null).dayHour());
    }
}
