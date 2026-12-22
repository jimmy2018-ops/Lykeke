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
 * <p><b>守的是什么</b>：用户实拍量到两处「看着是玻璃、其实是一块色板」——
 * <ol>
 *   <li>桌面左下角「桌面还没有快捷方式 / 按这里添加」那一格：内部像素
 *       {@code (243,243,244)}，几乎纯白、壁纸一点没透出来；</li>
 *   <li>安全模式横幅与一次性提示条：XML 里写死 {@code @color/overlay_scrim}
 *       （{@code #CC05080E}，80% 深色纯色板），无折射无高光。</li>
 * </ol>
 * 两条的根因是同一个：<b>底厚到把壁纸压没了，而且没有折射 / 高光</b>，
 * 于是「玻璃」退化成「板子」。
 *
 * <p><b>为什么这类问题要静态守</b>：工程没有 Robolectric，也跑不了真页面；
 * 「那一格是不是白板」只能靠实拍与像素量。而实拍不会每次都跑，
 * {@code EmptyStateBackdrop} 上，一漂就是 30 轮。
 *
 * <p>四条断言分别钉住：
 * ① 空态格的 alpha 等于规范上限，且与卡片同值；
 * ② 空态格的底<b>不是</b>手搓的 {@code GradientDrawable}（那种只有底色 + 描边）；
 * ③ 两条横幅的 XML 里<b>不再有</b> {@code overlay_scrim}；
 * ④ 两条横幅的代码里<b>真的</b>挂上了玻璃（走 {@link BannerGlass}）。
 */
public class GlassGuardTest {

    private static final String EMPTY_BACKDROP =
            "app/src/main/java/com/lykeke/launcher/ui/EmptyStateBackdrop.java";
    private static final String SHORTCUT_ROW =
            "app/src/main/java/com/lykeke/launcher/desktop/DesktopShortcutRow.java";
    private static final String HINT_LAYOUT =
            "app/src/main/res/layout/view_hint_bar.xml";
    private static final String BANNER_LAYOUT =
            "app/src/main/res/layout/view_safe_mode_banner.xml";
    private static final String HINT_BAR =
            "app/src/main/java/com/lykeke/launcher/ui/HintBar.java";
    private static final String SAFE_BANNER =
            "app/src/main/java/com/lykeke/launcher/safety/SafeModeBanner.java";
    private static final String BANNER_GLASS =
            "app/src/main/java/com/lykeke/launcher/ui/BannerGlass.java";
    private static final String MODE_INSET =
            "app/src/main/java/com/lykeke/launcher/desktop/ModeContentInset.java";
    private static final String GUIDE_BINDER =
            "app/src/main/java/com/lykeke/launcher/desktop/LauncherGuideBinder.java";

    // ------------------------------------------------------------ 1. 空态格：底厚回到规范

    /**
     * {@code 界面规范.md} §7 alpha 上限表给「快捷方式空态格」定的是 {@code 0x1A} 硬上限。
     *
     * <p>改前这里写的是 {@code 0xF2}（95%），实拍就是一块白板——
     * 代码与规范差 9.5 倍的这件事，必须由一条断言钉住。
     */
    @Test
    public void theEmptyStateCellAlphaMatchesTheSpecCap() throws IOException {
        String source = withoutComments(read(EMPTY_BACKDROP));
        assertTrue("日间档必须是 0x1A（界面规范 §7 硬上限）",
                source.contains("DAY_ALPHA = 0x1A"));
        assertTrue("夜间档必须是 0x1A（界面规范 §7 硬上限）",
                source.contains("NIGHT_ALPHA = 0x1A"));
        assertFalse("**不许**再出现 95% 那一档（早期迭代的 0xF2 就是白板的原因）",
                source.contains("0xF2"));
    }

    // ------------------------------------------------------------ 2. 空态格：底要有折射 / 高光三层

    /**
     * 改前 {@code buildHintBackdrop} 只 {@code setColor + setCornerRadius + setStroke}——
     * 结构上就是「一块有边的色板」，缺的正是玻璃感该由什么表达。
     *
     * <p>改后走 {@link CardGlassBackdrop#plate}，与卡片 / Dock 同一套
     * {@link GlassSpecularDrawable}（边缘折射 + 上边一道短高光 + 内描边）。
     */
    @Test
    public void theEmptyStateCellUsesTheSharedSpecularLayers() throws IOException {
        String source = withoutComments(read(SHORTCUT_ROW));
        assertTrue("空态格的底必须走共享的玻璃面（CardGlassBackdrop.plate）",
                source.contains("CardGlassBackdrop.plate("));
        assertFalse("**不许**再手搓 GradientDrawable 当底——那一支画不出折射与高光",
                source.contains("new android.graphics.drawable.GradientDrawable()"));
        assertTrue("三层材质必须真的挂在背景上（有结构断言）",
                source.contains("GlassSpecularDrawable"));
    }

    /**
     * 带宽与各层 alpha <b>不许自己发明</b>：全部来自 {@link CardGlassSpecular}。
     *
     * <p>这一条守的是「不要为了让它更像玻璃，就在调用点写一个 8px 的带宽」——
     * 那样卡片与空态格又会分叉成两种玻璃。
     */
    @Test
    public void theSpecularParametersComeFromTheSharedConstants() throws IOException {
        String source = withoutComments(read(SHORTCUT_ROW));
        for (String invented : new String[]{"REFRACT_", "TOP_EDGE_GLOW", "0x1F << 24"}) {
            assertFalse("调用点不许自己拼折射 / 高光参数：" + invented,
                    source.contains(invented));
        }
        // Dock 那档 ≤25%。用卡片那档的钳会把 Dock 压回 51，Dock 于是又跟卡片一样平。
        // 因此这里认「按区那支」；旧的 `clampCardFill` 仍在 `CardGlassSpecular` 里，
        // 只是不再由玻璃面直接调用。
        assertTrue("玻璃面的构造只此一处（CardGlassBackdrop 里统一走 CardGlassSpecular）",
                withoutComments(read(
                        "app/src/main/java/com/lykeke/launcher/ui/CardGlassBackdrop.java"))
                        .contains("CardGlassSpecular.clampFillForArea"));
    }

    // ------------------------------------------------------------ 3. 两条横幅：XML 里不许再有纯色板

    /**
     * {@code android:background="@color/overlay_scrim"}——{@code #CC05080E}，
     * 80% 深色纯色板，无折射无高光。
     *
     * <p><b>为什么连 XML 一起守</b>：底一旦在 XML 里写死，代码里再挂一层就是「两份真相」；
     * 将来有人把代码那层删掉，界面会静默退回纯色板而没有任何报警。
     */
    @Test
    public void bothBannersNoLongerHardcodeAPlainScrim() throws IOException {
        for (String path : new String[]{HINT_LAYOUT, BANNER_LAYOUT}) {
            String xml = withoutComments(read(path));
            assertFalse(path + " 的 XML 里不许再写 overlay_scrim（那是 80% 纯色板）",
                    xml.contains("@color/overlay_scrim"));
            assertFalse(path + " 的 XML 里不许再写任何 android:background",
                    xml.contains("android:background"));
        }
    }

    /**
     * 底改由代码挂：两条横幅都必须真的调到 {@link BannerGlass#apply}。
     *
     * <p>安全模式条在 {@code safety/} 包（它的宿主是 LauncherActivity），
     * 提示条在 {@code ui/} 包；两者共用同一个挂玻璃入口，不各写一套。
     */
    @Test
    public void bothBannersMountTheGlassFromCode() throws IOException {
        String glass = withoutComments(read(BANNER_GLASS));
        assertTrue("BannerGlass 必须走共享的玻璃面（CardGlassBackdrop.plate）",
                glass.contains("CardGlassBackdrop.plate("));
        assertTrue("必须取那一块壁纸的模糊底，否则玻璃底下什么都没有",
                glass.contains("BackdropLuminance.blurredBaseOf("));
        assertTrue("字色必须按实测面亮度挑，不能假设「深底配亮字」",
                glass.contains("BackdropLuminance.inkOnGlass("));

        assertTrue("提示条必须挂玻璃（HintBar#applyGlass）",
                withoutComments(read(HINT_BAR)).contains("BannerGlass.apply("));
        assertTrue("安全模式条必须挂玻璃（SafeModeBanner#applyGlass）",
                withoutComments(read(SAFE_BANNER)).contains("BannerGlass.apply("));
    }

    /**
     * 两条横幅的父容器必须是「能透出壁纸」的：既没有不透明底，也不设背景。
     *
     * <p><b>为什么这也算验收项</b>：玻璃底做得再对，父容器若是不透明板，
     * 壁纸就透不上来——那还是假玻璃，只是换了个位置假。
     */
    @Test
    public void bothBannerHostsLetTheWallpaperThrough() throws IOException {
        String hintHost = withoutComments(read(
                "app/src/main/res/layout/view_app_drawer.xml"));
        assertTrue("抽屉里的提示挂载点必须存在", hintHost.contains("@+id/fl_drawer_hint_host"));

        String launcher = withoutComments(read(
                "app/src/main/res/layout/activity_launcher.xml"));
        assertTrue("桌面的提示挂载点必须存在",
                launcher.contains("@+id/fl_safe_mode_host"));
        // fl_safe_mode_host 那个 LinearLayout 自己不许带背景：它就是一层空壳
        int host = launcher.indexOf("@+id/fl_safe_mode_host");
        assertTrue("找不到安全模式容器", host > 0);
        String block = launcher.substring(Math.max(0, host - 400), host);
        assertFalse("安全模式容器自己不许带背景（带了壁纸就透不上来）",
                block.contains("android:background"));
    }

    /**
     *
     * <b>壁纸底座也是子视图</b>——加内边距等于把壁纸一起往下推，屏幕顶部露出来的
     * 是主题根背景 {@code #FFF2F3F5}。提示条换成 10% 玻璃之后，底下压着的
     * 是一块纯色，实拍量到横幅内部一整片 {@code (243,244,246)}。
     * <b>玻璃做了，却看起来仍是白板——因为底下没东西可透。</b>
     *
     * <p>这条断言钉住「让位量下发给内容层、壁纸不动」这个修法不会退回去。
     */
    @Test
    public void theBannerInsetNeverPadsTheWallpaperContainer() throws IOException {
        String banner = withoutComments(read(SAFE_BANNER));
        assertFalse("**不许**再给 fl_mode_container 设内边距（那会把壁纸一起推下去）",
                banner.contains("content.setPadding("));
        assertTrue("让位量必须走 ModeContentInset（只改内容层，壁纸原地满铺）",
                banner.contains("ModeContentInset.apply("));

        String inset = withoutComments(read(MODE_INSET));
        assertTrue("内容让位工具必须存在", inset.contains("class ModeContentInset"));
        assertTrue("必须跳过第 0 个子视图（壁纸 / 底图）",
                inset.contains("isBackdrop("));
        assertFalse("**不许**按「第 1 个子视图就是内容」这种下标硬编码处理——"
                        + "实测 WallpaperModeView 有 2 个子视图，第 1 个是布局根不是内容",
                inset.contains("getChildAt(1)"));
    }

    /**
     * 两条横幅的玻璃底必须<b>跟着换档</b>（日间白玻璃 / 夜间黑玻璃）。
     *
     * <p>本条守的是「切档后横幅停在旧档」这种漏刷——与卡片 / Dock 同一条规矩。
     * <b>唯一接线点是高德广播那条真实切档路径</b>（{@code LauncherGuideBinder#onDayNight}，
     * 高德广播 / 定时调度 / 手动切换三条来源最后都汇到它）。
     */
    @Test
    public void bothBannersRefreshTheirGlassWhenTheTierChanges() throws IOException {
        String banner = withoutComments(read(SAFE_BANNER));
        assertTrue("安全模式条要提供切档重刷入口", banner.contains("public static void refreshGlass("));
        String hint = withoutComments(read(HINT_BAR));
        assertTrue("提示条要提供切档重刷入口", hint.contains("public void refreshGlass("));
        String binder = withoutComments(read(GUIDE_BINDER));
        assertTrue("高德广播那条真实切档路径要重刷安全模式条",
                binder.contains("SafeModeBanner.refreshGlass("));
    }

    // ------------------------------------------------------------ 工具

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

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

    /** 去掉 Java / XML 注释：注释里举例写着旧写法，不该被判中。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?s)<!--.*?-->", "");
    }
}
