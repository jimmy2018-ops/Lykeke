package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 关于页数据单测（P2-3）。
 *
 * <p>守三件事：
 * <ol>
 *   <li>许可清单条数、顺序、每条字段合法——清单是唯一真相来源，错一条就对外说错话；</li>
 *   <li>{@code licenseAsset} 指向的文件<b>真的在 assets 里</b>——
 *       清单指向不存在的文件，用户点开只会看到「读不到」，而且没人会发现；</li>
 *   <li>版本名读不到回落空串、版本号读不到返回 -1（用桩，不碰 PackageManager）。</li>
 * </ol>
 *
 * <p>assets 走 {@link ClassLoader#getResourceAsStream} 读：Gradle 把
 * {@code app/src/main/assets} 挂进了单测的 classpath，因此这条断言在 JVM 上就能跑，
 * 不必起模拟器。
 */
public class AboutInfoTest {

    // ---------------- 清单 ----------------

    @Test
    public void licenseCountMatchesTheReadmeTable() {
        assertEquals("README 第三方表里有 6 个代码组件（含只在 testImplementation 的 JUnit），"
                + "清单少一条就是许可说明不完整",
                6, AboutInfo.BUILT_IN.size());
    }

    @Test
    public void licenseOrderIsTheDisplayOrder() {
        List<String> names = new ArrayList<String>();
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            names.add(entry.name);
        }
        assertEquals(Arrays.asList(
                "OkHttp 3.12.13",
                "Gson 2.10.1",
                "AndroidX Core 1.12.0 / AppCompat 1.6.1",
                "AndroidX MultiDex 2.0.1",
                "JUnit 4.13.2",
                "CarHelper"), names);
    }

    @Test
    public void everyEntryHasNameAndLicense() {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            assertFalse("组件名不能为空", entry.name.trim().isEmpty());
            assertFalse(entry.name + " 的许可证标识不能为空", entry.license.trim().isEmpty());
        }
    }

    @Test
    public void everyEntryHasUrlOrFullText() {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            assertTrue(entry.name + " 既没有主页也没有全文，用户无从查证",
                    !entry.url.isEmpty() || !entry.licenseAsset.isEmpty());
        }
    }

    @Test
    public void licensesAreTheOnesReadmeAndThirdPartyDeclare() {
        Set<String> licenses = new HashSet<String>();
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            licenses.add(entry.license);
        }
        assertEquals("仓库内共有 Apache-2.0 / EPL-1.0 / MIT 三份全文",
                new HashSet<String>(Arrays.asList(
                        "Apache-2.0", "EPL-1.0", "MIT")), licenses);
    }

    @Test
    public void junitIsListedEvenThoughItIsTestOnly() {
        IAboutInfo.LicenseEntry junit = findByPrefix("JUnit");
        assertEquals("EPL-1.0", junit.license);
        assertTrue("开发期依赖也要给全文", junit.hasFullText());
    }

    @Test
    public void carHelperPointsAtItsOwnMitText() {
        IAboutInfo.LicenseEntry carHelper = findByPrefix("CarHelper");
        assertEquals("MIT", carHelper.license);
        assertTrue(carHelper.licenseAsset.endsWith("LICENSE-carhelper.txt"));
    }

    @Test
    public void apacheComponentsShareTheSingleOfficialCopy() {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            if (!"Apache-2.0".equals(entry.license)) {
                continue;
            }
            assertEquals("Apache 组件共用同一份官方全文，路径只写一处",
                    AboutInfo.LICENSE_DIR + "LICENSE-Apache-2.0.txt", entry.licenseAsset);
        }
    }

    @Test
    public void licenseListIsImmutable() {
        assertSame("每次调用返回同一份清单", AboutInfo.BUILT_IN, new AboutInfo("1.0", 1).licenses());
        try {
            AboutInfo.BUILT_IN.add(new IAboutInfo.LicenseEntry("X", "MIT", "", ""));
            throw new AssertionError("清单必须不可变，否则界面能把它改坏");
        } catch (UnsupportedOperationException expected) {
            // 期望路径
        }
    }

    // ---------------- licenseAsset 指向的文件真实存在 ----------------

    @Test
    public void everyLicenseAssetExistsInTheApk() throws IOException {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            if (!entry.hasFullText()) {
                continue;
            }
            assertTrue(entry.name + " 的全文 " + entry.licenseAsset + " 在 assets 里不存在",
                    exists(entry.licenseAsset));
        }
    }

    @Test
    public void everyLicenseAssetIsReadableAndNonEmpty() throws IOException {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            if (!entry.hasFullText()) {
                continue;
            }
            String text = read(entry.licenseAsset);
            assertNotNull(entry.name + " 的全文读不到", text);
            assertTrue(entry.name + " 的全文是空文件", text.trim().length() > 200);
        }
    }

    @Test
    public void licenseAssetsLiveUnderTheLicensesDirectory() {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            if (!entry.hasFullText()) {
                continue;
            }
            assertTrue(entry.name + " 的全文不在 " + AboutInfo.LICENSE_DIR + " 下",
                    entry.licenseAsset.startsWith(AboutInfo.LICENSE_DIR));
            assertFalse("路径必须是相对 assets 的相对路径",
                    entry.licenseAsset.startsWith("/") || entry.licenseAsset.contains(".."));
        }
    }

    @Test
    public void apacheAssetIsTheRealApacheText() throws IOException {
        String text = read(AboutInfo.LICENSE_DIR + "LICENSE-Apache-2.0.txt");
        assertNotNull(text);
        assertTrue(text.contains("Apache License"));
        assertTrue(text.contains("Version 2.0, January 2004"));
    }

    @Test
    public void eplAssetIsTheRealEplText() throws IOException {
        String text = read(AboutInfo.LICENSE_DIR + "LICENSE-EPL-1.0.txt");
        assertNotNull(text);
        assertTrue(text.contains("Eclipse Public License - v 1.0"));
    }

    @Test
    public void mitAssetIsTheRealMitText() throws IOException {
        String text = read(AboutInfo.LICENSE_DIR + "LICENSE-carhelper.txt");
        assertNotNull(text);
        assertTrue(text.contains("MIT License"));
        assertTrue(text.contains("jessehoo89"));
    }

    /**
     * LGPL-2.1 全文必须是**完整原文**，不能是摘要、不能是「见某网址」。
     *
     * <p>清单里已不再登记该组件；assets 里的全文与 third_party/ 副本按历史保留，
     * 是否随下轮清理由后续角色与用户决定。这条断言钉住「留下的那份仍是完整原文」，
     * 避免留下半截文件让人误以为附过全文。
     */
    @Test
    public void lgplAssetIsTheCompleteOriginalText() throws IOException {
        String text = read(AboutInfo.LICENSE_DIR + "LICENSE-LGPL-2.1.txt");
        assertNotNull("LGPL 全文缺失：assets 里没有 LICENSE-LGPL-2.1.txt", text);
        assertTrue(text.contains("GNU LESSER GENERAL PUBLIC LICENSE"));
        assertTrue(text.contains("Version 2.1, February 1999"));
        assertTrue(text.contains("51 Franklin Street, Fifth Floor"));
        // 条款 0~16 逐条在位（数「行首序号 + 句点」），17 条一条不少。
        for (int section = 0; section <= 16; section++) {
            assertTrue("LGPL 条款 " + section + " 不在原文里（全文被截断？）",
                    text.contains("\n" + section + ". "));
        }
        assertTrue("缺 NO WARRANTY 段（条款 15）", text.contains("THERE IS NO WARRANTY FOR THE LIBRARY"));
        assertTrue("缺结尾的条款 16 责任限制", text.contains("IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW"));
    }

    // ---------------- 版本读取 ----------------

    @Test
    public void versionIsPassedThrough() {
        AboutInfo info = new AboutInfo("0.1.0", 1);
        assertEquals("0.1.0", info.versionName());
        assertEquals(1, info.versionCode());
    }

    @Test
    public void versionNameFallsBackToEmptyString() {
        assertEquals("", new AboutInfo(null, 1).versionName());
        assertEquals("", new AboutInfo("   ", 1).versionName());
    }

    @Test
    public void versionCodeFallsBackToMinusOne() {
        assertEquals(-1, new AboutInfo("0.1.0", 0).versionCode());
        assertEquals(-1, new AboutInfo("0.1.0", -7).versionCode());
    }

    @Test
    public void versionNameIsTrimmed() {
        assertEquals("0.1.0", new AboutInfo("  0.1.0  ", 1).versionName());
    }

    @Test
    public void unreadableVersionFromSourceBecomesTheFallbackPair() {
        AboutInfo info = AboutInfo.from(new AboutInfo.VersionSource() {
            @Override
            public String versionName() {
                return "";
            }

            @Override
            public int versionCode() {
                return -1;
            }
        });
        assertEquals("版本名读不到回落空串", "", info.versionName());
        assertEquals("版本号读不到返回 -1", -1, info.versionCode());
    }

    @Test
    public void readableVersionFromSourceIsKept() {
        AboutInfo info = AboutInfo.from(new AboutInfo.VersionSource() {
            @Override
            public String versionName() {
                return "0.1.0";
            }

            @Override
            public int versionCode() {
                return 1;
            }
        });
        assertEquals("0.1.0", info.versionName());
        assertEquals(1, info.versionCode());
    }

    @Test
    public void nullSourceDegradesInsteadOfCrashing() {
        AboutInfo info = AboutInfo.from(null);
        assertEquals("", info.versionName());
        assertEquals(-1, info.versionCode());
    }

    @Test
    public void nullVersionNameFromSourceIsNormalized() {
        AboutInfo info = AboutInfo.from(new AboutInfo.VersionSource() {
            @Override
            public String versionName() {
                return null;
            }

            @Override
            public int versionCode() {
                return 3;
            }
        });
        assertEquals("", info.versionName());
        assertEquals(3, info.versionCode());
    }

    @Test
    public void nullContextReadsNothingInsteadOfCrashing() {
        assertEquals("没有 Context 时不假装读到版本",
                -1, AboutInfo.getInstance(null).versionCode());
        assertEquals("", AboutInfo.getInstance(null).versionName());
    }

    // ---------------- 工具 ----------------

    private static IAboutInfo.LicenseEntry findByPrefix(String prefix) {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            if (entry.name.startsWith(prefix)) {
                return entry;
            }
        }
        throw new AssertionError("清单里没有 " + prefix);
    }

    private static InputStream open(String assetPath) {
        return AboutInfoTest.class.getClassLoader().getResourceAsStream(assetPath);
    }

    private static boolean exists(String assetPath) {
        InputStream in = open(assetPath);
        if (in == null) {
            return false;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 只判断存在性，关不掉不影响结论
        }
        return true;
    }

    private static String read(String assetPath) throws IOException {
        InputStream in = open(assetPath);
        if (in == null) {
            return null;
        }
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }
}
