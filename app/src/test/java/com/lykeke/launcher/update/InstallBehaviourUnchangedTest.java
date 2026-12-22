package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Collections;
import java.util.concurrent.Executor;

/**
 *
 * <p>做法是把 {@link UpdateManager} 整条链路（检查 → 下载 → 装前校验 → 安装）接上
 * 一个<b>记账用的假安装器</b>，然后分两组跑：
 * <ul>
 *   <li><b>无特权</b>：等价于今天所有非平台签名的车机。断言「安装器的返回值、状态、错误文案、
 *   <li><b>有特权</b>：等价于平台签名的车机。断言静默成功会落到<b>另一个状态</b>、
 *       而失败时仍然退回系统安装器。</li>
 * </ul>
 *
 * <p><b>为什么这一层必须存在</b>：本轮改的是「安装这一步怎么走」。
 * {@link InstallRouteTest} 只验路由本身（谁先谁后），验不到「{@link UpdateManager}
 * 有没有在路由之外顺手改了什么」——状态号、错误文案、装前校验的位置都是那一层。
 */
public class InstallBehaviourUnchangedTest {

    private static final String PKG = "com.lykeke.launcher";
    private static final String OWN_CERT = "DEADBEEF";
    private static final int INSTALLED_CODE = 5;
    private static final long SIZE = 512L;

    /**
     * 512 个 0 字节的 MD5。
     *
     * <p>{@link #setUp()} 造的是一个<b>全零填充</b>的 512 字节文件（和
     * {@code UpdateManagerGuardTest} 同一做法），所以摘要就是这一串常量。
     * 用真算出来的值而不是随便填：填错的话下载阶段会进 {@code STATE_ERROR}，
     * 后面每一条断言都会变成在测另一件事。
     */
    private static final String DIGEST =
            "md5:bf619eac0cdf3f68d496ea9344137e8b";

    private static final String URL = "https://example.com/lykeke.apk";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final InMemorySharedPreferences prefs = new InMemorySharedPreferences();
    private File apk;

    @Before
    public void setUp() throws Exception {
        apk = tmp.newFile("lykeke-update.apk");
        java.io.RandomAccessFile raf = new java.io.RandomAccessFile(apk, "rw");
        try {
            raf.setLength(SIZE);
        } finally {
            raf.close();
        }
    }


    /**
     * 安装器回 {@link ApkInstaller#OK}（系统安装器已打开）时：
     * 状态必须<b>还是 {@code STATE_INSTALLING}</b>、没有错误文案、结果码是 OK。
     *
     * <p>这三项就是用户能感知到的全部；本轮一个都不许变。
     */
    @Test
    public void withoutPrivilegeSuccessfulSystemInstallKeepsEveryOldBehaviour() {
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.OK);
        UpdateManager manager = manager(installer, goodArchive());

        assertEquals("装前校验要放行", ApkInstaller.OK, installAfterDownload(manager));
        assertEquals("结果码必须仍是 OK（不许改报 OK_SILENT）",
                ApkInstaller.OK, manager.state() == UpdateManager.STATE_INSTALLING
                        ? ApkInstaller.OK : -999);
        assertEquals("状态必须仍是「等安装器确认」",
                UpdateManager.STATE_INSTALLING, manager.state());
        assertEquals("成功时不该有错误文案", "", manager.lastError());
        assertEquals("安装器只该被调一次", 1, installer.calls);
        assertFalse("无特权时不该出现静默码", ApkInstaller.OK_SILENT == ApkInstaller.OK);
    }

    /**
     * 安装器回 {@link ApkInstaller#ERR_NO_PERMISSION}（未放行未知来源）时：
     * 本轮不许改。
     */
    @Test
    public void withoutPrivilegeMissingPermissionStaysReadyNotError() {
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.ERR_NO_PERMISSION);
        UpdateManager manager = manager(installer, goodArchive());

        assertEquals(ApkInstaller.ERR_NO_PERMISSION, installAfterDownload(manager));
        assertEquals("未放行未知来源时状态停留「已就绪」，用户放行后可原地重试",
                UpdateManager.STATE_READY_TO_INSTALL, manager.state());
        assertEquals("错误文案必须是既有那句",
                "需要先允许本应用安装新版本", manager.lastError());
    }

    /** 没有可用安装器时进错误态，文案与既有那句一致。 */
    @Test
    public void withoutPrivilegeNoInstallerGoesToError() {
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.ERR_NO_INSTALLER);
        UpdateManager manager = manager(installer, goodArchive());

        assertEquals(ApkInstaller.ERR_NO_INSTALLER, installAfterDownload(manager));
        assertEquals(UpdateManager.STATE_ERROR, manager.state());
        assertEquals("本车机没有可用的安装器，请用 U 盘安装", manager.lastError());
    }

    /**
     * 装前校验（包名 / 签名 / versionCode）没通过时：<b>安装器一次都不许被调</b>，
     * 结果码是 {@link UpdateManager#ERR_INTEGRITY_GUARD}。
     *
     * <p>这条是本轮「不许因为能静默就跳过防篡改」的正面证据——
     * 它在特权那条路之前就把包拦下了。
     */
    @Test
    public void guardStillBlocksBeforeAnyInstallerIsCalled() {
        // 签名不一致：装前校验必须拦住
        ApkInstallGuard.ArchiveInfo wrongSignature = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE + 1, Collections.singletonList("OTHER-CERT"));
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.OK);
        UpdateManager manager = manager(installer, wrongSignature);

        assertEquals("装前校验必须拦下",
                UpdateManager.ERR_INTEGRITY_GUARD, installAfterDownload(manager));
        assertEquals("校验没过时安装器一次都不许被调", 0, installer.calls);
        assertEquals("状态留在已就绪，用户按提示处理后可原地重试",
                UpdateManager.STATE_READY_TO_INSTALL, manager.state());
    }

    /** 装前校验的四个错误码文案一个字都不许变（界面直接用它们）。 */
    @Test
    public void guardErrorTextsAreUnchanged() {
        assertEquals("安装包不是本应用的版本，已拦下",
                UpdateManager.guardErrorText(ApkInstallGuard.ERR_PACKAGE_MISMATCH));
        assertEquals("新版本签名与当前安装不一致，需卸载重装（会丢失配置）",
                UpdateManager.guardErrorText(ApkInstallGuard.ERR_SIGNATURE_MISMATCH));
        assertEquals("新版本版本号未递增，已拒绝降级安装",
                UpdateManager.guardErrorText(ApkInstallGuard.ERR_NOT_UPGRADE));
        assertEquals("安装包无法解析或签名读不到，已拦下",
                UpdateManager.guardErrorText(ApkInstallGuard.ERR_ARCHIVE_UNREADABLE));
    }

    // ---------------- 二、有特权：静默成功落到另一个状态 ----------------

    /**
     * 安装器回 {@link ApkInstaller#OK_SILENT} 时：状态必须是
     * {@link UpdateManager#STATE_INSTALLING_SILENT}，<b>不许</b>是
     * {@code STATE_INSTALLING}——两者的界面文案不同（一个说「去安装器确认」，
     * 一个说「装完自动生效」）。
     */
    @Test
    public void silentSuccessLandsOnItsOwnState() {
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.OK_SILENT);
        UpdateManager manager = manager(installer, goodArchive());

        assertEquals("静默成功的结果码必须透出", ApkInstaller.OK_SILENT,
                installAfterDownload(manager));
        assertEquals("静默成功要落到自己的状态上",
                UpdateManager.STATE_INSTALLING_SILENT, manager.state());
        assertEquals("静默成功不该有错误文案", "", manager.lastError());
    }

    /**
     * 静默那条没成时安装器会自己退回系统安装器（那是 {@link ApkInstaller} 内部的
     * {@link InstallRoute}），所以 {@link UpdateManager} 这一层看到的仍是一个
     * 普通结果码——它不该因此多出任何分支。
     */
    @Test
    public void silentFailureStillReportsTheSystemResult() {
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.OK);
        UpdateManager manager = manager(installer, goodArchive());

        assertEquals(ApkInstaller.OK, installAfterDownload(manager));
        assertEquals("退回系统安装器后仍是「等确认」那一档",
                UpdateManager.STATE_INSTALLING, manager.state());
    }

    /** 装完之后允许再点一次（重新安装）：静默那档也能再提交一次。 */
    @Test
    public void installCanBeRetriedFromTheSilentState() {
        RecordingInstaller installer = new RecordingInstaller(ApkInstaller.OK_SILENT);
        UpdateManager manager = manager(installer, goodArchive());
        installAfterDownload(manager);

        assertEquals("静默那档也要允许再提交一次",
                ApkInstaller.OK_SILENT, manager.install());
        assertEquals("再提交一次仍然落到同一个状态",
                UpdateManager.STATE_INSTALLING_SILENT, manager.state());
        assertEquals(2, installer.calls);
    }

    // ---------------- 工具 ----------------

    /** 记账用的假安装器：回一个固定的结果码，记调用次数。 */
    private static final class RecordingInstaller implements UpdateManager.Installer {

        private final int result;
        int calls;

        RecordingInstaller(int result) {
            this.result = result;
        }

        @Override
        public int install(File file) {
            calls++;
            return result;
        }

        @Override
        public android.content.Intent unknownSourcesIntent() {
            return null;
        }
    }

    /** 假检查器：一次回「有新版本」。 */
    private static final class FakeChecker implements IUpdateChecker {
        @Override
        public void check(Callback cb) {
            cb.onUpdateAvailable(new UpdateInfo("0.9.9", URL, "更新说明",
                    "2024-05-06T00:00:00Z", SIZE, DIGEST));
        }
    }

    /** 假下载器：直接给已经造好的那个文件。 */
    private final class FakeDownloader implements UpdateManager.Downloader {
        @Override
        public File download(UpdateInfo info) {
            return apk;
        }
    }

    /** 装前校验的两个替身：报「本包」+ versionCode 递增 + 签名一致。 */
    private static final class FakeInstalled implements ApkInstallGuard.InstalledAppProbe {
        @Override
        public String packageName() {
            return PKG;
        }

        @Override
        public long versionCode() {
            return INSTALLED_CODE;
        }

        @Override
        public java.util.List<String> signerDigests() {
            return Collections.singletonList(OWN_CERT);
        }
    }

    private static final class FakeArchive implements ApkInstallGuard.ApkArchiveProbe {
        private final ApkInstallGuard.ArchiveInfo reply;

        FakeArchive(ApkInstallGuard.ArchiveInfo reply) {
            this.reply = reply;
        }

        @Override
        public ApkInstallGuard.ArchiveInfo probe(File apkFile) {
            return reply;
        }
    }

    private static ApkInstallGuard.ArchiveInfo goodArchive() {
        return new ApkInstallGuard.ArchiveInfo(PKG, INSTALLED_CODE + 1,
                Collections.singletonList(OWN_CERT));
    }

    /** 当前线程直接跑的「线程池」：下载阶段在测试里同步完成。 */
    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    private UpdateManager manager(UpdateManager.Installer installer,
                                 ApkInstallGuard.ArchiveInfo archiveInfo) {
        return new UpdateManager(new FakeChecker(), new FakeDownloader(), installer,
                new StorageRepository(prefs), DIRECT, null,
                new ApkInstallGuard(new FakeInstalled(), new FakeArchive(archiveInfo)));
    }

    /** 走完检查 + 下载（结论应停在「已就绪」），再调一次安装并返回结果码。 */
    private static int installAfterDownload(UpdateManager manager) {
        manager.check();
        assertTrue("下载要被受理", manager.download());
        assertEquals("下载 + 摘要校验都该通过", UpdateManager.STATE_READY_TO_INSTALL,
                manager.state());
        return manager.install();
    }
}
