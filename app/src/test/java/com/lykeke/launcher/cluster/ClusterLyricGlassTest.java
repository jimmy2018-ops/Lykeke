package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么这两条要机器守</b>：
 * <ol>
 *       那一句删掉，全量单测照样全绿，面板会静默退回裸底（字直接压在仪表盘任意画面上）；</li>
 *   <li><b>玻璃跟着歌词走</b>：底是<b>不透明</b>的（{@code sg_page_bg_day} 纯白 /
 *       {@code _night} 纯黑）。面板一直挂在仪表盘上，而歌词来源在「没在放歌 / 这首没词 /
 *       桌面刚起来还没收到播放通知」三种情况下上报的都是空串——那时面板里一个字都没有。
 *       若底常驻，仪表盘上就永远横着一条什么都不显示的实心板，压着导航地图与车模。
 *       本轮实拍量到的正是这一条：日间档无歌词时那条 720×65 的板均值 <b>191.6</b>
 *       （几乎全白），改后 <b>23.5</b>（等于同一区域壁纸本来的亮度）。</li>
 * </ol>
 *
 * <p><b>为什么用源码断言而不是 JVM 实例断言</b>：{@code FrameLayout} 与
 * {@code setBackground} 在 JVM 单测里造不出来（没有任何 View 实例），
 * 但「有没有调铺底入口」「底在哪一条分支上挂 / 摘」是<b>源码结构</b>，
 * 可以断言。像素层面的结论由 {@code 内部实拍留档 那四组实拍读数兜
 */
public class ClusterLyricGlassTest {

    /** 面板源码路径。 */
    private static final String PANEL =
            "app/src/main/java/com/lykeke/launcher/cluster/ClusterLyricPanel.java";

    /** 去掉注释后的面板源码：要数的是真代码，不是 javadoc 里的 {@code @link}。 */
    private static String panelCode() throws IOException {
        return stripComments(read(PANEL));
    }

    // ---------------- ① 必须走玻璃 ----------------

    /**
     * 面板必须经既有的面板玻璃入口铺底。
     *
     * <p>**变异自证**：把 {@code PagePanelStyle.applyOpaqueGlassPanel(this, ...)} 那一句
     * 删掉（或换成 {@code setBackgroundColor}），本断言立刻红。
     */
    @Test
    public void panelGoesThroughTheSharedGlassEntry() throws IOException {
        String code = panelCode();
        assertTrue("必须走 `PagePanelStyle.applyOpaqueGlassPanel`（§12B.1「浮层 / 面板」那一档），"
                        + "不许自己铺纯色或自造玻璃",
                code.contains("PagePanelStyle.applyOpaqueGlassPanel(this"));
        assertFalse("不许自己造一个实心底把玻璃盖掉", code.contains("setBackgroundColor("));
        assertFalse("不许退回早期迭代清单点名的硬玻璃底", code.contains("R.drawable.card"));
    }

    // ---------------- ② 玻璃必须跟着歌词走 ----------------

    /**
     * 底只由「有没有歌词」决定，且没有歌词时**连标记一起摘**。
     *
     * <p>**变异自证**：把 {@link #panelCode()} 里 {@code showBackdrop(wantsBackdrop)}
     * 那一句删掉，本断言红；把 {@code setBackground(null)} 删掉（只留标记清理），本断言红。
     */
    @Test
    public void backdropIsTiedToHavingALyric() throws IOException {
        String code = panelCode();
        assertTrue("底必须由 render 按「这一句是不是空的」开关",
                code.contains("boolean wantsBackdrop = !text.isEmpty()"));
        assertTrue("只在「有词 / 没词」翻面那一刻动底，别每句都重铺",
                code.contains("if (wantsBackdrop != backdropShown)"));
        assertTrue("有词要铺底", code.contains("showBackdrop(wantsBackdrop)"));
        assertTrue("没词要把底整个摘掉（不透明底会压着仪表盘画面）",
                code.contains("setBackground(null)"));
    }

    /**
     * 「这一块自己管底」的标记必须与底同生同灭。
     *
     * <p>只摘底不摘标记，外层弹层会以为这里已有底、不再叠第二层，
     * 结果两层都不铺。标记的语义是「这一块自己管底」，没底就不该有这个身份。
     */
    @Test
    public void ownershipTagLivesAndDiesWithTheBackdrop() throws IOException {
        int method = panelCode().indexOf("private void showBackdrop(boolean withBackdrop)");
        assertTrue("showBackdrop 不见了——底的开关键必须只有一处", method >= 0);
        String body = panelCode().substring(method);
        assertTrue("没底时必须把负责铺底的标记一起摘掉",
                body.contains("setTag(R.id.tag_owns_background, null)"));
        assertTrue("有底时打上标记", body.contains("setTag(R.id.tag_owns_background, Boolean.TRUE)"));
    }

    // ---------------- ③ 字色按档，且可反复调 ----------------

    /**
     * 字色必须按角色取「当档」那一支，而不是遍历当前色反查。
     *
     * <p>反查那一支（{@code PageTextPalette.apply}）拿 {@code getCurrentTextColor()} 判角色：
     * 歌词在构造期已被设成当档色，下一档再遍历会把「夜间主文字」反查成日间主文字——
     * 档一翻，字色反而退回假档。所以这里按角色直接取。
     */
    @Test
    public void lyricInkIsResolvedByRole() throws IOException {
        String code = panelCode();
        assertTrue("字色必须按角色取当档那一支",
                code.contains("PageTextPalette.roleInk("));
        assertTrue("擦除渐变的两端也要按当档",
                code.contains("lyric.setWipeColors("));
        assertFalse("不许再用遍历反查那一支给歌词上色（档一翻会翻错）",
                code.contains("PageTextPalette.apply("));
    }

    /**
     * 档中途变了，面板不重建也必须重铺。
     *
     * <p>面板可能一直挂着不摘（{@code ClusterLyricOverlay} 只在桌面 {@code onPause} 撤窗），
     * 开车途中改时段、或到了切换点，面板不会重建——那时底与字会停在上一档。
     */
    @Test
    public void themeChangeRepaintsWithoutRebuildingTheWindow() throws IOException {
        String code = panelCode();
        assertTrue("必须挂上跟档回调", code.contains("applier.addListener("));
        assertTrue("摘下来时必须摘掉回调，否则回调指向已撤掉的副屏窗口",
                code.contains("applier.removeListener("));
        assertTrue("回调里要重铺", code.contains("restyleGlass("));
        assertTrue("挂上窗口就按当前档铺一次", code.contains("onAttachedToWindow"));
    }

    // ---------------- 工具 ----------------

    /** 去掉块注释与行注释——要数的是真代码，不是 javadoc 里的引用。 */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? source.length() : end + 2;
                continue;
            }
            if (source.startsWith("//", i)) {
                int end = source.indexOf('\n', i);
                i = end < 0 ? source.length() : end;
                continue;
            }
            out.append(source.charAt(i));
            i++;
        }
        return out.toString();
    }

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
}
