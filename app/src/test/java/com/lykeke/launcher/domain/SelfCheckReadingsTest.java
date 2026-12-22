package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>守四件事，全是派单点名的那几条：
 * <ol>
 *   <li><b>字段顺序固定</b>：输出行序必须与 {@code KEYS} 一致，否则维护者 diff 两份包会看到一堆噪声；</li>
 *   <li><b>取不到写 unknown</b>：空构造出来的读数每一行都有值，不许出现 null 或空值；</li>
 *   <li><b>隐私红线</b>：文本里不出现经纬度 / 纬度 / 经度 / {@code lat=} / {@code lon=}、
 *       不出现 SSID / IP / 车架号 / 账号；</li>
 *   <li><b>零 Android 依赖</b>：domain 层的纯 Java 类，一个 {@code android.*} import 都不许有。</li>
 * </ol>
 */
public class SelfCheckReadingsTest {

    private static final String SOURCE =
            "app/src/main/java/com/lykeke/launcher/domain/SelfCheckReadings.java";

    /** 全字段填满的样本：用来验顺序与格式。 */
    private static SelfCheckReadings full() {
        return new SelfCheckReadings.Builder()
                .platformName("CS11 安卓车机")
                .systemVersion("4.4.2")
                .sdkInt("19")
                .deviceModel("LynkCo 01")
                .screenWidthPx("1024")
                .screenHeightPx("600")
                .densityDpi("160")
                .screenWidthDp("1024")
                .screenHeightDp("600")
                .signatureState("读得到本包证书")
                .platformSigned("是")
                .privilegedAvailable("静默安装=是 媒体直读=否")
                .storageFree("1024 MB")
                .storageTotal("2048 MB")
                .heapLimit("192 MB")
                .heapUsed("48 MB")
                .networkConnected("是")
                .networkType("WIFI")
                .castDevices("不可用（诊断包不发起设备发现）")
                .locationState(SelfCheckReadings.LOCATION_AVAILABLE)
                .buildFingerprint("LynkCo/CS11/CS11:4.4.2/KOT49H/1029:user/release-keys")
                .build();
    }

    // ---------------- 1. 字段顺序 ----------------

    @Test
    public void keysComeOutInTheFixedOrder() {
        String[] expected = {
                "平台类型", "系统版本", "SDK号", "机型",
                "屏幕像素宽", "屏幕像素高", "屏幕密度dpi", "屏幕宽dp", "屏幕高dp",
                "签名状态", "平台签名", "关键特权",
                "存储可用", "存储总量", "堆上限", "堆已用",
                "网络连通", "网络类型", "投屏设备数", "定位状态",
                "构建指纹",
        };
        List<String> actual = keysOf(full().toText());
        assertEquals("字段顺序变了会让两份包的 diff 全是噪声", expected.length, actual.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals("第 " + (i + 1) + " 行应当是 " + expected[i], expected[i], actual.get(i));
        }
    }

    @Test
    public void everyLineIsKeyEqualsValueAndEndsWithNewline() {
        String text = full().toText();
        assertTrue("文本必须以换行结尾", text.endsWith("\n"));
        assertFalse("不允许空行占位", text.contains("\n\n"));
        for (String line : bodyLines(text)) {
            assertTrue("每行都得是 键=值 的形式：" + line, line.contains("="));
            assertFalse("值不许为空：" + line, line.endsWith("="));
        }
    }

    @Test
    public void valuesMatchTheFieldsTheyComeFrom() {
        String text = full().toText();
        assertTrue(text.contains("平台类型=CS11 安卓车机"));
        assertTrue(text.contains("SDK号=19"));
        assertTrue(text.contains("屏幕像素宽=1024"));
        assertTrue(text.contains("屏幕密度dpi=160"));
        assertTrue(text.contains("堆上限=192 MB"));
        assertTrue(text.contains("网络类型=WIFI"));
        assertTrue(text.contains("定位状态=" + SelfCheckReadings.LOCATION_AVAILABLE));
        assertTrue(text.contains("构建指纹=LynkCo/CS11/CS11:4.4.2/KOT49H/1029:user/release-keys"));
    }

    // ---------------- 2. unknown 兜底 ----------------

    @Test
    public void emptyReadingsFillEveryFieldWithUnknown() {
        String text = SelfCheckReadings.empty().toText();
        assertNotNull(text);
        List<String> keys = keysOf(text);
        assertEquals(21, keys.size());
        for (String line : bodyLines(text)) {
            String value = line.substring(line.indexOf('=') + 1);
            assertFalse("空读数里不该留空值：" + line, value.trim().isEmpty());
            if (!line.startsWith("定位状态=")) {
                assertEquals("取不到一律写 unknown：" + line,
                        SelfCheckReadings.UNKNOWN, value);
            }
        }
        assertTrue("定位缺省是「无读数」，不是 unknown",
                text.contains("定位状态=" + SelfCheckReadings.LOCATION_NO_READING));
    }

    /**
     *
     * <p>钉两件事：①这一行真的存在；②取不到时写 {@code unknown} 而不是留空。
     */
    @Test
    public void buildFingerprintIsAlwaysOneLineOfTheEnvText() {
        String text = full().toText();
        assertTrue("缺构建指纹这一行：" + text,
                text.contains("构建指纹=LynkCo/CS11/CS11:4.4.2/KOT49H/1029:user/release-keys"));
        assertTrue("取不到构建指纹时要写 unknown",
                SelfCheckReadings.empty().toText().contains("构建指纹=" + SelfCheckReadings.UNKNOWN));
    }

    @Test
    public void nullAndBlankFieldsDegradeToUnknown() {
        SelfCheckReadings readings = new SelfCheckReadings.Builder()
                .platformName(null)
                .systemVersion("   ")
                .sdkInt("")
                .build();
        String text = readings.toText();
        assertTrue(text.contains("平台类型=" + SelfCheckReadings.UNKNOWN));
        assertTrue(text.contains("系统版本=" + SelfCheckReadings.UNKNOWN));
        assertTrue(text.contains("SDK号=" + SelfCheckReadings.UNKNOWN));
        assertFalse("空白值不许原样漏进包里", text.contains("系统版本= \n"));
    }

    @Test
    public void locationStateOnlyAcceptsTheThreeKnownValues() {
        assertEquals(SelfCheckReadings.LOCATION_AVAILABLE,
                stateOf(SelfCheckReadings.LOCATION_AVAILABLE));
        assertEquals(SelfCheckReadings.LOCATION_DENIED,
                stateOf(SelfCheckReadings.LOCATION_DENIED));
        assertEquals(SelfCheckReadings.LOCATION_NO_READING,
                stateOf(SelfCheckReadings.LOCATION_NO_READING));
        assertEquals("送进一个像坐标的串也只能落到「无读数」",
                SelfCheckReadings.LOCATION_NO_READING, stateOf("31.2304,121.4737"));
        assertEquals(SelfCheckReadings.LOCATION_NO_READING, stateOf(null));
    }

    /** 用给定的定位串造一份读数，取回它最终落成的定位态。 */
    private static String stateOf(String raw) {
        return new SelfCheckReadings.Builder().locationState(raw).build().locationState();
    }

    // ---------------- 3. 隐私红线 ----------------

    /**
     * 派单点名的验收方式：文本里不许出现经纬度那一族字样。
     *
     * <p>包括中文「经度 / 纬度 / 经纬度 / 海拔」与英文 {@code lat=} / {@code lon=} /
     * {@code lng=} / {@code latitude} / {@code longitude}。
     * 注意这里查的是<b>全字段填满</b>的样本——最坏情况都干净，空读数自然更干净。
     */
    @Test
    public void textCarriesNoCoordinateVocabulary() {
        String text = full().toText().toLowerCase();
        for (String needle : new String[]{
                "经纬度", "经度", "纬度", "海拔",
                "lat=", "lon=", "lng=", "latitude", "longitude"}) {
            assertFalse("自检文本里不该出现坐标字样：" + needle, text.contains(needle));
        }
    }

    @Test
    public void textCarriesNoSsipAddressVinOrAccount() {
        String text = full().toText().toLowerCase();
        for (String needle : new String[]{"ssid", "ip=", "ip地址", "vin", "token", "password"}) {
            assertFalse("自检文本里不该出现 " + needle, text.contains(needle));
        }
        assertFalse("不许出现 17 位车架号形状的串",
                full().toText().matches("(?s).*[A-HJ-NPR-Z0-9]{17}.*"));
    }

    @Test
    public void longLocationPairNeverSurvivesAsAText() {
        // 就算调用方把一对坐标当定位态塞进来，最终也只会落成「无读数」
        SelfCheckReadings readings = new SelfCheckReadings.Builder()
                .locationState("31.2304,121.4737")
                .build();
        assertFalse("坐标不许从定位那一栏漏出去",
                readings.toText().contains("31.2304"));
    }

    // ---------------- 4. 零 Android 依赖 ----------------

    @Test
    public void domainClassHasNoAndroidImports() throws IOException {
        String source = withoutComments(read(SOURCE));
        assertFalse("domain 层这里不许出现 android import（JVM 单测要能跑）",
                source.contains("import android."));
        assertFalse(source.contains("android.content"));
        assertFalse(source.contains("android.net"));
    }

    @Test
    public void domainClassHasNoNetworkVocabulary() throws IOException {
        String source = read(SOURCE);
        for (String needle : new String[]{"HttpURLConnection", "openConnection", "Socket",
                "OkHttp", "URL(", "upload"}) {
            assertFalse("纯值对象里不该出现 " + needle, source.contains(needle));
        }
    }

    @Test
    public void staticFieldsAreNoAndroidTypes() {
        for (Field field : SelfCheckReadings.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                assertFalse("静态字段不该是 Android 类型：" + field.getName(),
                        field.getType().getName().startsWith("android."));
            }
        }
    }

    // ---------------- 工具 ----------------

    /** 取正文里的键（跳过以 # 开头的表头行）。 */
    private static List<String> keysOf(String text) {
        List<String> keys = new ArrayList<String>();
        for (String line : bodyLines(text)) {
            keys.add(line.substring(0, line.indexOf('=')));
        }
        return keys;
    }

    /** 正文行：非空、且不以 # 开头。 */
    private static List<String> bodyLines(String text) {
        List<String> lines = new ArrayList<String>();
        for (String line : text.split("\n", -1)) {
            if (!line.isEmpty() && !line.startsWith("#")) {
                lines.add(line);
            }
        }
        return lines;
    }

    /** 抹掉注释（只为查 import 与字样，不求严谨的 Java 词法）。 */
    private static String withoutComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        byte[] bytes = new byte[(int) direct.length()];
        FileInputStream in = new FileInputStream(direct);
        try {
            assertEquals("整份读进来", bytes.length, in.read(bytes));
        } finally {
            in.close();
        }
        return new String(bytes, Charset.forName("UTF-8"));
    }
}
