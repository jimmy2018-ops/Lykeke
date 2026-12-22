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

/**
 *
 * <p>要钉死的那条硬约束：<b>已装包的签名一旦定下，之后每一个 OTA 都必须是同一把钥匙。</b>
 * Android 只允许「证书相同」的包覆盖升级；换签名后系统直接报
 * {@code INSTALL_FAILED_UPDATE_INCOMPATIBLE}，车主唯一的出路是卸载重装，
 * 而卸载会带走桌面布局、按键映射、壁纸、车辆设置等全部应用私有数据。
 *
 * <p>为什么这条要单独一个测试类、而不是并进 {@link ApkInstallGuardTest}：
 * 那两个类验的是「三种情况分别怎么判」，本类验的是<b>那条不可逆的用户后果</b>——
 * 「装了平台公签版的车，从此只能收平台公签的 OTA」。它是发布流程的约束，
 * 不是一条错误码的分支，混在前一个类里会被当成普通用例淹掉。
 *
 * <p>与构建期的分工：构建期由 {@code app/build.gradle} 的
 * {@code verifyReleaseApkSignature} 保证「产物签的是这一档该用的那把」；
 * 本类保证「换档之后装不上去时，拦得住在递交安装器之前」。
 * 两道都需要——构建期管「别签错」，装前期管「别把签错的包交给系统」。
 */
public class OtaSignatureContinuityTest {

    /** 本应用包名，与 build.gradle 的 applicationId 一致。 */
    private static final String PKG = "com.lykeke.launcher";

    /** 车上已装包的证书摘要：平台公签（AOSP 公开测试密钥 c8a2e9bc…92ab8）。 */
    private static final String PLATFORM_CERT =
            "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8";

    private static final String OWN_RELEASE_CERT =
            "ace28a91d4f989bbb668ee582e3b579994bbadad8d0f95770fa2ed06e9751519";

    /** 已装 versionCode。 */
    private static final long INSTALLED_CODE = 7L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 本机侧：车上已装的包。默认按「平台公签版」布置。 */
    private static final class Installed implements ApkInstallGuard.InstalledAppProbe {
        String packageName = PKG;
        long versionCode = INSTALLED_CODE;
        java.util.List<String> digests = Collections.singletonList(PLATFORM_CERT);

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

    /** 待装包侧：OTA 下载下来的 APK。 */
    private static final class Archive implements ApkInstallGuard.ApkArchiveProbe {
        ApkInstallGuard.ArchiveInfo reply;

        @Override
        public ApkInstallGuard.ArchiveInfo probe(File apk) {
            return reply;
        }
    }

    private final Installed installed = new Installed();
    private final Archive archive = new Archive();
    private File apk;

    @Before
    public void setUp() throws Exception {
        apk = tmp.newFile("ota.apk");
    }

    private ApkInstallGuard guard() {
        return new ApkInstallGuard(installed, archive);
    }

    private static ApkInstallGuard.ArchiveInfo ota(long code, String... certs) {
        return new ApkInstallGuard.ArchiveInfo(PKG, code, Arrays.asList(certs));
    }

    // ---------------- 守卫本体：签名不同 → ERR_SIGNATURE_MISMATCH，且不放行 ----------------

    /**
     * <b>本类的核心断言</b>：车上装的是平台公签版，OTA 却换成我方 release key
     * （或反之）→ 必须返回 {@code ERR_SIGNATURE_MISMATCH}，不许返回 {@code OK}。
     *
     * <p>这条正是「装了平台公签版 → 以后每个 OTA 都必须平台公签」在代码里的落点。
     */
    @Test
    public void platformInstalledRejectsOtaSignedWithOurReleaseKey() {
        // 前提：车上装的是平台公签版
        installed.digests = Collections.singletonList(PLATFORM_CERT);
        // OTA 包签名完好、versionCode 也递增，唯一的问题是换了钥匙
        archive.reply = ota(INSTALLED_CODE + 1, OWN_RELEASE_CERT);

        int result = guard().check(apk);

        assertEquals("换了签名就必须报 ERR_SIGNATURE_MISMATCH，不能只报个笼统失败",
                ApkInstallGuard.ERR_SIGNATURE_MISMATCH, result);
        assertFalse("这一条绝不许放行安装", result == ApkInstallGuard.OK);
    }

    /** 反向：车上装的是我方 release 版，OTA 换成平台公签 —— 同样装不上，同样要拦。 */
    @Test
    public void releaseInstalledRejectsOtaSignedWithPlatformKey() {
        installed.digests = Collections.singletonList(OWN_RELEASE_CERT);
        archive.reply = ota(INSTALLED_CODE + 1, PLATFORM_CERT);

        assertEquals(ApkInstallGuard.ERR_SIGNATURE_MISMATCH, guard().check(apk));
    }

    /** 签名相同的 OTA 正常放行——证明上一条拦的是「换了钥匙」，不是「凡是 OTA 都拦」。 */
    @Test
    public void otaWithUnchangedSignatureIsAllowed() {
        archive.reply = ota(INSTALLED_CODE + 1, PLATFORM_CERT);

        assertEquals("同签名升级必须放行，否则上面的拒绝就证明不了任何事",
                ApkInstallGuard.OK, guard().check(apk));
    }

    /**
     * 签名不符的优先级高于 versionCode：即便 OTA 的 versionCode 根本没递增，
     * 报的也必须是签名问题。
     *
     * <p>理由：两处失败时，「需卸载重装」才是车主真正要做的动作；
     * 报「版本号未递增」会把人引去查发布清单，查半天发现问题其实在签名。
     */
    @Test
    public void signatureMismatchOutranksVersionCodeComplaint() {
        installed.digests = Collections.singletonList(PLATFORM_CERT);
        archive.reply = ota(INSTALLED_CODE, OWN_RELEASE_CERT);

        assertEquals(ApkInstallGuard.ERR_SIGNATURE_MISMATCH, guard().check(apk));
    }

    /**
     * 用户可见文案必须说清后果：<b>需卸载重装，且会丢失配置</b>。
     *
     * <p>只写「签名不一致」等于把系统错误号翻译了一遍，车主仍然不知道该付出什么代价。
     */
    @Test
    public void userFacingTextStatesTheCostOfSwitchingKeys() {
        String text = UpdateManager.guardErrorText(ApkInstallGuard.ERR_SIGNATURE_MISMATCH);

        assertTrue("文案要说清「需卸载重装」，实际：" + text, text.contains("卸载重装"));
        assertTrue("文案要说清会丢配置，实际：" + text, text.contains("丢失配置"));
    }

    /**
     * 密钥轮换（新包同时带新旧两张证书）不该被误拦。
     *
     * <p>这一条与「换签名要拦」看似矛盾，其实是一体两面：轮换时新包**保留**了本机
     * 已装的那张证书，所以覆盖升级在系统层是成立的。真正换钥匙（两把钥无交集）才会被拦。
     */
    @Test
    public void rotationWithSharedCertificateIsNotTreatedAsAKeySwitch() {
        installed.digests = Collections.singletonList(PLATFORM_CERT);
        archive.reply = ota(INSTALLED_CODE + 1, OWN_RELEASE_CERT, PLATFORM_CERT);

        assertEquals("带旧证书的轮换包必须放行", ApkInstallGuard.OK, guard().check(apk));
    }

    /**
     * 文档守卫：{@code docs/签名方案.md} 必须写清 OTA 与签名连续性，
     * 且必须点出 {@code ERR_SIGNATURE_MISMATCH} 与 {@code INSTALL_FAILED_UPDATE_INCOMPATIBLE}。
     *
     * <p>为什么把文档也纳入单测：这条约束最容易在「换档试试」时被忘掉，
     * 而遗忘的代价是车主丢配置。文档是用户唯一能提前读到的警告，
     * 它一旦被删改，代码测试全绿也拦不住有人踩坑。
     */
    @Test
    public void signingDocHasOtaContinuitySection() {
        String doc = DocReader.read("docs/签名方案.md");

        assertTrue("文档里要有「OTA 与签名连续性」这一节", doc.contains("OTA 与签名连续性"));
        assertTrue("要写明装前会报 ERR_SIGNATURE_MISMATCH",
                doc.contains("ERR_SIGNATURE_MISMATCH"));
        assertTrue("要写明系统层会报 INSTALL_FAILED_UPDATE_INCOMPATIBLE",
                doc.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"));
        assertTrue("要写明换签名的代价是卸载重装并丢配置",
                doc.contains("卸载重装") && doc.contains("丢"));
    }

    /** README 同上：用户是先看 README 才知道该跑哪条命令，警告必须在那儿。 */
    @Test
    public void readmeWarnsAboutOtaSignatureContinuity() {
        String readme = DocReader.read("README.md");

        assertTrue("README 要有 OTA 与签名连续性的提示", readme.contains("OTA 与签名连续性"));
        assertTrue("README 要写明换签名的后果",
                readme.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"));
    }
}
