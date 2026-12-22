package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * 全站沉浸式的静态守卫（读源文件，不起 Android 框架）。
 *
 * 编译期完全看不出来，只有真机上发现工具箱页还留着系统三键。这类「某页忘了接」的疏漏
 * 靠眼睛查不可靠，所以直接扫源码锁死三条：
 * <ol>
 *   <li>{@code setSystemUiVisibility} 全工程只有 {@link DockBarWindowApplier} 一处；</li>
 *   <li>两个 Activity 都继承 {@link ImmersiveActivity}，没有直接继承 {@code AppCompatActivity}；</li>
 *   <li>页面自己不再 new {@code DockBarController}——控制器归基类，写第二份就是两份真相。</li>
 * </ol>
 */
public class ImmersiveLayoutTest {

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String LAUNCHER = MAIN_JAVA + "/com/lykeke/launcher/desktop/LauncherActivity.java";
    private static final String TOOLBOX = MAIN_JAVA + "/com/lykeke/launcher/MainActivity.java";
    private static final String APPLIER = MAIN_JAVA + "/com/lykeke/launcher/desktop/DockBarWindowApplier.java";
    private static final String BASE = MAIN_JAVA + "/com/lykeke/launcher/desktop/ImmersiveActivity.java";

    private static String launcher;
    private static String toolbox;
    private static String applier;
    private static String base;

    @BeforeClass
    public static void loadSources() throws IOException {
        launcher = read(LAUNCHER);
        toolbox = read(TOOLBOX);
        applier = read(APPLIER);
        base = read(BASE);
    }

    // ---------------- 唯一实现 ----------------

    @Test
    public void systemUiVisibilityIsWrittenInExactlyOnePlace() {
        List<String> hits = filesWritingSystemUiVisibility();
        assertEquals("早期迭代要求「同一处实现」：写系统栏标志位的只能有 DockBarWindowApplier 一个文件，"
                        + "实际命中 " + hits, 1, hits.size());
        assertTrue(hits.get(0).replace('\\', '/').endsWith("desktop/DockBarWindowApplier.java"));
    }

    @Test
    public void applierKeepsTheFullImmersiveFlagSet() {
        assertTrue("沉浸式要真收起两条栏，不能只剩铺满",
                applier.contains("SYSTEM_UI_FLAG_HIDE_NAVIGATION"));
        assertTrue(applier.contains("SYSTEM_UI_FLAG_FULLSCREEN"));
        assertTrue("被划出后要能自动回缩", applier.contains("SYSTEM_UI_FLAG_IMMERSIVE_STICKY"));
    }

    // ---------------- 两个 Activity 都继承基类 ----------------

    @Test
    public void launcherActivityExtendsTheImmersiveBase() {
        assertTrue(launcher.contains("class LauncherActivity extends ImmersiveActivity"));
    }

    @Test
    public void toolboxActivityExtendsTheImmersiveBase() {
        assertTrue("早期迭代的第一个缺口：工具箱页没有隐藏系统栏",
                toolbox.contains("class MainActivity extends ImmersiveActivity"));
    }

    @Test
    public void pagesDoNotKeepTheirOwnDockBarController() {
        assertFalse("控制器归基类持有；页面再 new 一份就有两份 applied 状态",
                launcher.contains("new DockBarController("));
        assertFalse(toolbox.contains("new DockBarController("));
        assertFalse(launcher.contains("applyImmersive(this)"));
    }

    @Test
    public void baseReappliesOnFocusAndResume() {
        assertTrue("系统栏被拉出或切走应用后要重申，靠 onWindowFocusChanged",
                base.contains("public void onWindowFocusChanged(boolean hasFocus)"));
        assertTrue(base.contains("protected void onResume()"));
        assertTrue("必须走能力门，不得绕过 canImmersive",
                base.contains("dockBarController.applyImmersive(this)"));
        assertFalse("能力门判定只能留在 DockBarController，基类不许自己判版本",
                base.contains("Build.VERSION.SDK_INT"));
    }

    // ---------------- 工具 ----------------

    /** 全工程「真的往窗口写系统栏标志位」的文件：只看 setSystemUiVisibility 这个调用本身。 */
    private static List<String> filesWritingSystemUiVisibility() {
        List<String> hits = new ArrayList<String>();
        File root = mainJavaRoot();
        collect(root, hits);
        return hits;
    }

    /**
     * 源码根目录。
     *
     * <p>Gradle 单测的 {@code user.dir} 是模块目录（{@code .../lynkco-android/app}），
     * 直接 open {@code app/src/main/java} 会变成 {@code app/app/src/main/java} 这样的空目录——
     * 扫描静默返回 0 个文件，"只有一处实现"的断言就会在「一个文件都没扫到」时假通过。
     * 两种起点都试，都找不到直接失败，不允许静默。
     */
    private static File mainJavaRoot() {
        File direct = new File(MAIN_JAVA);
        if (direct.isDirectory()) {
            return direct;
        }
        File fromModule = new File("..", MAIN_JAVA);
        if (fromModule.isDirectory()) {
            return fromModule;
        }
        fail("找不到源码根 " + MAIN_JAVA + "，当前目录 " + Paths.get("").toAbsolutePath());
        return direct;
    }

    private static void collect(File dir, List<String> hits) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collect(child, hits);
            } else if (child.getName().endsWith(".java") && writes(child)) {
                hits.add(child.getPath());
            }
        }
    }

    private static boolean writes(File file) {
        try {
            String text = new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
            return text.contains("setSystemUiVisibility(");
        } catch (IOException e) {
            return false;
        }
    }

    /** 从仓库根读文件；Gradle 单测的 user.dir 是模块目录，两种起点都试。 */
    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return new String(Files.readAllBytes(fromModule.toPath()), Charset.forName("UTF-8"));
        }
        Path cwd = Paths.get("").toAbsolutePath();
        fail("找不到 " + relativePath + "，当前目录 " + cwd);
        return "";
    }
}
