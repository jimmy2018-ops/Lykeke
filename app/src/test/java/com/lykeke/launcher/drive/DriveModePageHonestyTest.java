package com.lykeke.launcher.drive;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <ul>
 *   <li><b>P0-1</b>：开关同屏承诺的「关闭动画 / 亮度提醒 / 抽屉锁定」三条行为。
 *       文案与代码必须同时对得上——文案说做到了就得有落点，说做不到就不许有承诺。</li>
 *   <li><b>P0-3</b>：超速 / 低电量两条滑条可拖可存却永不触发，必须<b>如实置灰</b>
 *       并写明「本机无此信号源」，不许留可拖动的假配置位。</li>
 * </ul>
 *
 * <p><b>为什么扫源码与资源而不是运行期断言</b>：这两条说的是「界面文案与控件状态
 * 必须与本机能力一致」，属于结构性事实。UI 层不在本工程跑 Robolectric，
 * 读源文件/资源比起 Android 实例更牢，也更快。
 */
public class DriveModePageHonestyTest {

    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String PAGE_VIEW =
            "app/src/main/java/com/lykeke/launcher/drive/DriveModePageView.java";
    private static final String CONTROLLER =
            "app/src/main/java/com/lykeke/launcher/drive/DriveModeController.java";
    private static final String GATE =
            "app/src/main/java/com/lykeke/launcher/motion/MotionGate.java";

    // ---------------- P0-1：三条行为承诺必须写清「本机不做」 ----------------

    @Test
    public void driveModeBehaviorClaimsStateTheReality() throws IOException {
        String strings = read(STRINGS);

        // 所以它必须写「哪个范围内生效」——不写范围，用户会以为系统动画也一起关了。
        assertTrue("关闭动画那条要说清生效范围（本应用内），不许含糊成「关了动画」",
                strings.contains("开启后本应用内的过渡动效立即停掉"));
        assertTrue("亮度提醒必须写清本机读不到信号，且给出可执行的替代路径",
                strings.contains("本机读不到行车环境光")
                        && strings.contains("更多设置"));
        assertTrue("抽屉锁定必须写清本机不提供",
                strings.contains("本机不提供全局抽屉锁定，抽屉照常可用"));

        assertFalse("旧的空头承诺（承诺会关动画却没接线）不许再回来",
                strings.contains("开启后桌面与卡片切换不再有过渡动画"));
        assertFalse("旧的空头承诺（承诺会提醒亮度）不许再回来",
                strings.contains("夜间行车时提醒调低屏幕亮度"));
        assertFalse("旧的空头承诺（承诺会锁抽屉）不许再回来",
                strings.contains("行车过程中不弹出应用抽屉"));
        assertFalse("「本机只记开关」这句已经不成立了（关闭动画已接上），不许留着自相矛盾",
                strings.contains("本机只记开关"));
    }

    /**
     * 关闭动画那条必须有代码落点——文案说做到了，就得真做。
     *
     * 只改文案不改代码，就只是把假承诺换个说法。
     */
    @Test
    public void theAnimationClaimHasRealCodeBehindIt() throws IOException {
        String controller = withoutComments(read(CONTROLLER));
        String gate = withoutComments(read(GATE));

        assertTrue("动效总闸要有一个业务侧的进程内收口口",
                gate.contains("setBusinessCeilingOff"));
        assertTrue("canAnimate 必须同时看系统开关与业务开关（两个都开才播）",
                gate.contains("!businessOverride"));
        assertTrue("驾驶模式开关变化时必须翻动效总闸",
                controller.contains("MotionGate.setBusinessCeilingOff(on)"));
        // 读到旧值也要生效：只接到 setDriveMode 里，「上次熄火时开着」那一档就是死的。
        assertTrue("构造期读到旧值也要落到行为上（不许只有用户再点一次才生效）",
                controller.contains("applyBehavior(this.driveMode)"));
    }

    // ---------------- P0-3：两条滑条必须如实置灰 ----------------

    @Test
    public void missingSignalSourcesAreStatedOnThePage() throws IOException {
        String strings = read(STRINGS);

        assertTrue("超速阈值必须写明本机读不到车速信号",
                strings.contains("本机读不到车速信号"));
        assertTrue("低电量阈值必须写明本机读不到电量百分比",
                strings.contains("本机读不到电量百分比信号"));

        assertFalse("旧的「超过设定速度时提示」承诺不许再回来",
                strings.contains("超过设定速度时提示，0 表示不提醒"));
        assertFalse("旧的「电量低于该值时提示」承诺不许再回来",
                strings.contains("电量低于该值时提示"));
    }

    @Test
    public void thresholdBarsAreGrayedOutInCode() throws IOException {
        String view = withoutComments(read(PAGE_VIEW));

        assertTrue("超速滑条必须置灰（不可用）",
                view.contains("speedBar.setEnabled(false)"));
        assertTrue("超速滑条必须摘掉焦点",
                view.contains("speedBar.setFocusable(false)"));
        assertTrue("超速滑条必须半透明",
                view.contains("speedBar.setAlpha(0.5f)"));
        assertTrue("低电量滑条必须置灰（不可用）",
                view.contains("batteryBar.setEnabled(false)"));
        assertTrue("低电量滑条必须摘掉焦点",
                view.contains("batteryBar.setFocusable(false)"));
        assertTrue("低电量滑条必须半透明",
                view.contains("batteryBar.setAlpha(0.5f)"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("找不到文件（本测试需在工程根目录下跑）: " + file.getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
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
