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
 * <p>派单要求的四条：
 * <ol>
 *   <li>摘要格式 {@code sha256:xxx} 能正确比对，{@code md5:xxx} 也兼容；</li>
 *   <li>摘要缺失 → 拒绝安装（不是放行）；</li>
 *   <li>签名不一致 → 拒绝；</li>
 *   <li>versionCode 不递增 → 拒绝。</li>
 * </ol>
 * 前两条在下载校验（{@link ApkIntegrity}）这一段拦住，后两条在装前校验
 * （{@link ApkInstallGuard}）这一段拦住。本类从 {@link UpdateManager} 的公开入口
 * 走完整条链路，断言的是**最终有没有调用安装器**——而不是某一段函数返回了什么。
 * 只有这一层断言才能真正证明「拦住了」，因为漏一段的表现就是安装器被调到了。
 */
public class UpdateManagerGuardTest {

    private static final String VERSION = "0.3.0";
    private static final String URL = "https://example.com/lykeke.apk";

    /** 清单声明的体积；替身文件按它造。 */
    private static final long SIZE = 1234L;

    private static final String PKG = "com.lykeke.launcher";
    private static final String OWN_CERT = repeat('a', 64);
    private static final String FOREIGN_CERT = repeat('b', 64);
    private static final long INSTALLED_CODE = 1L;

    /** 假检查器：直接回放一个可用版本。 */
    private static final class FakeChecker implements IUpdateChecker {
        UpdateInfo available;

        @Override
        public void check(Callback cb) {
            cb.onUpdateAvailable(available);
        }
    }

    /** 假下载器：把一个已存在的文件当成功产物。 */
    private static final class FakeDownloader implements UpdateManager.Downloader {
        File result;

        @Override
        public File download(UpdateInfo info) {
            return result;
        }
    }

    /** 假安装器：只记「被调了几次」，这是本类唯一关心的信号。 */
    private static final class CountingInstaller implements UpdateManager.Installer {
        int calls;

        @Override
        public int install(File apk) {
            calls++;
            return ApkInstaller.OK;
        }

        @Override
        public android.content.Intent unknownSourcesIntent() {
            return null;
        }
    }

    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    private static final class FakeInstalled implements ApkInstallGuard.InstalledAppProbe {
        String packageName = PKG;
        long versionCode = INSTALLED_CODE;
        java.util.List<String> digests = Collections.singletonList(OWN_CERT);

        @Override
        public String packageName() {
            return packageName;
        }

        @Override
        public long versionCode() {
            return versionCode;
        }

        @Override
        public java.util.List<String> signerDigests() {
            return digests;
        }
    }

    private static final class FakeArchive implements ApkInstallGuard.ApkArchiveProbe {
        ApkInstallGuard.ArchiveInfo reply;

        @Override
        public ApkInstallGuard.ArchiveInfo probe(File apk) {
            return reply;
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final InMemorySharedPreferences prefs = new InMemorySharedPreferences();
    private final FakeChecker checker = new FakeChecker();
    private final FakeDownloader downloader = new FakeDownloader();
    private final CountingInstaller installer = new CountingInstaller();
    private final FakeInstalled installedApp = new FakeInstalled();
    private final FakeArchive archive = new FakeArchive();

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
        downloader.result = apk;
        // 默认走「合法升级」这条路，各用例只改自己关心的那一项
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE + 1, Collections.singletonList(OWN_CERT));
    }

    /** 用给定的摘要造一条版本记录（其余字段都与 {@link #SIZE} / {@link #VERSION} 对齐）。 */
    private static UpdateInfo info(String digest) {
        return new UpdateInfo(VERSION, URL, "更新说明", "2024-05-06T00:00:00Z", SIZE, digest);
    }

    private UpdateManager manager() {
        return new UpdateManager(checker, downloader, installer,
                new StorageRepository(prefs), DIRECT, null,
                new ApkInstallGuard(installedApp, archive));
    }

    /** 走完检查 + 下载，返回 manager（下载阶段的结论已经定型）。 */
    private UpdateManager afterDownload(String digest) {
        checker.available = info(digest);
        UpdateManager m = manager();
        m.check();
        assertTrue("下载要被受理", m.download());
        return m;
    }

    // ---------------- 验收 1：sha256:xxx 与 md5:xxx 都能比对 ----------------

    @Test
    public void sha256DigestPassesAndReachesTheInstaller() {
        String sha256 = ApkIntegrity.sha256OfFile(apk);
        UpdateManager m = afterDownload("sha256:" + sha256);

        assertEquals("sha256 摘要正确时必须放行到「已就绪」",
                UpdateManager.STATE_READY_TO_INSTALL, m.state());
        assertEquals(ApkInstaller.OK, m.install());
        assertEquals("合法升级要真的调到安装器", 1, installer.calls);
    }

    @Test
    public void md5DigestStillPassesForOldManifests() {
        String md5 = ApkIntegrity.md5OfFile(apk);
        UpdateManager m = afterDownload("md5:" + md5);

        assertEquals("md5 摘要必须继续兼容", UpdateManager.STATE_READY_TO_INSTALL, m.state());
        assertEquals(ApkInstaller.OK, m.install());
        assertEquals(1, installer.calls);
    }

    // ---------------- 验收 2：摘要缺失 → 拒绝，不是放行 ----------------

    @Test
    public void missingDigestBlocksBeforeAnyInstall() {
        UpdateManager m = afterDownload("");

        assertEquals("摘要缺失必须进 ERROR", UpdateManager.STATE_ERROR, m.state());
        assertTrue("要说明是清单没给摘要，而不是笼统的「校验失败」",
                m.lastError().contains("未提供校验摘要"));
        assertEquals("没下出可装包，安装必须走不动",
                UpdateManager.ERR_NOT_READY, m.install());
        assertEquals("摘要缺失绝不允许调用安装器", 0, installer.calls);
    }

    @Test
    public void unsupportedDigestAlgorithmBlocksBeforeAnyInstall() {
        UpdateManager m = afterDownload("sha512:" + repeat('a', 128));

        assertEquals(UpdateManager.STATE_ERROR, m.state());
        assertTrue("要说明是格式不支持", m.lastError().contains("格式不支持"));
        assertEquals(UpdateManager.ERR_NOT_READY, m.install());
        assertEquals("不认识的算法同样不许调用安装器", 0, installer.calls);
    }

    @Test
    public void wrongDigestBlocksBeforeAnyInstall() {
        UpdateManager m = afterDownload("sha256:" + repeat('0', 64));

        assertEquals(UpdateManager.STATE_ERROR, m.state());
        assertEquals("没下出可装包", UpdateManager.ERR_NOT_READY, m.install());
        assertEquals("摘要不符必须拦住", 0, installer.calls);
    }

    // ---------------- 验收 3：签名不一致 → 拒绝 ----------------

    @Test
    public void signatureMismatchBlocksBeforeAnyInstall() {
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE + 1, Collections.singletonList(FOREIGN_CERT));
        UpdateManager m = afterDownload("sha256:" + ApkIntegrity.sha256OfFile(apk));
        assertEquals("下载与校验本身是过的", UpdateManager.STATE_READY_TO_INSTALL, m.state());

        assertEquals(UpdateManager.ERR_INTEGRITY_GUARD, m.install());

        assertEquals("签名不一致绝不允许调用安装器", 0, installer.calls);
        assertTrue("提示必须说清「需卸载重装」", m.lastError().contains("卸载重装"));
        assertEquals("包还在，用户处理后能原地重试，所以留在已就绪",
                UpdateManager.STATE_READY_TO_INSTALL, m.state());
    }

    @Test
    public void packageMismatchBlocksBeforeAnyInstall() {
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                "com.evil.launcher", INSTALLED_CODE + 1,
                Collections.singletonList(OWN_CERT));
        UpdateManager m = afterDownload("sha256:" + ApkIntegrity.sha256OfFile(apk));

        assertEquals(UpdateManager.ERR_INTEGRITY_GUARD, m.install());

        assertEquals(0, installer.calls);
    }

    // ---------------- 验收 4：versionCode 不递增 → 拒绝 ----------------

    @Test
    public void sameVersionCodeBlocksBeforeAnyInstall() {
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE, Collections.singletonList(OWN_CERT));
        UpdateManager m = afterDownload("sha256:" + ApkIntegrity.sha256OfFile(apk));

        assertEquals(UpdateManager.ERR_INTEGRITY_GUARD, m.install());

        assertEquals("versionCode 不递增绝不允许调用安装器", 0, installer.calls);
        assertTrue("提示要说清是版本号没递增", m.lastError().contains("未递增"));
    }

    @Test
    public void downgradeBlocksBeforeAnyInstall() {
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE - 1, Collections.singletonList(OWN_CERT));
        UpdateManager m = afterDownload("sha256:" + ApkIntegrity.sha256OfFile(apk));

        assertEquals(UpdateManager.ERR_INTEGRITY_GUARD, m.install());

        assertEquals("降级绝不允许调用安装器", 0, installer.calls);
        assertTrue("提示要提到降级", m.lastError().contains("降级"));
    }

    // ---------------- 拦住之后的复位：不能把下一次好安装也挡死 ----------------

    @Test
    public void blockedInstallCanSucceedAfterTheCauseIsFixed() {
        UpdateInfo good = info("sha256:" + ApkIntegrity.sha256OfFile(apk));
        checker.available = good;
        UpdateManager m = manager();
        m.check();
        m.download();

        // 先用错签名试一次
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE + 1, Collections.singletonList(FOREIGN_CERT));
        assertEquals(UpdateManager.ERR_INTEGRITY_GUARD, m.install());
        assertEquals(0, installer.calls);

        // 换成合法包后，同一个 manager 能正常装
        archive.reply = new ApkInstallGuard.ArchiveInfo(
                PKG, INSTALLED_CODE + 1, Collections.singletonList(OWN_CERT));
        assertEquals("拦过一次不该把后续安装也锁死", ApkInstaller.OK, m.install());
        assertEquals(1, installer.calls);
        assertEquals("成功的那次不留旧拦截文案", "", m.lastError());
    }

    @Test
    public void guardErrorTextIsDistinctForEveryCode() {
        int[] codes = {ApkInstallGuard.ERR_PACKAGE_MISMATCH,
                ApkInstallGuard.ERR_SIGNATURE_MISMATCH, ApkInstallGuard.ERR_NOT_UPGRADE,
                ApkInstallGuard.ERR_ARCHIVE_UNREADABLE};
        java.util.List<String> texts = new java.util.ArrayList<String>();
        for (int code : codes) {
            String text = UpdateManager.guardErrorText(code);
            assertFalse("结果码 " + code + " 缺文案", text.isEmpty());
            assertFalse("结果码 " + code + " 文案重复", texts.contains(text));
            texts.add(text);
        }
        assertEquals("未知结果码也要有兜底文案", "安装包未通过装前校验，已拦下",
                UpdateManager.guardErrorText(99));
    }

    /** 重复同一个字符 n 次。 */
    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
