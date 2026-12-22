package com.lykeke.launcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * <p><b>修的是什么</b>：用户实报「工具箱页面没有返回按钮，无障碍服务挂了就卡在这里出不来」。
 * 本页原先只有实体 BACK 一条退路，屏幕上没有任何返回入口；桌面早就有右上角那颗自绘返回钮，
 * 工具箱却没有。
 *
 * <p><b>为什么用源码断言而不是截图</b>：这类缺陷的本质是「少了入口」，
 * 而不是「入口画错了」——它完全可以靠一行结构断言钉死，而且比截图回归更早发现问题
 * （截图要跑模拟器，这类漏项在 JVM 阶段就该红）。
 *
 * <p>守四件事：
 * <ol>
 *   <li>布局里必须声明那颗返回钮，且 id 是 {@code btn_toolbox_back}；</li>
 *   <li>宿主必须给它挂上动作（否则「看得见点不动」比不显示更糟）；</li>
 *   <li>尺寸必须由 {@code BackButton.sizePx()} 下发（与桌面那颗同档 = 48dp 触控下限）；</li>
 *   <li>点击与长按都要能退出（工具箱下面没有第二层，两层目标相同）。</li>
 * </ol>
 */
public class ToolboxBackButtonTest {

    private static final String LAYOUT = "app/src/main/res/layout/activity_main.xml";
    private static final String HOST = "app/src/main/java/com/lykeke/launcher/MainActivity.java";

    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static String read(String path) throws IOException {
        // 测试工作目录可能是模块目录也可能被改过：沿父链找 settings.gradle 所在的仓库根
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return new String(Files.readAllBytes(new File(dir, path).toPath()),
                StandardCharsets.UTF_8);
    }

    /** 布局里必须有这颗返回钮，而且用的是桌面那颗自绘控件（观感与桌面一致）。 */
    @Test
    public void layoutDeclaresTheBackButton() throws IOException {
        String xml = read(LAYOUT);
        assertTrue("工具箱布局必须有返回钮",
                xml.contains("android:id=\"@+id/btn_toolbox_back\""));
        assertTrue("必须复用 desktop/BackButton（与桌面同一颗，不自画第二个）",
                xml.contains("<com.lykeke.launcher.desktop.BackButton"));
    }

    /** 宿主必须找到它并挂上动作出口。 */
    @Test
    public void hostWiresTheBackButton() throws IOException {
        String code = stripComments(read(HOST));
        assertTrue("宿主必须找 btn_toolbox_back", code.contains("R.id.btn_toolbox_back"));
        assertTrue("必须挂动作出口（否则点了没反应）", code.contains("setOnNavAction"));
        assertTrue("必须实现 onBack", code.contains("public void onBack()"));
        assertTrue("必须实现 onHome（长按回桌面）", code.contains("public void onHome()"));
    }

    /** 尺寸由控件自己的几何常量下发（与桌面 NavTouchHost 同一口径）。 */
    @Test
    public void hostAppliesTheSharedButtonSize() throws IOException {
        String code = stripComments(read(HOST));
        assertTrue("必须用 BackButton.sizePx() 下发宽高（唯一真相源）",
                code.contains("BackButton.sizePx("));
    }

    /**
     * 退出走 {@code finish()}：工具箱是被桌面拉起的独立 Activity，
     * 结束自己 = 栈顶回桌面，且不会另建一份桌面实例。
     */
    @Test
    public void backAndHomeBothFinishThePage() throws IOException {
        String code = stripComments(read(HOST));
        int finishes = code.split("finish\\(\\)", -1).length - 1;
        assertTrue("单击与长按都要能退出（至少两处 finish）", finishes >= 2);
        assertFalse("不许在这里另起桌面（会重建一份实例）",
                code.contains("QuickActions.goHome("));
    }

    /** 返回钮必须排在标题行里（右上角），不能孤零零挂在别处。 */
    @Test
    public void backButtonSitsInTheTitleRow() throws IOException {
        String xml = read(LAYOUT);
        int titleRow = xml.indexOf("tv_toolbox_page_title");
        int backButton = xml.indexOf("btn_toolbox_back");
        assertTrue("标题必须存在", titleRow >= 0);
        assertTrue("返回钮必须存在", backButton >= 0);
        assertTrue("返回钮必须排在标题之后（同一行内）", backButton > titleRow);
        // 标题行到返回钮之间不许出现另一个同级容器收口，否则它就不在标题行里
        String between = xml.substring(titleRow, backButton);
        assertFalse("返回钮必须仍在标题行里（中间不该有同级容器收口）",
                between.contains("</LinearLayout>"));
    }
}
