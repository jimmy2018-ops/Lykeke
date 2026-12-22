package com.lykeke.launcher.altitude;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>守四件「一旦写歪跑起来也看不出」的事：
 * <ol>
 *   <li><b>六个类一个不少</b>——派单 §1.1 点名的交付物；</li>
 *   <li><b>纯函数零 {@code android.*}</b>——只有 {@code AltitudePlatform} 可以有。
 *       这条不是洁癖：纯函数能在 JVM 上直接单测，一旦有人往
 *       {@code AltitudeFormatter} 里塞了 {@code TextUtils}，那些断言就全成了
 *       框架桩的回声，等于没测；</li>
 *   <li><b>「—」只在一处定义</b>——无数据占位符散到界面里，就会出现
 *       「有的地方显示 —、有的地方显示 0 米」这种半截谎；</li>
 *   <li><b>海拔不挂在启动路径上</b>——包内不许出现 Application / Activity 生命周期
 *       回调，也不许有 {@code static} 注册块。</li>
 * </ol>
 */
public class AltitudePurityTest {

    private static final String PACKAGE_PATH =
            "app/src/main/java/com/lykeke/launcher/altitude/";

    /** 只有这一个类允许碰 android。 */
    private static final String ANDROID_ALLOWED = "AltitudePlatform.java";

    /** 派单 §1.1 点名的六个交付物。 */
    private static final List<String> REQUIRED = Arrays.asList(
            "AltitudeReading.java",
            "BarometricAltitude.java",
            "AltitudeSmoother.java",
            "AltitudeFormatter.java",
            "AltitudeSource.java",
            "AltitudePlatform.java");

    /** 无数据占位符的长破折号（U+2014）。 */
    private static final String ALTITUDE_DASH = "\u2014";

    // ---------------- 1. 交付物齐不齐 ----------------

    @Test
    public void allSixClassesExist() {
        File dir = new File(repoRoot(), PACKAGE_PATH);
        assertTrue("找不到 altitude 包目录：" + dir.getAbsolutePath(), dir.isDirectory());

        List<String> missing = new ArrayList<String>();
        for (String name : REQUIRED) {
            if (!new File(dir, name).isFile()) {
                missing.add(name);
            }
        }
        assertTrue("派单点名的类缺了：" + missing, missing.isEmpty());
    }

    @Test
    public void thePackageHasNoStrayClasses() {
        File dir = new File(repoRoot(), PACKAGE_PATH);
        File[] files = dir.listFiles();
        assertNotNull(files);

        List<String> extra = new ArrayList<String>();
        for (File file : files) {
            String name = file.getName();
            if (name.endsWith(".java") && !REQUIRED.contains(name)) {
                extra.add(name);
            }
        }
        assertTrue("altitude 包里多出了派单没点名的类（要么删掉，要么走变更流程）：" + extra,
                extra.isEmpty());
    }

    // ---------------- 2. 纯函数零 android ----------------

    @Test
    public void onlyThePlatformLayerTouchesAndroid() throws IOException {
        File dir = new File(repoRoot(), PACKAGE_PATH);
        File[] files = dir.listFiles();
        assertNotNull(files);

        int scanned = 0;
        List<String> offenders = new ArrayList<String>();
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(".java")) {
                continue;
            }
            scanned++;
            if (ANDROID_ALLOWED.equals(name)) {
                continue;
            }
            String code = withoutComments(read(file));
            if (code.contains("import android.") || code.contains("android.")) {
                offenders.add(name);
            }
        }
        assertTrue("一个类都没扫到，这条断言等于没跑", scanned >= 6);
        assertTrue("纯函数层不许出现任何 android 依赖（只有 " + ANDROID_ALLOWED
                + " 可以）：" + offenders, offenders.isEmpty());
    }

    @Test
    public void thePlatformLayerReallyDoesUseAndroid() throws IOException {
        // 反面守：白名单文件必须真的碰 android，否则「只有它有」这句话是空的
        String code = withoutComments(read(new File(repoRoot(), PACKAGE_PATH + ANDROID_ALLOWED)));
        assertTrue("AltitudePlatform 必须真的接平台 API，否则它就是空壳",
                code.contains("import android.location.LocationManager"));
        assertTrue("气压计探测要接平台 API",
                code.contains("import android.hardware.SensorManager"));
    }

    // ---------------- 3. 无数据占位符只有一个出处 ----------------

    @Test
    public void theNoDataPlaceholderIsDefinedOnce() throws IOException {
        String formatter = withoutComments(
                read(new File(repoRoot(), PACKAGE_PATH + "AltitudeFormatter.java")));
        assertTrue("占位符必须在 AltitudeFormatter 里定义",
                formatter.contains("NO_DATA = \"" + ALTITUDE_DASH + "\""));

        File dir = new File(repoRoot(), PACKAGE_PATH);
        File[] files = dir.listFiles();
        assertNotNull(files);
        for (File file : files) {
            if (!file.getName().endsWith(".java")
                    || "AltitudeFormatter.java".equals(file.getName())) {
                continue;
            }
            String code = withoutComments(read(file));
            assertFalse(file.getName() + " 自己造了「" + ALTITUDE_DASH
                            + "」：占位符只许 AltitudeFormatter 定义",
                    code.contains(ALTITUDE_DASH));
        }
    }

    // ---------------- 4. 不挂在启动路径上 ----------------

    @Test
    public void thePackageNeverHooksApplicationLifecycle() throws IOException {
        File dir = new File(repoRoot(), PACKAGE_PATH);
        File[] files = dir.listFiles();
        assertNotNull(files);

        for (File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            String code = withoutComments(read(file));
            assertFalse(file.getName() + " 继承了 Application：海拔是用户按需打开的，不是启动路径",
                    code.contains("extends Application"));
            assertFalse(file.getName() + " 里挂了 Activity 生命周期回调",
                    code.contains("ActivityLifecycleCallbacks"));
            assertFalse(file.getName() + " 里有静态注册块：一加载类就会注册监听",
                    code.contains("static {"));
        }
    }

    @Test
    public void theSourceContractHasExactlyThreeMethods() throws IOException {
        String code = withoutComments(
                read(new File(repoRoot(), PACKAGE_PATH + "AltitudeSource.java")));

        assertTrue("契约要有 current()", code.contains("AltitudeReading current()"));
        assertTrue("契约要有 start()", code.contains("void start()"));
        assertTrue("契约要有 stop()", code.contains("void stop()"));
        assertFalse("海拔是「一张卡上的一行字」，不该有回调接口把界面生命周期绑进来",
                code.contains("interface Listener"));
    }

    // ---------------- 工具 ----------------

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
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
