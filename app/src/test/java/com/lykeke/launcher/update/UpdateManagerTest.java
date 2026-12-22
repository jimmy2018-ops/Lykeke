package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * {@link UpdateManager} 状态机单测。
 *
 * <p>检查器 / 下载器 / 安装器全部注入假替身，线程池换成「当前线程直接跑」，
 * 因此不联网、不弹系统安装器、不依赖 Android 框架主线程。
 */
public class UpdateManagerTest {

    private static final String VERSION = "0.3.0";
    private static final String URL = "https://example.com/lykeke.apk";

    /** {@link #info} 里声明给 {@link UpdateInfo#sizeBytes} 的字节数，替身文件按它造。 */
    private static final long DECLARED_SIZE = 1234L;

    /** 假检查器：按设定回放结果；{@code defer} 用于模拟「请求还没回来」。 */
    private static final class FakeChecker implements IUpdateChecker {
        UpdateInfo available;
        boolean upToDate;
        String error;
        boolean defer;
        int calls;
        Callback waiting;

        @Override
        public void check(Callback cb) {
            calls++;
            if (defer) {
                waiting = cb;
                return;
            }
            if (error != null) {
                cb.onError(error);
            } else if (upToDate) {
                cb.onUpToDate();
            } else if (available != null) {
                cb.onUpdateAvailable(available);
            }
        }
    }

    private static final class FakeDownloader implements UpdateManager.Downloader {
        File result;
        UpdateInfo seen;
        int calls;

        @Override
        public File download(UpdateInfo info) {
            calls++;
            seen = info;
            return result;
        }
    }

    private static final class FakeInstaller implements UpdateManager.Installer {
        int result = ApkInstaller.OK;
        File seen;
        int calls;
        android.content.Intent settingsIntent;

        @Override
        public int install(File apk) {
            calls++;
            seen = apk;
            return result;
        }

        @Override
        public android.content.Intent unknownSourcesIntent() {
            return settingsIntent;
        }
    }

    /** 同线程执行器：把异步下载在测试里变成同步。 */
    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final InMemorySharedPreferences prefs = new InMemorySharedPreferences();
    private final FakeChecker checker = new FakeChecker();
    private final FakeDownloader downloader = new FakeDownloader();
    private final FakeInstaller installer = new FakeInstaller();
    private final List<Integer> states = new ArrayList<Integer>();

    private UpdateManager manager() {
        UpdateManager m = new UpdateManager(checker, downloader, installer,
                new StorageRepository(prefs), DIRECT);
        m.addListener(new UpdateManager.Listener() {
            @Override
            public void onStateChanged(int state, UpdateInfo info) {
                states.add(state);
            }
        });
        return m;
    }

    private static UpdateInfo info(String url) {
        return new UpdateInfo(VERSION, url, "更新说明", "2024-05-06T00:00:00Z", DECLARED_SIZE);
    }

    /**
     * 造一个「体积与 {@link #info} 声明的 sizeBytes 一致」的假安装包。
     *
     * 造出的 0 字节文件会被判定为「下载被截断」而进 ERROR——那是校验在正常工作，
     * 不是被测逻辑有问题。这里让替身文件真实拥有 1234 字节，
     * 使「下载成功 → 交给安装器」这条既有链路的断言保持原意。
     */
    private File fakeApk() throws Exception {
        File apk = tmp.newFile("lykeke-update.apk");
        java.io.RandomAccessFile raf = new java.io.RandomAccessFile(apk, "rw");
        try {
            raf.setLength(DECLARED_SIZE);
        } finally {
            raf.close();
        }
        return apk;
    }

    /**
     * 造一个「体积与摘要都对得上给定文件」的版本记录。
     *
     * 那样这几个用例测的就不再是「安装链路」而是「摘要拦截」了。
     * 所以需要走通安装链路的用例一律用本方法造记录。
     *
     * <p><b>必须传入调用方已经造好的那个 apk</b>：本方法不能再造一个——两个 0 字节填充
     * 文件内容相同、摘要也相同，但 {@code newFile()} 重名会抛 IOException。
     *
     * @param url 下载地址
     * @param apk 本次要下载到的那个文件
     */
    private static UpdateInfo infoWithDigest(String url, File apk) {
        return new UpdateInfo(VERSION, url, "更新说明", "2024-05-06T00:00:00Z", DECLARED_SIZE,
                "sha256:" + ApkIntegrity.sha256OfFile(apk));
    }

    // ---------------- 检查 ----------------

    @Test
    public void newVersionGoesToUpdateAvailableAndIsRecorded() {
        checker.available = info(URL);
        UpdateManager m = manager();

        m.check();

        assertEquals(UpdateManager.STATE_UPDATE_AVAILABLE, m.state());
        assertEquals(VERSION, m.pending().versionName);
        assertEquals("", m.lastError());
        assertFalse(m.isBusy());
        assertTrue("检查时间要落盘", m.lastCheckMs() > 0L);
        assertEquals("注册时先回放一次 IDLE，再是 CHECKING、UPDATE_AVAILABLE",
                java.util.Arrays.asList(UpdateManager.STATE_IDLE,
                        UpdateManager.STATE_CHECKING,
                        UpdateManager.STATE_UPDATE_AVAILABLE), states);
    }

    @Test
    public void noNewVersionGoesToUpToDate() {
        checker.upToDate = true;
        UpdateManager m = manager();

        m.check();

        assertEquals(UpdateManager.STATE_UP_TO_DATE, m.state());
        assertNull(m.pending());
        assertTrue(m.lastCheckMs() > 0L);
    }

    @Test
    public void checkFailureGoesToErrorWithReasonAndNoCrash() {
        checker.error = "网络不可用，检查更新失败";
        UpdateManager m = manager();

        m.check();

        assertEquals(UpdateManager.STATE_ERROR, m.state());
        assertEquals("网络不可用，检查更新失败", m.lastError());
        assertNull(m.pending());
        assertFalse("失败不算检查过", m.lastCheckMs() > 0L);
    }

    @Test
    public void emptyErrorReasonFallsBackToDefaultText() {
        checker.error = "";
        UpdateManager m = manager();

        m.check();

        assertEquals("检查更新失败", m.lastError());
    }

    @Test
    public void repeatedCheckWhileRunningIsIgnored() {
        checker.defer = true;
        UpdateManager m = manager();

        m.check();
        m.check();

        assertEquals(1, checker.calls);
        assertEquals(UpdateManager.STATE_CHECKING, m.state());
        assertTrue(m.isBusy());

        // 迟到的结果仍要落到状态上
        checker.waiting.onUpdateAvailable(info(URL));
        assertEquals(UpdateManager.STATE_UPDATE_AVAILABLE, m.state());
        assertFalse(m.isBusy());
    }

    // ---------------- 下载 ----------------

    @Test
    public void downloadRefusedUnlessUpdateAvailable() {
        UpdateManager m = manager();

        assertFalse(m.download());
        assertEquals(0, downloader.calls);
        assertEquals(UpdateManager.STATE_IDLE, m.state());
    }

    @Test
    public void downloadRefusedWhenReleaseHasNoApk() {
        checker.available = info("");
        UpdateManager m = manager();
        m.check();

        assertFalse("没有安装包资产时不给下载", m.download());
        assertEquals(0, downloader.calls);
    }

    @Test
    public void downloadSuccessBecomesReadyToInstall() throws Exception {
        File apk = fakeApk();
        downloader.result = apk;
        checker.available = infoWithDigest(URL, apk);
        UpdateManager m = manager();
        m.check();

        assertTrue(m.download());

        assertEquals(UpdateManager.STATE_READY_TO_INSTALL, m.state());
        assertEquals(apk, m.apkFile());
        assertEquals(VERSION, downloader.seen.versionName);
        assertEquals("", m.lastError());
    }

    @Test
    public void downloadFailureBecomesErrorWithoutTouchingApk() {
        downloader.result = null;
        checker.available = info(URL);
        UpdateManager m = manager();
        m.check();

        assertTrue(m.download());

        assertEquals(UpdateManager.STATE_ERROR, m.state());
        assertNull(m.apkFile());
        assertNotNull(m.lastError());
        assertFalse(m.lastError().isEmpty());
    }

    @Test
    public void downloadReturningMissingFileIsTreatedAsFailure() {
        downloader.result = new File(tmp.getRoot(), "根本不存在.apk");
        checker.available = info(URL);
        UpdateManager m = manager();
        m.check();

        m.download();

        assertEquals(UpdateManager.STATE_ERROR, m.state());
        assertNull(m.apkFile());
    }

    @Test
    public void downloadWithoutExecutorIsRefusedInsteadOfBlockingUi() {
        checker.available = info(URL);
        UpdateManager m = new UpdateManager(checker, downloader, installer,
                new StorageRepository(prefs), null);
        m.check();

        assertFalse(m.download());
        assertEquals(0, downloader.calls);
        assertEquals(UpdateManager.STATE_UPDATE_AVAILABLE, m.state());
    }

    // ---------------- 安装 ----------------

    @Test
    public void installRefusedBeforeDownload() throws Exception {
        File apk = fakeApk();
        downloader.result = apk;
        checker.available = info(URL);
        UpdateManager m = manager();
        m.check();

        assertEquals(UpdateManager.ERR_NOT_READY, m.install());
        assertEquals(0, installer.calls);
    }

    @Test
    public void installHandsApkToSystemInstaller() throws Exception {
        File apk = fakeApk();
        downloader.result = apk;
        checker.available = infoWithDigest(URL, apk);
        UpdateManager m = manager();
        m.check();
        m.download();

        assertEquals(ApkInstaller.OK, m.install());

        assertEquals(apk, installer.seen);
        assertEquals("成功后状态停在安装中，等用户在系统安装器里确认",
                UpdateManager.STATE_INSTALLING, m.state());
    }

    @Test
    public void installCanBeRetriedWhileInstalling() throws Exception {
        File apk = fakeApk();
        downloader.result = apk;
        checker.available = infoWithDigest(URL, apk);
        UpdateManager m = manager();
        m.check();
        m.download();

        m.install();
        // 用户在系统安装器里取消了，又回到本页再点一次安装
        assertEquals(ApkInstaller.OK, m.install());

        assertEquals(2, installer.calls);
    }

    @Test
    public void installFailureBecomesErrorWithHumanText() throws Exception {
        File apk = fakeApk();
        downloader.result = apk;
        installer.result = ApkInstaller.ERR_NO_INSTALLER;
        checker.available = infoWithDigest(URL, apk);
        UpdateManager m = manager();
        m.check();
        m.download();

        assertEquals(ApkInstaller.ERR_NO_INSTALLER, m.install());

        assertEquals(UpdateManager.STATE_ERROR, m.state());
        assertEquals(UpdateManager.installErrorText(ApkInstaller.ERR_NO_INSTALLER), m.lastError());
        assertFalse("错误文案得是人话", m.lastError().isEmpty());
    }

    @Test
    public void permissionBlockKeepsInstallReadySoUserCanRetryAfterGranting() throws Exception {
        File apk = fakeApk();
        downloader.result = apk;
        installer.result = ApkInstaller.ERR_NO_PERMISSION;
        checker.available = infoWithDigest(URL, apk);
        UpdateManager m = manager();
        m.check();
        m.download();

        assertEquals(ApkInstaller.ERR_NO_PERMISSION, m.install());

        // 被系统拦下不是“更新失败”：状态留在已就绪，界面才能把用户送去放行后原地点安装
        assertEquals(UpdateManager.STATE_READY_TO_INSTALL, m.state());
        assertEquals(UpdateManager.installErrorText(ApkInstaller.ERR_NO_PERMISSION), m.lastError());

        // 用户在系统设置里放行后回来再点一次，同一次下载不用重下
        installer.result = ApkInstaller.OK;
        assertEquals(ApkInstaller.OK, m.install());
        assertEquals(UpdateManager.STATE_INSTALLING, m.state());
        assertEquals("成功的安装尝试不留旧拦截文案", "", m.lastError());
    }

    @Test
    public void unknownSourcesIntentIsForwardedToInstaller() {
        android.content.Intent settings = new android.content.Intent("test.SETTINGS");
        installer.settingsIntent = settings;
        UpdateManager m = manager();

        assertEquals(settings, m.unknownSourcesIntent());
        assertEquals("没有安装器时不能抛异常", null,
                new UpdateManager(checker, downloader, null, null, DIRECT).unknownSourcesIntent());
    }

    @Test
    public void everyInstallCodeHasItsOwnText() {
        int[] codes = {ApkInstaller.ERR_FILE, ApkInstaller.ERR_NO_PERMISSION,
                ApkInstaller.ERR_NO_INSTALLER, ApkInstaller.ERR_URI, UpdateManager.ERR_NOT_READY};
        List<String> texts = new ArrayList<String>();
        for (int code : codes) {
            String text = UpdateManager.installErrorText(code);
            assertFalse("结果码 " + code + " 缺文案", text.isEmpty());
            assertFalse("结果码 " + code + " 文案重复", texts.contains(text));
            texts.add(text);
        }
        assertEquals("未知结果码也要有兜底文案", "安装失败", UpdateManager.installErrorText(99));
    }

    // ---------------- 忽略与落盘 ----------------

    @Test
    public void dismissedVersionSurvivesNewManagerInstance() {
        checker.available = info(URL);
        UpdateManager first = manager();
        first.check();
        first.dismissCurrent();

        UpdateManager fresh = manager();

        assertTrue(prefs.getCommitCount() > 0);
        assertEquals(VERSION, fresh.dismissedVersion());
        assertTrue(fresh.isDismissed(VERSION));
        assertFalse("没忽略过的版本不受影响", fresh.isDismissed("0.4.0"));
        assertFalse(fresh.isDismissed(null));
        assertFalse(fresh.isDismissed(""));
    }

    @Test
    public void dismissWithoutPendingVersionChangesNothing() {
        UpdateManager m = manager();

        m.dismissCurrent();

        assertEquals("", m.dismissedVersion());
    }

    @Test
    public void lastCheckTimeSurvivesNewManagerInstance() {
        checker.upToDate = true;
        UpdateManager first = manager();
        first.check();
        long stamp = first.lastCheckMs();

        assertTrue(stamp > 0L);
        assertEquals(stamp, manager().lastCheckMs());
    }

    @Test
    public void managerWithoutStorageStillWorks() {
        checker.available = info(URL);
        UpdateManager m = new UpdateManager(checker, downloader, installer, null, DIRECT);

        m.check();
        m.dismissCurrent();

        assertEquals(UpdateManager.STATE_UPDATE_AVAILABLE, m.state());
        assertEquals("", m.dismissedVersion());
        assertEquals(0L, m.lastCheckMs());
    }

    @Test
    public void listenerCanBeRemovedAndNullIsIgnored() {
        UpdateManager m = new UpdateManager(checker, downloader, installer, null, DIRECT);
        UpdateManager.Listener listener = new UpdateManager.Listener() {
            @Override
            public void onStateChanged(int state, UpdateInfo info) {
                states.add(state);
            }
        };

        m.addListener(listener);
        m.removeListener(listener);
        m.removeListener(null);
        m.addListener(null);
        checker.upToDate = true;
        m.check();

        assertEquals("移除后不再收到通知，只剩注册时那一次",
                java.util.Collections.singletonList(UpdateManager.STATE_IDLE), states);
    }
}
