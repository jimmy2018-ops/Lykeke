package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * 安装包完整性校验单测（纯 JVM）。
 *
 * <p>临时文件建在 {@code java.io.tmpdir} 下手工管理的目录里，不走 JUnit 的
 * {@code TemporaryFolder}：这里要精确控制写入的字节数与内容，自己开目录才看得清
 * 「文件里到底是什么」。
 *
 * {@code correctSizeWithoutDigest*} 两个用例的期望值**从 true 翻成 false**——
 * 这不是修测试，是修行为：旧行为「没写摘要就只比体积」等于把校验废掉。
 */
public class ApkIntegrityTest {

    /** 测试用安装包内容：不必是真 APK，校验只看字节。 */
    private static final byte[] CONTENT = "PK\u0003\u0004 lynkco-test-payload".getBytes();

    private File dir;
    private File apk;

    @Before
    public void setUp() throws Exception {
        dir = new File(System.getProperty("java.io.tmpdir"), "lykeke-apkintegrity-" + System.nanoTime());
        assertTrue("临时目录要能建出来", dir.mkdirs());
        apk = new File(dir, "lykeke-update.apk");
        write(apk, CONTENT);
    }

    @After
    public void tearDown() {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                assertTrue("清理临时文件", f.delete() || !f.exists());
            }
        }
        assertTrue("清理临时目录", dir.delete() || !dir.exists());
    }

    private static void write(File file, byte[] bytes) throws Exception {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(bytes);
            out.flush();
        } finally {
            out.close();
        }
    }

    /** 本文件的 SHA-256，带 {@code sha256:} 前缀（GitHub Releases 的写法）。 */
    private String sha256Digest() {
        return ApkIntegrity.ALGO_SHA256 + ":" + ApkIntegrity.sha256OfFile(apk);
    }

    /** 本文件的 MD5，带 {@code md5:} 前缀。 */
    private String md5Digest() {
        return ApkIntegrity.ALGO_MD5 + ":" + ApkIntegrity.md5OfFile(apk);
    }

    // ---------------- 基本拒绝 ----------------

    @Test
    public void missingFileRejected() {
        assertFalse(ApkIntegrity.verify(new File(dir, "根本不存在.apk"), sha256Digest(), 0L));
        assertFalse("null 文件不崩，直接判失败", ApkIntegrity.verify(null, sha256Digest(), 0L));
        assertFalse("目录不是文件", ApkIntegrity.verify(dir, sha256Digest(), 0L));
    }

    @Test
    public void wrongSizeRejectedEvenWithCorrectDigest() {
        assertFalse("尺寸不符必须拦下，摘要对也不放行",
                ApkIntegrity.verify(apk, sha256Digest(), CONTENT.length + 1L));
    }

    // ---------------- C-2 验收第 1 条：sha256:xxx 与 md5:xxx 都能比对 ----------------

    @Test
    public void sha256PrefixedDigestIsCompared() {
        String digest = sha256Digest();
        assertEquals("SHA-256 应是 64 位十六进制", 64, ApkIntegrity.sha256OfFile(apk).length());
        assertTrue("sha256:<hex> 必须能正确比对", ApkIntegrity.verify(apk, digest, CONTENT.length));
    }

    @Test
    public void md5PrefixedDigestStillWorks() {
        String digest = md5Digest();
        assertEquals("MD5 应是 32 位十六进制", 32, ApkIntegrity.md5OfFile(apk).length());
        assertTrue("md5:<hex> 必须继续兼容（老清单）",
                ApkIntegrity.verify(apk, digest, CONTENT.length));
    }

    @Test
    public void equalsSignSeparatorIsAccepted() {
        assertTrue("部分清单写 sha256=<hex>", ApkIntegrity.verify(apk,
                "sha256=" + ApkIntegrity.sha256OfFile(apk), CONTENT.length));
    }

    @Test
    public void bareHexIsInferredByLength() {
        assertTrue("裸 64 位按 SHA-256 认",
                ApkIntegrity.verify(apk, ApkIntegrity.sha256OfFile(apk), CONTENT.length));
        assertTrue("裸 32 位按 MD5 认",
                ApkIntegrity.verify(apk, ApkIntegrity.md5OfFile(apk), CONTENT.length));
    }

    @Test
    public void digestComparisonIgnoresCaseAndSpaces() {
        String upper = sha256Digest().toUpperCase(java.util.Locale.US);
        assertTrue("清单摘要常写成大写", ApkIntegrity.verify(apk, upper, CONTENT.length));
        assertTrue("两边空格不影响判定",
                ApkIntegrity.verify(apk, "  " + upper + "  ", CONTENT.length));
    }

    @Test
    public void wrongDigestRejected() {
        assertFalse(ApkIntegrity.verify(apk,
                "sha256:" + repeat('0', 64), CONTENT.length));
        assertFalse("截断的摘要不当作命中",
                ApkIntegrity.verify(apk,
                        "sha256:" + ApkIntegrity.sha256OfFile(apk).substring(0, 63), CONTENT.length));
        assertFalse("MD5 值配 sha256 算法名必须失败（算法与值长度不匹配）",
                ApkIntegrity.verify(apk, "sha256:" + ApkIntegrity.md5OfFile(apk), CONTENT.length));
    }

    // ---------------- C-2 验收第 2 条：摘要缺失 → 拒绝（不是放行） ----------------

    @Test
    public void missingDigestIsRejectedNotAllowed() {
        assertFalse("空摘要必须拒绝——旧口径「只比体积」等于没校验",
                ApkIntegrity.verify(apk, "", CONTENT.length));
        assertFalse("null 摘要同样拒绝", ApkIntegrity.verify(apk, null, CONTENT.length));
        assertFalse("纯空白摘要同样拒绝", ApkIntegrity.verify(apk, "   ", CONTENT.length));
        assertFalse("体积未知+摘要缺失，更不能放行",
                ApkIntegrity.verify(apk, null, 0L));
    }

    @Test
    public void unsupportedAlgorithmIsRejectedNotGuessed() {
        assertFalse("sha512 本版本不支持，必须拦下而不是猜",
                ApkIntegrity.verify(apk, "sha512:" + repeat('a', 128), CONTENT.length));
        assertFalse("长度既非 32 也非 64 的裸串不猜",
                ApkIntegrity.verify(apk, repeat('a', 40), CONTENT.length));
        assertNull("不认识的算法 parse 返回 null", ApkIntegrity.parse("sha512:abcdef"));
        assertFalse("非十六进制值不能通过格式校验",
                ApkIntegrity.parse("sha256:" + repeat('z', 64)).isWellFormed());
        assertFalse("非十六进制值即便 parse 得出来也绝不放行",
                ApkIntegrity.verify(apk, "sha256:" + repeat('z', 64), CONTENT.length));
    }

    @Test
    public void eachAlgorithmHasItsOwnExpectedLength() {
        assertEquals(64, ApkIntegrity.parse(sha256Digest()).expectedLength());
        assertEquals(32, ApkIntegrity.parse(md5Digest()).expectedLength());
        assertTrue(ApkIntegrity.parse(sha256Digest()).isWellFormed());
        assertFalse("63 位不是合法 SHA-256",
                ApkIntegrity.parse("sha256:" + repeat('a', 63)).isWellFormed());
        assertFalse("MD5 值配 sha256 名不合法",
                ApkIntegrity.parse("sha256:" + repeat('a', 32)).isWellFormed());
    }

    // ---------------- 显式宽松口径（有且只有显式调用才放行） ----------------

    @Test
    public void lenientPathOnlyUsedWhenExplicitlyRequested() {
        assertTrue("显式选择宽松口径时，体积对且无摘要可放行",
                ApkIntegrity.verifyAllowMissingDigest(apk, "", CONTENT.length));
        assertFalse("宽松口径也不放过摘要不符",
                ApkIntegrity.verifyAllowMissingDigest(apk, "sha256:" + repeat('0', 64),
                        CONTENT.length));
        assertFalse("宽松口径也不放过体积不符",
                ApkIntegrity.verifyAllowMissingDigest(apk, "", CONTENT.length + 1L));
    }

    // ---------------- 摘要计算本身 ----------------

    @Test
    public void hashOfFileIsStableAndEmptyForMissingFile() {
        assertEquals(ApkIntegrity.sha256OfFile(apk), ApkIntegrity.sha256OfFile(apk));
        assertEquals("读不了的文件返回空串而不是抛异常",
                "", ApkIntegrity.sha256OfFile(new File(dir, "根本不存在.apk")));
        assertEquals("", ApkIntegrity.sha256OfFile(null));
        assertEquals("", ApkIntegrity.md5OfFile(null));
    }

    /** 重复同一个字符 n 次（构造畸形摘要用）。 */
    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
