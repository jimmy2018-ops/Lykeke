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
 * <p><b>守的是什么</b>：模糊底按<b>页根宽高</b>取（{@code PageGlassSurface.blurredBaseFor}），
 * 而调用方几乎都在<b>构造期</b>铺底——那一刻宽高为 0，模糊底恒为 {@code null}。
 * 玻璃于是退化成「只有 10% 半透明」那一档：底下的桌面卡片文字<b>清晰</b>地透出来。
 *
 * <p><b>为什么值得一条测试</b>：这个缺陷<b>不崩、不报错、类型也对</b>，
 * 单看代码只像是「参数传了个 null」，只有对着实拍图量像素才看得出来。
 * 而新的二级页还在不断加进来——每加一个自己 {@code build(...)} 的调用点，
 * 就多一次把义务漏给调用方的机会。所以把义务钉在 {@code PageGlassSurface} 里面，
 * 再用本测试钉住「没人能绕开它」。
 *
 * <p>三条断言对应三件事：①补刷逻辑真的在；②补刷只做一次（不在每次布局变化时重铺）；
 * ③九个调用点里没有一处再自己手铺／自己拼模糊底绕过它。
 */
public class PageGlassBlurRebuildTest {

    private static final String SURFACE =
            "app/src/main/java/com/lykeke/launcher/ui/PageGlassSurface.java";

    private static String read(String path) throws IOException {
        // Gradle 的测试工作目录是模块目录（app/），源码路径要往上退一层；
        // 与 PagePanelStyleGlassTest#file 同一口径，两种工作目录都能跑。
        File file = new File(path);
        if (!file.isFile()) {
            file = new File("..", path);
        }
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    @Test
    public void applyRebuildsOnceThePageHasSize() throws IOException {
        String code = read(SURFACE);
        assertTrue("模糊底取不到且页根还没尺寸时，必须等一次布局再重铺",
                code.contains("if (blurredBase == null && !hasSize(page)) {")
                        && code.contains("awaitLayout(page, contentRoot);"));
        assertTrue("「有没有尺寸」必须问页根宽高（模糊底就是按它取的）",
                code.contains("page.getWidth() > 0 && page.getHeight() > 0"));
        assertTrue("补刷只许做一次：监听器进来先把自己摘掉",
                code.contains("page.removeOnLayoutChangeListener(this);"));
        // 把监听器体内真正的重铺删掉，它们照样全绿（复审用变异测试实测过）。
        // 补刷的实质是「布局回来后再调一次 apply」，这一条必须单独钉住。
        assertTrue("监听器体内必须真的再铺一遍（摘掉自己之后调 apply）",
                code.contains("page.removeOnLayoutChangeListener(this);\n"
                        + "                apply(page, contentRoot, PageNightMode.isNight());"));
        // 都是「取不到底 + 还没尺寸」才等布局；卡片已有尺寸只是位图没解码好时挂监听器，
        // 布局永远不来，就成了一段永不触发、永不摘除的死回调。
        assertTrue("浮层补刷必须与整页同口径：取不到底且还没尺寸才等布局",
                code.contains("if (base == null && !hasSize(card)) {"));
        assertFalse("不许用固定毫秒去猜布局什么时候跑完",
                code.contains("postDelayed"));
    }

    @Test
    public void nobodyHandRollsTheGlassBottomAnyMore() throws IOException {
        // 九个调用点：ui/PageGlassBinder、ui/PageOverlay、ui/GlassDialog、music/ 七处。
        // 它们必须全都走 PageGlassSurface.apply(...)——只有那一处带「布局后补刷」。
        String[] callers = {
                "app/src/main/java/com/lykeke/launcher/ui/PageGlassBinder.java",
                "app/src/main/java/com/lykeke/launcher/ui/PageOverlay.java",
                "app/src/main/java/com/lykeke/launcher/ui/GlassDialog.java",
                "app/src/main/java/com/lykeke/launcher/music/MusicCastEntry.java",
                "app/src/main/java/com/lykeke/launcher/music/MusicLibraryPalette.java",
                "app/src/main/java/com/lykeke/launcher/music/MusicCollectionPageView.java",
                "app/src/main/java/com/lykeke/launcher/music/MusicLibrarySearchPageView.java",
                "app/src/main/java/com/lykeke/launcher/music/MusicSourcesPageView.java",
                "app/src/main/java/com/lykeke/launcher/music/MusicTagEditPageView.java",
        };
        for (String path : callers) {
            String code = read(path);
            // 底层垫共享模糊壁纸（彻底遮住底下那屏文字）+ 去掉逐行黑底胶囊 + 布局后自适应字色，
            // 且内部走 `PagePanelStyle.applyTranslucentGlassPanel` 并保留无图回落规范底。
            boolean blurCard = path.endsWith("GlassDialog.java");
            boolean floating = path.endsWith("MusicCastEntry.java");
            String entry = blurCard
                    ? "LocalTextBackdrop.applyBlurGlass("
                    : (floating
                    ? "PageGlassSurface.applyFloating("
                    : "PageGlassSurface.apply(");
            assertTrue(path + " 必须走 " + entry
                            + "（带布局后补刷；浮层还要按屏幕取块）",
                    code.contains(entry));
            assertFalse(path + " 不许自己 build + setBackground（那样没人补刷模糊底）",
                    code.contains("PageGlassSurface.build(") && code.contains(".setBackground("));
            assertFalse(path + " 不许自己拼 blurredBaseFor（浮层的视口不是卡片自己）",
                    code.contains("PageGlassSurface.blurredBaseFor("));
        }
    }

    @Test
    public void floatingCardsShareTheBlurViewport() throws IOException {
        // （实测 1280×644、缩放 1.61）。浮层必须按「视口尺寸 + 卡片屏幕矩形」取块。
        //
        // （壁纸视图宽高）。实测屏 1280×768 而壁纸画布 1280×768、应用内容区只有 720 高，
        // 拿内容区高换算会让浮层那块底整体上移 24px（四组实拍峰值位移都是 +24px）。
        // 视口与区域必须在同一个参照系里——这才是这条断言真正要守的东西。
        //
        // 所以这里查的不再是「有没有调 viewportWidth()」，而是「有没有走那个唯一入口」。
        String code = read(SURFACE);
        assertTrue("浮层取块的视口必须走唯一来源（BackdropLuminance#viewportOf）",
                code.contains("BackdropLuminance.viewportOf("));
        assertFalse("浮层取块不许拿 DisplayMetrics 当视口（内容区高 ≠ 壁纸画布高，实测差 24px）",
                code.contains("WallpaperBlur.region(metrics.widthPixels, metrics.heightPixels"));
        assertTrue("浮层取块必须用屏幕坐标（窗口坐标比屏幕少一个状态栏高度，实测 25px）",
                code.contains("getLocationOnScreen("));
        assertFalse("浮层取块不许用窗口坐标（会把模糊底整体上移，采到卡片上方那块壁纸）",
                code.contains("getLocationInWindow("));
    }

    @Test
    public void theBlurViewportHasExactlyOneSource() throws IOException {
        // 每一处自己判断「该用屏幕还是内容区」，就一定会有某一处判断错——
        //
        // 这条断言守的是「别再把同一个判断抄到第二处」。
        String luminance = read("app/src/main/java/com/lykeke/launcher/ui/BackdropLuminance.java");
        assertTrue("唯一来源必须真的从模糊位图自己的画布尺寸取",
                luminance.contains("WallpaperBlur.viewportWidth()")
                        && luminance.contains("WallpaperBlur.viewportHeight()"));
        assertTrue("唯一来源必须是一个方法（不是散在各处各判一次）",
                luminance.contains("static int[] viewportOf("));

        String surface = read(SURFACE);
        assertTrue("浮层必须走那一个来源",
                surface.contains("BackdropLuminance.viewportOf("));
        assertFalse("浮层不许自己再判一次视口",
                surface.contains("WallpaperBlur.viewportWidth()")
                        || surface.contains("WallpaperBlur.viewportHeight()"));
    }

    @Test
    public void blurRemembersTheCanvasItWasPreparedOn() throws IOException {
        // 视口只有一个来源：prepare 时壁纸视图的宽高。谁去取块都问它，
        // 这样「视口」与「区域坐标」天然同参照系，不必各自去猜屏幕还是内容区。
        String blur = read("app/src/main/java/com/lykeke/launcher/ui/WallpaperBlur.java");
        assertTrue("prepare 必须记下铺图时的画布尺寸",
                blur.contains("viewportW = canvasW > 0 ? canvasW : width;")
                        && blur.contains("viewportH = canvasH > 0 ? canvasH : height;"));
        assertTrue("取块的调用方要能读到这个视口",
                blur.contains("public static int viewportWidth()")
                        && blur.contains("public static int viewportHeight()"));
        assertTrue("清空位图时视口也要跟着清（否则下一次取块用错参照系）",
                blur.contains("viewportW = 0;") && blur.contains("viewportH = 0;"));

        String view = read("app/src/main/java/com/lykeke/launcher/wallpaper/WallpaperView.java");
        assertTrue("壁纸视图必须把自己的宽高传给 prepare",
                view.contains("WallpaperBlur.prepare(bitmap, getWidth(), getHeight());"));

        String luminance = read("app/src/main/java/com/lykeke/launcher/ui/BackdropLuminance.java");
        assertTrue("同一缺陷的另一个现场也要走统一视口",
                luminance.contains("WallpaperBlur.viewportWidth()"));
        assertFalse("那里也不许拿 DisplayMetrics 当视口",
                luminance.contains("WallpaperBlur.region(metrics.widthPixels, metrics.heightPixels"));
    }

    @Test
    public void musicPageOwnsItsGlassThroughTheBinder() throws IOException {
        // 而那个方法只在构造期与切档时跑，永远等不到布局。
        // 现在必须由页根自己持有 PageGlassBinder（与其它七个二级页同一套机制）。
        String page = read("app/src/main/java/com/lykeke/launcher/music/MusicPageView.java");
        assertTrue("音乐页必须自己 bind 一个 PageGlassBinder",
                page.contains("new com.lykeke.launcher.ui.PageGlassBinder(this, R.id.music_page_root)")
                        && page.contains("glass.bind();"));
        assertTrue("页面卸载时必须 unbind（否则关掉的页面也被切档翻一遍）",
                page.contains("glass.unbind();"));

        String ink = read("app/src/main/java/com/lykeke/launcher/music/MusicPageInk.java");
        assertFalse("按档上色那一支不许再自己铺玻璃底（它等不到布局）",
                ink.contains("PageGlassSurface.apply("));
    }
}
