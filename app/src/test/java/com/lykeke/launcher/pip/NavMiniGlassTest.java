package com.lykeke.launcher.pip;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 */
public class NavMiniGlassTest {

    @Test
    public void navMiniCardUsesMainLiquidGlassAndFocusRing() throws IOException {
        String javaSrc = read("app/src/main/java/com/lykeke/launcher/pip/NavMiniCardView.java");
        assertTrue("NavMiniCardView 必须走 GlassArea.DOCK 浮窗液态玻璃",
                javaSrc.contains("GlassArea.DOCK"));
        assertTrue("NavMiniCardView 必须绑定 FocusBreathMotion 焦点环",
                javaSrc.contains("FocusBreathMotion.bind"));
        assertTrue("NavMiniCardView 必须根据日夜模式更新焦点色",
                javaSrc.contains("SoftGlassCardLook.focusColor"));
        assertTrue("NavMiniCardView 必须走 SoftGlassScheme 双档文本色",
                javaSrc.contains("SoftGlassScheme.ROLE_TEXT_PRIMARY"));
        String xmlSrc = read("app/src/main/res/layout/view_nav_mini_card.xml");
        assertFalse("view_nav_mini_card 禁止继续使用实黑底 bg_float_menu",
                xmlSrc.contains("bg_float_menu"));
        assertFalse("view_nav_mini_card 禁止使用旧绿色 accent 字色",
                xmlSrc.contains("@color/accent"));
        assertFalse("view_nav_mini_card 禁止使用旧深色圆底 bg_float_ball_selector",
                xmlSrc.contains("bg_float_ball_selector"));
        assertTrue("nav_mini_card_body 必须复制父视图焦点态",
                xmlSrc.contains("android:duplicateParentState=\"true\""));
    }

    @Test
    public void flyScreenNavPresentationUsesMainGlassAndDualScheme() throws IOException {
        String src = read("app/src/main/java/com/lykeke/launcher/pip/FlyScreenService.java");
        assertTrue("FlyScreenService 必须使用 SoftGlassScheme.ROLE_PAGE_BG",
                src.contains("SoftGlassScheme.ROLE_PAGE_BG"));
        assertTrue("FlyScreenService 必须使用 GlassArea.MAIN 液态玻璃板",
                src.contains("GlassArea.MAIN"));
        assertTrue("FlyScreenService 必须用 CardGlassBackdrop.plate",
                src.contains("CardGlassBackdrop.plate"));
        assertTrue("NavPresentation 路名须单行省略且待机显示占位距离",
                src.contains("TruncateAt.END") && src.contains("fly_screen_idle_dist"));
    }

    private static String read(String relPath) throws IOException {
        File direct = new File(relPath);
        File file = direct.isFile() ? direct : new File("../" + relPath);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }
}
