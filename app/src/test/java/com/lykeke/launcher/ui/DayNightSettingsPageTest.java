package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.DayNightSettings;
import com.lykeke.launcher.daynight.IDayNightController;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 日夜设置页的状态判定单测（P1-3）。
 *
 * <p>派单要求「不测 Android View 本身」，所以这里只测
 * {@link DayNightSettingsDraft}（纯 Java 草稿）与页面暴露的纯函数：
 * 三态切换、非法时间拒绝、越界钳制、步进环绕。
 *
 * <p>页面构造在 JVM 上需要 android View，故不实例化页面；写入链路
 * （setScheduleMode / setSwitchTime 落盘）由既有的 {@code DayNightControllerTest} 覆盖，
 * 本类只补页面自己的判定，不重复测控制器。
 */
public class DayNightSettingsPageTest {

    private static final int MANUAL = IDayNightController.SCHEDULE_MANUAL;
    private static final int TIMED = IDayNightController.SCHEDULE_TIMED;
    private static final int SENSOR = IDayNightController.SCHEDULE_SENSOR;

    private InMemorySharedPreferences prefs;
    private DayNightSettings settings;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        settings = new DayNightSettings(new StorageRepository(prefs));
    }

    // ---------------- 三态切换 ----------------

    @Test
    public void draftStartsFromControllerStoredValues() {
        settings.saveSwitchTime(7, 15, 19, 45);
        settings.saveScheduleMode(MANUAL);
        DayNightSettingsDraft draft =
                DayNightSettingsDraft.from(controller());

        assertEquals(MANUAL, draft.mode());
        assertEquals(7, draft.dayHour());
        assertEquals(15, draft.dayMinute());
        assertEquals(19, draft.nightHour());
        assertEquals(45, draft.nightMinute());
    }

    @Test
    public void draftFallsBackToDefaultsWithoutController() {
        DayNightSettingsDraft draft = DayNightSettingsDraft.from(null);
        assertEquals(DayNightSettings.DEFAULT_SCHEDULE_MODE, draft.mode());
        assertEquals(DayNightHelper.DAY_START_HOUR, draft.dayHour());
        assertEquals(DayNightHelper.DAY_START_MINUTE, draft.dayMinute());
        assertEquals(DayNightHelper.NIGHT_START_HOUR, draft.nightHour());
        assertEquals(DayNightHelper.NIGHT_START_MINUTE, draft.nightMinute());
    }

    @Test
    public void draftSwitchesBetweenAllThreeModes() {
        DayNightSettingsDraft draft = DayNightSettingsDraft.from(null);

        draft.selectMode(MANUAL);
        assertEquals(MANUAL, draft.mode());
        draft.selectMode(TIMED);
        assertEquals(TIMED, draft.mode());
        draft.selectMode(SENSOR);
        assertEquals(SENSOR, draft.mode());
    }

    @Test
    public void draftRejectsUnknownModeByFallingBackToDefault() {
        DayNightSettingsDraft draft = DayNightSettingsDraft.from(null);
        draft.selectMode(SENSOR);

        draft.selectMode(99);
        assertEquals("非法档回落默认档，草稿不许进入不存在的状态",
                DayNightSettings.DEFAULT_SCHEDULE_MODE, draft.mode());
        draft.selectMode(-1);
        assertEquals(DayNightSettings.DEFAULT_SCHEDULE_MODE, draft.mode());
    }

    // ---------------- 时间合法性（唯一口径） ----------------

    @Test
    public void defaultWindowIsValid() {
        assertTrue(DayNightSettingsDraft.from(null).isValidTime());
    }

    @Test
    public void sameDayAndNightStartIsRejected() {
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(TIMED, 6, 0, 6, 0);
        assertFalse("两个起点相同会让日间窗口长度为零", draft.isValidTime());
    }

    @Test
    public void crossMidnightWindowIsValid() {
        // 20:00 起日间、08:00 起夜间：允许跨零点
        assertTrue(new DayNightSettingsDraft(TIMED, 20, 0, 8, 0).isValidTime());
    }

    @Test
    public void sameMinuteOfDayInDifferentFieldsIsRejected() {
        // 6:30 与 6:30 只是写法不同，仍是同一时刻
        assertFalse(new DayNightSettingsDraft(TIMED, 6, 30, 6, 30).isValidTime());
    }

    @Test
    public void validationMatchesTheSingleSharedRule() {
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(TIMED, 6, 0, 18, 0);
        assertEquals("页面判定必须与 DayNightSettings 完全同口径",
                DayNightSettings.isValidTime(6, 0, 18, 0), draft.isValidTime());
    }

    // ---------------- 越界钳制 ----------------

    @Test
    public void outOfRangeInputIsClampedOnConstruction() {
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(42, 30, 90, -3, 120);
        assertEquals("非法档回落默认", DayNightSettings.DEFAULT_SCHEDULE_MODE, draft.mode());
        assertEquals("小时上界钳到 23", 23, draft.dayHour());
        assertEquals("分钟上界钳到 59", 59, draft.dayMinute());
        assertEquals("小时下界钳到 0", 0, draft.nightHour());
        assertEquals("分钟上界钳到 59", 59, draft.nightMinute());
        assertTrue("钳制后必须是一个合法窗口", draft.isValidTime());
    }

    @Test
    public void clampHelperHandlesBothEnds() {
        assertEquals(0, DayNightSettingsDraft.clamp(-1, 24));
        assertEquals(23, DayNightSettingsDraft.clamp(24, 24));
        assertEquals(59, DayNightSettingsDraft.clamp(60, 60));
        assertEquals(0, DayNightSettingsDraft.clamp(0, 60));
    }

    // ---------------- 步进环绕 ----------------

    @Test
    public void hourStepsWrapAroundMidnight() {
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(TIMED, 23, 0, 0, 0);
        draft.stepDayHour(1);
        assertEquals("23 点加一回到 0 点", 0, draft.dayHour());
        draft.stepDayHour(-1);
        assertEquals("0 点减一回到 23 点", 23, draft.dayHour());
    }

    @Test
    public void minuteStepsWrapAroundTheHour() {
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(TIMED, 6, 59, 18, 0);
        draft.stepDayMinute(1);
        assertEquals("59 分加一回到 0 分", 0, draft.dayMinute());
        draft.stepDayMinute(-1);
        assertEquals("0 分减一回到 59 分", 59, draft.dayMinute());
    }

    @Test
    public void nightFieldsStepIndependently() {
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(TIMED, 6, 0, 18, 0);
        draft.stepNightHour(2);
        draft.stepNightMinute(-15);
        assertEquals(20, draft.nightHour());
        assertEquals(45, draft.nightMinute());
        assertEquals("日间字段不受夜间步进影响", 6, draft.dayHour());
        assertEquals(0, draft.dayMinute());
    }

    @Test
    public void wrapHelperIsStableForLargeDeltas() {
        assertEquals(1, DayNightSettingsDraft.wrap(25, 24));
        assertEquals(23, DayNightSettingsDraft.wrap(-1, 24));
        assertEquals(11, DayNightSettingsDraft.wrap(-13, 24));
        assertEquals(0, DayNightSettingsDraft.wrap(48, 24));
    }

    // ---------------- 显示格式 ----------------

    @Test
    public void timeTextIsAlwaysTwoDigits() {
        assertEquals("06:00", DayNightSettingsPage.timeText(6, 0));
        assertEquals("23:59", DayNightSettingsPage.timeText(23, 59));
        assertEquals("00:05", DayNightSettingsPage.timeText(0, 5));
        assertEquals("08", DayNightSettingsPage.twoDigits(8));
        assertEquals("00", DayNightSettingsPage.twoDigits(0));
    }

    @Test
    public void stepDownToTheSameStartIsDetectedAsInvalid() {
        // 日间 06:00 / 夜间 07:00，把夜间往回拨一小时就撞上日间起点
        DayNightSettingsDraft draft =
                new DayNightSettingsDraft(TIMED, 6, 0, 7, 0);
        assertTrue(draft.isValidTime());
        draft.stepNightHour(-1);
        assertFalse("撞上同一时刻必须被拒，界面据此提示", draft.isValidTime());
    }

    // ---------------- 页面级接线（null context，不加载布局） ----------------

    /**
     * 页面在 JVM 上以 null context 构造：不 inflate 布局，但构造、绑定、
     * 写控制器的链路照常跑。照 {@code KeyCapturePageTest} 成例。
     */
    private DayNightSettingsPage page(DayNightController controller) {
        return new DayNightSettingsPage(null, controller, CapabilityGate.forTest(19), null);
    }

    @Test
    public void pageSavesTimeThroughTheController() {
        DayNightController controller = controller();
        DayNightSettingsPage page = page(controller);

        page.applyStep(0, 2);        // 日间小时 6 → 8
        page.applyStep(1, 30);       // 日间分钟 0 → 30
        page.save();

        assertEquals("写入必须落到存储层", 8, settings.dayHour());
        assertEquals(30, settings.dayMinute());
        assertEquals("夜间起点未动", 18, settings.nightHour());
        assertEquals(0, settings.nightMinute());
    }

    @Test
    public void pageSwitchesModeThroughTheController() {
        DayNightController controller = controller();
        DayNightSettingsPage page = page(controller);

        page.selectMode(MANUAL);
        assertEquals(MANUAL, settings.scheduleMode());

        page.selectMode(TIMED);
        assertEquals(TIMED, settings.scheduleMode());
    }

    @Test
    public void pageRefusesInvalidTimeAndWritesNothing() {
        DayNightController controller = controller();
        DayNightSettingsPage page = page(controller);

        // 把夜间小时拨到与日间起点相同：06:00 / 06:00
        page.applyStep(2, -12);
        page.save();

        assertEquals("非法时间不许落盘：日间仍是默认值", 6, settings.dayHour());
        assertEquals("夜间起点必须保持原值，不能写成 6", 18, settings.nightHour());
    }

    @Test
    public void pageRejectsSensorModeWhenUnavailable() {
        DayNightController controller = controller();
        DayNightSettingsPage page = page(controller);
        assertFalse("JVM 上没有光感也没有系统 UiMode", page.sensorAvailable());

        page.selectMode(SENSOR);
        assertEquals("光感不可用时不改档，也不落盘", TIMED, settings.scheduleMode());
    }

    @Test
    public void pageFallsBackToTimedWhenStoredSensorIsUnavailable() {
        // 别的车机上选过光感档，这台没有光感：进页面就该显示实际生效的定时档
        settings.saveScheduleMode(SENSOR);
        DayNightSettingsPage page = page(controller());
        page.save();
        assertEquals("回读能对上，不会误报「设置未能写入」", TIMED, settings.scheduleMode());
    }

    @Test
    public void pageToleratesNullController() {
        DayNightSettingsPage page = page(null);
        page.applyStep(0, 1);        // 不抛异常即通过
        page.save();
        page.selectMode(TIMED);
        assertFalse(page.sensorAvailable());
    }

    private DayNightController controller() {
        return new DayNightController(null, settings, null,
                CapabilityGate.forTest(19), new DayNightController.TimeSource() {
                    @Override
                    public long nowMillis() {
                        return 0L;
                    }
                });
    }
}
