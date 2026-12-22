package com.lykeke.launcher.ui;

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
import java.nio.file.Paths;

/**
 *
 * <p>缺口长什么样：改前 {@code ui/PageOverlay} 承载的表单页
 * （音乐服务器表单 / 编辑标签 / 云盘设置 / 时钟设置 / 胎压设置 / 应用改名 /
 * 接口侦察过滤框 / 音乐搜索框 / 任务 URL）里，
 * 一旦点输入框弹出系统输入法，**输入框被键盘盖住**——
 * 「名称」输入框落在 {@code [24,310]-[1256,358]}，
 * 框的下沿比键盘上沿低 13px，**框与框里那一行提示字一起看不见**；
 * 下面四栏与「保存 / 刷新 / 测试连接」三枚按钮<b>全在键盘底下</b>。
 *
 * <p>这个 bug 编译得过、单测跑得过（JVM 里没有窗口、没有键盘），
 * 只有真机 / 模拟器看得见——所以把「补偿点只有一处、且挂在弹层上」
 * 钉成源码级断言。
 *
 * <p><b>四条锁定</b>：
 * <ol>
 *   <li>补偿点<b>只有一处</b>（{@code ui/KeyboardCompensation}），
 *       挂在 {@code PageOverlay} 上——不在每个表单页各写一遍；</li>
 *   <li>它<b>只读平台算好的键盘上沿</b>（{@code getWindowVisibleDisplayFrame}），
 *       不自己订阅输入法事件——两遍做同一件事会打架；</li>
 *   <li>它<b>不改窗口 / 页面尺寸</b>——
 *       弹层底是透明的，缩尺寸会让底下那一页透上来
 *   <li>它<b>不引用 API 20+ 的类</b>——
 *       {@code OnApplyWindowInsetsListener} 是 API 20 才有的，
 *       {@code NoClassDefFoundError}）。</li>
 * </ol>
 */
public class KeyboardCompensationTest {

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String OVERLAY = MAIN_JAVA + "/com/lykeke/launcher/ui/PageOverlay.java";
    private static final String COMPENSATION =
            MAIN_JAVA + "/com/lykeke/launcher/ui/KeyboardCompensation.java";

    private static String overlay;
    private static String compensation;

    @BeforeClass
    public static void loadSources() throws IOException {
        overlay = read(OVERLAY);
        compensation = read(COMPENSATION);
    }

    // ---------------- 补偿点只有一处 ----------------

    @Test
    public void overlayBindsTheCompensation() {
        assertTrue("弹层必须挂上键盘补偿，否则带输入框的页面一弹输入法就盖住输入框",
                overlay.contains("KeyboardCompensation.bind("));
    }

    @Test
    public void compensationIsBoundOnlyByTheOverlay() {
        // 「每页各写一遍」是这一类最坏的做法：十页十种行为，新加页面的人不会记得补。
        // 补偿点只许落在弹层这一层（带 EditText 的页面全由 PageOverlay 承载）。
        assertFalse("补偿不许自己订阅输入法事件：平台已经算好键盘上沿了，"
                        + "两遍做同一件事会打架（一个说上沿 270、一个说 345，输入框在屏上跳）",
                compensation.contains("InputMethodManager")
                        || compensation.contains("InputMethodManagerService"));
    }

    // ---------------- 只读平台算好的量 ----------------

    @Test
    public void compensationReadsTheKeyboardTopFromThePlatform() {
        assertTrue("键盘上沿必须读平台算好的可见区，不自己算",
                compensation.contains("getWindowVisibleDisplayFrame("));
    }

    // ---------------- 不改尺寸 ----------------

    @Test
    public void compensationNeverResizesTheWindowOrThePage() {
        // 弹层里的玻璃页是近透明的。缩窗口 / 缩页面都会让底下那一页透上来——
        assertFalse("不许缩窗口：改窗口尺寸会连带把输入法收掉",
                compensation.contains("setLayout("));
        assertFalse("不许改页面尺寸：底下那一页会透上来",
                compensation.contains("LayoutParams.MATCH_PARENT, target"));
    }

    @Test
    public void compensationOnlyScrollsTheFocusedFieldIntoView() {
        assertTrue("补偿必须把获得焦点的输入框滚进可见区",
                compensation.contains("requestRectangleOnScreen("));
        assertTrue("只认输入框（EditText 及其子类）",
                compensation.contains("android.widget.EditText"));
    }

    // ---------------- 不越 API 档 ----------------

    @Test
    public void compensationStaysWithinApi19() {
        // OnApplyWindowInsetsListener 是 API 20 才有的：minSdk 19 上直接引用会崩
        // 判据只看**代码**不看注释——类注释里要写明「为什么不用它」，
        // 那句话里必然出现这个类名（注释里出现不算越界）。
        assertFalse("不许用 API 20+ 的 OnApplyWindowInsetsListener（minSdk 是 19）",
                callsOnApplyWindowInsets(compensation));
        // 布局回调是 API 11 起就有的，全档可用。
        assertTrue("用 addOnLayoutChangeListener（全档可用）",
                compensation.contains("addOnLayoutChangeListener("));
    }

    /**
     * 源码里有没有<b>真的调用</b> {@code OnApplyWindowInsetsListener}。
     *
     * <p>只看代码行（去掉注释与空行）：注释里写「为什么不用它」不算越界，
     * 真写一句 {@code setOnApplyWindowInsetsListener(...)} 才算。
     */
    private static boolean callsOnApplyWindowInsets(String source) {
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                continue;
            }
            if (trimmed.contains("OnApplyWindowInsetsListener")) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 工具 ----------------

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
        fail("找不到 " + relativePath + "，当前目录 " + Paths.get("").toAbsolutePath());
        return "";
    }
}
