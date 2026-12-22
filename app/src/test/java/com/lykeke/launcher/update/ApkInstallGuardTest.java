package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p>不碰真 APK：{@link ApkInstallGuard.InstalledAppProbe}（本机侧）与
 * {@link ApkInstallGuard.ApkArchiveProbe}（待装包侧）都是可注入的，
 * 这里喂固定的「包名 + versionCode + 证书摘要」。三道校验的顺序与判定因此能纯 JVM 跑。
 *
 * <p>四条验收里，签名不符、versionCode 不递增这两条在这里闭环；另外两条
 * （{@code sha256:} 摘要格式、摘要缺失拒绝）在 {@link ApkIntegrityTest}；
 * 「任一不过都不调用 ApkInstaller」在 {@link UpdateManagerGuardTest}。
 */
public class ApkInstallGuardTest {

    /** 本应用包名，与 build.gradle 的 applicationId 一致。 */
    private static final String PKG = "com.lykeke.launcher";

    /** 当前已装的证书摘要（造的一个 64 位小写十六进制串）。 */
    private static final String INSTALLED_CERT = repeat('a', 64);

    /** 另一个应用（冒名包）的证书摘要。 */
    private static final String FOREIGN_CERT = repeat('b', 64);

    /** 当前已装 versionCode。 */
    private static final long INSTALLED_CODE = 1L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 本机侧固定回复。 */
    private static final class FakeInstalled implements ApkInstallGuard.InstalledAppProbe {
        String packageName = PKG;
        long versionCode = INSTALLED_CODE;
        List<String> digests = Collections.singletonList(INSTALLED_CERT);

        @Override
        public String packageName() {
            return packageName;
        }

        @Override
        public long versionCode() {
            return versionCode;
        }

        @Override
        public List<String> signerDigests() {
            return digests;
        }
    }

    /** 待装包侧固定回复。 */
    private static final class FakeArchive implements ApkInstallGuard.ApkArchiveProbe {
        ApkInstallGuard.ArchiveInfo reply;
        File seen;
        int calls;

        @Override
        public ApkInstallGuard.ArchiveInfo probe(File apk) {
            calls++;
            seen = apk;
            return reply;
        }
    }

    private final FakeInstalled installed = new FakeInstalled();
    private final FakeArchive archive = new FakeArchive();
    private File apk;

    @Before
    public void setUp() throws Exception {
        apk = tmp.newFile("update.apk");
    }

    private ApkInstallGuard guard() {
        return new ApkInstallGuard(installed, archive);
    }

    private static ApkInstallGuard.ArchiveInfo info(String pkg, long code, String... certs) {
        return new ApkInstallGuard.ArchiveInfo(pkg, code, Arrays.asList(certs));
    }

    // ---------------- 通过 ----------------

    @Test
    public void upgradeWithSameSignerIsAllowed() {
        archive.reply = info(PKG, INSTALLED_CODE + 1, INSTALLED_CERT);

        assertEquals(ApkInstallGuard.OK, guard().check(apk));
        assertEquals("探针要拿到真文件", apk, archive.seen);
    }

    @Test
    public void rotationWithOneSharedCertificateIsAllowed() {
        // 密钥轮换后新包同时带新旧两张证书，本机旧版只有旧证书 → 有交集即可
        archive.reply = info(PKG, INSTALLED_CODE + 1, FOREIGN_CERT, INSTALLED_CERT);

        assertEquals("轮换场景不该被误拦", ApkInstallGuard.OK, guard().check(apk));
    }

    @Test
    public void largeVersionJumpIsAllowed() {
        archive.reply = info(PKG, INSTALLED_CODE + 999, INSTALLED_CERT);

        assertEquals(ApkInstallGuard.OK, guard().check(apk));
    }

    // ---------------- C-3 验收第 3 条：签名不一致 → 拒绝 ----------------

    @Test
    public void differentSignerIsRejected() {
        archive.reply = info(PKG, INSTALLED_CODE + 1, FOREIGN_CERT);

        assertEquals("签名不一致必须拒绝（需卸载重装）",
                ApkInstallGuard.ERR_SIGNATURE_MISMATCH, guard().check(apk));
    }

    @Test
    public void signatureMismatchIsCheckedBeforeVersionCode() {
        // 两个都不过时，先报签名——那个的下一步动作是卸载重装，信息量更大
        archive.reply = info(PKG, INSTALLED_CODE, FOREIGN_CERT);

        assertEquals(ApkInstallGuard.ERR_SIGNATURE_MISMATCH, guard().check(apk));
    }

    @Test
    public void unreadableSignatureIsRejected() {
        archive.reply = info(PKG, INSTALLED_CODE + 1);
        assertEquals("新包拿不到证书：拒绝",
                ApkInstallGuard.ERR_ARCHIVE_UNREADABLE, guard().check(apk));

        installed.digests = Collections.emptyList();
        archive.reply = info(PKG, INSTALLED_CODE + 1, INSTALLED_CERT);
        assertEquals("本机拿不到证书：也拒绝，无法证明身份一致",
                ApkInstallGuard.ERR_ARCHIVE_UNREADABLE, guard().check(apk));
    }

    // ---------------- C-4 验收第 4 条：versionCode 不递增 → 拒绝 ----------------

    @Test
    public void sameVersionCodeIsRejected() {
        archive.reply = info(PKG, INSTALLED_CODE, INSTALLED_CERT);

        assertEquals("versionCode 相等不是升级，拒绝",
                ApkInstallGuard.ERR_NOT_UPGRADE, guard().check(apk));
    }

    @Test
    public void lowerVersionCodeIsRejected() {
        archive.reply = info(PKG, INSTALLED_CODE - 1, INSTALLED_CERT);

        assertEquals("降级必须拒绝", ApkInstallGuard.ERR_NOT_UPGRADE, guard().check(apk));
    }

    @Test
    public void zeroVersionCodeAgainstInstalledIsRejected() {
        installed.versionCode = 0L;
        archive.reply = info(PKG, 0L, INSTALLED_CERT);

        assertEquals("新包 versionCode 为 0 也不放过",
                ApkInstallGuard.ERR_NOT_UPGRADE, guard().check(apk));
    }

    // ---------------- 包名 ----------------

    @Test
    public void differentPackageNameIsRejected() {
        archive.reply = info("com.evil.launcher", INSTALLED_CODE + 1, INSTALLED_CERT);

        assertEquals("包名不符必须拒绝，签名对也不放行",
                ApkInstallGuard.ERR_PACKAGE_MISMATCH, guard().check(apk));
    }

    @Test
    public void unparseableArchiveIsRejected() {
        archive.reply = null;

        assertEquals(ApkInstallGuard.ERR_ARCHIVE_UNREADABLE, guard().check(apk));
        assertEquals("文件不存在时连探针都不该调",
                ApkInstallGuard.ERR_ARCHIVE_UNREADABLE,
                guard().check(new File(tmp.getRoot(), "根本不存在.apk")));
    }

    // ---------------- 纯函数：signersMatch ----------------

    @Test
    public void signersMatchNeedsANonEmptyIntersection() {
        assertTrue(ApkInstallGuard.signersMatch(
                Arrays.asList("x", "y"), Arrays.asList("y", "z")));
        assertFalse("完全不相交",
                ApkInstallGuard.signersMatch(Collections.singletonList("x"),
                        Collections.singletonList("y")));
        assertFalse("空集合不算匹配",
                ApkInstallGuard.signersMatch(Collections.<String>emptyList(),
                        Collections.singletonList("x")));
        assertFalse("null 不算匹配",
                ApkInstallGuard.signersMatch(null, Collections.singletonList("x")));
        assertFalse("空串不当成一张证书",
                ApkInstallGuard.signersMatch(Collections.singletonList(""),
                        Collections.singletonList("")));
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
