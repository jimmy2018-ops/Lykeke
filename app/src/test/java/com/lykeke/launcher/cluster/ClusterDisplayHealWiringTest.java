package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>退避曲线与状态机由 {@code ClusterDisplayHealerTest} 逐格钉住；这里只验
 * <b>「接上了没有」</b>——本轮最容易犯的错是把自愈写好却没有接到
 * {@link ClusterLyricOverlay} 的「找不到副屏」那条分支上，于是代码全对、功能照旧没有。
 *
 * <p>另外钉住一条边界：{@code cluster/} 既有逻辑不许被推翻——{@code ClusterDisplayFinder}
 * 的公开方法签名一个都不许改（它是 #160 那条台账的锚点，也是本类唯一依赖）。
 */
public class ClusterDisplayHealWiringTest {

    private static final String OVERLAY =
            "app/src/main/java/com/lykeke/launcher/cluster/ClusterLyricOverlay.java";
    private static final String HOST =
            "app/src/main/java/com/lykeke/launcher/cluster/ClusterDisplayHealHost.java";
    private static final String FINDER =
            "app/src/main/java/com/lykeke/launcher/cluster/ClusterDisplayFinder.java";

    // ---------------- 1. 接在「找不到副屏」那条分支上 ----------------

    @Test
    public void overlayStartsHealingWhenNoDisplayIsFound() throws IOException {
        String overlay = read(OVERLAY);
        int noDisplay = overlay.indexOf("本机无仪表盘副屏");
        assertTrue("找不到副屏那条分支必须还在", noDisplay > 0);
        String after = overlay.substring(noDisplay);
        assertTrue("找不到副屏之后必须启动自愈", after.contains("startHealing(app)"));
        assertTrue("自愈的装配点在 startHealing", overlay.contains("ClusterDisplayHealHost.start("));
    }

    /** 找到副屏就必须停自愈：不留空转的定时器，也不留白跑的探测。 */
    @Test
    public void overlayStopsHealingOnceTheDisplayIsFound() throws IOException {
        String overlay = read(OVERLAY);
        int find = overlay.indexOf("findClusterDisplay(app)");
        int stop = overlay.indexOf("ClusterDisplayHealHost.stop()");
        assertTrue("要停自愈", stop > 0);
        assertTrue("停自愈必须在「找到屏」之后", stop > find);
    }

    /** 撤窗（宿主不要显示了）时也必须停：否则一个不可见的桌面还在每分钟探一次屏。 */
    @Test
    public void hidingTheOverlayAlsoStopsHealing() throws IOException {
        String overlay = read(OVERLAY);
        String hideNow = overlay.substring(overlay.indexOf("private static void hideNow()"));
        assertTrue("hideNow 里必须停自愈",
                hideNow.substring(0, Math.min(hideNow.length(), 400))
                        .contains("ClusterDisplayHealHost.stop()"));
    }

    // ---------------- 2. 插拔事件接上了 ----------------

    @Test
    public void hostRegistersADisplayListener() throws IOException {
        String host = read(HOST);
        assertTrue("要挂 DisplayListener", host.contains("DisplayManager.DisplayListener"));
        assertTrue("插入立刻重试", host.contains("onDisplayAdded"));
        assertTrue("拔出停止", host.contains("onDisplayRemoved"));
        assertTrue("要用主线程 Handler 注册", host.contains("registerDisplayListener("));
        assertTrue("必须能撤掉", host.contains("unregisterDisplayListener("));
    }

    /** 监听注册失败不许把功能弄没：要退化成定时重试并记日志。 */
    @Test
    public void listenerRegistrationFailureDegradesInsteadOfCrashing() throws IOException {
        String host = read(HOST);
        assertTrue("注册要兜异常", host.contains("副屏插拔监听注册失败"));
        assertTrue("兜住之后仍然继续用定时重试", host.contains("退化为定时重试"));
    }

    /** 无副屏能力时零重试：装配侧必须先判 DisplayManager 在不在。 */
    @Test
    public void missingDisplayServiceMeansZeroWork() throws IOException {
        String host = read(HOST);
        assertTrue("要判多屏服务在不在", host.contains("instanceof DisplayManager"));
        assertTrue("拿不到就直接返回 false", host.contains("return false;"));
    }

    // ---------------- 3. 不推翻既有 Finder ----------------

    /**
     * {@code ClusterDisplayFinder} 的公开 API 一个都不许动。
     *
     * <p>本条守的是「与既有 cluster/ 逻辑协同、不推翻」：自愈只补节奏，
     * 探测规则仍是 #160 那一份。
     */
    @Test
    public void finderPublicApiIsUnchanged() throws IOException {
        String finder = read(FINDER);
        for (String signature : new String[]{
                "public static Display findClusterDisplay(Context context)",
                "public static boolean isClusterTargetDisplay(Context context, int displayId)",
                "public static boolean availableOnThisDevice(Context context)",
                "public static final int NO_DISPLAY = -1",
                "public interface Candidate",
                "public interface DisplaySource",
        }) {
            assertTrue("Finder 的公开 API 被改了：" + signature, finder.contains(signature));
        }
        assertFalse("Finder 不许被改成自愈的实现处",
                finder.contains("ClusterDisplayHealer"));
    }

    /** 自愈不能反过来依赖 UI：它是 domain 层，只认三个小接口。 */
    @Test
    public void healerHasNoAndroidUiDependency() throws IOException {
        String healer = read("app/src/main/java/com/lykeke/launcher/cluster/ClusterDisplayHealer.java");
        for (String line : healer.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("import ")) {
                continue;
            }
            assertFalse("自愈逻辑不许 import android.*：" + trimmed,
                    trimmed.startsWith("import android."));
        }
        assertTrue("它只依赖注入的三个小接口", healer.contains("interface Available"));
        assertTrue(healer.contains("interface Probe"));
        assertTrue(healer.contains("interface Timer"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
