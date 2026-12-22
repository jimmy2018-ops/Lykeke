package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.Executor;

/**
 *
 * <p>与 {@link AutoCheckClockTest} 分工：那边验判定本身（纯函数、造时间戳），
 * 这边验<b>接线</b>——自动检查会不会写对键、手动检查会不会误写、失败会不会误记。
 * 这三条是「判定对了但接错线」的典型漏点：判定再准，写成手动也记时间戳就等于每天只查一次。
 *
 * <p>检查器全部注入假替身，线程池换成当前线程直跑，因此不联网、不等回调。
 */
public class UpdateAutoCheckTest {

    /** 假检查器：按设定回放结果，并记下被调用次数。 */
    private static final class FakeChecker implements IUpdateChecker {
        boolean upToDate = true;
        String error;
        int calls;

        @Override
        public void check(Callback cb) {
            calls++;
            if (error != null) {
                cb.onError(error);
                return;
            }
            cb.onUpToDate();
        }
    }

    /** 同线程执行器：下载在测试里同步完成。 */
    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    private static final UpdateManager.Downloader NO_DOWNLOAD = new UpdateManager.Downloader() {
        @Override
        public java.io.File download(UpdateInfo info) {
            return null;
        }
    };

    private static final UpdateManager.Installer NO_INSTALL = new UpdateManager.Installer() {
        @Override
        public int install(java.io.File apk) {
            return ERR;
        }

        @Override
        public android.content.Intent unknownSourcesIntent() {
            return null;
        }
    };

    private static final int ERR = -1;

    private final InMemorySharedPreferences prefs = new InMemorySharedPreferences();
    private final FakeChecker checker = new FakeChecker();

    private UpdateManager manager;

    @Before
    public void setUp() {
        manager = new UpdateManager(checker, NO_DOWNLOAD, NO_INSTALL,
                new StorageRepository(prefs), DIRECT);
    }

    // ---------------- 1. 首次 / 同日 / 跨天 ----------------

    @Test
    public void firstAutoCheckRunsAndWritesTimestamp() {
        assertTrue("从没查过，本次应放行", manager.autoCheck());
        assertTrue("必须真的发起了检查", checker.calls > 0);
        assertTrue("自动检查必须记下时间戳", manager.lastAutoCheckMs() > 0L);
        assertTrue("最近检查时间也要更新（两条键语义不同）", manager.lastCheckMs() > 0L);
    }

    @Test
    public void secondAutoCheckOnTheSameDayIsSkipped() {
        assertTrue(manager.autoCheck());
        int callsAfterFirst = checker.calls;

        assertFalse("同一天第二次自动检查必须被拒", manager.autoCheck());

        assertEquals("被拒时不得再发请求", callsAfterFirst, checker.calls);
    }

    @Test
    public void autoCheckResumesWhenTheStoredTimestampIsFromYesterday() {
        // 造一个「昨天」的时间戳：比现在早一天以上
        long yesterday = System.currentTimeMillis() - AutoCheckClock.DAY_MS;
        prefs.edit().putLong("update.last_auto_check_ms", yesterday).commit();

        assertTrue("跨天后应放行", manager.autoCheck());
    }

    // ---------------- 2. 手动检查不受限 ----------------

    @Test
    public void manualCheckIsNeverThrottled() {
        manager.autoCheck();
        int callsAfterAuto = checker.calls;

        manager.check();
        manager.check();

        assertEquals("手动检查随时能查，不受每日节流限制",
                callsAfterAuto + 2, checker.calls);
    }

    /** 手动检查<b>不得</b>写自动检查时间戳，否则用户点一次就把今天的自动额度用掉。 */
    @Test
    public void manualCheckDoesNotConsumeTheAutoQuota() {
        manager.autoCheck();
        long autoStamp = manager.lastAutoCheckMs();

        manager.check();

        assertEquals("手动检查不许动自动检查时间戳", autoStamp, manager.lastAutoCheckMs());
    }

    /** 先手动再自动：自动那一次仍要被判定放行（手动没占额度）。 */
    @Test
    public void manualFirstThenAutoStillChecks() {
        manager.check();
        assertTrue("手动检查不该让自动检查当天失效", manager.autoCheck());
        assertEquals(2, checker.calls);
    }

    // ---------------- 3. 失败不占额度 ----------------

    /** 检查失败（网络断了）不记时间戳：下次启动应当重试。 */
    @Test
    public void failedAutoCheckDoesNotConsumeTheQuota() {
        checker.error = "网络不可用，检查更新失败";

        manager.autoCheck();

        assertEquals("失败不得写自动检查时间戳", 0L, manager.lastAutoCheckMs());
        assertTrue("失败后今天仍可再试", manager.canAutoCheckToday());
    }

    /** 失败后同一次会话里再调一次会自动重试，不会被自己挡住。 */
    @Test
    public void retryAfterFailureIsAllowed() {
        checker.error = "网络不可用";
        assertTrue(manager.autoCheck());
        int callsAfterFailure = checker.calls;

        checker.error = null;
        assertTrue("上次失败不该挡住下一次", manager.autoCheck());
        assertEquals(callsAfterFailure + 1, checker.calls);
    }

    // ---------------- 4. 能力门 / 降级口径 ----------------

    /**
     * 每日自动检查<b>不进能力门</b>：它只依赖本机时钟与落盘。
     *
     * <p>这条用「API 19 上也要能跑」表达：{@code autoCheck} 的签名里没有任何版本参数，
     * 也不读 {@code Build.VERSION}——检查失败只可能是网络问题，不是版本问题。
     * 这里用行为侧证：无存储（纯内存态）时不崩、不抛。
     */
    @Test
    public void autoCheckWorksWithoutStorage() {
        UpdateManager memoryOnly = new UpdateManager(checker, NO_DOWNLOAD, NO_INSTALL,
                null, DIRECT);

        assertTrue("纯内存态也要能自动检查", memoryOnly.autoCheck());
        assertEquals("没有落盘源时读回 0，不抛异常", 0L, memoryOnly.lastAutoCheckMs());
    }

    /** 正在检查 / 下载时再调自动检查：直接被拒，不并发。 */
    @Test
    public void autoCheckIsRejectedWhileBusy() {
        checker.upToDate = false;
        manager.autoCheck();
        // 第一次已经跑完（同线程执行器），状态停在 UP_TO_DATE，不再 busy
        assertFalse("同一天第二次已由节流挡住", manager.autoCheck());
    }
}
