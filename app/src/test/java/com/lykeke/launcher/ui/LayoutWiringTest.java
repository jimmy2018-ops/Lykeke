package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么要这种测试</b>：这四条的失败形态全都<b>编译期看不见</b>——
 * 注册表加了 token 但模式视图没建视图（桌面一片空白）、菜单加了行但没接监听
 * （点了没反应）、按键路由加了段但覆盖层没实现（按键被吞掉什么也不发生）、
 * 布局加了 chip 但保存不读它（看着能选、存了就丢）。JVM 上起不了 Android 框架，
 * 但<b>源码结构</b>可以断言：谁建了视图、谁调了谁、键码落在哪一段。
 *
 * <p><b>不做的事</b>：不渲染像素、不模拟生命周期、不断言颜色——那些要么上真机、
 * 要么由 {@code check_contrast.py} 这类闸门兜。
 */
public class LayoutWiringTest {

    // ---------------- #35 组合卡进磁贴注册表 ----------------

    /** 注册表登记了 combined，模式视图建了卡并挂进登记表。 */
    @Test
    public void combinedCardIsRegisteredAndBuilt() throws Exception {
        String controller = read(
                "app/src/main/java/com/lykeke/launcher/designer/IDesignerController.java");
        assertTrue("必须新增 TILE_COMBINED token", controller.contains("String TILE_COMBINED"));

        String catalog = read(
                "app/src/main/java/com/lykeke/launcher/designer/DesignerTileCatalog.java");
        assertTrue("注册表必须登记 TILE_COMBINED", catalog.contains("IDesignerController.TILE_COMBINED"));
        assertTrue("文案 key 要进注册表", catalog.contains("\"tile_combined\""));

        String mode = read("app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java");
        assertTrue("模式视图必须真的 new 出组合卡", mode.contains("new CombinedCardView(context)"));
        assertTrue("必须登记进磁贴登记表（覆盖层按 token 认磁贴）",
                mode.contains("tiles.register(IDesignerController.TILE_COMBINED, combinedCard)"));
        assertTrue("显隐必须与内容态取与（不足两段不显示）",
                mode.contains("applyTile(combinedCard, IDesignerController.TILE_COMBINED, "
                        + "combinedCard.hasContent())"));
        assertTrue("日夜档必须转发给组合卡", mode.contains("combinedCard.setDayNightMode("));
        assertTrue("时间段必须跟大字时钟同一份格式化结果",
                mode.contains("combinedCard.updateClock(clock.clockText())"));
    }

    /** 两个文案取表都要认识新 token，否则设计器里那块磁贴显示成原始 key。 */
    @Test
    public void combinedLabelIsKnownToBothPainters() throws Exception {
        String[] files = {
                "app/src/main/java/com/lykeke/launcher/desktop/DesignerOverlayPainter.java",
                "app/src/main/java/com/lykeke/launcher/desktop/DesignerStatusStrip.java"};
        for (String path : files) {
            assertTrue(path + " 缺 tile_combined 的文案映射",
                    read(path).contains("LABEL_RES_OF.put(\"tile_combined\""));
        }
    }

    // ---------------- #49 槽位重排进快捷菜单 ----------------

    /** 菜单里出现这一行，且排在「底栏应用」下面。 */
    @Test
    public void dockReorderRowSitsRightUnderDockApps() throws Exception {
        String layout = read("app/src/main/res/layout/view_quick_menu.xml");
        assertTrue("布局缺 qm_row_dock_reorder",
                layout.contains("android:id=\"@+id/qm_row_dock_reorder\""));
        int apps = layout.indexOf("android:id=\"@+id/qm_row_dock_apps\"");
        int reorder = layout.indexOf("android:id=\"@+id/qm_row_dock_reorder\"");
        assertTrue("这一行必须在「底栏应用」下方", apps > 0 && reorder > apps);

        int tagEnd = layout.indexOf("/>", reorder);
        String tag = layout.substring(layout.lastIndexOf("<TextView", reorder), tagEnd);
        assertTrue("必须可聚焦（旋钮要能停上去）", tag.contains("android:focusable=\"true\""));
        assertTrue("必须可点", tag.contains("android:clickable=\"true\""));
        assertTrue("文案走资源，不内联中文", tag.contains("@string/quick_menu_dock_reorder"));
    }

    /** 视图 → 宿主 → DockHost.openReorderDialog 三段接通。 */
    @Test
    public void dockReorderIsWiredToTheExistingTransaction() throws Exception {
        String menu = read("app/src/main/java/com/lykeke/launcher/desktop/QuickMenuView.java");
        assertTrue("视图必须持有该行", menu.contains("R.id.qm_row_dock_reorder"));
        assertTrue("回调接口必须有对应方法", menu.contains("void onDockReorderPicked()"));
        assertTrue("点击必须落到回调上", menu.contains("listener.onDockReorderPicked()"));

        String host = read("app/src/main/java/com/lykeke/launcher/desktop/QuickMenuHost.java");
        assertTrue("宿主必须实现该回调", host.contains("public void onDockReorderPicked()"));
        assertTrue("必须先收菜单再开弹层", host.contains("dismissThen(openDockReorder)"));

        String launcher = read("app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java");
        assertTrue("桌面必须把出口接到既有方法上，不新写重排逻辑",
                launcher.contains("dockHost.openReorderDialog()"));
    }

    // ---------------- #116 设计器翻页按键 ----------------

    /** 按键路由有第五段，用 PAGE_UP / PAGE_DOWN，排在优先级链最后。 */
    @Test
    public void pageKeysAreTheFifthSegmentAtTheEnd() throws Exception {
        String route = read("app/src/main/java/com/lykeke/launcher/desktop/DesignerKeyRoute.java");
        assertTrue("Target 必须有翻页出口", route.contains("boolean stepPage(int direction)"));
        assertTrue("必须用 PAGE_DOWN 当下一页", route.contains("KEYCODE_PAGE_DOWN"));
        assertTrue("必须用 PAGE_UP 当上一页", route.contains("KEYCODE_PAGE_UP"));
        assertTrue("翻页必须排在磁贴段之后（第五段）",
                route.indexOf("handleTileSegment(") < route.indexOf("handlePage(keyCode, target)"));
        assertTrue("Dock 层仍然最先拦", route.indexOf("isDockEditing()")
                < route.indexOf("handlePage(keyCode, target)"));
    }

    /** 覆盖层实现 stepPage，且复用控制器的 stepPage（不新写分页逻辑）。 */
    @Test
    public void overlayDelegatesPagingToTheController() throws Exception {
        String overlay = read(
                "app/src/main/java/com/lykeke/launcher/desktop/DesignerOverlayView.java");
        assertTrue("必须实现 stepPage", overlay.contains("public boolean stepPage(int direction)"));
        assertTrue("必须调控制器已有的 stepPage", overlay.contains("real.stepPage(direction)"));
        assertTrue("状态条要能显示页号", overlay.contains("currentPage()"));
        // 裁决 §4 第 7 条：非编辑态按翻页键仍交回系统。覆盖层的第一道门必须还是 isEditing()——
        // 这道门与「编辑态换页」不冲突：那道门说的是「非编辑态根本不该由本层接这个键」。
        assertTrue("非编辑态必须原样返回 false，把按键交回系统",
                overlay.contains("if (!isEditing() || !(controller instanceof DesignerController)) {"));
        assertTrue("换页是一次提交，状态条要如实播报落盘结论",
                overlay.contains("statusStrip.setStatus(saveOutcome())"));

        String strip = read(
                "app/src/main/java/com/lykeke/launcher/desktop/DesignerStatusStrip.java");
        assertTrue("状态条必须把页号拼进读数", strip.contains("DesignerPages.describe(page)"));
    }

    // ---------------- #130 任务编辑器「触发时机」行 ----------------

    /** 布局里有这一行，两片 chip 都可点可聚焦，样式沿用类型行。 */
    @Test
    public void triggerRowExistsWithTwoChips() throws Exception {
        String layout = read("app/src/main/res/layout/page_task_editor.xml");
        String[] ids = {"btn_task_trigger_timer", "btn_task_trigger_boot"};
        for (String id : ids) {
            assertTrue("布局缺 " + id, layout.contains("android:id=\"@+id/" + id + "\""));
            int start = layout.indexOf("android:id=\"@+id/" + id + "\"");
            String tag = layout.substring(layout.lastIndexOf("<Button", start), layout.indexOf("/>", start));
            assertTrue(id + " 必须用相邻行同一套样式", tag.contains("style=\"@style/Button.Small\""));
        }
        int typeRow = layout.indexOf("btn_task_type_launch");
        int triggerRow = layout.indexOf("btn_task_trigger_timer");
        assertTrue("触发时机行必须在延时区上方或下方（同一页内）", triggerRow > typeRow);
    }

    /** 宿主侧：两片接监听、保存时写 setTrigger、回填时读 triggerOf。 */
    @Test
    public void triggerIsPersistedAndReadBack() throws Exception {
        String view = read("app/src/main/java/com/lykeke/launcher/task/TaskEditorView.java");
        assertTrue("必须持有两片", view.contains("R.id.btn_task_trigger_timer"));
        assertTrue("必须持有两片", view.contains("R.id.btn_task_trigger_boot"));
        assertTrue("点选要落到 selectTrigger", view.contains("selectTrigger(TaskTrigger.TRIGGER_BOOT)"));
        assertFalse("不许另开存储键——只能走已有的 setTrigger",
                view.contains("KEY_TRIGGERS"));
        assertTrue("保存必须调已存在的 setTrigger", view.contains("scheduler.setTrigger("));
        assertTrue("回填必须读已存在的 triggerOf", view.contains("scheduler.triggerOf("));
        assertTrue("开机档下延时滑块仍然有效（复用 delaySeconds，不禁用）",
                !view.contains("delayBar.setEnabled(false)"));
    }

    // ---------------- 工具 ----------------

    private static String read(String path) throws Exception {
        java.io.File file = new java.io.File(repoRoot(), path);
        if (!file.isFile()) {
            file = new java.io.File(path);
        }
        assertTrue("找不到文件：" + path + "，当前目录 "
                + new java.io.File(".").getAbsolutePath(), file.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 工程根：从当前目录往上找 {@code settings.gradle}（单测的工作目录随任务而变）。 */
    private static java.io.File repoRoot() {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new java.io.File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new java.io.File(".").getAbsoluteFile();
    }
}
