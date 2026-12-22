package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;

import org.junit.Test;

/**
 * 告警带触摸开关单测（§4A.7 最后一行「收起后不拦触摸」）。
 *
 * <p><b>为什么单独验这条</b>：带收起后仍然吃触摸，是 {@code floatball/FloatBallAutoHide}
 * 那一族踩过的坑——「藏起来了但点桌面没反应」，用户读成「桌面卡住了」。
 * 判据只有一句（{@code FLAG_NOT_TOUCHABLE} 与显隐同时成立），但错了只在触摸上体现，
 * 不崩、不报错、截图也看不出来。
 */
public class AlertBandTouchTest {

    @Test
    public void shownBandIsTouchable() {
        assertTrue(AlertBandTouch.touchableWhen(true));
    }

    @Test
    public void retractedBandIsNeverTouchable() {
        assertFalse("收起后不拦触摸（§4A.7）", AlertBandTouch.touchableWhen(false));
    }

    @Test
    public void retractedBandGetsNotTouchableFlag() {
        int flagged = AlertBandTouch.applyWindowFlags(0, false);

        assertTrue("收起必须加 FLAG_NOT_TOUCHABLE",
                (flagged & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertTrue(AlertBandTouch.isNotTouchable(flagged));
    }

    @Test
    public void shownBandDropsNotTouchableFlagAndKeepsTheRest() {
        int other = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        int retracted = AlertBandTouch.applyWindowFlags(other, false);
        int shown = AlertBandTouch.applyWindowFlags(retracted, true);

        assertFalse("显示时撤掉 NOT_TOUCHABLE",
                (shown & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertEquals("别的标志位原样保留",
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                shown & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    @Test
    public void flagWritesAreIdempotent() {
        int once = AlertBandTouch.applyWindowFlags(0, false);
        int twice = AlertBandTouch.applyWindowFlags(once, false);

        assertEquals("重复收起不叠加任何位", once, twice);
    }

    @Test
    public void resettingToShownIsIdempotentToo() {
        int once = AlertBandTouch.applyWindowFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, true);
        int twice = AlertBandTouch.applyWindowFlags(once, true);

        assertEquals(once, twice);
    }

    /**
     * 带<b>永远不可获焦</b>（§4A.8「带默认不进主焦点链」）。
     *
     * <p>这条不是形式主义：只要带是 {@code focusable=true} 的子视图，系统的几何焦点搜索
     * 就可能从 Dock 任意一格按 UP 直接落上去，而 §4A.8.2 明写「非最后一站的 UP 不跳到带」。
     * 框架行为拦不住，所以能力本身必须关上。「焦点在查看上」由 AlertBandHost 的布尔表示、
     * 由 AlertBandView 自己画焦点环（见 {@code setChipSelected}）。
     */
    @Test
    public void bandIsNeverFocusableInEitherState() {
        // 源码级断言：显隐两条路都必须写 setFocusable(false)。
        // 用源码而不是实例，是因为本视图在 API 19 的 JVM 单测里造不出来（无 Robolectric）。
        String view = readSource("AlertBandView.java");
        assertTrue("构造时必须关掉焦点", view.contains("setFocusable(false)"));
        assertFalse("不许把带设成可获焦", view.contains("setFocusable(true)"));
        assertFalse("不许设 touchFocus", view.contains("setFocusableInTouchMode(true)"));

        String touch = readSource("AlertBandTouch.java");
        assertTrue("显隐落到视图属性时也必须关掉焦点", touch.contains("band.setFocusable(false)"));
        assertFalse(touch.contains("setFocusable(touchable)"));
    }

    /** 读同包源码（工作目录是 module 目录，兜一层父目录）。 */
    private static String readSource(String name) {
        java.io.File file = new java.io.File("app/src/main/java/com/lykeke/launcher/desktop/" + name);
        if (!file.isFile()) {
            file = new java.io.File("../app/src/main/java/com/lykeke/launcher/desktop/" + name);
        }
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.Charset.forName("UTF-8"));
        } catch (java.io.IOException e) {
            throw new AssertionError("读不到 " + name + "：" + e.getMessage());
        }
    }
}
