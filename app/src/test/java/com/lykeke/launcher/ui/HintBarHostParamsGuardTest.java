package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>钉住的是哪条事实</b>：{@code ViewGroup#addView(View)} 在不给 LayoutParams 时，
 * 会让宿主用 {@code generateDefaultLayoutParams()}；{@code FrameLayout} 的默认值是
 * {@code MATCH_PARENT × MATCH_PARENT}。于是「一行高」的提示条被量成整块可用区
 * 时钟 / 日期 / 胎压标题 / 天气提示四处字形峰值从 255 掉到 203（×0.8）。
 *
 * <p><b>为什么只能读源码</b>：工程没有 Robolectric，无法在 JVM 里真跑一次
 * {@code FrameLayout.measure}。但这条缺陷的成因完全在「调没调那个带参数的 addView」
 * 上，读源码就足以钉死；真正量像素的那一步由
 * {@code 仓库校验闸门} 在三档模拟器上做（见本轮验证记录）。
 *
 * <p>违例形态有两种，都要拦：
 * <ol>
 *   <li>{@code host.addView(bar)} —— 只传一个参数；</li>
 *   <li>手工 {@code new HintBar(...)} 之后直接 {@code host.addView(...)}，
 *       绕开 {@link HintBar#attach}（attach 是唯一会注入布局参数的入口）。</li>
 * </ol>
 */
public class HintBarHostParamsGuardTest {

    private static final String HINT_BAR = "app/src/main/java/com/lykeke/launcher/ui/HintBar.java";
    private static final String HINT_XML = "app/src/main/res/layout/view_hint_bar.xml";

    /**
     * {@code attach} 必须走带布局参数的那个重载。
     *
     * <p>断言 {@code host.addView(bar, ...)} 在场，且<b>不存在</b>无参数的
     * {@code host.addView(bar)}——后者会让 FrameLayout 把提示条拉成整屏。
     */
    @Test
    public void attachAlwaysPassesLayoutParams() throws IOException {
        String source = read(HINT_BAR);
        assertTrue("提示条进树必须自带布局参数（host.addView(bar, barHostParams(host))）",
                source.contains("host.addView(bar, barHostParams(host))"));
        assertFalse("不许再出现无参数的 host.addView(bar)——那会让提示条被量成整屏",
                source.contains("host.addView(bar)"));
    }

    /**
     * 布局参数的高度必须是「自身内容高」，不是撑满。
     *
     * <p>宽度撑满是对的（提示条是一条横带）；高度一旦变成 {@code MATCH_PARENT}，
     * 就回到本轮修掉的那个坏态。
     */
    @Test
    public void hostParamsAreFullWidthButOwnHeight() throws IOException {
        String source = read(HINT_BAR);
        int method = source.indexOf("private static ViewGroup.LayoutParams barHostParams");
        assertTrue("找不到 barHostParams：布局参数的唯一来源没了", method > 0);
        int end = source.indexOf("\n    }", method);
        String body = source.substring(method, end > 0 ? end : source.length());
        assertTrue("宽度应为 MATCH_PARENT（一条横带撑满宿主宽）",
                body.contains("ViewGroup.LayoutParams.MATCH_PARENT"));
        assertTrue("高度应为 WRAP_CONTENT（自身内容高），不许撑满",
                body.contains("ViewGroup.LayoutParams.WRAP_CONTENT"));
        assertFalse("高度不许用 MATCH_PARENT —— 那是早期迭代修掉的坏态",
                body.contains("height = ViewGroup.LayoutParams.MATCH_PARENT"));
    }

    /**
     * 布局参数要与宿主同族：{@code FrameLayout} 系宿主吃 {@code FrameLayout.LayoutParams}。
     *
     * <p>三个宿主（桌面根 {@code fl_launcher_root} / 抽屉 {@code fl_drawer_hint_host} /
     * 工具箱 {@code fl_toolbox_hint_host}）都是 {@code FrameLayout}。
     * 给基类 {@code ViewGroup.LayoutParams} 会丢掉 {@code gravity} 与
     * {@code bottomMargin}——而 {@code FirstRunHintHost#placeAboveDock} 正是靠这两个
     * 把它垫到 Dock 上沿之上，丢了就贴到屏幕顶。
     */
    @Test
    public void hostParamsMatchFrameLayoutHosts() throws IOException {
        String source = read(HINT_BAR);
        assertTrue("FrameLayout 宿主必须拿到 FrameLayout.LayoutParams（否则 gravity / bottomMargin 丢失）",
                source.contains("new FrameLayout.LayoutParams(width, height)"));
        assertTrue("要按宿主实际类型判断，不能一律给基类",
                source.contains("host instanceof FrameLayout"));
        assertTrue("需要 import android.widget.FrameLayout",
                source.contains("import android.widget.FrameLayout;"));
    }

    /**
     * XML 根的声明也是「自身内容高」——两条构造路径不能给出两种高度语义。
     *
     * <p>这条同时钉住「不许回到撑满」：XML 里若写成 {@code match_parent}，
     * 即便 {@code attach} 传了 WRAP_CONTENT，阅读代码的人也会以为这条本该撑满。
     */
    @Test
    public void xmlRootIsWrapContentHeight() throws IOException {
        String xml = read(HINT_XML);
        int rootStart = xml.indexOf("<com.lykeke.launcher.ui.HintBar");
        assertTrue("找不到提示条布局根", rootStart > 0);
        int rootEnd = xml.indexOf('>', rootStart);
        String rootTag = xml.substring(rootStart, rootEnd > 0 ? rootEnd : xml.length());
        assertTrue("XML 根宽度应为 match_parent", rootTag.contains("android:layout_width=\"match_parent\""));
        assertTrue("XML 根高度应为 wrap_content", rootTag.contains("android:layout_height=\"wrap_content\""));
    }

    /**
     * 三个宿主都只能经 {@link HintBar#attach} 装配。
     *
     * <p>手工 {@code new HintBar(...)} 会绕开布局参数注入。本类的构造器一个是 XML 路径、
     * 一个是 {@code private}——所以「其它文件里 new HintBar」本身就是违约。
     */
    @Test
    public void hostsAssemblyGoesThroughAttach() throws IOException {
        String[] hosts = {
                "app/src/main/java/com/lykeke/launcher/desktop/FirstRunHintHost.java",
                "app/src/main/java/com/lykeke/launcher/desktop/AppDrawerView.java",
                "app/src/main/java/com/lykeke/launcher/MainActivity.java",
        };
        for (String host : hosts) {
            String source = read(host);
            if (!source.contains("HintBar")) {
                continue;
            }
            assertFalse(host + " 不许自己 new HintBar——装配只走 HintBar.attach",
                    source.contains("new HintBar("));
        }
    }

    // ---------------- 读文件 ----------------

    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("工作目录不对，找不到 " + relative, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 仓库根：从 {@code user.dir} 往上找 {@code settings.gradle}（与既有守卫测试同一口径）。 */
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
