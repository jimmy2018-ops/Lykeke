package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么用扫源码而不是起 Android 框架</b>：这类问题编译期完全看不出来——
 * 新加的菜单行忘了接到监听上，编译照样过，真机上就是「点了没反应」；
 * 覆盖层没把 Dock 层挂上，编译也过，真机上就是「进了编辑态但屏幕上什么都没有」。
 * 与 {@code ImmersiveLayoutTest} 同一手法：读源文件锁死几条客观事实，老车机跑 JVM 就能验。
 *
 * <p><b>焦点链这一条怎么验</b>：Dock 编辑层的槽位是 {@code DockQuickSlotRow} 里动态
 * 创建的子视图，每个都 {@code setFocusable(true)}（见 {@code DockQuickSlotRowTest}
 * 与三个槽位视图自身的构造），因此方向键有落点、不需要额外接 {@code FocusChain.link}。
 * 本测试钉住的是「新增入口行本身可聚焦」——它在 {@code view_quick_menu.xml} 里，
 * 与同排其它行同一套属性，漏掉 {@code focusable} 就会在旋钮遍历中被跳过。
 */
public class DockDesignerWiringTest {

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String LAYOUT = "app/src/main/res/layout/view_quick_menu.xml";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String MENU_VIEW = MAIN_JAVA
            + "/com/lykeke/launcher/desktop/QuickMenuView.java";
    private static final String MENU_HOST = MAIN_JAVA
            + "/com/lykeke/launcher/desktop/QuickMenuHost.java";
    private static final String OVERLAY = MAIN_JAVA
            + "/com/lykeke/launcher/desktop/DesignerOverlayView.java";
    private static final String HOST = MAIN_JAVA
            + "/com/lykeke/launcher/desktop/DesignerHost.java";
    private static final String SLOT_ROW = MAIN_JAVA
            + "/com/lykeke/launcher/desktop/DockQuickSlotRow.java";

    private static String layout;
    private static String strings;
    private static String menuView;
    private static String menuHost;
    private static String overlay;
    private static String host;
    private static String slotRow;

    @BeforeClass
    public static void loadSources() throws IOException {
        layout = read(LAYOUT);
        strings = read(STRINGS);
        menuView = read(MENU_VIEW);
        menuHost = read(MENU_HOST);
        overlay = read(OVERLAY);
        host = read(HOST);
        slotRow = read(SLOT_ROW);
    }

    private static String read(String relativePath) throws IOException {
        // Gradle 单测的 user.dir 是模块目录（.../lynkco-android/app），两种起点都试
        java.io.File direct = new java.io.File(relativePath);
        java.io.File file = direct.isFile() ? direct : new java.io.File("..", relativePath);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    // ---------------- 1. 菜单入口 ----------------

    @Test
    public void dockDesignRowExistsAndIsReachableByRemote() {
        assertTrue("布局里必须有 qm_row_dock_design",
                layout.contains("android:id=\"@+id/qm_row_dock_design\""));
        int rowStart = layout.indexOf("android:id=\"@+id/qm_row_dock_design\"");
        int rowEnd = layout.indexOf("/>", rowStart);
        String row = layout.substring(rowStart, rowEnd);
        assertTrue("新增行必须可聚焦，否则旋钮 / 方向键跳不过去",
                row.contains("android:focusable=\"true\""));
        assertTrue("新增行必须可点", row.contains("android:clickable=\"true\""));
        assertTrue("文案走字符串资源，不内联中文", row.contains("@string/quick_menu_dock_design"));
    }

    @Test
    public void menuRowIsBoundToItsOwnCallback() {
        assertTrue("视图必须持有该行", menuView.contains("R.id.qm_row_dock_design"));
        assertTrue("回调接口必须有对应方法", menuView.contains("void onDockDesignPicked()"));
        assertTrue("点击必须落到回调上", menuView.contains("listener.onDockDesignPicked()"));
        assertTrue("宿主必须实现该回调", menuHost.contains("public void onDockDesignPicked()"));
        assertTrue("宿主必须转发到 Dock 设计器入口",
                menuHost.contains("dismissThen(beginDockDesign)"));
    }

    // ---------------- 2. 覆盖层与宿主接线 ----------------

    @Test
    public void overlayDrawsAndRoutesTheDockLayer() {
        assertTrue("覆盖层必须持有 Dock 层", overlay.contains("private DockDesignerLayer dockLayer"));
        assertTrue("必须能把层挂上", overlay.contains("void attachDockLayer("));
        assertTrue("绘制必须分流到 Dock 层", overlay.contains("dockLayer.draw(canvas, this)"));
        assertTrue("按键必须分流到 Dock 层", overlay.contains("dockLayer.handleKey(keyCode, this)"));
        assertTrue("Dock 层开着时不能同时画磁贴框",
                overlay.contains("painter.drawHint(canvas, getWidth(), getHeight(), "
                        + "DockDesignerLayer.hintSuffix())"));
    }

    @Test
    public void hostBuildsTheDockLayerAndReportsItsState() {
        assertTrue("宿主必须能进 Dock 编辑态", host.contains("public boolean beginDockEdit()"));
        assertTrue("宿主必须能结束它", host.contains("public void endDockEdit(boolean save)"));
        assertTrue("编辑态判定必须把 Dock 算进去",
                host.contains("overlay.isEditing() || overlay.isDockEditing()"));
        assertTrue("Dock 层必须拿到槽位视图容器", host.contains("new DockDesignerLayer("));
    }

    @Test
    public void slotViewsCarryTheDesignerGeometryTag() {
        assertTrue("槽位行必须给子视图打标记", slotRow.contains("void markSlotTags()"));
        assertTrue("标记必须走统一的 token 映射",
                slotRow.contains("DockDesigner.slotToken("));
        assertTrue("刷新后必须重新打标（顺序变了标记也要跟着变）",
                slotRow.contains("markSlotTags();"));
    }

    // ---------------- 3. 文案 ----------------

    @Test
    public void newStringsExistAndAreChinese() {
        assertTrue(strings.contains("name=\"quick_menu_dock_design\""));
        assertTrue(strings.contains("name=\"designer_dock_title\""));
        assertTrue("标题必须点明编辑对象，两层共用一套键位时这是唯一的区分",
                strings.contains("正在编辑底栏"));
        assertTrue("不可用提示不能像报错",
                strings.contains("name=\"designer_dock_unavailable\""));
        assertFalse("不得内联英文 Dock 字样（界面语言统一中文）",
                strings.contains(">编辑 Dock<"));
    }
}
