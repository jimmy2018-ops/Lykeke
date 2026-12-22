package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>要钉住什么</b>：{@code NavMiniCardView.init()} 曾经 {@code setClickable(true)}，
 * 而全工程没有任何一处给它 {@code setOnClickListener}——手指点卡片正中什么都不发生，
 * 用户以为小窗卡死；同一件事还顺带废掉了拖动：clickable 的子视图在
 * {@code dispatchTouchEvent} 里吃掉 ACTION_DOWN，挂在根视图上的
 * {@code FloatWindowController.bindDrag} 就再也收不到手指。</p>
 *
 * <p><b>选了「不可点」而不是「补动作」</b>：{@code NavMiniCardView.Listener} 只提供
 * {@code onMoveRequested} / {@code onCloseRequested} 两个回调，<b>没有「打开导航」这一档</b>。
 * 硬造一个整卡动作只能做成「点了就关窗」，比没反应更糟。取舍结论必须被这条测试锁住：
 * 谁哪天又想把 {@code setClickable(true)} 加回来，必须同时给整卡一个真动作。</p>
 *
 * <p>判据是源码与布局文本，不需要 Android 运行时（本工程单测跑在 android.jar 桩上，
 * 起不了真实 inflate）——与 {@link NavMiniCloseTouchTest} 同一口径。</p>
 */
public class NavMiniCardClickTest {

    private static final String LAYOUT = "app/src/main/res/layout/view_nav_mini_card.xml";
    private static final String VIEW = "app/src/main/java/com/lykeke/launcher/pip/NavMiniCardView.java";

    @Test
    public void cardIsNotClickable() throws Exception {
        String view = withoutComments(read(VIEW));
        assertFalse("整卡不许再 setClickable(true)：Listener 没有「打开导航」回调，"
                        + "整卡可点就等于点了没反应，还会吃掉拖动要用的 ACTION_DOWN",
                view.contains("setClickable(true)"));
        assertTrue("应当显式关掉整卡点击（而不是靠默认值，免得下次又被 setFocusable 顺手带回来）",
                view.contains("setClickable(false)"));
    }

    @Test
    public void layoutRowContainerIsNotClickableEither() throws Exception {
        String layout = withoutComments(read(LAYOUT));
        assertTrue("布局里的行容器也吃 DOWN 事件，android:clickable 必须是 false",
                layout.contains("android:clickable=\"false\""));
        // 触摸出口，不能跟着整卡一起关掉，否则触摸屏上就没有关窗的路了。
        assertEquals("去掉注释后只允许 nav_mini_close_hit 这一处 android:clickable=\"true\"",
                1, countOf(layout, "android:clickable=\"true\""));
        assertTrue("那唯一一处必须是关闭触摸框，不是行容器",
                layout.indexOf("nav_mini_close_hit") < layout.indexOf("android:clickable=\"true\""));
    }

    @Test
    public void noOtherClickListenerWasBoltedOntoTheCard() throws Exception {
        String view = withoutComments(read(VIEW));
        // 允许的唯一点击监听是 48dp 关闭触摸框那一个（close.setOnClickListener）
        int instances = countOf(view, "setOnClickListener");
        assertTrue("整卡点击监听不该出现；只允许 nav_mini_close_hit 那个（实得 " + instances + " 处）",
                instances <= 1);
        assertTrue("关闭按钮的点击仍在", view.contains("close.setOnClickListener"));
    }

    @Test
    public void keyboardPathIsUntouched() throws Exception {
        String view = withoutComments(read(VIEW));
        assertTrue("整窗仍可获焦", view.contains("setFocusable(true)"));
        assertTrue("触摸模式下方向键也能重新落到小窗上", view.contains("setFocusableInTouchMode(true)"));
        assertTrue("方向键平移必须还在", view.contains("onKeyDown"));
        assertTrue("确认键关闭必须还在", view.contains("KEYCODE_DPAD_CENTER"));
        assertTrue("确认键关闭必须还在", view.contains("KEYCODE_ENTER"));
    }

    // ---------------- 读文件 ----------------

    /** 去掉注释再判：注释里写着 setClickable(true) 是在解释历史，不是代码。 */
    private static String withoutComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static int countOf(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()), Charset.forName("UTF-8"));
    }

    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        return new File("..", relativePath);
    }
}
