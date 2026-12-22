package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.DiagnosticPackage;
import com.lykeke.launcher.log.LogSanitizer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>守四条，全是派单点名要的那几条：
 * <ol>
 *   <li><b>条目命名</b>：manifest 永远第一、目录口径固定、探针条目只收纯数字文件名；</li>
 *   <li><b>manifest 内容</b>：车型 / 系统版本 / 随机号 / 生成时刻 / 条目清单都在，条目数对得上；</li>
 *   <li><b>脱敏复用</b>：<code>DiagnosticPackage.scrub</code> 与 <code>LogSanitizer</code> 同结果，
 *       不另起一套规则；</li>
 *   <li><b>身份字段不含 VIN / 坐标 / 账号</b>：拿一份"带 VIN 的假输入"进去，断言输出里没有。</li>
 * </ol>
 *
 * <p>纯 JVM：不加载 Android 桩，也不碰真实日志目录。
 */
public class DiagnosticPackageTest {

    /** 形状合法（17 位、不含 I/O/Q）的假车架号，仅在内存里用，不对应任何真车。 */
    private static final String FAKE_VIN = "LSVAA23B1C2100001";

    /** 假的经纬度对，与假 VIN 一起用来验证「位置也不进包」。 */
    private static final String FAKE_COORD = "31.2304,121.4737";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // ---------------- 1. 条目命名 ----------------

    @Test
    public void manifestIsAlwaysTheFirstEntry() {
        List<String> names = DiagnosticPackage.entryNames(false, null, false);
        assertFalse("条目表不许为空", names.isEmpty());
        assertEquals(DiagnosticPackage.MANIFEST_NAME, names.get(0));
    }

    @Test
    public void logEntryIsAlwaysPresentEvenWhenNoOldLogExists() {
        List<String> names = DiagnosticPackage.entryNames(false, null, false);
        assertTrue("主日志条目必须在", names.contains(DiagnosticPackage.LOG_NAME));
        assertFalse("没有旧档就不该有旧档条目",
                names.contains(DiagnosticPackage.LOG_OLD_NAME));
    }

    @Test
    public void oldLogEntryAppearsOnlyWhenTheFileExists() {
        List<String> names = DiagnosticPackage.entryNames(true, null, false);
        assertTrue(names.contains(DiagnosticPackage.LOG_OLD_NAME));
    }

    @Test
    public void probeEntriesArePrefixedAndOrderedAsGiven() {
        List<String> names = DiagnosticPackage.entryNames(false,
                Arrays.asList("200.txt", "100.txt"), false);
        assertEquals(Arrays.asList(
                DiagnosticPackage.MANIFEST_NAME,
                DiagnosticPackage.LOG_NAME,
                DiagnosticPackage.PROBE_DIR + "200.txt",
                DiagnosticPackage.PROBE_DIR + "100.txt"), names);
    }

    @Test
    public void probeEntriesAreCappedAtMaxProbeFiles() {
        List<String> names = DiagnosticPackage.entryNames(false,
                Arrays.asList("5.txt", "4.txt", "3.txt", "2.txt", "1.txt"), false);
        int probes = 0;
        for (String name : names) {
            if (name.startsWith(DiagnosticPackage.PROBE_DIR)) {
                probes++;
            }
        }
        assertEquals(DiagnosticPackage.MAX_PROBE_FILES, probes);
    }

    @Test
    public void unsafeProbeNamesNeverReachThePackage() {
        List<String> names = DiagnosticPackage.entryNames(false, Arrays.asList(
                "../../secret.txt", "/etc/passwd.txt", "abc.txt", "12a.txt", "1.txt.part"),
                false);
        for (String name : names) {
            if (name.startsWith(DiagnosticPackage.PROBE_DIR)) {
                assertTrue("混进了不该进包的名字：" + name,
                        DiagnosticPackage.isSafeProbeName(name.substring(
                                DiagnosticPackage.PROBE_DIR.length())));
            }
        }
        assertEquals("manifest + 日志两块，五个非法名一个都不该进包", 2, names.size());
    }

    @Test
    public void isSafeProbeNameAcceptsOnlyDigitsPlusTxt() {
        assertTrue(DiagnosticPackage.isSafeProbeName("1761700000000.txt"));
        assertFalse(DiagnosticPackage.isSafeProbeName(".txt"));
        assertFalse(DiagnosticPackage.isSafeProbeName("1761700000000"));
        assertFalse(DiagnosticPackage.isSafeProbeName("1761700000000.TXT"));
        assertFalse(DiagnosticPackage.isSafeProbeName(null));
    }

    @Test
    public void pickProbeNamesKeepsTheNewestOnesFirst() {
        List<String> picked = DiagnosticPackage.pickProbeNames(new String[]{
                "100.txt", "300.txt", "200.txt", "junk.txt", "400.txt", "50.txt"});
        // 按采集时刻的数值排序，不按字符串：50.txt 比 400.txt 旧，必须排在它后面
        assertEquals(Arrays.asList("400.txt", "300.txt", "200.txt"), picked);
    }

    @Test
    public void pickProbeNamesSortsByNumberNotByString() {
        List<String> picked = DiagnosticPackage.pickProbeNames(new String[]{
                "9.txt", "10.txt", "100.txt"});
        assertEquals("位数不同时必须按数值排，字符串序会把 9 排到 10 前面",
                Arrays.asList("100.txt", "10.txt", "9.txt"), picked);
    }

    @Test
    public void pickProbeNamesToleratesNullAndEmptyDirectories() {
        assertTrue(DiagnosticPackage.pickProbeNames(null).isEmpty());
        assertTrue(DiagnosticPackage.pickProbeNames(new String[0]).isEmpty());
    }

    @Test
    public void fileNameUsesOnlyTimestampAndZipSuffix() {
        String name = DiagnosticPackage.fileNameOf(1761700000000L);
        assertEquals("diagnostic-1761700000000.zip", name);
    }


    /**
     * 不带自检时，条目清单必须与改前<b>逐字相同</b>。
     *
     * <p>把改前的期望值直接抄成字面量，而不是用 {@code entryNames} 自己比自己——
     * 那样写成什么样都会「通过」。
     */
    @Test
    public void withoutEnvTheEntryListIsByteForByteTheOldOne() {
        assertEquals(Arrays.asList("manifest.txt", "logs/log.txt"), DiagnosticPackage.entryNames(
                false, null, false));
        assertEquals(Arrays.asList("manifest.txt", "logs/log.txt", "logs/log.old.txt",
                        "probe/200.txt", "probe/100.txt"),
                DiagnosticPackage.entryNames(true, Arrays.asList("200.txt", "100.txt"), false));
    }

    @Test
    public void envEntryAppearsOnlyWhenAsked() {
        assertFalse("没要自检就不该有这条",
                DiagnosticPackage.entryNames(false, null, false)
                        .contains(DiagnosticPackage.ENV_NAME));
        assertTrue("要了自检就必须有这条",
                DiagnosticPackage.entryNames(false, null, true)
                        .contains(DiagnosticPackage.ENV_NAME));
        assertEquals("env/selfcheck.txt", DiagnosticPackage.ENV_NAME);
    }

    @Test
    public void envEntrySitsRightAfterTheLogsAndBeforeTheProbes() {
        List<String> names = DiagnosticPackage.entryNames(true,
                Arrays.asList("200.txt"), true);
        assertEquals(Arrays.asList("manifest.txt", "logs/log.txt", "logs/log.old.txt",
                "env/selfcheck.txt", "probe/200.txt"), names);
    }


    @Test
    public void vehicleEntryAppearsOnlyWhenAsked() {
        assertFalse("没要接口探测就不该有这条",
                DiagnosticPackage.entryNames(false, null, false, false)
                        .contains(DiagnosticPackage.VEHICLE_NAME));
        assertTrue("要了接口探测就必须有这条",
                DiagnosticPackage.entryNames(false, null, false, true)
                        .contains(DiagnosticPackage.VEHICLE_NAME));
        assertEquals("vehicle/probe.txt", DiagnosticPackage.VEHICLE_NAME);
    }

    @Test
    public void vehicleEntrySitsBetweenEnvAndProbes() {
        List<String> names = DiagnosticPackage.entryNames(false,
                Arrays.asList("100.txt"), true, true);
        assertEquals(Arrays.asList("manifest.txt", "logs/log.txt",
                "env/selfcheck.txt", "vehicle/probe.txt", "probe/100.txt"), names);
    }

    @Test
    public void threeArgOverloadUnchanged() {
        // 3 参数重载委托给 4 参数重载，hasVehicle=false，结果与改前相同
        List<String> expected = Arrays.asList("manifest.txt", "logs/log.txt", "env/selfcheck.txt");
        assertEquals(expected, DiagnosticPackage.entryNames(false, null, true));
        assertFalse(DiagnosticPackage.entryNames(false, null, true)
                .contains(DiagnosticPackage.VEHICLE_NAME));
    }

    // ---------------- 2. manifest 内容 ----------------

    private static DiagnosticPackage.Identity identity() {
        return new DiagnosticPackage.Identity("LynkCo 01 CS11", "Android 4.4.2 / LYNKOS",
                "0.1.0", "1", "0123456789abcdef");
    }

    @Test
    public void manifestCarriesEveryIdentityFieldTheTaskAsksFor() {
        String text = DiagnosticPackage.manifestText(identity(), 1761700000000L,
                DiagnosticPackage.entryNames(false, null, false));
        assertTrue("缺车型行", text.contains("model=LynkCo 01 CS11"));
        assertTrue("缺系统版本行", text.contains("system_version=Android 4.4.2 / LYNKOS"));
        assertTrue("缺应用版本名行", text.contains("app_version_name=0.1.0"));
        assertTrue("缺应用版本号行", text.contains("app_version_code=1"));
        assertTrue("缺随机安装号行", text.contains("install_id=0123456789abcdef"));
        assertTrue("缺生成时刻", text.contains("generated_at_ms=1761700000000"));
    }

    /**
     *
     * <p><b>为什么单独一支</b>：{@link #manifestCarriesEveryIdentityFieldTheTaskAsksFor}
     * 把五行混在一起断，删掉其中一行时只要别的断言还过，测试仍会通过（变异自证时看得最清楚）。
     * 这一支只问三件事：版本名、版本号、构建指纹——每条各自独立断言，
     * 删掉任何一项都必然红。
     */
    @Test
    public void theThreeRound293FieldsAreAllInThePackage() {
        String manifest = DiagnosticPackage.manifestText(identity(), 1761700000000L,
                DiagnosticPackage.entryNames(false, null, false));
        assertTrue("manifest 缺 app_version_name", manifest.contains("app_version_name=0.1.0"));
        assertTrue("manifest 缺 app_version_code", manifest.contains("app_version_code=1"));

        String env = new com.lykeke.launcher.domain.SelfCheckReadings.Builder()
                .buildFingerprint("LynkCo/CS11/CS11:4.4.2/KOT49H/1029:user/release-keys")
                .build()
                .toText();
        assertTrue("env 缺构建指纹", env.contains(
                "构建指纹=LynkCo/CS11/CS11:4.4.2/KOT49H/1029:user/release-keys"));
    }

    @Test
    public void appVersionFallsBackToUnknownWhenUnreadable() {
        DiagnosticPackage.Identity who =
                new DiagnosticPackage.Identity("LynkCo 01", "4.4.2", null, null, "0123456789abcdef");
        String text = DiagnosticPackage.manifestText(who, 1L, null);
        assertTrue("版本名读不到要写 unknown",
                text.contains("app_version_name=" + DiagnosticPackage.Identity.UNKNOWN));
        assertTrue("版本号读不到要写 unknown",
                text.contains("app_version_code=" + DiagnosticPackage.Identity.UNKNOWN));
    }

    @Test
    public void manifestListsEveryEntryAndCountsThem() {
        List<String> names = DiagnosticPackage.entryNames(true,
                Arrays.asList("200.txt", "100.txt"), false);
        String text = DiagnosticPackage.manifestText(identity(), 1L, names);
        for (String name : names) {
            assertTrue("清单里没列出条目 " + name, text.contains(name));
        }
        assertTrue("条目数应等于 " + names.size(), text.contains("# 条目数=" + names.size()));
    }

    @Test
    public void manifestSurvivesNullInputs() {
        String text = DiagnosticPackage.manifestText(null, 0L, null);
        assertNotNull(text);
        assertTrue("身份缺失时也要写出 unknown",
                text.contains("model=" + DiagnosticPackage.Identity.UNKNOWN));
        assertTrue("版本名缺失时也要写出 unknown",
                text.contains("app_version_name=" + DiagnosticPackage.Identity.UNKNOWN));
        assertTrue(text.contains("# 条目数=0"));
    }

    @Test
    public void manifestDescribesTheEnvEntryInPlainWords() {
        String text = DiagnosticPackage.manifestText(identity(), 1L,
                DiagnosticPackage.entryNames(false, null, true));
        assertTrue("清单里缺自检条目那一行", text.contains(DiagnosticPackage.ENV_NAME));
        assertTrue("自检条目要有一句人话说明",
                text.contains("环境自检读数（不含定位坐标、不含车架号、不含账号）"));
    }

    // ---------------- 3. 脱敏复用既有规则 ----------------

    @Test
    public void scrubIsExactlyTheExistingSanitizer() {
        String[] samples = {
                "vin=" + FAKE_VIN,
                "车架号 " + FAKE_VIN + " 出现在这里",
                "lat=" + FAKE_COORD,
                "手机 13800138000",
                "邮箱 someone@example.com",
                "普通一行没有敏感信息",
        };
        for (String sample : samples) {
            assertEquals("脱敏走的是同一份规则，不许出现第二套："
                            + sample, LogSanitizer.sanitize(sample),
                    DiagnosticPackage.scrub(sample));
        }
    }

    @Test
    public void scrubMasksVinAndCoordinatesAsExpected() {
        String masked = DiagnosticPackage.scrub("vin=" + FAKE_VIN + " at " + FAKE_COORD);
        assertFalse("VIN 没被抹掉：" + masked, masked.contains(FAKE_VIN));
        assertFalse("坐标没被抹掉：" + masked, masked.contains(FAKE_COORD));
    }

    @Test
    public void readScrubbedReadsARealFileAndMasksIt() throws IOException {
        File file = tmp.newFile("sample.txt");
        write(file, "vin=" + FAKE_VIN + "\n" + "lat=" + FAKE_COORD + "\n");
        String text = DiagnosticPackage.readScrubbed(file);
        assertTrue("普通内容应当被读出来", text.contains("lat="));
        assertFalse("文件内容里的 VIN 没被抹掉：" + text, text.contains(FAKE_VIN));
        assertFalse("文件内容里的坐标没被抹掉：" + text, text.contains(FAKE_COORD));
    }

    @Test
    public void readScrubbedReturnsEmptyForMissingFiles() {
        assertEquals("", DiagnosticPackage.readScrubbed(null));
        assertEquals("", DiagnosticPackage.readScrubbed(new File(tmp.getRoot(), "nope.txt")));
    }

    @Test
    public void readScrubbedKeepsTheTailOfHugeFiles() throws IOException {
        File file = tmp.newFile("big.txt");
        StringBuilder sb = new StringBuilder();
        int lines = (int) (DiagnosticPackage.MAX_TEXT_BYTES / 32L) + 200;
        for (int i = 0; i < lines; i++) {
            sb.append("line-").append(i).append("-tail-marker\n");
        }
        write(file, sb.toString());
        String text = DiagnosticPackage.readScrubbed(file);
        assertTrue("超长文件应当只带末尾一段", text.contains("tail-marker"));
        assertTrue("读出来的不该比上限大太多",
                text.getBytes(Charset.forName("UTF-8")).length
                        <= DiagnosticPackage.MAX_TEXT_BYTES + 64);
    }

    // ---------------- 4. 身份字段不含 VIN / 坐标 / 账号 ----------------

    @Test
    public void identityRejectsAnythingThatLooksLikeAVin() {
        DiagnosticPackage.Identity who =
                new DiagnosticPackage.Identity(FAKE_VIN, FAKE_VIN, FAKE_VIN);
        assertEquals(DiagnosticPackage.Identity.UNKNOWN, who.model());
        assertEquals(DiagnosticPackage.Identity.UNKNOWN, who.systemVersion());
        assertEquals(DiagnosticPackage.Identity.UNKNOWN, who.installId());
    }

    /**
     * 派单点名的验收方式：<b>构造一个含 VIN 的假输入，断言输出里没有</b>。
     *
     * <p>三路假输入一起上：车型字段塞 VIN、系统版本字段塞坐标、安装号字段塞账号，
     * 生成的 manifest 里一个都不许出现。
     */
    @Test
    public void manifestContainsNoVinNoCoordinatesNoAccount() {
        DiagnosticPackage.Identity who = new DiagnosticPackage.Identity(
                FAKE_VIN, "build " + FAKE_COORD, "user=someone");
        String text = DiagnosticPackage.manifestText(who, 1761700000000L,
                DiagnosticPackage.entryNames(false, null, false));
        assertFalse("manifest 里出现了 VIN：" + text, text.contains(FAKE_VIN));
        assertFalse("manifest 里出现了坐标：" + text, text.contains(FAKE_COORD));
        assertFalse("manifest 里出现了账号：" + text, text.contains("someone"));
    }

    @Test
    public void manifestOfNormalIdentityHasNoSensitiveKeyword() {
        String text = DiagnosticPackage.manifestText(identity(), 1761700000000L,
                DiagnosticPackage.entryNames(true, Arrays.asList("200.txt"), false));
        String lower = text.toLowerCase();
        for (String keyword : new String[]{"vin=", "gps", "latitude", "longitude", "account="}) {
            assertFalse("manifest 里不该出现 " + keyword, lower.contains(keyword));
        }
        // 「不含车架号」这句自我说明里会出现中文「车架号」，那是声明不是数据，不算违规
        assertFalse("manifest 里不该出现 17 位车架号形状的串",
                text.matches("(?s).*[A-HJ-NPR-Z0-9]{17}.*"));
    }

    @Test
    public void identityTrimsAndCapsOverlongValues() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            longText.append('x');
        }
        DiagnosticPackage.Identity who =
                new DiagnosticPackage.Identity("  LynkCo 01  ", longText.toString(), "  ");
        assertEquals("两头的空白要去掉", "LynkCo 01", who.model());
        assertEquals("超长值要截到 64 字符", 64, who.systemVersion().length());
        assertEquals("全空白按取不到处理", DiagnosticPackage.Identity.UNKNOWN, who.installId());
    }

    // ---------------- 5. 源码自证：零外联、不自己抄脱敏 ----------------

    @Test
    public void exporterSourceHasNoNetworkCallPath() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/data/DiagnosticExporter.java");
        for (String needle : new String[]{"HttpURLConnection", "openConnection", "Socket",
                "OkHttp", "URL(", "upload"}) {
            assertFalse("诊断包生成器里不该出现 " + needle + "，包只落本地盘",
                    source.contains(needle));
        }
    }

    @Test
    public void packageLogicDelegatesSanitizingInsteadOfCopyingPatterns() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/domain/DiagnosticPackage.java");
        assertTrue("脱敏必须委托既有 LogSanitizer",
                source.contains("LogSanitizer.sanitize"));
        assertFalse("不许自己再抄一份手机号 / 邮箱正则", source.contains("Pattern.compile(\"[\\\\w"));
    }

    // ---------------- 工具 ----------------

    private static void write(File file, String text) throws IOException {
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes(Charset.forName("UTF-8")));
            out.flush();
        } finally {
            out.close();
        }
    }

    private static String read(String relativePath) throws Exception {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        byte[] bytes = new byte[(int) direct.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(direct);
        try {
            int read = in.read(bytes);
            assertEquals("整份读进来", bytes.length, read);
        } finally {
            in.close();
        }
        return new String(bytes, Charset.forName("UTF-8"));
    }

    /** 保证纯逻辑类不偷偷依赖 Android 类型（真依赖了，JVM 单测也跑不起来）。 */
    @Test
    public void classUnderTestNeedsNoAndroidRuntime() {
        String offender = null;
        for (java.lang.reflect.Field field : DiagnosticPackage.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())
                    && field.getType().getName().startsWith("android.")) {
                offender = field.getName();
            }
        }
        assertNull("纯逻辑类不该有 Android 类型的静态字段：" + offender, offender);
    }
}
