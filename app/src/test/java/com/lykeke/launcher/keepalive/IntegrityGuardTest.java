package com.lykeke.launcher.keepalive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 完整性守卫单测：验证「上次进程是否被非正常杀死」的判定、在途标记的置位/清除、
 * 非正常重启计数与最近存活时刻的落盘，以及无存储源时的内存降级。
 *
 * <p>判定口径只依赖落盘的在途标记，因此在 JVM 上复用同一份
 * {@link InMemorySharedPreferences} 造「上一次进程」与「本次进程」两个
 * {@link IntegrityGuard} 实例，就能精确模拟「重启后读上次现场」。
 */
public class IntegrityGuardTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    @Test
    public void firstRunIsNotInterrupted() {
        IntegrityGuard.Report report = new IntegrityGuard(storage).restore(1_000L);

        assertFalse(report.interrupted());
        assertEquals(0, report.restartCount());
        assertEquals(0L, report.lastSeenBeforeRestart());
    }

    @Test
    public void dirtyExitIsDetectedOnNextStart() {
        // 上一次进程：留下在途标记后被杀，没走 markCleanExit
        new IntegrityGuard(storage).restore(1_000L);

        IntegrityGuard.Report report = new IntegrityGuard(storage).restore(2_000L);

        assertTrue(report.interrupted());
        assertEquals(1, report.restartCount());
        assertEquals(1_000L, report.lastSeenBeforeRestart());
    }

    @Test
    public void cleanExitIsNotReportedAsInterrupted() {
        IntegrityGuard previous = new IntegrityGuard(storage);
        previous.restore(1_000L);
        previous.markCleanExit(2_000L);

        IntegrityGuard.Report report = new IntegrityGuard(storage).restore(3_000L);

        assertFalse(report.interrupted());
        assertEquals(0, report.restartCount());
    }

    @Test
    public void inspectDoesNotMutateState() {
        new IntegrityGuard(storage).restore(1_000L);
        IntegrityGuard guard = new IntegrityGuard(storage);

        assertTrue(guard.inspect().interrupted());
        // inspect 只读：在途标记仍在，下一次 restore 依旧判定为被杀
        assertTrue(guard.restore(2_000L).interrupted());
    }

    @Test
    public void restartCountAccumulatesAcrossDirtyRestarts() {
        new IntegrityGuard(storage).restore(1_000L);
        new IntegrityGuard(storage).restore(2_000L);
        IntegrityGuard.Report report = new IntegrityGuard(storage).restore(3_000L);

        assertTrue(report.interrupted());
        assertEquals(2, report.restartCount());
    }

    @Test
    public void lastSeenIsPersistedByRestoreAndTouch() {
        new IntegrityGuard(storage).restore(1_000L);
        assertEquals(1_000L, new IntegrityGuard(storage).inspect().lastSeenBeforeRestart());

        new IntegrityGuard(storage).touch(5_000L);
        assertEquals(5_000L, new IntegrityGuard(storage).inspect().lastSeenBeforeRestart());
    }

    @Test
    public void worksWithoutStorageUsingMemoryFallback() {
        IntegrityGuard guard = new IntegrityGuard(null);

        assertFalse(guard.restore(1_000L).interrupted());
        assertTrue(guard.restore(2_000L).interrupted());
        assertEquals(1, guard.restartCount());
    }
}
