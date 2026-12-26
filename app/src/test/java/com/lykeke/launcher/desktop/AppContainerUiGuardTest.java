package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 「应用容器卡片」（方向 B）UI 规范、玻璃材质、组件复用与三层边界静态守卫（纯 JVM）。
 */
public class AppContainerUiGuardTest {

    @Test
    public void collapsedBarUsesMainLiquidGlassAndFourStates() throws IOException {
        String bar = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerBarView.java");
        assertTrue("底部横条必须实现 AdaptiveGlassCard", bar.contains("implements AdaptiveGlassCard"));
        assertTrue("底部横条必须走 GlassArea.MAIN 液态玻璃", bar.contains("GlassArea.MAIN"));
        assertTrue("底部横条必须调用 CardGlassBackdrop.buildLiquidPanelDrawable",
                bar.contains("buildLiquidPanelDrawable"));
        assertTrue("必须涵盖加载态", bar.contains("STATE_LOADING"));
        assertTrue("必须涵盖空态", bar.contains("STATE_EMPTY"));
        assertTrue("必须涵盖错误态", bar.contains("STATE_ERROR"));
        assertTrue("必须涵盖正常态", bar.contains("STATE_CONTENT"));
        assertFalse("严禁出现硬编码色值字面量", bar.contains("Color.parseColor"));
    }

    @Test
    public void floatCardUsesMaxMainGlassAndSparsePagedGrid() throws IOException {
        String card = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerFloatCardView.java");
        String stage = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerFloatStage.java");
        assertTrue("展开浮卡必须使用 GlassArea.MAIN 与 MAX_FILL_ALPHA 上限",
                card.contains("GlassArea.MAIN") && card.contains("GlassArea.MAX_FILL_ALPHA"));
        assertTrue("展开浮卡必须调用 CardGlassBackdrop.buildLiquidPanelDrawable",
                card.contains("buildLiquidPanelDrawable"));
        assertTrue("展开浮卡必须接入 OverlayRevealMotion 开合动效",
                card.contains("OverlayRevealMotion.reveal")
                        && card.contains("OverlayRevealMotion.conceal"));
        assertTrue("展开浮卡必须复用 AppActionMenu", card.contains("AppActionMenu"));
        assertTrue("展开浮卡必须拦截 KEYCODE_BACK 与 KEYCODE_MENU",
                card.contains("KEYCODE_BACK") && card.contains("KEYCODE_MENU"));
        assertTrue("分页网格必须基于 PAGE_CAPACITY（4×2）构建",
                stage.contains("PAGE_CAPACITY") && stage.contains("PAGE_COLUMNS"));
    }

    @Test
    public void slotCellReusesAppIconPlateAndHasSeparateSelectionAndFocus() throws IOException {
        String cell = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerSlotCell.java");
        String chrome = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerChrome.java");
        assertTrue("单元必须复用 AppIconPlate", cell.contains("AppIconPlate"));
        assertTrue("本应用包名不能衬白边", cell.contains("com.lykeke.launcher"));
        assertTrue("未安装条目必须压暗至 0.42f", cell.contains("0.42f"));
        assertTrue("必须绑定焦点呼吸环", cell.contains("FocusBreathMotion.bind"));
        assertTrue("选中态必须绘图标外圈强调描边", cell.contains("selectedIconRing"));
        assertTrue("墨色挑选必须走 BackdropLuminance 并在 NaN 时按黑底兜底浅字",
                chrome.contains("BackdropLuminance.medianStackedSurfaceOf")
                        && chrome.contains("Double.isNaN(surface)"));
    }

    @Test
    public void desktopWiringAndBackRoutingAreConnectedWithoutDomainEdits() throws IOException {
        String xml = read("app/src/main/res/layout/view_mode_wallpaper.xml");
        assertTrue("壁纸布局必须挂载 view_app_container_bar",
                xml.contains("view_app_container_bar"));
        int stripPos = xml.indexOf("view_vehicle_control_strip");
        int barPos = xml.indexOf("view_app_container_bar");
        int smallPos = xml.indexOf("ll_wallpaper_small");
        assertTrue("应用容器条必须在车控条之后、小磁贴行之前",
                stripPos > 0 && barPos > stripPos && smallPos > barPos);

        String route = read("app/src/main/java/com/lykeke/launcher/desktop/LauncherInputRoute.java");
        assertTrue("展开浮卡时必须阻断左右键切模式", route.contains("isAppContainerExpanded()"));

        String backRouter = read("app/src/main/java/com/lykeke/launcher/desktop/LauncherBackRouter.java");
        assertTrue("BACK 路由必须登记 appContainerOpen", backRouter.contains("appContainerOpen"));

        String activity = read("app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java");
        String containerHost = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerHost.java");
        assertTrue("输入路由与宿主必须连接展开态返回钮同步与主页收起",
                // 展开态监听由 AppContainerHost 注册（唯一真实注册点，消除重复注册）
                containerHost.contains("setExpandedChangeListener")
                        && activity.contains("appContainer().collapse()")
                        && activity.contains("inputRoute::collapseAppContainer"));
    }

    /**
     *
     * <p>根因是格子换行 / 权重平分挤压，图标与名称被横条裁边吃掉。锁死写法：
     * 中段是横向滚动容器（{@code HorizontalScrollView}）+ 格子按最小格宽横排。
     */
    @Test
    public void collapsedBarKeepsSingleRowAndSpecFontFloor() throws IOException {
        String bar = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerBarView.java");
        assertTrue("中段必须是横向滚动容器（单行不换行）",
                bar.contains("HorizontalScrollView"));
        assertTrue("格宽必须走 collapsedSlotWidth（装不下就滚动）",
                bar.contains("collapsedSlotWidth"));
        assertTrue("横条必须引用最小格宽 dimens",
                bar.contains("app_container_bar_slot_min_width"));
        assertTrue("副标题字阶不得低于 text_card_body",
                bar.contains("text_card_body"));
        assertFalse("不得把副标题压到小字阶（旧 text_card_caption / text_min_readable）",
                bar.contains("dimen.text_card_caption") || bar.contains("dimen.text_min_readable"));
        assertFalse("不得用 layout_weight 平分格子（会挤压图文并换行）",
                bar.contains("new LayoutParams(0, slotHeightPx, 1f)"));
        assertTrue("状态视图（空 / 错误态）必须能跟着刷新墨色",
                bar.contains("stateInkTargets"));
    }

    /**
     */
    @Test
    public void boundaryDpadAndStatusFocusStayInsideFloatCard() throws IOException {
        String card = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerFloatCardView.java");
        String stage = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerFloatStage.java");
        String math = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerPagerMath.java");
        assertTrue("空 / 错误态方向键必须走 nextInStatus（两站折返）",
                card.contains("nextInStatus"));
        assertTrue("下一格聚焦失败时要能回到可用焦点（不把焦点丢在外面）",
                card.contains("focusCellAt(0)"));
        assertTrue("翻页钮另一侧不可用时必须回到网格或收起钮",
                card.contains("other.isFocusable() && other.isEnabled()"));
        assertTrue("focusCellAt 必须返回是否真落到焦点上",
                stage.contains("boolean focusCellAt"));
        assertTrue("浮卡首帧宽度必须用屏宽兜底",
                card.contains("floatPanelWidthFor")
                        && math.contains("floatPanelWidthFor"));
    }

    /**
     */
    @Test
    public void expandMasksGridBandOnceAndSurvivesRepeatedToggles() throws IOException {
        String wallpaper = read("app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java");
        String wiring = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerWiring.java");
        assertTrue("双排档网格带必须登记为展开期重叠底层",
                wallpaper.contains("addOverlapView(gridBand)"));
        assertTrue("遮罩只能记一次原可见性（重复 expand/collapse 不能把 INVISIBLE 存回去）",
                wiring.contains("maskedVisibilities"));
        assertTrue("清遮罩要按记录的原始可见性还原",
                wiring.contains("v.setVisibility(original)"));
    }

    /**
     * 展开遮罩期间，壁纸层的小卡行同步必须被闸住，不得写回 VISIBLE；
     * 收起后必须立即补一次重算。静态守卫两条写法都存在。
     */
    @Test
    public void syncSmallRowRespectsExpandedMaskState() throws IOException {
        String wallpaper = read("app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java");
        String wiring = read("app/src/main/java/com/lykeke/launcher/desktop/AppContainerWiring.java");
        assertTrue("小卡行同步必须在遮罩期让位（闸住写入）",
                wallpaper.contains("!appContainer.isMaskingOverlaps()"));
        assertTrue("收起遮罩后必须立即补一次小卡行重算",
                wiring.contains("host.syncSmallRow()"));
    }

    @Test
    public void backRouterPutsAppContainerAboveDrawerAndPages() throws IOException {
        String router = read("app/src/main/java/com/lykeke/launcher/desktop/LauncherBackRouter.java");
        // 层数组是从内到外（先命中先收）：应用容器必须比抽屉 / 全屏页 / 菜单都靠内（先收）
        int drawerPos = router.indexOf("new Layer(source.drawerOpen");
        int appPos = router.indexOf("new Layer(source.appContainerOpen");
        int pagePos = router.indexOf("new Layer(source.pageOpen");
        assertTrue("BACK 路由必须登记 appContainer 层",
                appPos > 0 && drawerPos > 0 && pagePos > 0);
        assertTrue("应用容器必须先于抽屉 / 全屏页被命中", appPos < drawerPos && appPos < pagePos);
    }

    private static String read(String relPath) throws IOException {
        File direct = new File(relPath);
        File file = direct.isFile() ? direct : new File("../" + relPath);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
