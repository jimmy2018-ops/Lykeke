package com.lykeke.launcher.keepalive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 保活统一编排单测。
 *
 * <p>用假的 {@link KeepAliveController.Platform} 把 Service / AlarmManager / 包管理
 * 整个挡在外面，因此不需要真车机、不需要真闹钟，就能把「启停常驻服务、挂/摘自检闹钟、
 * 被划掉后调度重启、开关切换、被系统杀掉后恢复」这些编排分支全部走一遍。
 *
 * <p>能力门注入 {@link CapabilityGate#forTest(int)}，覆盖 API 19（无前台服务能力）
 * 与 API 26（有前台服务能力）两档，验证前台参数确实按能力门下发。
 */
public class KeepAliveControllerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private FakePlatform platform;
    private RecordingListener listener;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        platform = new FakePlatform();
        listener = new RecordingListener();
    }

    private KeepAliveController controllerAt(int sdkInt) {
        return new KeepAliveController(platform, new KeepAliveSettings(storage),
                new IntegrityGuard(storage), CapabilityGate.forTest(sdkInt));
    }

    // ---------------- 启动 / 停止 ----------------

    @Test
    public void startArmsResidentServiceAndPeriodicCheck() {
        KeepAliveController controller = controllerAt(19);
        controller.start();

        assertTrue(controller.isRunning());
        assertEquals(1, platform.startResidentCount);
        assertEquals(KeepAliveController.CHECK_INTERVAL_MILLIS, platform.periodicInterval);
        assertTrue(platform.restartCancelled);
    }

    @Test
    public void startPassesForegroundFlagByCapabilityGate() {
        controllerAt(19).start();
        assertFalse(platform.lastForeground);

        platform.reset();
        controllerAt(26).start();
        assertTrue(platform.lastForeground);
    }

    @Test
    public void startIsIdempotent() {
        KeepAliveController controller = controllerAt(19);
        controller.start();
        controller.start();
        assertEquals(1, platform.startResidentCount);
    }

    @Test
    public void startWhenDisabledDoesNotArmAnything() {
        new KeepAliveSettings(storage).setEnabled(false);
        KeepAliveController controller = controllerAt(19);
        controller.start();

        assertTrue(controller.isRunning());
        assertEquals(0, platform.startResidentCount);
        assertEquals(-1L, platform.periodicInterval);
    }

    @Test
    public void stopStopsResidentAndMarksCleanExit() {
        KeepAliveController controller = controllerAt(19);
        controller.start();
        controller.stop();

        assertFalse(controller.isRunning());
        assertEquals(1, platform.stopResidentCount);
        assertTrue(platform.periodicCancelled);
        assertFalse(new IntegrityGuard(storage).inspect().interrupted());
    }

    // ---------------- 被划掉后重启 ----------------

    @Test
    public void taskRemovedSchedulesRestartAndNotifies() {
        KeepAliveController controller = controllerAt(19);
        controller.addListener(listener);
        controller.start();

        controller.onTaskRemoved();

        assertEquals(KeepAliveController.RESTART_DELAY_MILLIS, platform.restartDelay);
        assertEquals(1, listener.restartScheduledCount);
    }

    @Test
    public void taskRemovedWhenDisabledDoesNothing() {
        KeepAliveController controller = controllerAt(19);
        controller.setEnabled(false);
        controller.start();

        controller.onTaskRemoved();

        assertEquals(-1L, platform.restartDelay);
        assertEquals(0, listener.restartScheduledCount);
    }

    // ---------------- 闹钟自检 ----------------

    @Test
    public void alarmFiredRestartsResidentServiceWhenDown() {
        KeepAliveController controller = controllerAt(19);
        controller.start();
        assertEquals(1, platform.startResidentCount);

        platform.residentRunning = false;
        controller.onAlarmFired();

        assertEquals(2, platform.startResidentCount);
        assertEquals(KeepAliveController.CHECK_INTERVAL_MILLIS, platform.periodicInterval);
    }

    @Test
    public void alarmFiredStartsEverythingWhenProcessWasDead() {
        KeepAliveController controller = controllerAt(19);
        controller.onAlarmFired();

        assertTrue(controller.isRunning());
        assertEquals(1, platform.startResidentCount);
    }

    @Test
    public void alarmFiredWhenDisabledDoesNothing() {
        new KeepAliveSettings(storage).setEnabled(false);
        KeepAliveController controller = controllerAt(19);
        controller.onAlarmFired();

        assertFalse(controller.isRunning());
        assertEquals(0, platform.startResidentCount);
    }

    // ---------------- 开关 ----------------

    @Test
    public void enablingAndDisablingSwitchDisarmsAndRearms() {
        KeepAliveController controller = controllerAt(19);
        controller.start();

        controller.setEnabled(false);
        assertFalse(controller.isEnabled());
        assertEquals(1, platform.stopResidentCount);

        controller.setEnabled(true);
        assertTrue(controller.isEnabled());
        assertEquals(2, platform.startResidentCount);
    }

    @Test
    public void switchIsOnByDefaultAndPersisted() {
        KeepAliveController controller = controllerAt(19);
        assertTrue(controller.isEnabled());

        controller.setEnabled(false);
        assertFalse(new KeepAliveSettings(storage).isEnabled());
    }

    // ---------------- 开机与完整性恢复 ----------------

    @Test
    public void bootCompletedStartsOnlyWhenEnabled() {
        KeepAliveController enabled = controllerAt(19);
        enabled.onBootCompleted();
        assertTrue(enabled.isRunning());
        assertEquals(1, platform.startResidentCount);

        platform.reset();
        new KeepAliveSettings(storage).setEnabled(false);
        KeepAliveController disabled = controllerAt(19);
        disabled.onBootCompleted();
        assertFalse(disabled.isRunning());
        assertEquals(0, platform.startResidentCount);
    }

    @Test
    public void interruptedProcessRestoresIntegrityAndNotifies() {
        // 上一次进程启动后没来得及正常退出（被杀 / 断电）
        IntegrityGuard previous = new IntegrityGuard(storage);
        previous.restore(1_000L);

        KeepAliveController controller = controllerAt(19);
        controller.addListener(listener);
        controller.start();

        assertEquals(1, listener.integrityRestoredCount);
        assertEquals(1, new IntegrityGuard(storage).restartCount());
        assertTrue(platform.residentRunning);
    }

    @Test
    public void cleanExitIsNotReportedAsInterrupted() {
        IntegrityGuard previous = new IntegrityGuard(storage);
        previous.restore(1_000L);
        previous.markCleanExit(2_000L);

        KeepAliveController controller = controllerAt(19);
        controller.addListener(listener);
        controller.start();

        assertEquals(0, listener.integrityRestoredCount);
    }

    @Test
    public void bootAutostartAvailabilityIsExposed() {
        platform.bootAutostart = false;
        KeepAliveController controller = controllerAt(19);
        controller.start();
        assertFalse(controller.isBootAutostartAvailable());
    }

    // ---------------- 测试替身 ----------------

    /** 假平台出口：只记录被调了什么、参数是多少。 */
    private static final class FakePlatform implements KeepAliveController.Platform {

        boolean residentRunning;
        boolean bootAutostart = true;
        int startResidentCount;
        int stopResidentCount;
        boolean lastForeground;
        long restartDelay = -1L;
        boolean restartCancelled;
        long periodicInterval = -1L;
        boolean periodicCancelled;

        @Override
        public boolean isResidentRunning() {
            return residentRunning;
        }

        @Override
        public void startResident(boolean foreground) {
            startResidentCount++;
            lastForeground = foreground;
            residentRunning = true;
        }

        @Override
        public void stopResident() {
            stopResidentCount++;
            residentRunning = false;
        }

        @Override
        public void scheduleRestart(long delayMillis) {
            restartDelay = delayMillis;
        }

        @Override
        public void cancelRestart() {
            restartCancelled = true;
        }

        @Override
        public void schedulePeriodicCheck(long intervalMillis) {
            periodicInterval = intervalMillis;
        }

        @Override
        public void cancelPeriodicCheck() {
            periodicCancelled = true;
        }

        @Override
        public boolean isBootAutostartAvailable() {
            return bootAutostart;
        }

        void reset() {
            residentRunning = false;
            startResidentCount = 0;
            stopResidentCount = 0;
            lastForeground = false;
            restartDelay = -1L;
            restartCancelled = false;
            periodicInterval = -1L;
            periodicCancelled = false;
        }
    }

    /** 回调计数替身。 */
    private static final class RecordingListener implements IKeepAliveController.Listener {

        int restartScheduledCount;
        int integrityRestoredCount;

        @Override
        public void onRestartScheduled() {
            restartScheduledCount++;
        }

        @Override
        public void onIntegrityRestored() {
            integrityRestoredCount++;
        }
    }
}
