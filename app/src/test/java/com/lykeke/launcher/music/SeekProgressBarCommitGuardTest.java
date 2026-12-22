package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * {@code listener.onSeekCommit(target)}，漏掉 {@code gesture.commit()}。逻辑上一行都不缺、
 * 编译通过、单测全绿，但设备上「第一次拖动之后进度条再也不前进」——
 * 状态机永远停在 {@code DRAGGING}，{@code syncProgress()} 被
 * {@link SeekGestureState#shouldIgnoreExternalProgress()} 一直拦掉，
 * seek 失败的回弹同样被吞。
 *
 * <p><b>为什么是源码扫描而不是行为测试</b>：这条缺陷的根因是「提交这个动作没有接状态机的出口」，
 * 只能在代码形态上钉死——{@code ProgressBar} 的 setProgress / 状态机单测各自都正确，
 * 唯独两者的接线断了，行为测试补不出来。本类与 {@code PagePanelStyleTest} /
 * {@code ImmersiveLayoutTest} 的既有源码守卫同风格：读文件、找方法体、断言必需调用。
 *
 * <p><b>删掉 {@code gesture.commit()} 时本类必须变红</b>（已实测，见冒烟记录返工记录一节）。
 */
public class SeekProgressBarCommitGuardTest {

    private static final String SOURCE =
            "app/src/main/java/com/lykeke/launcher/music/SeekProgressBar.java";

    private static String code;

    @BeforeClass
    public static void loadSource() throws IOException {
        code = read(SOURCE);
    }

    /** 提交必须先回 IDLE 再回调；顺序错了回弹与后续 tick 都做不出来。 */
    @Test
    public void commitPreviewCallsGestureCommitBeforeNotifyingListener() {
        String body = methodBody(code, "private void commitPreview()");
        int commit = body.indexOf("gesture.commit()");
        assertTrue("commitPreview 必须调 gesture.commit() 把状态机推回 IDLE——"
                        + "漏掉它进度条在第一次拖动后永久冻结。当前方法体：\n" + body,
                commit >= 0);
        int notify = body.indexOf("onSeekCommit(");
        assertTrue("commitPreview 必须把目标值交给 onSeekCommit", notify >= 0);
        assertTrue("gesture.commit() 必须在 onSeekCommit() 之前调用"
                        + "（先回 IDLE 再通知，否则回调里做回弹时状态机还在 DRAGGING）：\n" + body,
                commit < notify);
    }

    /** 提交这件事只有一个出口：别处直接回调 onSeekCommit 会绕过 gesture.commit()。 */
    @Test
    public void onSeekCommitIsOnlyCalledFromCommitPreview() {
        String body = methodBody(code, "private void commitPreview()");
        assertEquals("commitPreview 里 onSeekCommit 只允许出现一次",
                1, countOccurrences(body, "onSeekCommit("));
        assertEquals("全文件也只能有一处 listener.onSeekCommit( 调用点，"
                        + "否则那条路径就绕过了 gesture.commit()，缺陷会从别处再长出来",
                1, countOccurrences(code, "listener.onSeekCommit("));
    }

    /** 三条出口都必须真的回到 IDLE：取消（触摸 / 关可拖）、提交（松手 / 方向键）。 */
    @Test
    public void everyExitFromDraggingGoesBackToIdle() {
        assertTrue("ACTION_CANCEL 分支必须调 gesture.cancel() 回 IDLE",
                methodBody(code, "public boolean onTouchEvent(MotionEvent event)")
                        .contains("gesture.cancel()"));
        assertTrue("setSeekable(false) 必须把进行中的拖动取消掉，不许留在 DRAGGING",
                methodBody(code, "public void setSeekable(boolean seekable)")
                        .contains("gesture.cancel()"));
        String keyDown = methodBody(code, "public boolean onKeyDown(int keyCode, KeyEvent event)");
        assertTrue("方向键路径必须走 commitPreview()，不能只 applyPreview 就结束",
                keyDown.contains("commitPreview()"));
        assertTrue("方向键在 commitPreview 之前必须先 begin + applyPreview",
                keyDown.indexOf("gesture.begin(") < keyDown.indexOf("commitPreview()"));
    }

    // ---------------- 工具 ----------------

    /**
     * 取某个方法的<b>方法体</b>（不含签名、含外层大括号之间的内容）。
     *
     * <p>用花括号配平而不是正则：方法体里还有匿名类 / 嵌套块，正则截不准。
     */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            fail("源码里找不到方法签名：" + signature);
        }
        int open = source.indexOf('{', start);
        if (open < 0) {
            fail(signature + " 后面没有方法体");
        }
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open + 1, i);
                }
            }
        }
        fail(signature + " 的花括号没有配平");
        return "";
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    /** 单测跑在 {@code app/} 下，但也兼容仓库根；两处都试，找不到就明确报路径。 */
    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        return direct;
    }
}
