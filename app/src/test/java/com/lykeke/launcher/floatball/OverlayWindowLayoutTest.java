package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>为什么用源码守卫而不是行为断言</b>：这一轮改的是<b>排版</b>——
 * 「小部件不许被拉伸」「三段式」「空态是加号圈」这三条在 JVM 里没有 View，
 * 断言不了；真机上的证据是截图（见交付文档）。源码守卫负责钉住
 * 「别再退回那三样」，行为由截图负责——两者互补。
 *
 * <p><b>钉住的三条</b>：
 * <ol>
 *   <li><b>小部件不许再被拉伸</b>：{@code OverlayWidgetPresenter} 里不许再出现
 *       {@code MATCH_PARENT × MATCH_PARENT} 塞系统视图那种写法；</li>
 *   <li><b>三段式</b>：标题栏 / 正文台面 / 底部操作区三段都在，
 *       且底色走 SoftGlassScheme 而不是恒深的 {@code bg_drawer_panel}；</li>
 *   <li><b>空态不是错误态</b>：空态走自绘的加号圈（{@link OverlayWindowChrome.EmptyMark}），
 *       与 {@link LiveScreenPane} 的错误态（红/橙那一档）是两条路。</li>
 * </ol>
 */
public class OverlayWindowLayoutTest {

    private static final String VIEW =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowView.java";
    private static final String CHROME =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowChrome.java";
    private static final String PRESENTER =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWidgetPresenter.java";
    private static final String WIRING =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowWiring.java";

    /**
     * 小部件不许再被拉伸：{@code OverlayWidgetPresenter} 里不许再把系统视图
     * 以 {@code MATCH_PARENT × MATCH_PARENT} 塞进容器。
     *
     * 344×380dp，四周一大圈死黑。
     *
     * <p><b>判据为什么只看「加系统视图那一处」</b>：同一个类里还有一处
     * {@code MATCH_PARENT × MATCH_PARENT}——那是<b>空态那句话</b>的容器
     * （一句话理应占满台面居中）。所以这里按「加的是不是小部件视图」定位，
     * 不做一刀切的字符串判负。
     */
    @Test
    public void widgetIsNeverStretchedToTheWholeStage() throws IOException {
        String code = withoutComments(read(PRESENTER));

        assertTrue("必须按自然尺寸摆（读 minWidth/minHeight）",
                code.contains("getAppWidgetInfo().minWidth"));
        assertTrue("必须按自然高度摆", code.contains("getAppWidgetInfo().minHeight"));
        assertTrue("加系统视图那一处必须给自然尺寸，不许 MATCH_PARENT",
                widgetAddUsesNaturalSize(code));
    }

    /**
     * 「加系统视图」那一处是不是按自然尺寸摆（而不是 {@code MATCH_PARENT}）。
     *
     * @param code 去掉注释后的源码
     * @return true 表示那一处用的是自然尺寸 / {@code WRAP_CONTENT}
     */
    private static boolean widgetAddUsesNaturalSize(String code) {
        int at = code.indexOf("container.addView(view,");
        if (at < 0) {
            return false;
        }
        int end = code.indexOf(");", at);
        if (end < 0) {
            return false;
        }
        String statement = code.substring(at, end);
        return statement.contains("display[0]")
                && statement.contains("display[1]")
                && !statement.contains("MATCH_PARENT");
    }

    /**
     * 等比缩放必须走 {@link OverlayWindowChrome#fitInside} 这一个出口。
     *
     * <p><b>缩放在装配层做</b>（它才知道屏幕可用区与窗尺寸上限），
     * 所以断言查的是 {@code OverlayWindowWiring}。
     */
    @Test
    public void widgetScalingGoesThroughOnePureFunction() throws IOException {
        String wiring = withoutComments(read(WIRING));

        assertTrue("缩放必须走 OverlayWindowChrome.fitInside",
                wiring.contains("OverlayWindowChrome.fitInside("));
    }

    /** 三段式：标题栏 / 正文台面 / 底部操作区。 */
    @Test
    public void windowHasTitleStageAndActionBar() throws IOException {
        String code = withoutComments(read(VIEW));

        assertTrue("必须有标题栏", code.contains("buildTitleBar("));
        assertTrue("必须有正文台面", code.contains("new FrameLayout(context)"));
        assertTrue("必须有底部操作区", code.contains("buildActionButton("));
        assertTrue("台面高度必须占满三段之间",
                code.contains("OverlayWindowChrome.TITLE_BAR_HEIGHT_DP"));
        assertTrue("操作区高度必须按 48dp 档", code.contains("ACTION_BAR_HEIGHT_DP"));
    }

    /**
     * 底色必须走 SoftGlassScheme 玻璃档，不许再拿恒深的 {@code bg_drawer_panel}。
     *
     * <p>{@code bg_drawer_panel} 里的 {@code drawer_bg} 恒为 {@code #F2131824}，
     * 日夜档都是深底——那块「黑板」正是用户说的「难看」。
     */
    @Test
    public void windowBackgroundUsesTheSoftGlassSchemeGlass() throws IOException {
        String code = withoutComments(read(VIEW));

        assertTrue("窗底必须走 SoftGlassScheme 玻璃档",
                code.contains("SoftGlassScheme.cardGlassRes("));
        assertFalse("不许再拿恒深的 bg_drawer_panel 当窗底",
                code.contains("R.drawable.bg_drawer_panel"));
    }

    /** 关闭必须是一枚自绘的图标，不再是一枚占宽的纯文字按钮。 */
    @Test
    public void closeButtonIsASelfDrawnIcon() throws IOException {
        String code = withoutComments(read(VIEW));
        String chrome = withoutComments(read(CHROME));

        assertTrue("标题栏要放自绘的关闭图标", code.contains("OverlayWindowChrome.CloseIcon"));
        assertTrue("关闭图标必须自绘（两条对角线）", chrome.contains("canvas.drawLine"));
        assertTrue("关闭图标要有无障碍描述", code.contains("setContentDescription("));
    }

    /**
     * 空态必须是「有意的空」：一个自绘的加号圈 + 一句引导语，
     * 与错误态（{@link LiveScreenPane} 的那一条）分开。
     */
    @Test
    public void emptyStateLooksIntentionalNotBroken() throws IOException {
        String code = withoutComments(read(VIEW));
        String chrome = withoutComments(read(CHROME));

        assertTrue("空态要有自绘标记", code.contains("OverlayWindowChrome.EmptyMark"));
        assertTrue("空态标记是一个圈里一个加号", chrome.contains("drawCircle"));
        assertTrue("空态文案要显出来", code.contains("showWidgetHint("));
        assertTrue("空态与错误态必须是两条路（错误态在 LiveScreenPane 里）",
                code.contains("showUnavailable("));
    }

    /** 四态齐全：背景的 {@code StateListDrawable} 一次给全（默认/焦点/按下/不可用）。 */
    @Test
    public void actionButtonHasAllFourStates() throws IOException {
        String chrome = withoutComments(read(CHROME));

        assertTrue("必须有按下态", chrome.contains("android.R.attr.state_pressed"));
        assertTrue("必须有焦点态", chrome.contains("android.R.attr.state_focused"));
        assertTrue("必须有不可用态", chrome.contains("-android.R.attr.state_enabled"));
        assertTrue("焦点态要有 2dp 框 + 内侧底", chrome.contains("FOCUS_STROKE_DP"));
        assertTrue("焦点框色要走 SoftGlassScheme 焦点框角色",
                chrome.contains("SoftGlassScheme.ROLE_FOCUS_RING"));
        assertTrue("焦点环内侧底要走 SoftGlassScheme 焦点环底角色",
                chrome.contains("SoftGlassScheme.ROLE_FOCUS_HALO"));
    }

    /**
     * 「不可用」这一态必须<b>真的被用上</b>，不能只画在 drawable 里。
     *
     * <p>能力门不放行时（没拿到 {@code BIND_APPWIDGET}、平台签名缺失）根本挂不上小部件。
     * 按钮若还留着可点，用户点了只会看到一句「挂不上」——那不是「不可用」，
     * 那是「有 bug」。所以这一档不可用时按钮要直接暗下去（弱文字档）。
     */
    @Test
    public void theDisabledStateIsActuallyReachable() throws IOException {
        String view = withoutComments(read(VIEW));
        String presenter = withoutComments(read(PRESENTER));
        String wiring = withoutComments(read(WIRING));

        assertTrue("外壳必须能把按钮置为不可用", view.contains("setActionEnabled("));
        assertTrue("外壳真的要把按钮 disable 掉", view.contains("actionButton.setEnabled("));
        assertTrue("编排层必须回报这一档能不能用",
                presenter.contains("onTierAvailabilityChanged("));
        assertTrue("编排层必须在不能用时回报 false",
                presenter.contains("reportAvailability(false)"));
        assertTrue("装配层必须接上这个回报", wiring.contains("onTierAvailabilityChanged("));
    }

    /** 颜色一个都不新增：浮窗只许用 SoftGlassScheme 的既有角色与 colors.xml 既有令牌。 */
    @Test
    public void noNewColorsAreIntroduced() throws IOException {
        String chrome = withoutComments(read(CHROME));
        String view = withoutComments(read(VIEW));

        assertFalse("浮窗不许写裸色值", chrome.contains("0xFF"));
        assertFalse("浮窗不许写裸色值", view.contains("0xFF"));
        assertTrue("文字色必须走 SoftGlassScheme 角色", chrome.contains("SoftGlassScheme.ROLE_TEXT_PRIMARY"));
    }

    @Test
    public void windowResizesToFitItsContent() throws IOException {
        String wiring = withoutComments(read(WIRING));
        String presenter = withoutComments(read(PRESENTER));

        assertTrue("装配层必须能改窗尺寸", wiring.contains("resizeWindowToContent("));
        assertTrue("窗宽高按「内容 + 外壳」算", wiring.contains("chromeWidthPx(context)"));
        assertTrue("小部件尺寸要报给装配层", presenter.contains("onContentSizeChanged("));
    }

    /**
     *
     * <p>{@code View#setBackgroundResource} 会把内边距重置成背景 drawable 自带的 padding；
     * 玻璃底 XML 没写 padding，于是构造函数设好的 8dp 每次换底都被清成 0 ——
     * 设备上表现为「标题栏顶到窗缘、小部件四周 24~32dp 死黑边」。
     *
     * <p>判据：{@code setDayNightMode} 里换底之后必须调用一次 {@code applyShellInsets()}。
     */
    @Test
    public void shellInsetsAreRestoredAfterBackgroundSwap() throws IOException {
        String view = withoutComments(read(VIEW));
        int swap = view.indexOf("setBackgroundResource(");
        int insets = view.indexOf("applyShellInsets()", swap);

        assertTrue("换底之后必须重贴壳内边距，否则 8dp 会被背景重置成 0", swap >= 0 && insets > swap);
    }

    /**
     *
     * <p>只关掉 {@code AppWidgetHostView} 自己不够：它内部的列表 / 图标按钮照样可获焦，
     * 方向键一进窗就被吸走，底部按钮永远轮不到（违反 §8.10.7）。
     */
    @Test
    public void widgetSubtreeCannotStealFocus() throws IOException {
        String presenter = withoutComments(read(PRESENTER));

        assertTrue("小部件子树必须挡住焦点，否则底部按钮不可达",
                presenter.contains("FOCUS_BLOCK_DESCENDANTS"));
    }

    // ---------------- 工具 ----------------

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

    private static String read(String path) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return new String(Files.readAllBytes(new File(dir, path).toPath()),
                StandardCharsets.UTF_8);
    }
}
