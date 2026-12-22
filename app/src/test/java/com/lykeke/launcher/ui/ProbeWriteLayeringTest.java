package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>守的是缺陷 3</b>：{@code ProbeWriteAction} 曾直连四个 {@code data/} 类
 * （探测器 / 写请求 / 写通路实现 / 驻车状态），而 {@code ARCHITECTURE.md} §1.2 白纸黑字
 * 写着「禁止 UI 直接 new data 类」、§1.2.1 收尾还补了一句「其余 data 类仍禁止 UI 直连」。
 * 全 {@code ui/} 只有它一个越线（{@code KeyCaptureService} 是已豁免的 Framework Service）。
 *
 * <p><b>为什么用读源码而不是反射</b>：反射只看得到「运行期加载了什么」，
 * 一个写错但没被执行到的 {@code import} 是查不出来的；源码扫描能如实拦住。
 * 本测试只读仓库内的源码文件，不依赖任何 Android 运行时。
 */
public class ProbeWriteLayeringTest {

    /** 从测试类的编译位置往上找到仓库根：{@code app/src/test/java/...} 的第三级。 */
    private static final File REPO_ROOT = locateRepoRoot();

    private static final String PACKAGE_DIR = "app/src/main/java/com/lykeke/launcher";

    private static final String[] UI_FILES = {
            "ui/ProbeWriteAction.java",
            "ui/ProbeWriteSteps.java",
            "ui/IHvacWritePort.java",
            "ui/ProbePage.java",
    };

    @Test
    public void probeWriteUiFilesNeverImportDataLayer() throws IOException {
        for (String relative : UI_FILES) {
            String source = withoutComments(read(new File(REPO_ROOT, PACKAGE_DIR + "/" + relative)));
            assertFalse(relative + " 不许 import data 层（ARCHITECTURE.md §1.2「禁止 UI 直接 new data 类」）",
                    source.contains("import com.lykeke.launcher.data."));
            assertFalse(relative + " 不许出现 data 层的类名（那条依赖必须走构造注入的 IHvacWritePort）",
                    mentionsDataClass(source));
        }
    }

    @Test
    public void writeActionTakesThePortByConstructor() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/ui/ProbeWriteAction.java")));

        assertTrue("写能力出口必须是构造参数，由上层把当前值传进来",
                source.contains("IHvacWritePort port"));
        assertTrue("构造器必须收它", source.contains("public ProbeWriteAction(Context context,"));
    }

    @Test
    public void probePageTakesThePortByConstructor() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/ui/ProbePage.java")));

        assertTrue("侦察页自己也通过构造注入拿出口，不认识 data 层",
                source.contains("IHvacWritePort writePort"));
    }

    @Test
    public void writeActionNeverHardCodesTheValueOrReflects() throws IOException {
        String source = withoutComments(
                read(new File(REPO_ROOT, PACKAGE_DIR + "/ui/ProbeWriteAction.java")));

        assertFalse("UI 层零反射", source.contains("Class.forName"));
        assertFalse("UI 层零反射", source.contains("getMethod("));
        assertFalse("不许把写请求直接拼在 UI 层：值只能来自 IHvacWritePort 读到的当前值",
                source.contains("new IHvacWriteChannel"));
    }

    @Test
    public void bridgeLivesInTheCompositionRootNotInUi() throws IOException {
        File bridge = new File(REPO_ROOT, PACKAGE_DIR + "/ProbeWriteBridge.java");

        assertTrue("实现必须在组合根（与 VendorProbeEntry 同包），不在 ui/ 里", bridge.isFile());
        String source = withoutComments(read(bridge));
        assertTrue("组合根才认识 data 层", source.contains("import com.lykeke.launcher.data."));
        assertTrue("它必须实现 ui 的出口契约", source.contains("implements IHvacWritePort"));
    }

    // ---------------- 内部 ----------------

    /** 代码里是否出现 data 层的类名（注释已去掉，注释里提名字是正当说明）。 */
    private static boolean mentionsDataClass(String source) {
        String[] classNames = {"VendorWriteProbe", "HvacWriteChannelImpl", "IHvacWriteChannel",
                "ParkingState", "VendorWriteMethod", "VendorApiCandidates", "VendorApiResolver"};
        for (String name : classNames) {
            if (source.contains(name)) {
                return true;
            }
        }
        return false;
    }

    private static String read(File file) throws IOException {
        assertTrue("源码文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉注释后的源码：守的是「代码里不许写」，注释里的说明文字不算违规。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /**
     * 从当前工作目录往上找 {@code app/src/main/java} 所在的那一级。
     *
     * <p>Gradle 单测的工作目录是 {@code app/}，IDE 里可能是仓库根，所以两种都要认。
     */
    private static File locateRepoRoot() {
        File current = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (current != null) {
            if (new File(current, PACKAGE_DIR).isDirectory()) {
                return current;
            }
            current = current.getParentFile();
        }
        throw new IllegalStateException("找不到仓库根（含 " + PACKAGE_DIR + " 的那一级）");
    }
}
