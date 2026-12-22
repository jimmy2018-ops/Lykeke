package com.lykeke.launcher.desktop;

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
 * <p><b>它钉住的是界面规范 §8.10.3「小部件不拉伸规则（硬规则）」</b>——
 * 于是同一个系统能力两处行为不一致：
 *
 * <ul>
 *   <li>浮窗：按自然尺寸居中摆，放不下就等比缩小；</li>
 *   <li>桌面磁贴：{@code MATCH_PARENT × MATCH_PARENT} 硬撑满整个台面。</li>
 * </ul>
 *
 * <p>实测后果（API 19 模拟器，160dpi）：DeskClock 数字时钟被拉成
 * 332×422px，而它的自然尺寸是 335×207px——<b>高被拉成 2.04 倍</b>，
 * 固定字号的文字超出自己的盒子被裁掉（分钟位只剩几个方块）。
 *
 * <p><b>为什么用源码守卫而不是行为断言</b>：这一轮改的是<b>摆法</b>——
 * 「不许拉伸」在 JVM 里没有 View，断言不了；真机上的证据是截图
 * 行为由截图负责——两者互补。
 *
 * <p><b>钉住的三条</b>：
 * <ol>
 *   <li><b>不许再出现 MATCH_PARENT × MATCH_PARENT 塞系统视图</b>；</li>
 *   <li><b>必须按自然尺寸摆</b>（读 {@code minWidth/minHeight}）；</li>
 *   <li><b>必须走 {@code ui/WidgetFit} 这一个出口</b>（两条链共用一个算法，
 *       将来只可能改一处）。</li>
 * </ol>
 */
public class WidgetTileLayoutTest {

    private static final String TILE =
            "app/src/main/java/com/lykeke/launcher/desktop/WidgetTileView.java";
    private static final String PRESENTER =
            "app/src/main/java/com/lykeke/launcher/floatball/OverlayWidgetPresenter.java";

    /**
     * 桌面磁贴不许再把系统视图以 {@code MATCH_PARENT × MATCH_PARENT} 塞进台面。
     *
     * <p>那是本缺陷的直接根因：把提供方排好的字与间距一起撑变形。
     *
     * <p><b>判据为什么只看「加系统视图那一处」</b>：同一个类里还有一处
     * {@code MATCH_PARENT × MATCH_PARENT}——那是<b>空态那句话</b>的容器
     * （一句话理应占满台面居中，与浮窗那处同一口径）。
     * 所以这里按「加的是不是小部件视图」定位，不做一刀切的字符串判负。
     */
    @Test
    public void desktopTileNeverStretchesTheSystemView() throws IOException {
        String code = withoutComments(read(TILE));

        assertTrue("必须能找到「加系统视图」那一处", code.contains("slot.addView(view,"));
        assertTrue("加系统视图那一处必须按算出来的尺寸摆，不许 MATCH_PARENT",
                widgetAddUsesFittedSize(code));
    }

    /**
     * 「加系统视图」那一处是不是按算出来的尺寸摆（而不是 {@code MATCH_PARENT}）。
     *
     * <p><b>判据怎么定</b>：看的是「小部件视图被挂上去时用的那组尺寸参数」，
     * 也就是 {@code FrameLayout.LayoutParams} 的构造那一处——
     * 它的宽高必须来自算出来的 {@code width}/{@code height}，
     * 且那两处的来源是 {@code WidgetFit.fitInside} 的结果，
     * <b>不许是 {@code MATCH_PARENT}</b>。
     *
     * @param code 去掉注释后的源码
     * @return true 表示那一处用的是算出来的尺寸 / {@code WRAP_CONTENT}
     */
    private static boolean widgetAddUsesFittedSize(String code) {
        int at = code.indexOf("slot.addView(view,");
        if (at < 0) {
            return false;
        }
        int end = code.indexOf(");", at);
        if (end < 0) {
            return false;
        }
        String statement = code.substring(at, end);
        if (statement.contains("MATCH_PARENT")) {
            return false;
        }
        // 那组尺寸参数的构造处必须用算出来的宽高
        int paramsAt = code.indexOf("new FrameLayout.LayoutParams(", Math.max(0, at - 600));
        if (paramsAt < 0) {
            return false;
        }
        int paramsEnd = code.indexOf(");", paramsAt);
        if (paramsEnd < 0) {
            return false;
        }
        String params = code.substring(paramsAt, paramsEnd);
        return params.contains("width")
                && params.contains("height")
                && !params.contains("MATCH_PARENT");
    }

    /**
     * 空态那句话的容器仍然是 {@code MATCH_PARENT}——<b>这一处不许被误改</b>。
     *
     * <p><b>为什么单独钉一条</b>：上面那条判据按「加的是不是小部件视图」定位，
     * 于是这个类里<b>合法</b>的 {@code MATCH_PARENT × MATCH_PARENT}（空态那句话
     * 占满台面居中）就没人管了。将来若有人顺手把空态也改成按内容收缩，
     * 长句会被压成几个字（§8.10.6「文案宽度随台面走」明文禁止）。
     */
    @Test
    public void emptyStateTextStillFillsTheStage() throws IOException {
        String code = withoutComments(read(TILE));

        assertTrue("空态那句话的容器必须占满台面",
                code.contains("slot.addView(emptyView,"));
        assertTrue("空态那句话不许被改成按内容收缩",
                code.contains("slot.addView(emptyView, new FrameLayout.LayoutParams(")
                        && code.contains("FrameLayout.LayoutParams.MATCH_PARENT, "
                        + "FrameLayout.LayoutParams.MATCH_PARENT)"));
    }

    /** 必须读提供方声明的自然尺寸（{@code minWidth/minHeight}），不许量视图。 */
    @Test
    public void naturalSizeComesFromTheProviderDeclaration() throws IOException {
        String code = withoutComments(read(TILE));

        assertTrue("必须读 minWidth", code.contains("getAppWidgetInfo().minWidth"));
        assertTrue("必须读 minHeight", code.contains("getAppWidgetInfo().minHeight"));
    }

    /**
     * 两条链必须走<b>同一个</b>算法出口。
     *
     * <p><b>为什么这条也要钉</b>：同一个系统能力（{@code android.appwidget}）
     * 在本工程有两条链——桌面磁贴与浮窗。两条链各写一份算法时，
     * 浮窗那份已经漏了单位口径（把 px 当 dp 又乘了一遍 density）。
     * 走同一个出口，这条路就被堵死了。
     */
    @Test
    public void bothChainsShareOneFittingAlgorithm() throws IOException {
        String tile = withoutComments(read(TILE));
        String presenter = withoutComments(read(PRESENTER));

        assertTrue("桌面磁贴必须走 ui/WidgetFit", tile.contains("WidgetFit.fitInside("));
        assertTrue("浮窗那条链也必须走 ui/WidgetFit",
                presenter.contains("WidgetFit.fitInside(")
                        || read("app/src/main/java/com/lykeke/launcher/floatball/OverlayWindowChrome.java")
                        .contains("WidgetFit.fitInside("));
    }

    /**
     * 自然尺寸<b>不许再乘 density</b>——运行期的 {@code minWidth} 已经是像素。
     *
     * <p><b>为什么这条重要</b>：框架在 {@code AppWidgetManager#getAppWidgetInfo}
     * 里已经按当前显示密度换算过一次（设备实测：本机 API 19 的 framework dex 里
     * {@code getAppWidgetInfo} 逐字调 {@code TypedValue#complexToDimensionPixelSize}）。
     * 再乘一次 density，在 2x 屏上会把自然尺寸放大一倍——
     * 桌面磁贴那条链没乘，浮窗那条链乘了，同一个能力两处两个结果。
     */
    @Test
    public void naturalSizeIsNotScaledByDensityAgain() throws IOException {
        String tile = withoutComments(read(TILE));
        String presenter = withoutComments(read(PRESENTER));

        assertFalse("桌面磁贴不许再乘 density",
                tile.contains("minWidth * density") || tile.contains("minHeight * density"));
        assertFalse("浮窗那条链不许再乘 density",
                presenter.contains("minWidth * density")
                        || presenter.contains("minHeight * density"));
    }

    /**
     * 宿主必须把「这块小部件实际占多大地方」告诉提供方。
     *
     * <p><b>为什么这条不能省</b>：小部件是<b>别的进程</b>画的，它看不见我们磁贴的尺寸。
     * 系统给的契约是 {@code AppWidgetHostView#updateAppWidgetSize}——
     * 尺寸写进该绑定号的 options，系统再广播
     * {@code ACTION_APPWIDGET_OPTIONS_CHANGED}，提供方据此把字号缩到放得下
     * （本机 DeskClock 就是这么做的：{@code WidgetUtils#getScaleRatio}）。
     * 宿主不报尺寸，只把摆放修好，那么「缩到比自然尺寸小」时文字照样被裁——
     * 缺陷只修了一半。
     */
    @Test
    public void hostDeclaresItsSizeToTheProvider() throws IOException {
        String tile = withoutComments(read(TILE));

        assertTrue("必须调 updateAppWidgetSize 把尺寸告诉提供方",
                tile.contains("updateAppWidgetSize("));
    }

    /**
     * 两条链都必须把框架的自动内边距<b>补回</b>外框。
     *
     * <p><b>为什么这条是本轮第二个缺陷的守卫</b>：框架在
     * {@code AppWidgetHostView#setAppWidget} 里给宿主视图加了一圈内边距
     * （{@code getDefaultPaddingForWidget}，实测 左12/上4/右12/下20 px），
     * 而 {@code minWidth/minHeight} 描述的是<b>内容</b>该占多大——
     * 提供方拿到的是<b>扣掉内边距之后</b>的盒子。外框若直接按自然尺寸给，
     * 提供方就被少给了 {@code paddingTop + paddingBottom} 的高度，
     * 它自己的内容被裁（本轮真机复现：Settings 小部件的 wifi 图标只剩上半圈）。
     *
     * <p><b>为什么只查这一个出口</b>：补内边距这件事必须两处一致，
     * 所以两条链都走 {@code ui/WidgetFit#frameAround}——
     * 将来只可能改一处。
     */
    @Test
    public void bothChainsAddBackTheFrameworkPadding() throws IOException {
        String tile = withoutComments(read(TILE));
        String presenter = withoutComments(read(PRESENTER));

        assertTrue("桌面磁贴必须走 ui/WidgetFit#frameAround 补回框架内边距",
                tile.contains("WidgetFit.frameAround("));
        assertTrue("浮窗那条链也必须走 ui/WidgetFit#frameAround 补回框架内边距",
                presenter.contains("WidgetFit.frameAround("));
    }

    /**
     * 补内边距时读的是<b>视图自己身上</b>那圈内边距，不是写死的数。
     *
     * <p><b>为什么这条重要</b>：那圈内边距来自系统资源
     * {@code default_app_widget_padding_*}，<b>随机型与分辨率变</b>
     * （本机 sw720dp 变体是 左12/上4/右12/下20，默认变体是 8/8/8/8）。
     * 写死一组数，换个机型就又裁一次。读
     * {@code AppWidgetHostView#getPaddingLeft()} 等——框架已经算好了。
     */
    @Test
    public void paddingIsReadFromTheViewNotHardCoded() throws IOException {
        String tile = withoutComments(read(TILE));
        String presenter = withoutComments(read(PRESENTER));

        assertTrue("桌面磁贴必须读视图自己的内边距",
                tile.contains("view.getPaddingLeft()")
                        && tile.contains("view.getPaddingTop()")
                        && tile.contains("view.getPaddingRight()")
                        && tile.contains("view.getPaddingBottom()"));
        assertTrue("浮窗那条链也必须读视图自己的内边距",
                presenter.contains("view.getPaddingLeft()")
                        && presenter.contains("view.getPaddingTop()")
                        && presenter.contains("view.getPaddingRight()")
                        && presenter.contains("view.getPaddingBottom()"));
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
