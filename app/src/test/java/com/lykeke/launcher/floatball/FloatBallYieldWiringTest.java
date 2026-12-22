package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>纯逻辑那一半在 {@link FloatBallYieldTest}；本类盯的是<b>接线</b>——
 * 三件接线错了任何一件，让位都等于没做：
 * <ol>
 *   <li><b>连触摸一起让</b>：隐藏必须同时加 {@code FLAG_NOT_TOUCHABLE}
 *       并 {@code updateViewLayout}——只把 alpha 调 0 会留下一个仍接触摸的窗口；</li>
 *   <li><b>落点不动</b>：让位只改「此刻在不在屏上」，用户的
 *       {@code float_ball_anchor} 一个字节都不改；</li>
 *   <li><b>登记与销账配对</b>：弹层开着登记一次、销毁时销一次。</li>
 * </ol>
 */
public class FloatBallYieldWiringTest {

    /** 让位那一支的执行处。 */
    private static final String WIRING =
            "app/src/main/java/com/lykeke/launcher/floatball/FloatBallAutoHideWiring.java";

    /** 工具箱页（模态弹层那一侧）。 */
    private static final String ACTIVITY =
            "app/src/main/java/com/lykeke/launcher/MainActivity.java";

    /** 服务侧（把让位接到窗口上）。 */
    private static final String SERVICE =
            "app/src/main/java/com/lykeke/launcher/floatball/FloatBallService.java";

    /**
     * 让位必须<b>复用</b>那条已经把三件事做齐的支。
     *
     * <p>自己再写一遍就会漏掉标志位——球看不见却还吃触摸，
     * 桌面点击会被一个透明窗口吃掉。
     */
    @Test
    public void theYieldReusesTheControllerThatHandlesTheTouchFlag() throws IOException {
        String wiring = read(WIRING);
        assertTrue("让位必须走 FloatBallAutoHideController.apply（它管标志位与重挂）",
                wiring.contains("controller.apply("));
        assertTrue("让位那一支必须落在 applyYield 上",
                wiring.contains("void applyYield(boolean yield)"));
    }

    /** 让位期间球的标志位必须是<b>不可触摸</b>——这一条由控制器那条支保证。 */
    @Test
    public void theControllerHandlesTheNotTouchableFlag() throws IOException {
        String controller = read(
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallAutoHideController.java");
        assertTrue("隐藏必须加 FLAG_NOT_TOUCHABLE",
                controller.contains("FLAG_NOT_TOUCHABLE"));
        assertTrue("标志位改了必须重挂窗口（updateViewLayout）",
                controller.contains("host.reapply()"));
    }

    /** 落点一个字节都不改：让位那一支不许碰锚点 / 定位器。 */
    @Test
    public void theYieldDoesNotTouchTheBallAnchor() throws IOException {
        String wiring = read(WIRING);
        assertFalse("让位那一支不许碰落点（locator / anchor）",
                wiring.contains("locator.restore()") || wiring.contains("setAnchor"));
        String yield = read(
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallYield.java");
        assertFalse("让位那一支不许碰落盘键（落盘值一个都不改）",
                yield.contains("KEY_SMART_HIDE") || yield.contains("putBoolean"));
    }

    /** 登记与销账必须<b>成对</b>出现在工具箱页上。 */
    @Test
    public void theToolboxRegistersAndReleasesTheYield() throws IOException {
        String activity = read(ACTIVITY);
        assertTrue("弹层开着要登记让位", activity.contains("ballYield.open()"));
        assertTrue("弹层销毁要销账", activity.contains("ballYield.close()"));
        String registration = read(
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallYieldRegistration.java");
        assertTrue("登记那一格必须自己记住登记过没有（配对不许漏）",
                registration.contains("private boolean opened;"));
        assertTrue("登记那一格必须调 FloatBallYield.modalOpened",
                registration.contains("FloatBallYield.modalOpened()"));
        assertTrue("销账那一格必须调 FloatBallYield.modalClosed",
                registration.contains("FloatBallYield.modalClosed()"));
    }

    /**
     * 前台节拍那条支<b>不许绕过让位</b>。
     *
     * 若它只按「用户自己的档」算，就会在下一秒把让位<b>覆盖掉</b>——
     * 球又冒回来看不见的地方（实测：工具箱弹层开着，
     * {@code dumpsys window} 里球的窗口仍在 {@code mFrame=[1000,39][1048,87]}，
     * 正好压住标题栏那枚返回键）。
     *
     * <p>所以让位与用户开关必须<b>合到同一个出口</b>算，谁也不许绕过谁。
     */
    @Test
    public void theForegroundTickDoesNotBypassTheYield() throws IOException {
        String wiring = read(WIRING);
        assertTrue("节拍那条支必须把让位折进来",
                wiring.contains("controller.apply(visibleNow(FloatBallYield.shouldYield()))"));
        assertTrue("落第一次态时也要算上让位（球一挂上就得让开，不能先亮一下再消失）",
                wiring.contains("controller.settle(visibleNow(FloatBallYield.shouldYield()))"));
        assertFalse("节拍那条支不许直接按用户开关算（那会覆盖掉让位）",
                wiring.contains("controller.apply(shouldShow(smartHideOn(), selfForeground))"));
    }

    /** 服务侧必须把让位接到窗口上（注册回调）。 */
    @Test
    public void theServiceSubscribesToTheYield() throws IOException {
        String service = read(SERVICE);
        assertTrue("服务要登记让位回调", service.contains("FloatBallYield.setListener"));
        assertTrue("回调里要把让位刷到窗口上", service.contains("autoHide.applyYield(yield)"));
    }

    // ---------------- 工具 ----------------

    /** 读仓库里的一个文本文件（按仓库根相对路径）。 */
    private static String read(String relativePath) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到仓库根（settings.gradle 所在目录）");
        }
        return new String(Files.readAllBytes(new File(dir, relativePath).toPath()),
                Charset.forName("UTF-8"));
    }
}
