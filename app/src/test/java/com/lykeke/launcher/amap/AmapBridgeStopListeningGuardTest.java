package com.lykeke.launcher.amap;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;

/**
 *
 * <p><b>它守的是哪个缺陷</b>：工具箱里弹出的二级页（应用更新页 / 定时任务页）
 * 日夜切档完全不生效，日/夜两张截图 SHA-256 一字不差。
 *
 * <p>根因是一条两段式的链：
 * <ol>
 *   <li>{@code daynight/AmapThemeBridge#bind} 只调 {@code registerGuideListener}，
 *       从不 {@code startListening()}。本应用不是桌面（或桌面进程没起）时，
 *       进程里一个运行时接收器都没有——实测 {@code dumpsys activity broadcasts}
 *       对本 pid 报 <b>0 条</b>，车机广播根本进不来；</li>
 *   <li>桌面销毁时 {@code LauncherTeardown} 调 {@code stopListening()}，
 *       改前是<b>无条件</b>摘接收器——那一刻工具箱页正开着，监听者还在，接收器却没了。</li>
 * </ol>
 * 两段都让「回调注册得对、广播进不来」，页面冻在打开时的档位上。
 * 第 1 段由 {@code AmapThemeBridge} 自己补 {@code startListening()}；
 * 第 2 段由 {@link AmapBridge#hasAnyListener()} 这条判据收口。
 *
 * 一开始只写了「判据本身对不对」的断言，把 {@code stopListening()} 里那句
 * {@code if (hasAnyListener()) return;} 删掉重跑——<b>测试照样全绿</b>。
 * 因为判据还在、只是没人调它。所以这里补了
 * {@link #stopListeningActuallyCallsTheGuard()}：直接读源码，
 * 钉住「判据必须被 {@code stopListening} 调用」。
 * 判据是砖、调用点是墙，只钉砖不钉墙，缺陷照样能溜回来。
 */
public class AmapBridgeStopListeningGuardTest {

    /** 被测源码路径（相对 repo 根；单测工作目录就是 repo 根）。 */
    private static final String BRIDGE_SRC =
            "app/src/main/java/com/lykeke/launcher/amap/AmapBridge.java";

    private AmapBridge bridge;

    @Before
    public void setUp() {
        bridge = new AmapBridge(null);
    }

    private static IAmapBridge.GuideListener guideListener() {
        return new IAmapBridge.GuideListener() {
            @Override
            public void onGuideUpdate(String curRoad, String nextRoad, int iconType,
                                      int remainDist, int remainTime) {
            }

            @Override
            public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
            }

            @Override
            public void onDayNightModeChanged(int dayNightMode) {
            }
        };
    }

    private static IAmapBridge.TmcListener tmcListener() {
        return new IAmapBridge.TmcListener() {
            @Override
            public void onTmcUpdate(int segCount, int[] levels) {
            }
        };
    }

    /** 一个监听者都没有：可以摘（否则退出后空转一个接收器白耗电）。 */
    @Test
    public void noListenerMeansReceiverMayBeReleased() {
        assertFalse("没有任何监听者时应允许摘接收器", bridge.hasAnyListener());
    }

    /**
     * 核心断言：工具箱页还挂着日夜监听时，接收器不许摘。
     *
     */
    @Test
    public void guideListenerKeepsReceiver() {
        bridge.registerGuideListener(guideListener());
        assertTrue("页面还在听日夜，接收器必须留着", bridge.hasAnyListener());
    }

    /** 摘干净之后回到「可以摘」。 */
    @Test
    public void removingGuideListenerAllowsReleaseAgain() {
        IAmapBridge.GuideListener page = guideListener();
        bridge.registerGuideListener(page);
        assertTrue(bridge.hasAnyListener());

        bridge.unregisterGuideListener(page);
        assertFalse("监听者摘干净后应回到可释放状态", bridge.hasAnyListener());
    }

    /**
     * 只挂着 TMC 监听者时同样不许摘。
     *
     * <p>两张表必须一起判。只看 {@code listeners} 的话，
     * 「只有 HUD 路况色带在听」那条路径会被误摘——同一类缺陷换个入口。
     */
    @Test
    public void tmcListenerAlsoKeepsReceiver() {
        IAmapBridge.TmcListener hud = tmcListener();
        bridge.registerTmcListener(hud);
        assertTrue("只挂着 TMC 监听时也不许摘接收器", bridge.hasAnyListener());

        bridge.unregisterTmcListener(hud);
        assertFalse(bridge.hasAnyListener());
    }

    /** 两张表各留一个：摘掉其中一个仍不许放行。 */
    @Test
    public void eitherTableNonEmptyKeepsReceiver() {
        IAmapBridge.GuideListener page = guideListener();
        bridge.registerGuideListener(page);
        bridge.registerTmcListener(tmcListener());

        bridge.unregisterGuideListener(page);
        assertTrue("TMC 还在听，不许放行", bridge.hasAnyListener());
    }

    // ---------------- 第二层：判据必须真的被 stopListening 调用 ----------------

    /**
     * 源码守卫：{@code stopListening()} 里必须有「还有监听者就返回」这一步。
     *
     * <p><b>为什么非要读源码</b>：上面四条只验「判据算得对不对」。
     * {@code if (hasAnyListener()) { return; }} 整段删掉，重跑本类——
     * <b>四条全绿</b>。判据还在、单测直接调它当然对，可生产路径根本没人调。
     * 缺陷就是这么溜回来的：修的是方法，没修调用点。
     *
     * <p>而这条判据在 JVM 上<b>无法从行为侧验证</b>：真要验「摘没摘」得注入一个
     * Context 并真调 {@code unregisterReceiver}，JVM 上那个方法没有可用实现
     * （{@code AmapBridge(null)} 时 {@code stopListening} 第一行就 return）。
     * 所以退一步钉结构：调用点必须在、且必须在摘除之前。
     *
     * <p>同 {@code update/SigningSchemeGuardTest} 的做法——那类「写反了也不会
     * 让构建红、运行起来也看不出来」的契约，用读文件断言钉最实。
     */
    @Test
    public void stopListeningActuallyCallsTheGuard() {
        String src = read(BRIDGE_SRC);

        int bodyAt = src.indexOf("public synchronized void stopListening()");
        assertTrue("找不到 stopListening 方法，源码结构变了——请更新本守卫", bodyAt > 0);

        int bodyEnd = src.indexOf("\n    }", bodyAt);
        assertTrue("stopListening 方法体异常", bodyEnd > bodyAt);
        String body = src.substring(bodyAt, bodyEnd);

        int guardAt = body.indexOf("hasAnyListener()");
        int unregisterAt = body.indexOf("unregisterReceiver");
        assertTrue("stopListening 必须调用 hasAnyListener()（否则桌面退出时会摘掉"
                + "工具箱页正依赖的接收器，日夜切档又不生效）", guardAt > 0);
        assertTrue("摘接收器之前必须先过 hasAnyListener() 判据", unregisterAt > guardAt);
    }

    /** 读一个工程内文本文件（单测 cwd 是 app/，故向上找一层兜底）。 */
    private static String read(String relativePath) {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, file.isFile());
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), Charset.forName("UTF-8"));
        } catch (IOException e) {
            throw new AssertionError("读 " + relativePath + " 失败: " + e.getClass().getSimpleName());
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // 关不掉不影响断言结果
                }
            }
        }
    }
}
