package com.lykeke.launcher.altitude;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>分两部分，测的是两种不同的东西：
 * <ol>
 *   <li><b>纯逻辑</b>：{@link AltitudePlatform#prefer} / {@code fromPressure} /
 *       {@code calibrate} / {@code isFresh} 都是静态方法，JVM 上直接调。
 *       它们承载的才是产品口径（GPS 优先、没校准的气压不出数、坏样本不推翻好校准）；</li>
 *   <li><b>注册时机</b>：GPS 与传感器的注册都必须在 {@code start()} 里、构造函数里
 *       一件都不许做。「构造不注册」这条在 JVM 上测不出来（{@code returnDefaultValues}
 *       让 {@code getSystemService} 恒返回 null），所以用<b>源码结构</b>钉：
 *       构造函数体里不许出现 {@code requestLocationUpdates} / {@code getDefaultSensor} /
 *       {@code registerListener}。这不是绕过测试，是把「注释说没注册、代码其实注册了」
 *       这类谎话变成编译期就红的断言。</li>
 * </ol>
 */
public class AltitudePlatformTest {

    private static final String PACKAGE_PATH =
            "app/src/main/java/com/lykeke/launcher/altitude/";

    private static final String PLATFORM_FILE = PACKAGE_PATH + "AltitudePlatform.java";

    // ---------------- 1. GPS 优先（合成规则） ----------------

    @Test
    public void gpsWinsWhenBothAreAvailable() {
        AltitudeReading gps = AltitudeReading.fromGps(1200.0, 100L);
        AltitudeReading baro = AltitudeReading.fromBarometer(1230.0, 100L);

        assertSame("GPS 是绝对高度，气压计只是相对变化；两条都有时必须用 GPS",
                gps, AltitudePlatform.prefer(gps, baro));
    }

    @Test
    public void barometerIsOnlyAFallbackWhenGpsHasNothing() {
        AltitudeReading baro = AltitudeReading.fromBarometer(1230.0, 100L);

        assertEquals("GPS 无读数时，已校准的气压计可以顶上",
                baro, AltitudePlatform.prefer(null, baro));
        assertEquals("GPS 是 UNAVAILABLE 时同样如此",
                baro, AltitudePlatform.prefer(AltitudeReading.UNAVAILABLE, baro));
    }

    @Test
    public void bothEmptyMeansUnavailableNotZero() {
        assertSame("两条都没有就是无数据，绝不编一个 0 米",
                AltitudeReading.UNAVAILABLE, AltitudePlatform.prefer(null, null));
        assertSame(AltitudeReading.UNAVAILABLE, AltitudePlatform.prefer(
                AltitudeReading.UNAVAILABLE, AltitudeReading.UNAVAILABLE));
        assertSame("GPS 空、气压计空时也是同一条",
                AltitudeReading.UNAVAILABLE,
                AltitudePlatform.prefer(AltitudeReading.UNAVAILABLE, null));
    }

    // ---------------- 2. 气压计没有绝对参考就不出数 ----------------

    @Test
    public void uncalibratedBarometerReportsNothingAtAll() {
        assertSame("气压计只能给相对变化；没有绝对参考时不许换算成海拔",
                AltitudeReading.UNAVAILABLE,
                AltitudePlatform.fromPressure(900.0, Double.NaN, 100L));
    }

    @Test
    public void calibratedBarometerConvertsThroughTheIsaFormula() {
        AltitudeReading reading = AltitudePlatform.fromPressure(
                850.0, BarometricAltitude.SEA_LEVEL_HPA, 100L);

        assertTrue("校准后必须给出读数", reading.hasAltitude());
        assertEquals(AltitudeReading.SOURCE_BAROMETER, reading.source());
        assertEquals("850 hPa 换算结果必须和纯函数一致",
                1457.0, reading.meter(), 2.0);
        assertEquals("时间戳要原样带上", 100L, reading.timestampMillis());
    }

    @Test
    public void implausiblePressureStillReportsNothing() {
        assertSame("胎压 / 冷媒那类读数即使有校准值也不许换算成海拔",
                AltitudeReading.UNAVAILABLE,
                AltitudePlatform.fromPressure(2500.0, BarometricAltitude.SEA_LEVEL_HPA, 1L));
    }

    // ---------------- 3. 校准：坏样本不推翻好校准 ----------------

    @Test
    public void aGoodSampleProducesACalibration() {
        double seaLevel = AltitudePlatform.calibrate(950.0, 500.0, Double.NaN);
        assertFalse("正常样本必须产出校准值", Double.isNaN(seaLevel));
        assertEquals("反解值代回公式必须复现 500 m",
                500.0, BarometricAltitude.altitudeMeters(950.0, seaLevel), 0.5);
    }

    @Test
    public void aBadSampleKeepsThePreviousCalibration() {
        double previous = 1005.0;

        assertEquals("胎压样本不许覆盖已有的好校准",
                previous, AltitudePlatform.calibrate(2500.0, 500.0, previous), 0.0);
        assertEquals("GPS 乱跳（说在 20000 m）同样不许覆盖",
                previous, AltitudePlatform.calibrate(1013.25, 20000.0, previous), 0.0);
    }

    @Test
    public void firstCalibrationFromABadSampleStaysUncalibrated() {
        assertTrue("从来没有好校准时，坏样本不许凭空造一个出来",
                Double.isNaN(AltitudePlatform.calibrate(2500.0, 500.0, Double.NaN)));
    }

    // ---------------- 4. 保鲜期 ----------------

    @Test
    public void aRecentReadingIsFresh() {
        AltitudeReading reading = AltitudeReading.fromGps(1200.0, 1000L);

        assertTrue("刚读到的当然新鲜", AltitudePlatform.isFresh(reading, 1000L));
        assertTrue("正好到保鲜期末尾还算新鲜",
                AltitudePlatform.isFresh(reading, 1000L + AltitudePlatform.STALE_AFTER_MS));
    }

    @Test
    public void anOldReadingIsNotFresh() {
        AltitudeReading reading = AltitudeReading.fromGps(1200.0, 1000L);

        assertFalse("超期一毫秒就不算新鲜",
                AltitudePlatform.isFresh(reading, 1001L + AltitudePlatform.STALE_AFTER_MS));
        assertFalse("时间倒流（时钟被改）也不许当新鲜",
                AltitudePlatform.isFresh(reading, 999L));
    }

    @Test
    public void unavailableIsNeverFresh() {
        assertFalse(AltitudePlatform.isFresh(null, 0L));
        assertFalse(AltitudePlatform.isFresh(AltitudeReading.UNAVAILABLE, 0L));
    }

    // ---------------- 5. 冒烟：对象能造出来且什么都没注册 ----------------

    @Test
    public void constructingWithoutAContextIsHarmless() {
        AltitudePlatform platform = new AltitudePlatform(null);
        assertFalse("没传感器就是纯 GPS，hasBarometer 必须老实说没有",
                platform.hasBarometer());
        assertSame("没数据时 current() 给 UNAVAILABLE，不给 null",
                AltitudeReading.UNAVAILABLE, platform.current());
        platform.start();
        platform.stop();
        platform.stop();
        assertSame("start/stop 幂等，重复调不许炸",
                AltitudeReading.UNAVAILABLE, platform.current());
    }

    @Test
    public void aSourceContractIsImplemented() {
        AltitudeSource source = new AltitudePlatform(null);
        assertNotNull("契约必须被实现，界面只认这个接口", source.current());
    }

    // ---------------- 6. 源码结构：注册只在 start() ----------------

    @Test
    public void startupPathRegistersNothing() throws Exception {
        String code = withoutComments(read(PLATFORM_FILE));
        String constructor = bodyOf(code, "public AltitudePlatform(Context context) {");

        assertNotNull("找不到构造函数——这条守卫的定位逻辑失效了，必须先修它", constructor);
        assertFalse("构造函数里不许取 LocationManager：那是启动路径上的活",
                constructor.contains("LocationManager"));
        assertFalse("构造函数里不许取 SensorManager", constructor.contains("SensorManager"));
        assertFalse("构造函数里不许注册定位", constructor.contains("requestLocationUpdates"));
        assertFalse("构造函数里不许注册传感器", constructor.contains("registerListener"));
        assertFalse("构造函数里不许探测传感器", constructor.contains("getDefaultSensor"));
    }

    @Test
    public void everythingIsRegisteredInsideStart() throws Exception {
        String code = withoutComments(read(PLATFORM_FILE));
        String start = bodyOf(code, "public void start() {");

        assertNotNull("找不到 start()", start);
        assertTrue("start() 必须去建定位", start.contains("startLocation()"));
        assertTrue("start() 必须去探气压计", start.contains("startPressure()"));
        assertFalse("start() 里不许申请权限", start.contains("requestPermissions("));
    }

    @Test
    public void pressureSensorIsProbedAtRuntimeAndMayBeAbsent() throws Exception {
        String code = withoutComments(read(PLATFORM_FILE));
        String probe = bodyOf(code, "private void startPressure() {");

        assertNotNull("找不到气压计探测方法", probe);
        assertTrue("必须运行时探测 TYPE_PRESSURE",
                probe.contains("Sensor.TYPE_PRESSURE"));
        assertTrue("探测结果必须允许为空", probe.contains("getDefaultSensor"));
        assertTrue("返回 null 时必须有明确分支", probe.contains("== null"));
    }

    @Test
    public void noNewPermissionIsRequestedAnywhere() throws Exception {
        File dir = new File(repoRoot(), PACKAGE_PATH);
        File[] files = dir.listFiles();
        assertNotNull("找不到 altitude 包目录", files);
        assertTrue("一个 altitude 文件都没扫到，这条断言等于没跑", files.length > 0);

        for (File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            // 剥注释再判：注释里解释「为什么不用新权限」是正当的说明文字，
            String code = withoutComments(read(file));
            assertFalse(file.getName() + " 里出现了权限名：海拔沿用既有的定位权限，一条都不许新申请",
                    code.contains("android.permission."));
            assertFalse(file.getName() + " 里出现了权限申请调用",
                    code.contains("requestPermissions("));
        }
    }

    @Test
    public void stoppedSourceKeepsTheLastKnownReading() throws Exception {
        String code = withoutComments(read(PLATFORM_FILE));
        String stop = bodyOf(code, "public void stop() {");

        assertNotNull("找不到 stop()", stop);
        assertFalse("stop() 不许把读数清成 0 米——那是「海平面」这一个具体事实",
                stop.contains("0.0"));
        assertFalse("stop() 不许把读数清成 UNAVAILABLE",
                stop.contains("UNAVAILABLE"));
        assertFalse("stop() 不许碰 gpsReading", stop.contains("gpsReading"));
        assertFalse("stop() 不许碰 barometerReading", stop.contains("barometerReading"));
        assertTrue("stop() 只负责反注册", stop.contains("stopLocation()"));
        assertTrue("stop() 只负责反注册", stop.contains("stopPressure()"));
    }

    // ---------------- 工具 ----------------

    /** 取 {@code header} 那一行开始到配对右花括号为止的方法体（含声明行）。 */
    private static String bodyOf(String code, String header) {
        int from = code.indexOf(header);
        if (from < 0) {
            return null;
        }
        int depth = 0;
        boolean started = false;
        for (int i = code.indexOf('{', from); i < code.length(); i++) {
            char ch = code.charAt(i);
            if (ch == '{') {
                depth++;
                started = true;
            } else if (ch == '}') {
                depth--;
                if (started && depth == 0) {
                    return code.substring(from, i + 1);
                }
            }
        }
        return null;
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath + "（当前目录 "
                + new File(".").getAbsolutePath() + "）", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** Gradle 跑单测时工作目录是 {@code app/}，IDE 里往往是工程根：两种都试。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        if (here.isDirectory()) {
            return new File(".");
        }
        File parent = new File("..", "app/src/main/java");
        if (parent.isDirectory()) {
            return new File("..");
        }
        return new File(".");
    }
}
