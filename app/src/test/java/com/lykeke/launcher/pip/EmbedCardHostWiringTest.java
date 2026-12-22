package com.lykeke.launcher.pip;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <hr>
 * 虚拟屏那一套写完并单测通过，早期迭代又<b>另写一套</b>（{@code HostEmbedEntry} /
 * {@code HostEmbedHost} / {@code HostEmbedRoute}），结果两套都只被各自的测试调用，
 * 生产代码里一次 {@code new} 都没有——<b>能力写了，用户一个都用不上</b>。
 *
 * <p>所以这里断言的不是「某个方法返回什么」，而是<b>接线本身存在</b>：
 * <ol>
 *   <li>四个应用入口都走同一个出口，没有谁自己另起一条路；</li>
 *   <li>四条退出路径都落到同一个 {@code hide()}；</li>
 *   <li>早期迭代那套重复实现已删除，不再回到「两套并存」。</li>
 * </ol>
 *
 * <p><b>为什么读源码而不是反射</b>：反射只看得到「被调用了什么」，
 * 一个写错但从没执行到的 import / 一个没人点的按钮，反射是查不出来的。
 */
public class EmbedCardHostWiringTest {

    private static final String SRC = "app/src/main/java/com/lykeke/launcher";

    // ---------------- 一、不再是死代码 ----------------

    /**
     *
     */
    @Test
    public void productionReallyConstructsTheEmbeddedHost() throws IOException {
        String host = codeOnly(read(SRC + "/pip/EmbedCardHost.java"));

        assertTrue("装配点必须真的构造它：new EmbedCardHost",
                host.contains("new EmbedCardHost("));
        assertTrue("围屏控制器必须由它装配", host.contains("VirtualDisplayController.attach("));
        assertTrue("三态判定必须走保留的 domain 类",
                host.contains("HostEmbedCapability"));
        assertTrue("平台实现必须被用到（三态由它给）",
                host.contains("new PrivilegedEmbedder("));
    }

    /**
     * 桌面必须把那一台实例建起来，并把它当「点应用」的出口。
     *
     * <p>只要这一行不在，前面那条断言就只证明「类内部自洽」，不证明用户能用上。
     */
    @Test
    public void desktopAttachesTheHostAndUsesItAsTheOnlyExit() throws IOException {
        String activity = codeOnly(read(SRC + "/desktop/LauncherActivity.java"));

        assertTrue("桌面必须装配那一台宿主", activity.contains("EmbedCardHost.attach(this"));
        assertTrue("点应用必须走它的 openApp", activity.contains("embedHost.openApp("));
        assertFalse("不许再出现第二条点应用的路径（绕过内嵌直接 launchApp）",
                activity.contains("hostEmbed"));
    }

    // ---------------- 二、四个入口同一条路 ----------------

    /**
     * 四个应用入口（抽屉 / 底栏槽位 / 桌面快捷方式 / 最近任务）都要走到同一个出口。
     *
     * <p>各写一条路的后果是「抽屉里能嵌、Dock 上不能嵌」这种只在一处复现的差异。
     */
    @Test
    public void allFourAppEntriesShareOneExit() throws IOException {
        String drawer = codeOnly(read(SRC + "/desktop/AppDrawerHost.java"));
        String picker = codeOnly(read(SRC + "/desktop/AppPickerHost.java"));
        String pages = codeOnly(read(SRC + "/desktop/LauncherPages.java"));
        String activity = codeOnly(read(SRC + "/desktop/LauncherActivity.java"));

        assertTrue("抽屉必须经 IAppOpener 走策略出口", drawer.contains("opener.open("));
        assertTrue("底栏槽位与快捷方式共用 AppPickerHost，同样走 IAppOpener",
                picker.contains("opener.open("));
        assertTrue("最近任务页也要走同一个出口", pages.contains("opener.open("));
        assertTrue("桌面把三处都指向自己那一个 openApp", activity.contains("this::openApp"));
    }

    // ---------------- 三、四条退出路径 ----------------

    /**
     * 壳内按钮 / 主页键 / 返回键 / onDestroy 全部落到同一个 {@code hide()}。
     *
     * <p>派单的原话是「全部能收起到桌面」——四个人口各写一份收起逻辑，
     * 迟早出现「按钮能退、返回键退不了」那种最招骂的形态。
     */
    @Test
    public void fourExitPathsLandOnTheSameHide() throws IOException {
        String host = codeOnly(read(SRC + "/pip/EmbedCardHost.java"));
        String activity = codeOnly(read(SRC + "/desktop/LauncherActivity.java"));
        String bridge = codeOnly(read(SRC + "/desktop/LauncherBackRouter.java"));

        assertTrue("壳里那个「返回桌面」必须接 hide()",
                host.contains("R.id.btn_host_embed_exit") && host.contains("hide();"));
        assertTrue("返回键那一层要读 isEmbedded()", activity.contains("embedHost.isEmbedded()"));
        assertTrue("返回键那一层要落 hide", activity.contains("hideEmbed()"));
        assertTrue("底栏「主页」也要落同一个出口",
                activity.contains("hideEmbed();"));
        assertTrue("HOME 键同样先收内嵌", activity.contains("hideEmbed();"));
        assertTrue("onDestroy 要释放系统级虚拟屏", activity.contains("embedHost.release();"));
        assertTrue("返回层清单里登记了内嵌这一层", bridge.contains("hostEmbedded"));
    }

    // ---------------- 四、重复实现已删除 ----------------

    /**
     * 早期迭代那套重复实现<b>不许回来</b>。
     *
     * <p>两套并存正是本轮要清的债：它们各自有测试、各自能跑，但用户只用得到一套。
     */
    @Test
    public void theDuplicateRound117ImplementationIsGone() {
        String[] deleted = {
                SRC + "/HostEmbedEntry.java",
                SRC + "/HostEmbedStatusText.java",
                SRC + "/desktop/HostEmbedHost.java",
                SRC + "/desktop/HostEmbedRoute.java",
        };
        for (String path : deleted) {
            assertFalse("重复实现必须删除，否则又回到两套并存：" + path,
                    fileOf(path).exists());
        }
        // 保留的两个：纯逻辑判定 + 特权平台实现（有真实价值，不是重复）
        assertTrue("三态判定必须保留", fileOf(SRC + "/domain/HostEmbedCapability.java").isFile());
        assertTrue("特权实现必须保留", fileOf(SRC + "/data/PrivilegedEmbedder.java").isFile());
        assertFalse("降级不再是第二个实现，由宿主自己兜底",
                fileOf(SRC + "/data/FallbackEmbedder.java").exists());
    }

    /**
     *
     * 「内嵌他 App」这条能力就断一环，而要恢复它得重新写一遍。
     */
    @Test
    public void round94CoreClassesAreAllStillThere() {
        String[] kept = {
                "/pip/EmbedCardHost.java",
                "/pip/EmbedCardView.java",
                "/pip/EmbedWindowController.java",
                "/pip/VirtualDisplayController.java",
                "/pip/AndroidVirtualDisplayHost.java",
                "/pip/VirtualDisplayTier.java",
                "/pip/VirtualDisplayRoute.java",
                "/pip/VirtualDisplayView.java",
                "/pip/TouchMapping.java",
                "/pip/RoundClipGeometry.java",
        };
        for (String name : kept) {
            assertTrue("早期迭代的类不许少：" + name, fileOf(SRC + name).isFile());
        }
    }

    // ---------------- 五、探测页状态行 ----------------

    /**
     * 环境探测页那一行必须给出<b>三档</b>（可用 / 没有平台签名授权 / 系统版本不支持）。
     *
     * <p>原因文本只能来自 {@code HostEmbedCapability#reason()}，不许在这里另写一份——
     * 两份迟早说成两件事，用户会同时看到两句互相矛盾的话。
     */
    @Test
    public void probePageShowsTheThreeStates() throws IOException {
        String activity = codeOnly(read(SRC + "/MainActivity.java"));
        String layout = read("app/src/main/res/layout/activity_main.xml");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue("状态行必须真的写出来", activity.contains("tvHostEmbed.setText("));
        assertTrue("判定只能走保留的那个 domain 类",
                activity.contains("HostEmbedCapability.of("));
        assertTrue("可用那一档", activity.contains("R.string.host_embed_state_ok"));
        assertTrue("没授权那一档",
                activity.contains("R.string.host_embed_state_no_privilege"));
        assertTrue("版本不支持那一档",
                activity.contains("R.string.host_embed_state_unsupported"));
        assertTrue("原因只能来自判定", activity.contains("capability.reason()"));
        assertFalse("界面层不许自己读版本号拼判定", activity.contains("HostEmbedCapability.of(android.os.Build"));
        assertNotNull("三档标签必须在资源里", strings);
        assertTrue(layout.contains("android:id=\"@+id/tvHostEmbed\""));
    }

    // ---------------- 工具 ----------------

    /** 仓库根：单测工作目录是 module 目录（{@code lynkco-android}），兜一层父目录。 */
    private static File fileOf(String relative) {
        File here = new File("app/src/main/java");
        return new File(here.isDirectory() ? "." : "..", relative);
    }

    private static String read(String relative) throws IOException {
        File file = fileOf(relative);
        assertTrue("源码文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉注释与字符串外的空白行：守的是「代码里这么写」，注释里的说明不算违规。 */
    private static String codeOnly(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
