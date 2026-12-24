package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>四组断言：<b>判定真值表</b>（开关与能力两个布尔的四种组合，只有同时为真才做玻璃）、
 * 判错了要么永远关不掉玻璃、要么把玻璃底记成「自己的底」）、<b>空视图不抛</b>、
 * <b>调用点在位且只贴一次</b>（贴两次会让第二次把上一张玻璃底记成 base，回退就失效）。
 *
 * <p>JVM 上没有 {@code View} 实体（无 Robolectric），所有断言都走纯函数与静态源码核对，
 * 真实像素差异由 PM 在模拟器上按 {@code blur_enabled=false} 截图对比。
 */
public class PagePanelStyleGlassTest {

    private static final String STYLE =
            "app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java";

    private static final String LEDGER =
            "app/src/main/java/com/lykeke/launcher/ui/GlassBaseLedger.java";

    private static final String REFRESH_LEDGER =
            "app/src/main/java/com/lykeke/launcher/ui/GlassRefreshLedger.java";

    // ---------------- 判定真值表 ----------------

    @Test
    public void glassNeedsBothTheSwitchAndTheCapability() {
        assertTrue("开关开 + 本机可模糊 → 做玻璃", PagePanelStyle.shouldGlass(true, true));
        assertFalse("开关开但本机不能模糊 → 不做（降级为调用点自己的底）",
                PagePanelStyle.shouldGlass(true, false));
        assertFalse("本机能模糊但用户关掉了 → 不做（默认就是这个状态）",
                PagePanelStyle.shouldGlass(false, true));
        assertFalse(PagePanelStyle.shouldGlass(false, false));
    }

    @Test
    public void publicEntryToleratesNullView() {
        PagePanelStyle.applyGlassBackground(null, false);   // 不抛即通过
        PagePanelStyle.applyGlassBackground(null, true);
    }

    @Test
    public void hookEntryToleratesNullViewAndAnyFlags() {
        PagePanelStyle.applyGlassBackground(null, false, false, false);
        PagePanelStyle.applyGlassBackground(null, true, true, true);
    }

    // ---------------- 回退账判据：三种情形 ----------------

    @Test
    public void shouldCaptureBaseSkipsTheGlassWePutThere() {
        Drawable glass = new FakeDrawable();
        assertFalse("current == applied（重刷时当前背景正是我们自己贴的玻璃底）→ 不许记成「自己的底」，"
                        + "否则回退时会把玻璃还回去，开关永远关不掉",
                GlassBaseLedger.shouldCaptureBase(glass, glass));
    }

    @Test
    public void shouldCaptureBaseRecordsADifferentCurrent() {
        Drawable base = new FakeDrawable();
        Drawable glass = new FakeDrawable();
        assertTrue("current != applied（卡片又走了一遍 setBackgroundResource）→ 记新的底",
                GlassBaseLedger.shouldCaptureBase(base, glass));
    }

    @Test
    public void shouldCaptureBaseRecordsWhenNothingWasAppliedYet() {
        Drawable base = new FakeDrawable();
        assertTrue("applied == null（从没贴过玻璃）→ 当前这张只能是视图自己的底，要记",
                GlassBaseLedger.shouldCaptureBase(base, null));
        assertFalse("current 与 applied 同为 null：视图本来就没底，且没贴过，不必记",
                GlassBaseLedger.shouldCaptureBase(null, null));
    }

    // ---------------- 零动作语义：关掉开关不改任何东西 ----------------

    @Test
    public void hookRestoresInsteadOfReturningEarlyOnDisabled() throws IOException {
        String code = read(STYLE);
        assertTrue("钩子必须先判 null，再判 shouldGlass",
                code.contains("if (view == null) {")
                        && code.contains("if (!shouldGlass(enabled, blurAvailable)) {"));
        assertTrue("玻璃被关掉时必须走回退，不能直接 return 把玻璃底留在视图上（早期迭代补丁 P1）",
                code.contains("GlassBaseLedger.restore("));
        assertTrue("玻璃生效路径必须只换背景，不碰 padding / alpha",
                code.contains("private static void applyBackdrop(View view, boolean night, boolean withAlpha)"));
        assertTrue("面板类才压 alpha，玻璃类不许压",
                code.contains("if (withAlpha) {"));
    }

    @Test
    public void baseLedgerKeepsTheViewAndTheGlassWeakly() throws IOException {
        // GlassRefreshLedger：「弱引用」这条语义跨三个文件，所以拼起来断言，一条都不许放松。
        String code = read(STYLE) + read(LEDGER) + read(REFRESH_LEDGER);
        assertTrue("回退账的键必须是弱引用视图（否则静态表把视图钉死）",
                code.contains("new WeakReference<View>(view)")
                        || code.contains("final java.lang.ref.WeakReference<View> view;"));
        assertTrue("我们贴上去的那张玻璃底也必须弱引用（它的 callback 指向 View）",
                code.contains("java.lang.ref.WeakReference<Drawable> applied;"));
        assertFalse("账本里不许出现强引用的「上次贴的那张」",
                code.contains("final Drawable applied;"));
    }

    @Test
    public void publicEntryDelegatesAfterReadingTheSwitchOnce() throws IOException {
        String code = read(STYLE);
        assertTrue("公有入口只做「读设置 + 委托」",
                code.contains("applyGlassBackground(view, night, isBlurEnabled(), PanelBlurPainter.canBlur())"));
        assertTrue("背景模糊必须复用既有的 PanelBlurBackdrop，不许另立第二条虚化来源",
                code.contains("PanelBlurBackdrop.of("));
        assertTrue("开关仍是既有落盘键 blur_enabled，零新增 key",
                code.contains("DayNightSettingsPage.KEY_BLUR_ENABLED"));
    }

    @Test
    public void refreshDispatchesGlassTargetsToTheGlassPath() throws IOException {
        // 所以这里要拼两个文件一起断言。
        String code = read(STYLE) + read(REFRESH_LEDGER);
        assertTrue("重刷表必须能区分两类目标",
                code.contains("if (glass) {") && code.contains("boolean glass"));
        assertTrue("玻璃类重刷必须走 applyGlassBackground，绝不能套 page panel 的 padding/alpha",
                code.contains("applyGlassBackground(tracked, night, enabled, blurAvailable)"));
        assertTrue("面板类重刷沿用既有 applyPanel",
                code.contains("applyPanel(tracked, night, enabled)"));
        assertTrue("重刷语义写清：开关开着贴玻璃，关着或本机不能模糊就还回自己的底",
                code.contains("开关开着 → 贴玻璃；关着或本机不能模糊 → 还回视图自己的底"));
    }

    @Test
    public void delayedBackdropReadsTheCurrentModeFromTheLedger() throws IOException {
        // 随后 setDayNightMode 同步贴了新档，队列里的旧任务再到就把新档盖回去——
        // 文字已换档、底却被刷回另一档，实测 1.30:1。重贴必须查账本里的当前档。
        String code = read(STYLE);
        assertTrue("延后贴玻璃时不许用闭包捕获的旧档，必须查账本当前档",
                code.contains("applyBackdrop(view, currentNight(view, night), withAlpha)"));
        assertTrue("当前档查询委托给账本，不在两处各写一份遍历",
                code.contains("return GlassRefreshLedger.currentNight(view, fallback)"));
        assertFalse("不许再把旧档直接塞进延后任务",
                code.contains("applyBackdrop(view, night, withAlpha);"));
    }

    // ---------------- 调用点在位，且每个目标只贴一次 ----------------

    @Test
    public void overlayUsesGlassAndSplitsDimAmount() throws IOException {
        String overlay = read("app/src/main/java/com/lykeke/launcher/ui/PageOverlay.java");
        // 而是「页面本体用玻璃 + 遮罩只压背后那一层」。
        // 而本类原来自己 build + blurredBaseFor，那一刻页刚 inflate 完、宽高为 0，
        // 模糊底恒为 null（与音乐页那个缺陷同一根因）。这里断言的是新结构。
        assertTrue("浮层页面本体必须走玻璃材质（PageGlassSurface.apply）",
                overlay.contains("PageGlassSurface.apply(page, contentRoot, night)"));
        // 因此这里断言「不全在本类里再手铺一遍」——手铺就没有补刷，模糊底会丢。
        assertFalse("浮层的底必须交给 PageGlassSurface 铺（含布局后补刷），不许自己 setBackground",
                overlay.contains("contentRoot.setBackground(glass)"));
        // 再叠 0.55 的整窗压暗等于把整块桌面都压暗。
        assertTrue("玻璃生效时窗口压暗必须很轻（0.18）",
                overlay.contains("window.setDimAmount(glass ? 0.18f : 0.30f)"));
        assertFalse("旧的 0.55f 整窗压暗不许留着",
                overlay.contains("setDimAmount(0.55f)"));
        // 而 peek 在工具箱进程冷启动时拿到 null，导致夜间档下弹层页全走日间。
        // 改为认 PageNightMode（唯一入口，内部优先读 ThemeApplier 的当前色）。
        assertTrue("日夜档只认 PageNightMode 一个入口，不各页自己 peek 单例",
                overlay.contains("PageNightMode.mode()"));
        assertFalse("浮层不许再直接读 DayNightController 的 peek 单例",
                overlay.contains("DayNightController.peekInstance()"));
        assertTrue("遮罩仍用既有 overlay_scrim 令牌（色相不变，只减半 alpha）",
                overlay.contains("overlay_scrim"));
        assertTrue("遮罩必须与页面同尺寸（只压背后那一层）",
                overlay.contains("scrimBehind(page)")
                        && overlay.contains("shell.addView(scrimBehind(page), scrimParams(page))"));
    }

    @Test
    public void everyCardPutsItsOwnGlassExactlyOnce() throws IOException {
        // 卡片：玻璃调用必须落在卡片自己的 setDayNightMode 路径上（紧跟 setBackgroundResource）
        String[][] cards = {
                {"app/src/main/java/com/lykeke/launcher/desktop/WeatherCardView.java", "contentRoot, !day"},
                {"app/src/main/java/com/lykeke/launcher/desktop/MusicCardView.java", "contentRoot, !day"},
                {"app/src/main/java/com/lykeke/launcher/desktop/TireCardView.java", "contentRoot, !day"},
                {"app/src/main/java/com/lykeke/launcher/desktop/VehicleCardView.java", "contentRoot, !day"},
                {"app/src/main/java/com/lykeke/launcher/desktop/ClockTileView.java", "this, !day"},
                {"app/src/main/java/com/lykeke/launcher/desktop/MileageTileView.java", "this, !day"},
                {"app/src/main/java/com/lykeke/launcher/desktop/EnergyTileView.java", "this, !day"},
        };
        for (String[] card : cards) {
            String code = read(card[0]);
            String call = "PagePanelStyle.applyGlassBackground(" + card[1] + ")";
            assertTrue(card[0] + " 必须在既有背景设置之后追加一次玻璃调用：" + call,
                    code.contains(call));
            assertTrue(card[0] + " 的玻璃调用只许出现一次（同一视图双贴会把上一张玻璃底记成 base）",
                    countOccurrences(code, "PagePanelStyle.applyGlassBackground(") == 1);
        }
    }

    @Test
    public void parentViewsDoNotApplyGlassASecondTime() throws IOException {
        for (String parent : new String[]{
                "app/src/main/java/com/lykeke/launcher/desktop/VehicleModeView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java"}) {
            String code = read(parent);
            assertFalse(parent + " 不许再贴玻璃：卡片/磁贴自己已在 setDayNightMode 里贴过一次",
                    code.contains("applyGlassBackground"));
            assertFalse(parent + " 也不许再 import PagePanelStyle",
                    code.contains("import com.lykeke.launcher.ui.PagePanelStyle;"));
        }
    }

    /**
     * 卡片自己的日夜背景分支必须还在（玻璃只盖一层，不改「玻璃优先 / 颜色兜底」的双分支）。
     *
     * 出现 {@code bg_card_light_selector} / {@code bg_card_night_selector} 两个字面量；
     * 现在这两次取资源的动作收进了 {@link CardChrome}（一份 drawable 反复用，
     * 不再每次 {@code setBackgroundResource} 重建）。判定因此跟着收到新的缝合点：
     * 卡片必须经 {@code CardChrome.of()} 取底、且切档走 {@code setNight(...)}——
     * 双分支依然在，只是从「每次重建」变成「换引用」。</p>
     */
    @Test
    public void cardsKeepTheirOwnDayNightBackgroundSwitch() throws IOException {
        for (String path : new String[]{
                "app/src/main/java/com/lykeke/launcher/desktop/WeatherCardView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/TireCardView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/VehicleCardView.java"}) {
            String code = read(path);
            assertTrue(path + " 必须自己持有日夜背景（经 CardChrome）："
                            + "玻璃只盖一层，卡片的「颜色兜底」分支不许丢",
                    code.contains("CardChrome.of(") && code.contains(".setNight("));
        }
        String chrome = read("app/src/main/java/com/lykeke/launcher/ui/CardChrome.java");
        assertTrue("CardChrome 必须同时持有日夜两份选择器，双分支的实体在那儿",
                chrome.contains("R.drawable.bg_card_light_selector")
                        && chrome.contains("R.drawable.bg_card_night_selector"));
    }

    // ---------------- 工具 ----------------

    /** JVM 上没有真实 Drawable：判定只比两张引用，一个空壳子类就够。 */
    private static final class FakeDrawable extends Drawable {
        @Override
        public void draw(Canvas canvas) {
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        return direct;
    }
}
