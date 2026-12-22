package com.lykeke.launcher.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

/**
 *
 * <h3>这一套守的是什么</h3>
 * <p>「装一个从下载目录里挑出来的包」有两条完全不同的路，走错了代价很大：
 * <ul>
 *   <li>把<b>本应用自己的升级包</b>当第三方包放过 → 别人签的同名包可以换掉本应用；</li>
 *   <li>把<b>第三方包</b>塞进 {@code ApkInstallGuard} → 第 1 条（包名不符）必然拦下，
 *       等于这一页只能装本应用升级包，功能白做。</li>
 * </ul>
 * 所以「按包名分派」这条必须逐格钉住；顺带钉住「每个结果码都有话说」
 * （界面永远不该出现空白状态行）。
 */
public class InstallPolicyTest {

    private static final String OWN = "com.lykeke.launcher";

    // ---------------- 1. 分派：同包名才是自升级 ----------------

    @Test
    public void samePackageNameRoutesToSelfUpgrade() {
        ApkEntry entry = entry(OWN);
        int route = InstallPolicy.routeOf(entry, OWN);

        assertEquals(InstallPolicy.SELF_UPGRADE, route);
        assertTrue("自升级包必须先过三道校验", InstallPolicy.needsSelfGuard(route));
        assertTrue(InstallPolicy.canInstall(route));
    }

    @Test
    public void differentPackageNameRoutesToThirdParty() {
        ApkEntry entry = entry("com.tencent.mm");
        int route = InstallPolicy.routeOf(entry, OWN);

        assertEquals("第三方包交回系统安装器", InstallPolicy.THIRD_PARTY, route);
        assertFalse("第三方包不走本应用的三道校验（包名必然不符）",
                InstallPolicy.needsSelfGuard(route));
        assertTrue(InstallPolicy.canInstall(route));
    }

    // ---------------- 2. 包名读不到 → 不装 ----------------

    @Test
    public void unreadablePackageNameIsBlocked() {
        int route = InstallPolicy.routeOf(entry(""), OWN);

        assertEquals(InstallPolicy.BLOCKED, route);
        assertFalse("连「装的是谁」都不知道，不发起安装", InstallPolicy.canInstall(route));
        assertFalse(InstallPolicy.needsSelfGuard(route));
    }

    @Test
    public void nullEntryIsBlocked() {
        assertEquals(InstallPolicy.BLOCKED, InstallPolicy.routeOf(null, OWN));
    }

    // ---------------- 3. 拿不到自己包名时不许冒充自升级 ----------------

    @Test
    public void missingOwnPackageNameNeverClaimsSelfUpgrade() {
        assertEquals("自己包名读不到 → 按第三方处理，交给系统验签名",
                InstallPolicy.THIRD_PARTY, InstallPolicy.routeOf(entry("com.a.b"), null));
        assertEquals(InstallPolicy.THIRD_PARTY, InstallPolicy.routeOf(entry("com.a.b"), ""));
    }

    @Test
    public void emptyPathIsBlocked() {
        ApkEntry noPath = new ApkEntry("", "x.apk", 10L, 0L, OWN, "1.0", 1L);
        assertEquals(InstallPolicy.BLOCKED, InstallPolicy.routeOf(noPath, OWN));
    }

    // ---------------- 4. 结果码 → 文案：每个码都有话说 ----------------

    @Test
    public void everyInstallResultHasItsOwnMessage() {
        int[] codes = {
                InstallResult.OK_SYSTEM, InstallResult.OK_SILENT,
                InstallResult.DENIED_UNKNOWN_SOURCES, InstallResult.NO_INSTALLER,
                InstallResult.URI_FAILED, InstallResult.FILE_GONE,
                InstallResult.GUARD_SIGNATURE, InstallResult.GUARD_DOWNGRADE,
                InstallResult.GUARD_UNREADABLE, InstallResult.FAILED
        };
        for (int code : codes) {
            int res = InstallMessage.resOf(code);
            assertTrue("结果码 " + code + " 必须有文案", res != 0);
        }
    }

    @Test
    public void successCodesHaveTheirOwnWords() {
        assertEquals("「已打开安装器」与「已静默提交」是两句话",
                R.string.file_browser_install_silent,
                InstallMessage.resOf(InstallResult.OK_SILENT));
        assertEquals(R.string.file_browser_install_started,
                InstallMessage.resOf(InstallResult.OK_SYSTEM));
        assertTrue(InstallResult.started(InstallResult.OK_SYSTEM));
        assertTrue(InstallResult.started(InstallResult.OK_SILENT));
        assertFalse(InstallResult.started(InstallResult.GUARD_SIGNATURE));
    }

    @Test
    public void onlyThePermissionCodeGetsASettingsButton() {
        assertTrue(InstallResult.needsUnknownSourcesSetting(
                InstallResult.DENIED_UNKNOWN_SOURCES));
        int[] others = {
                InstallResult.OK_SYSTEM, InstallResult.OK_SILENT, InstallResult.NO_INSTALLER,
                InstallResult.URI_FAILED, InstallResult.FILE_GONE,
                InstallResult.GUARD_SIGNATURE, InstallResult.FAILED
        };
        for (int code : others) {
            assertFalse("只有缺放行那一档该给去设置的按钮：" + code,
                    InstallResult.needsUnknownSourcesSetting(code));
        }
    }

    /** 未登记的码也要有一句话（厂商 ROM 抛的意外异常会落到这里）。 */
    @Test
    public void unknownCodeStillHasAFallbackMessage() {
        int res = InstallMessage.resOf(-999);
        assertEquals(R.string.file_browser_install_failed, res);
    }

    // ---------------- 工具 ----------------

    private static ApkEntry entry(String packageName) {
        return new ApkEntry("/data/x/a.apk", "a.apk", 1024L, 0L, packageName, "1.0", 1L);
    }
}
