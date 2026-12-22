package com.lykeke.launcher.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>真实现状</b>（读代码得出）：三条阈值全部实现，各有独立落盘键，
 * 每次 {@code set} 立即同步写盘；读取时做钳制，所以落盘里存了越界值（旧版本写的、
 * 或被人改过）也不会让界面滑条越界。
 *
 * <p><b>实现了什么</b>：
 * <ul>
 *   <li>超速阈值 {@code warn_speed_limit_kmh}，0~200，0 表示关闭该提醒；</li>
 *   <li>行车未关门提醒 {@code warn_door_enabled}，布尔；</li>
 *   <li>电量低阈值 {@code warn_battery_limit_percent}，0~50。</li>
 * </ul>
 *
 * <p><b>没实现什么（如实说）</b>：判定函数——本类注释明确写
 * 「车机上一律拿不到车速 / 车门 / 电量时，判定函数直接返回 false，不做任何猜测」，
 * 而全类只有 {@code get} / {@code set} / {@code clamp}，<b>没有任何判定入口</b>。
 * 也就是说这三条阈值目前只被存下来与显示，<b>不会真的触发提醒</b>：
 * 触发要等车辆信号源（车速 / 门状态 / 电量）接进来。这里不为它写假测试。
 */
public class DriveWarnSettingsTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    // ---------------- 一、出厂默认值 ----------------

    @Test
    public void defaultsMatchThePrototype() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);

        assertEquals("超速阈值默认 100 km/h", 100, settings.getSpeedLimit());
        assertFalse("未关门提醒默认关", settings.isDoorEnabled());
        assertEquals("电量低阈值默认 20%", 20, settings.getBatteryLimit());
    }

    @Test
    public void defaultConstantsAreTheDocumentedOnes() {
        assertEquals(100, DriveWarnSettings.SPEED_DEFAULT);
        assertEquals(20, DriveWarnSettings.BATTERY_DEFAULT);
        assertEquals(200, DriveWarnSettings.SPEED_MAX);
        assertEquals(50, DriveWarnSettings.BATTERY_MAX);
    }

    // ---------------- 二、落盘键 ----------------

    @Test
    public void storageKeysAreTheDocumentedOnes() {
        assertEquals("warn_speed_limit_kmh", DriveWarnSettings.KEY_SPEED_LIMIT);
        assertEquals("warn_door_enabled", DriveWarnSettings.KEY_DOOR_ENABLED);
        assertEquals("warn_battery_limit_percent", DriveWarnSettings.KEY_BATTERY_LIMIT);
    }

    // ---------------- 三、超速阈值：范围 / 越界钳制 / 落盘 ----------------

    @Test
    public void speedLimitInRangeIsStoredAndPersisted() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);

        settings.setSpeedLimit(120);
        assertEquals(120, settings.getSpeedLimit());
        assertEquals("立即同步落盘", 120,
                prefs.getInt(DriveWarnSettings.KEY_SPEED_LIMIT, -1));
        assertEquals(1, prefs.getCommitCount());
    }

    /** 0 是合法的「关闭该提醒」，不许被当成非法值钳掉。 */
    @Test
    public void zeroSpeedLimitMeansDisabledAndStays() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);
        settings.setSpeedLimit(0);

        assertEquals(0, settings.getSpeedLimit());
        assertEquals(0, prefs.getInt(DriveWarnSettings.KEY_SPEED_LIMIT, -1));
    }

    @Test
    public void speedLimitIsClampedBothWays() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);

        settings.setSpeedLimit(999);
        assertEquals("上界 200", DriveWarnSettings.SPEED_MAX, settings.getSpeedLimit());

        settings.setSpeedLimit(-50);
        assertEquals("下界 0", 0, settings.getSpeedLimit());
    }

    @Test
    public void speedLimitClampIsAlsoAppliedOnLoad() {
        // 落盘里被写进了越界值：读出来必须已经钳好
        prefs.edit().putInt(DriveWarnSettings.KEY_SPEED_LIMIT, 9999).commit();
        assertEquals(DriveWarnSettings.SPEED_MAX,
                new DriveWarnSettings(storage).getSpeedLimit());

        prefs.edit().putInt(DriveWarnSettings.KEY_SPEED_LIMIT, -7).commit();
        assertEquals(0, new DriveWarnSettings(storage).getSpeedLimit());
    }

    @Test
    public void settingTheSameSpeedLimitDoesNotWrite() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);
        settings.setSpeedLimit(90);
        int commits = prefs.getCommitCount();

        settings.setSpeedLimit(90);
        assertEquals("同值不写盘（老车机上每次 commit 都是可见卡顿）",
                commits, prefs.getCommitCount());
    }

    // ---------------- 四、电量阈值 ----------------

    @Test
    public void batteryLimitInRangeIsStoredAndPersisted() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);

        settings.setBatteryLimit(15);
        assertEquals(15, settings.getBatteryLimit());
        assertEquals(15, prefs.getInt(DriveWarnSettings.KEY_BATTERY_LIMIT, -1));
    }

    @Test
    public void batteryLimitIsClampedBothWays() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);

        settings.setBatteryLimit(101);
        assertEquals("上界 50", DriveWarnSettings.BATTERY_MAX, settings.getBatteryLimit());

        settings.setBatteryLimit(-1);
        assertEquals("下界 0", 0, settings.getBatteryLimit());
    }

    @Test
    public void batteryLimitClampIsAlsoAppliedOnLoad() {
        prefs.edit().putInt(DriveWarnSettings.KEY_BATTERY_LIMIT, 101).commit();
        assertEquals(DriveWarnSettings.BATTERY_MAX,
                new DriveWarnSettings(storage).getBatteryLimit());
    }

    // ---------------- 五、未关门提醒 ----------------

    @Test
    public void doorSwitchTogglesAndPersists() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);

        settings.setDoorEnabled(true);
        assertTrue(settings.isDoorEnabled());
        assertTrue(prefs.getBoolean(DriveWarnSettings.KEY_DOOR_ENABLED, false));

        settings.setDoorEnabled(false);
        assertFalse(settings.isDoorEnabled());
        assertFalse(prefs.getBoolean(DriveWarnSettings.KEY_DOOR_ENABLED, true));
    }

    @Test
    public void sameDoorValueDoesNotWrite() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);
        int commits = prefs.getCommitCount();

        settings.setDoorEnabled(false);       // 出厂就是 false
        assertEquals(commits, prefs.getCommitCount());
    }

    // ---------------- 六、重启后回读 ----------------

    @Test
    public void allThreeValuesSurviveRestart() {
        DriveWarnSettings settings = new DriveWarnSettings(storage);
        settings.setSpeedLimit(130);
        settings.setDoorEnabled(true);
        settings.setBatteryLimit(25);

        DriveWarnSettings reloaded = new DriveWarnSettings(new StorageRepository(prefs));
        assertEquals(130, reloaded.getSpeedLimit());
        assertTrue(reloaded.isDoorEnabled());
        assertEquals(25, reloaded.getBatteryLimit());
    }

    // ---------------- 七、纯钳制函数 ----------------

    @Test
    public void clampIsPureAndCoversBothEnds() {
        assertEquals(0, DriveWarnSettings.clamp(-1, 10));
        assertEquals(0, DriveWarnSettings.clamp(0, 10));
        assertEquals(5, DriveWarnSettings.clamp(5, 10));
        assertEquals(10, DriveWarnSettings.clamp(10, 10));
        assertEquals(10, DriveWarnSettings.clamp(11, 10));
    }

    @Test
    public void clampSpeedAndBatteryUseTheirOwnUpperBounds() {
        assertEquals(DriveWarnSettings.SPEED_MAX, DriveWarnSettings.clampSpeed(1000));
        assertEquals(DriveWarnSettings.BATTERY_MAX, DriveWarnSettings.clampBattery(1000));
        assertEquals("两个上界不能混用", 50, DriveWarnSettings.clampSpeed(50));
        assertEquals(50, DriveWarnSettings.clampBattery(50));
        assertEquals("速度可以到 200，电量不行", 200, DriveWarnSettings.clampSpeed(200));
    }

    // ---------------- 八、无存储时的降级 ----------------

    @Test
    public void settingsWithoutStorageStayUsable() {
        DriveWarnSettings memoryOnly = new DriveWarnSettings(null);

        assertEquals(DriveWarnSettings.SPEED_DEFAULT, memoryOnly.getSpeedLimit());
        memoryOnly.setSpeedLimit(80);
        assertEquals("内存态下也要能改", 80, memoryOnly.getSpeedLimit());
        memoryOnly.setDoorEnabled(true);
        assertTrue(memoryOnly.isDoorEnabled());
    }
}
