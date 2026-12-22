package com.lykeke.launcher.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * 音乐页空曲库时，左栏那张提示卡（{@code ll_music_page_empty_card}）内部是
 * <b>一大块纯白矩形带</b>，主文字几乎看不见。<b>日档</b>如此，夜间档正常。
 *
 * <p><b>根因是「底与字分成两笔」</b>（界面规范 §12B.3.0 / §12B.3.3）：
 * <ul>
 *       {@code ui/EmptyStateInk#applyGlassSurface}（玻璃面）换成
 *       {@code ui/PagePanelStyle#applyOpaqueGlassPanel}——
 *       <b>不透明规范底</b>（日档 {@code sg_page_bg_day} = 纯白 {@code #FFFFFFFF}）；</li>
 *   <li><b>字</b>：墨色仍按「<b>壁纸</b> + 两层 MAIN 玻璃」去采样，
 *       采到的是<b>夜景壁纸</b>那张暗面，于是挑出<b>白字</b>。</li>
 * </ul>
 * 两笔各说各话 → 屏上就是<b>纯白底 + 白字</b>。
 * 标题那一行 25024 个像素里<b>一个深色像素都没有</b>。
 *
 * <p><b>为什么用源码断言而不是 JVM 实例断言</b>：
 * {@code View} / {@code setBackground} / 采样链在 JVM 单测里造不出来
 * （没有任何 View 实例，也没有壁纸位图）；
 * 但「底走哪条入口」「字走哪条入口」「这两笔是不是在<b>同一处</b>落定」
 * 是<b>源码结构</b>，可以断言。像素层面的结论由
 * {@code 内部实拍留档 那组实拍兜。
 *
 * <p><b>判据的落点</b>：界面规范 §12B.3.0 那一句记法——
 * <b>「底是玻璃 → 按实测亮度挑字；底是规范底 → 按档取字。」</b>
 * 判据落在「底是什么」，所以本守卫钉的是
 * <b>「这张卡的底是玻璃面」</b>与<b>「字按那张合成面重挑」</b>必须成对出现。
 */
public class MusicEmptyCardInkTest {

    /** 音乐页空态块那一处。 */
    private static final String HINT =
            "app/src/main/java/com/lykeke/launcher/music/EmptyLibraryHint.java";
    /** 曲库页空态卡那一处——<b>本轮要与之对齐的参照实现</b>。 */
    private static final String LIBRARY_PANEL =
            "app/src/main/java/com/lykeke/launcher/music/MusicLibraryStatePanel.java";

    // ---------------- ① 底走玻璃面，不许走「不透明规范底 + 玻璃」 ----------------

    /**
     * 那张卡的底必须走 {@code EmptyStateInk#applyGlassSurface}。
     *
     * <p><b>变异自证</b>：把 {@code applyGlassSurface(card, night)} 换回
     * {@code PagePanelStyle.applyOpaqueGlassPanel(card, night)}，本断言立刻红。
     *
     * <p><b>为什么这一条是根因那一半</b>：{@code applyOpaqueGlassPanel} 铺的是
     * <b>不透明规范底</b>——日档 {@code sg_page_bg_day} 是纯白，
     * 而那张卡上的字是照着<b>夜景壁纸</b>挑出来的<b>白字</b>。
     * 底与字不一致，就是屏上那块「纯白带」。
     *
     * <p><b>为什么不是「反过来把字改成按档取」</b>：界面规范 §8.9 写明的落点
     * 就是 {@code ui/EmptyStateInk.applyGlassSurface}（与曲库页空态卡同一套）；
     * 而 §12B.3.0 的判据落在「底是什么」——
     * 这张卡既然按 §8.9 走玻璃面，字就必须跟着那张合成面重挑。
     */
    @Test
    public void theCardBottomIsAGlassSurface() throws IOException {
        String code = codeOnly(read(HINT));
        assertTrue("空态卡的底必须走 `EmptyStateInk.applyGlassSurface`"
                        + "（界面规范 §8.9：与曲库页空态卡同一套玻璃面 + 模糊壁纸底 + 发丝边 + 顶高光）",
                code.contains("EmptyStateInk.applyGlassSurface(card, night)"));
        assertFalse("不许再走 `PagePanelStyle.applyOpaqueGlassPanel`——"
                        + "那是「浮层 / 面板」那一档（不透明规范底 + 玻璃），"
                        + "与这张卡的玻璃面不是同一种底；底与字各说各话就是纯白带 + 白字",
                code.contains("applyOpaqueGlassPanel"));
    }

    // ---------------- ② 字按合成面重挑（与曲库页同一套） ----------------

    /**
     * 卡里那两行字必须走 {@code EmptyStateInk#applyInk}，按<b>合成后</b>的面挑。
     *
     * <p><b>变异自证</b>：把 {@code applyInk(...)} 那一处删掉（本断言红），
     * 或把 {@code underAreas()} 传成 null（本断言红——
     *
     * <p><b>为什么必须带 {@code underAreas}</b>：这张卡压在<b>音乐页整页那层玻璃</b>上。
     * <b>日间档每加一层白玻璃，合成面就抬亮一点</b>——
     * 只算卡自己那一层等于把这张面算暗，挑出来的墨色于是偏亮。
     */
    @Test
    public void theInkIsRepickedAgainstTheCompositedSurface() throws IOException {
        String code = codeOnly(read(HINT));
        assertTrue("卡里那两行字必须走 `EmptyStateInk.applyInk`"
                        + "（按合成后的面重挑，与曲库页空态卡同一条链）",
                code.contains("EmptyStateInk.applyInk(card, night"));
        assertTrue("采样必须把底下整页那层 MAIN 玻璃算进去（少算一层就挑偏）",
                code.contains("underAreas()"));
        assertTrue("底下那层是 MAIN 区（整页玻璃）",
                codeOnly(read(HINT)).contains("GlassArea.MAIN"));
    }

    /**
     * 底与字必须<b>在同一个方法里</b>落定（§12B.3.3「同一笔刷」）。
     *
     * <p>分成两处调用，中间就存在「底换了、字还没换」的那一帧——
     * 而那一帧正好是<b>白字压在新底上</b>。
     *
     * <p><b>变异自证</b>：把 {@code applyGlassSurface} 那一处从
     * {@code applyCardSurface} 里挪到别的方法（本断言红）。
     */
    @Test
    public void bottomAndInkLandInOneBrush() throws IOException {
        String code = codeOnly(read(HINT));
        int brush = code.indexOf("private void applyCardSurface(boolean night)");
        assertTrue("必须有一处「底与字同一笔刷」的方法（applyCardSurface）", brush >= 0);
        String body = code.substring(brush);
        int surface = body.indexOf("EmptyStateInk.applyGlassSurface(card, night)");
        int ink = body.indexOf("EmptyStateInk.applyInk(card, night");
        assertTrue("这一处必须同时铺底", surface >= 0);
        assertTrue("这一处必须同时挑字", ink >= 0);
        assertTrue("底与字必须成对（底在前，字跟着底走）", surface < ink);
    }

    // ---------------- ③ 与曲库页空态卡同一套 ----------------

    /**
     * 这张卡必须与<b>曲库页空态卡</b>（{@code MusicLibraryStatePanel}）走同一套。
     *
     * （曲库页走玻璃面、音乐页走规范底 + 玻璃）。
     * 本断言把「同一套」钉在<b>两处都调用同一对入口</b>上。
     */
    @Test
    public void itMatchesTheLibraryStateCard() throws IOException {
        String hint = codeOnly(read(HINT));
        String library = codeOnly(read(LIBRARY_PANEL));
        assertTrue("曲库页空态卡走玻璃面", library.contains("EmptyStateInk.applyGlassSurface"));
        assertTrue("曲库页空态卡按合成面挑字", library.contains("EmptyStateInk.applyInk"));
        assertTrue("音乐页空态卡也要走玻璃面", hint.contains("EmptyStateInk.applyGlassSurface"));
        assertTrue("音乐页空态卡也要按合成面挑字", hint.contains("EmptyStateInk.applyInk"));
    }

    // ---------------- ④ 重扫按钮仍按实心底判（不许被并进玻璃链） ----------------

    /**
     * 重扫出口压的是<b>实心</b>表单底（{@code @drawable/input}），
     * 它**不跟卡片那两行字一起判**。
     *
     * → {@code android:background="@drawable/input}，那是<b>不透明</b>的实心底，
     * 壁纸穿不过来。按玻璃建模会把壁纸亮度混进来——API 28 的亮橙壁纸让面算成亮面，
     * 于是挑了黑字，压在实心底上只有 2.99:1。
     *
     * <p><b>变异自证</b>：把 {@code solidLayer(res)} 换成玻璃那一层，本断言红。
     */
    @Test
    public void theRescanButtonStillUsesItsSolidBase() throws IOException {
        String code = codeOnly(read(HINT));
        assertTrue("重扫出口按实心底判（@drawable/input 的 @color/muted）",
                code.contains("apply(container, R.id.btn_music_page_rescan, true, night, solidLayer(res))"));
        assertTrue("实心底那一支取的是 @color/muted（不透明，壁纸不参与合成）",
                code.contains("res.getColor(R.color.muted)"));
    }

    // ---------------- ⑤ 补刷：空态块 GONE → 必须等布局回来 ----------------

    /**
     * 空态块构造期是 {@code GONE}，<b>GONE 的视图不参与测量</b>——
     * 宽高恒为 0，采样取不到底、玻璃面取不到模糊壁纸底。
     * 所以必须等布局回来补刷一次。
     *
     * <p><b>为什么监听挂在卡自己身上</b>：卡什么时候亮起来由本类自己知道
     * （{@code sync} 判本地曲库为空），所以这一道监听挂在<b>本类自己的卡</b>上，
     * 不必去动页面（页面那份文件被文档锚点闸门按行号钉着）。
     *
     * <p><b>变异自证</b>：把 {@code watchCardAfterLayout()} 那一处删掉
     * （或把 {@code ensureGlassSurface()} 那一处删掉），本断言红。
     */
    @Test
    public void theCardIsRepaintedAfterLayout() throws IOException {
        String hint = codeOnly(read(HINT));
        assertTrue("必须等布局回来补刷空态卡（空态块构造期是 GONE，量不出尺寸）",
                hint.contains("watchCardAfterLayout()"));
        assertTrue("监听器要真的调 ensureGlassSurface（底与字一起补）",
                hint.contains("ensureGlassSurface()"));
        assertTrue("空态块要有一处补刷入口",
                hint.contains("void ensureGlassSurface()"));
        assertTrue("卡亮起来那一刻要重新挂一次监听（GONE 的视图不参与测量）",
                hint.contains("if (show && wasHidden)"));
    }

    /**
     * 切档时那张卡的底与字要跟着翻（否则夜间档停在日档那张玻璃面上）。
     *
     * <p><b>变异自证</b>：把 {@code setDayNightMode} 里那一处
     * {@code applyCardSurface(night)} 删掉，本断言红。
     */
    @Test
    public void theCardFollowsTheDayNightTier() throws IOException {
        String code = codeOnly(read(HINT));
        assertTrue("切档时那张卡的底与字要一起刷",
                code.contains("applyCardSurface(night)"));
    }

    // ---------------- 工具 ----------------

    /** 去掉块注释与行注释——要数的是真代码，不是 javadoc 里的 {@code @link}。 */
    private static String codeOnly(String source) {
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
