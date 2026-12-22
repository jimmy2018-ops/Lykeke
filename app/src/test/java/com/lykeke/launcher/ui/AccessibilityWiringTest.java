package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么要这种测试</b>：界面里的「方向键能走到」与「这个视图真的接进了布局」
 * 在 JVM 上是跑不出来的（没有任何 View 实例）。但<b>源码结构</b>是可以断言的：
 * 菜单键处理函数在不在、新视图有没有被 addView、字符串有没有真的加进 strings.xml。
 * 这一层挡住的是「类写好了但没人调」这种最典型的「看起来做了」。
 *
 * <p><b>不做的事</b>：不模拟 Android 生命周期、不渲染像素、不断言颜色——
 * 那些要么上真机、要么由 {@code check_contrast.py} 这类闸门兜。
 */
public class AccessibilityWiringTest {

    // ---------------- #12 圆形地图裁剪接进了地图模式 ----------------

    /** 地图模式容器把菜单键转给底图，底图自己有切形态的实现。 */
    @Test
    public void mapShapeToggleIsWired() throws Exception {
        String modeView = read("app/src/main/java/com/lykeke/launcher/desktop/MapModeView.java");
        assertTrue("容器必须接菜单键（焦点在导航卡上，底图收不到按键）",
                modeView.contains("KEYCODE_MENU"));
        assertTrue("必须有切形态的出口", modeView.contains("toggleShape()"));
        String backdrop = read("app/src/main/java/com/lykeke/launcher/desktop/MapBackdropView.java");
        assertTrue("底图必须有 setShape", backdrop.contains("public void setShape("));
        assertTrue("底图必须把裁掉的部分报成透明区",
                backdrop.contains("gatherTransparentRegion"));
        assertTrue("圆形裁剪必须真的用 addCircle", backdrop.contains("addCircle("));
    }

    // ---------------- #13 比例适配条真的定制了测量与摆放 ----------------

    /** {@link com.lykeke.launcher.desktop.FitStripView} 必须覆写 onMeasure 与 onLayout。 */
    @Test
    public void fitStripOverridesMeasureAndLayout() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/desktop/FitStripView.java");
        assertTrue(source.contains("protected void onMeasure("));
        assertTrue(source.contains("protected void onLayout("));
        assertTrue("必须用自定义的参数类，否则权重无处可放", source.contains("SegmentParams"));
    }

    // ---------------- #49 槽位重排对话框真的被打开 ----------------

    /** DockHost 暴露打开对话框的入口，且复用控制器的重排事务。 */
    @Test
    public void slotReorderDialogIsReachable() throws Exception {
        String host = read("app/src/main/java/com/lykeke/launcher/desktop/DockHost.java");
        assertTrue(host.contains("openReorderDialog()"));
        assertTrue("必须复用既有的重排事务，不能另存一份", host.contains("SlotReorderDialog"));
        String dialog = read("app/src/main/java/com/lykeke/launcher/desktop/SlotReorderDialog.java");
        assertTrue("必须接方向键", dialog.contains("KEYCODE_DPAD_LEFT"));
        assertTrue("必须接确认键", dialog.contains("KEYCODE_DPAD_CENTER"));
        assertTrue("必须接返回键", dialog.contains("KEYCODE_BACK"));
        assertTrue("必须用 FocusChain 串焦点", dialog.contains("FocusChain.link("));
        assertTrue("必须走控制器的重排事务", dialog.contains("enterReorderMode()"));
        assertTrue(dialog.contains("exitReorderMode("));
    }

    // ---------------- #54 环形歌词真的挂进了面板 ----------------

    /** 面板里既有横条也有环，两者都由同一个 render 驱动。 */
    @Test
    public void lyricRingIsAttachedToThePanel() throws Exception {
        String panel = read("app/src/main/java/com/lykeke/launcher/cluster/ClusterLyricPanel.java");
        assertTrue("环视图必须被 addView", panel.contains("addView(ringView"));
        assertTrue("必须能切形态", panel.contains("public void setShape("));
        assertTrue("同一个 render 必须同时驱动条与环",
                panel.contains("ringView.setLine("));
        String ring = read("app/src/main/java/com/lykeke/launcher/cluster/LyricRingView.java");
        assertTrue("环是自绘的", ring.contains("protected void onDraw("));
        assertTrue("静止零重绘：同一句同一进度直接返回", ring.contains("value == fraction"));
        assertFalse("环不该抢焦点", ring.contains("setFocusable(true)"));
    }

    // ---------------- #116 设计器分页真的接进了控制器 ----------------

    /** 控制器有切页 / 翻页，且落盘按页分行。 */
    @Test
    public void designerPagesAreWired() throws Exception {
        String controller = read("app/src/main/java/com/lykeke/launcher/designer/DesignerController.java");
        assertTrue(controller.contains("public synchronized int currentPage()"));
        assertTrue(controller.contains("public synchronized void setPage(int page)"));
        assertTrue(controller.contains("stepPage("));
        // 裁决改为「换页即提交当前页」——换页时先 exitEditMode(true) 再 enterEditMode()。
        // 断言随之改写（不是放松）：仍要求编辑态被显式判定，只是判定的用途反了过来。
        assertTrue("换页必须显式判定编辑态，并在换页前先提交当前页",
                controller.contains("mode.isEditing()") && controller.contains("exitEditMode(true)"));
        assertTrue("换页后必须在目标页重建回滚快照（否则返回会串页）",
                controller.contains("enterEditMode();"));
        String store = read("app/src/main/java/com/lykeke/launcher/designer/DesignerStore.java");
        assertTrue("读必须按页", store.contains("List<TileConfig> loadTiles(int mode, int page)"));
        assertTrue("写必须按页", store.contains("boolean save(int mode, int page"));
        String mode = read("app/src/main/java/com/lykeke/launcher/designer/DesignerMode.java");
        assertTrue("回滚快照必须带页号", mode.contains("public int page()"));
    }

    // ---------------- #130 开机任务真的接进了开机广播 ----------------

    /** 开机广播收尾时挂开机任务。 */
    @Test
    public void bootTasksAreScheduledOnBoot() throws Exception {
        String receiver = read("app/src/main/java/com/lykeke/launcher/task/ScheduledTaskReceiver.java");
        assertTrue(receiver.contains("scheduleBootTasks("));
        String scheduler = read("app/src/main/java/com/lykeke/launcher/task/TaskScheduler.java");
        assertTrue(scheduler.contains("KEY_TRIGGERS"));
        assertTrue(scheduler.contains("public synchronized List<ScheduledTask> bootTasks()"));
        assertTrue("重排只挂定时任务，不能把开机任务一起挂（会响两次）",
                scheduler.contains("TaskTrigger.usesTimer("));
    }

    // ---------------- #155 默认桌面判定真的进了保活编排 ----------------

    /** 保活编排按「是默认桌面」决定要不要 arm。 */
    @Test
    public void keepAliveRespectsDefaultHome() throws Exception {
        String controller = read("app/src/main/java/com/lykeke/launcher/keepalive/KeepAliveController.java");
        assertTrue(controller.contains("InputServiceHealth.shouldKeepAlive("));
        assertTrue(controller.contains("InputServiceHealth.shouldStartResident("));
    }

    // ---------------- 字符串真的加进了 strings.xml（不内联中文） ----------------

    /** 新增界面用到的字符串都有资源条目。 */
    @Test
    public void newStringsExist() throws Exception {
        String strings = read("app/src/main/res/values/strings.xml");
        String[] names = {"map_shape_circle", "map_shape_round_rect",
                "slot_reorder_title", "slot_reorder_hint", "slot_reorder_status"};
        for (String name : names) {
            assertTrue("strings.xml 缺 " + name, strings.contains("name=\"" + name + "\""));
        }
    }

    /**
     *
     * <p><b>为什么不直接断言「清单里没有某条权限」</b>：清单里本来就有的
     * 断言它们「不存在」会把存量误判成本轮违规。本轮真正该守的是
     * <b>「这一轮没有引入需要新权限的手段」</b>，所以从新代码侧断言：
     * 新写的模糊 / 快照 / 输入服务三类代码<b>不得</b>出现截屏授权、注入事件、
     * 写系统设置这几条需要新权限的 API。
     */
    @Test
    public void noNewPermissionRequiringApisInThisRoundsCode() throws Exception {
        String[] newSources = {
                "app/src/main/java/com/lykeke/launcher/ui/BlurSnapshot.java",
                "app/src/main/java/com/lykeke/launcher/ui/BlurGaussian.java",
                "app/src/main/java/com/lykeke/launcher/ui/BlurKernel.java",
                "app/src/main/java/com/lykeke/launcher/ui/BlurSource.java",
                "app/src/main/java/com/lykeke/launcher/keepalive/InputServiceHealth.java",
                "app/src/main/java/com/lykeke/launcher/floatball/ReturnBallPolicy.java",
                "app/src/main/java/com/lykeke/launcher/cluster/LyricRingView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/FitStripView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/SlotReorderDialog.java",
                "app/src/main/java/com/lykeke/launcher/desktop/CombinedCardView.java"};
        String[] forbidden = {"MediaProjection", "PixelCopy", "injectInputEvent",
                "INJECT_EVENTS", "WRITE_SETTINGS", "RECORD_AUDIO", "captureDisplay",
                "UsageStatsManager", "getRunningTasks"};
        for (String path : newSources) {
            // 只扫代码行：注释里会提到「为什么不用 MediaProjection」，那不是在用它
            String source = withoutComments(read(path));
            for (String token : forbidden) {
                assertFalse(path + " 不得出现需要新权限的 " + token, source.contains(token));
            }
        }
    }

    /** 去掉注释行与行尾注释（判断「有没有用某个 API」时注释不算）。 */
    private static String withoutComments(String source) {
        StringBuilder sb = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                continue;
            }
            int comment = line.indexOf("//");
            sb.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return sb.toString();
    }

    /** 本轮不新增图片素材（全自绘）。 */
    @Test
    public void noNewImageAssets() throws Exception {
        java.io.File drawable = new java.io.File(repoRoot(), "app/src/main/res/drawable");
        java.io.File[] files = drawable.listFiles();
        assertTrue("drawable 目录必须存在", files != null);
        for (java.io.File file : files) {
            String name = file.getName().toLowerCase();
            assertFalse("本轮不许加图片素材：" + name,
                    name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".webp"));
        }
    }

    private static String read(String path) throws Exception {
        java.io.File file = new java.io.File(repoRoot(), path);
        if (!file.isFile()) {
            file = new java.io.File(path);
        }
        assertTrue("找不到文件：" + path + "，当前目录 " + new java.io.File(".").getAbsolutePath(),
                file.isFile());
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
