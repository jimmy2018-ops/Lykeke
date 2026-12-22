package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.ClusterPositionReset;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>JVM 上没有布局、也起不了 Activity，所以这里守的是<b>这个页面纯逻辑的那一半</b>：
 * 三句状态文案各自落在哪个结果码、二次确认的结构、以及布局文件是否真把控件写全了。
 *
 * <p><b>核心一条</b>：{@link ClusterPositionPage#requestReset()} 只弹确认、不执行；
 * 执行只在 {@link ClusterPositionPage#executeReset()} 里。这就是「未确认 → 零改动」的
 * 代码形态，用源码断言钉住（与 {@code FactoryResetPageTest} 同一手法）。
 */
public class ClusterPositionPageTest {

    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/ClusterPositionPage.java";
    private static final String GLASS_DIALOG =
            "app/src/main/java/com/lykeke/launcher/ui/GlassDialog.java";
    private static final String LAYOUT = "app/src/main/res/layout/page_cluster_position.xml";

    // ---------------- 1. 结果码 → 文案 ----------------

    @Test
    public void everyResultMapsToARealString() {
        int[] results = {
                ClusterPositionReset.RESULT_DONE,
                ClusterPositionReset.RESULT_ALREADY_DEFAULT,
                ClusterPositionReset.RESULT_NO_DISPLAY,
        };
        for (int result : results) {
            int label = ClusterPositionPage.labelOf(result);
            assertTrue("结果码 " + result + " 没有对应文案", label != 0);
        }
    }

    /** 「已复位」与「本来就在默认」不许显示成同一句之外的东西；「没有副屏」必须另外说。 */
    @Test
    public void absentDisplayIsNotReportedAsReset() {
        assertTrue("没有副屏时不许说「已复位」",
                ClusterPositionPage.labelOf(ClusterPositionReset.RESULT_NO_DISPLAY)
                        != ClusterPositionPage.labelOf(ClusterPositionReset.RESULT_DONE));
    }

    @Test
    public void unknownResultFallsBackToTheAbsentSentence() {
        int fallback = ClusterPositionPage.labelOf(424242);
        assertEquals(ClusterPositionPage.labelOf(ClusterPositionReset.RESULT_NO_DISPLAY), fallback);
    }

    // ---------------- 2. 二次确认的结构 ----------------

    /**
     * 点击入口只许弹确认，不许直接执行。
     *
     * <p>判据是源码结构：{@code bindReset()} 的方法体里必须出现 {@code requestReset()}，
     * 而 {@code requestReset()} 的方法体里必须出现 {@code confirmDialog} 或 {@code defaultConfirm}
     * 且<b>不许</b>出现 {@code executeReset()}。这样「误触一下就复位」在代码上做不到。
     */
    @Test
    public void bindResetDelegatesToRequestReset() throws IOException {
        String code = withoutComments(read(PAGE));
        String bindReset = bodyOf(code, "bindReset");
        assertTrue("点按入口必须走 requestReset", bindReset.contains("requestReset("));
        String requestReset = bodyOf(code, "requestReset");
        assertFalse("确认之前不许执行", requestReset.contains("executeReset("));
        assertTrue("必须调出确认框", requestReset.contains("confirmDialog"));
        String executeReset = bodyOf(code, "executeReset");
        assertTrue("真正执行只能在 executeReset 里", executeReset.contains("resetAction"));
    }

    /**
     * 「取消」必须落在<b>误触代价最低的那一侧</b>：它是默认焦点，也是左边那一枚。
     *
     * 改前这一页走系统 {@code AlertDialog}，判据是
     * 「{@code setNegativeButton} 出现在 {@code setPositiveButton} 之前」。
     * 现在走本工程的 {@link GlassDialog}，判据改成同一条语义的另一种写法：
     * <ol>
     *   <li><b>本页</b>：{@code GlassDialog#show(title, message, negative, positive, …)}
     *       的实参里，<b>「取消」在「重置」之前</b>（negative 是第三个形参）；</li>
     *   <li><b>{@code GlassDialog} 本身</b>：它把 negative 那一枚排在左边，
     *       并把焦点落在<b>第一枚</b>按钮上（{@code showCard} 的
     *       {@code focusTarget.requestFocusFromTouch()}）。</li>
     * </ol>
     * 两条合起来就是改前那条语义：「默认焦点落在误触代价最低的那一侧」。
     * 只查其中一条不够——页面传对了但浮层不聚焦，或浮层聚焦了但页面传反了，
     * 都会让「误触一下就复位」重新发生。
     */
    @Test
    public void confirmDialogHasCancelBeforeConfirm() throws IOException {
        String code = withoutComments(read(PAGE));
        int cancel = code.indexOf("R.string.cluster_position_confirm_cancel");
        int confirm = code.indexOf("R.string.cluster_position_confirm_ok");
        assertTrue("必须有两个按钮", cancel >= 0 && confirm >= 0);
        assertTrue("「取消」必须先传给浮层——它是默认焦点，落在误触代价最低的那一侧",
                cancel < confirm);

        // 浮层那一侧：焦点必须落在**第一枚**按钮（= negative / 取消）。
        String glass = withoutComments(read(GLASS_DIALOG));
        // `show` 的方法体：按 `void show(` 定位（`showCard` / `showItems` 是别的方法）。
        int at = glass.indexOf("void show(");
        assertTrue("浮层里找不到 show()", at > 0);
        int open = glass.indexOf('{', at);
        int depth = 0;
        int end = glass.length();
        for (int i = open; i < glass.length(); i++) {
            char ch = glass.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    end = i;
                    break;
                }
            }
        }
        String show = glass.substring(open, end);
        assertTrue("浮层必须把 negative（取消）排在 positive 之前",
                show.indexOf("negative") < show.indexOf("positive"));
        // 焦点落在**第一枚**按钮：第一枚是 negative（取消）那一枚。
        assertTrue("浮层必须把焦点落在第一枚按钮上（取消那一枚）",
                show.contains("buttons.getChildAt(0)"));
        // 真正落焦的那一步在 showCard 里（两个入口共用它）。
        //
        // 这时 requestFocus 找不到「能持有焦点的窗口」，请求被丢掉（实测 dump 里 0 个获焦节点）。
        // 所以判据是「post 之后才请求」+「requestFocusFromTouch 失败时退回普通 requestFocus」。
        assertTrue("浮层必须用 requestFocusFromTouch 落焦（触摸模式下普通 requestFocus 无效）",
                glass.contains("target.requestFocusFromTouch()"));
        assertTrue("落焦必须等一次布局之后再发（post 一帧）",
                glass.contains("target.post(new Runnable()"));
        assertTrue("requestFocusFromTouch 失败时要退回普通 requestFocus（API 19 上按钮会返回 false）",
                glass.contains("if (!target.requestFocusFromTouch())")
                        && glass.contains("target.requestFocus();"));
    }

    // ---------------- 3. 布局件齐全 ----------------

    @Test
    public void layoutContainsEveryControlThePageBindsTo() throws IOException {
        String xml = read(LAYOUT);
        String[] required = {
                "btn_cluster_position_close",
                "tv_cluster_position_state",
                "btn_cluster_position_reset",
                "tv_cluster_position_status",
        };
        for (String id : required) {
            assertTrue("布局缺了 " + id, xml.contains(id));
        }
    }

    @Test
    public void layoutUsesNoInlineColors() throws IOException {
        String xml = read(LAYOUT);
        assertFalse("本页不许内联色值", xml.contains("#FF"));
        assertFalse("本页不许内联色值", xml.contains("#ff"));
    }

    /** 会重置什么 + 不会动什么：那句话必须常驻可见，不许只在确认框里出现。 */
    @Test
    public void whatWillAndWontChangeIsOnThePage() throws IOException {
        String xml = read(LAYOUT);
        assertTrue("「会重置什么」的正文必须在页面上常驻可见",
                xml.contains("cluster_position_what_body"));
        assertTrue("正文标题也必须在", xml.contains("cluster_position_what"));
    }

    // ---------------- 4. 分层 ----------------

    /** 页面不许自己碰存储、不许认识落盘键。 */
    @Test
    public void pageTouchesNoStorageOfItsOwn() throws IOException {
        String code = withoutComments(read(PAGE));
        assertFalse("页面不许碰 SharedPreferences", code.contains("SharedPreferences"));
        assertFalse("页面不许 import storage 层", code.contains("launcher.storage"));
        assertFalse("页面不许出现落盘键字面量",
                code.contains("\"cluster_") || code.contains("\"overlay_window_"));
    }

    /** 执行口只有一个：既有的 ClusterLyricOverlay#resetPosition。 */
    @Test
    public void theOnlyExecutorIsTheExistingOverlayEntry() throws IOException {
        String code = withoutComments(read(PAGE));
        assertTrue("生产路径必须调既有出口",
                code.contains("ClusterLyricOverlay.resetPosition()"));
        assertFalse("不许自己动 WindowManager", code.contains("WindowManager"));
        assertFalse("不许自己 new 面板", code.contains("new ClusterLyricPanel"));
    }

    // ---------------- 工具 ----------------

    /** 取一个方法的方法体（从声明行的 { 到配对 }）。 */
    private static String bodyOf(String code, String methodName) {
        // 必须锚定「声明」而不是「调用」：方法名在构造器里也会出现一次，
        // 只搜 "bindReset(" 会命中那一行，bodyOf 就退化成取构造器的方法体。
        int at = code.indexOf("void " + methodName + "(");
        if (at < 0) {
            at = code.indexOf("int " + methodName + "(");
        }
        assertTrue("源码里找不到方法声明 " + methodName, at >= 0);
        int open = code.indexOf('{', at);
        assertTrue("方法 " + methodName + " 没有方法体", open >= 0);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open, i + 1);
                }
            }
        }
        return code.substring(open);
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertNotNull("找不到 " + relativePath, direct);
        assertTrue("找不到 " + relativePath, direct.isFile());
        return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
