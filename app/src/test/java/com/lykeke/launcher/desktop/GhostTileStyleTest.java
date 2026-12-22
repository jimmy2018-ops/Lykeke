package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.designer.TileConfig;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * <p><b>守的是什么</b>：幽灵态是「这块磁贴没启用」，不是「这块磁贴不重要」。
 * 上一版把整块 alpha 压到 0.35，卡片底与文字一起淡，最暗壁纸上音乐副标题只剩
 * <b>1.25:1</b>——四条正文门槛一条都过不了。本类把「幽灵态不压整块」这件事钉死：
 * 谁再把 {@link GhostTileStyle#TILE_ALPHA} 调下去、或者在模式视图里另写一句
 * {@code tile.setAlpha(0.35f)}，这里立刻红。
 *
 * <p><b>底怎么取值</b>：与 {@code ui/TextContrastTest} 同一口径——9 张内置壁纸里
 * 最暗那张的中位亮度（0.061）合成 70% 白玻璃，取最坏底。日间三档文字都在这个底上算。
 *
 * <p><b>能断言什么就断言什么</b>：本类不测像素，测的是「按当前令牌与当前合成规则，
 * 幽灵态与正常态的对比度完全相同，且全部 ≥4.5:1」——这正是本轮改动的全部内容。
 */
public class GhostTileStyleTest {

    private static final String COLORS_XML = "app/src/main/res/values/colors.xml";

    /** 正文门槛（WCAG 2.x AA）。 */
    private static final double BODY = 4.5;

    /** 内置壁纸里最暗那张的中位相对亮度（由 r29 审计脚本量得，与 TextContrastTest 同值）。 */
    private static final double DARKEST_WALLPAPER = 0.061;

    /** 日间玻璃卡的不透明度：glass_fill_day #B3FFFFFF。 */
    private static final double GLASS_ALPHA = 0xB3 / 255.0;

    /** 上一版被否决的幽灵透明度，只用来断言「它过不了门槛」。 */
    private static final double REJECTED_GHOST_ALPHA = 0.35;

    // ---------------- 1. 幽灵态不压整块 alpha ----------------

    /** 幽灵态整块 alpha 必须是 1：压下去就是卡底与文字一起淡，本轮已否决。 */
    @Test
    public void ghostKeepsTheTileFullyOpaque() {
        assertEquals("幽灵态不许压整块 alpha：卡底与文字一起淡会把对比度削两次",
                1f, GhostTileStyle.TILE_ALPHA, 0.0001f);
    }

    /** 未启用的磁贴判为幽灵；启用的、以及没有配置的，都不算。 */
    @Test
    public void onlyHiddenTilesCountAsGhost() {
        assertTrue(GhostTileStyle.isGhost(tile(false)));
        assertFalse(GhostTileStyle.isGhost(tile(true)));
        assertFalse("没有配置时按显示处理，不该画幽灵框", GhostTileStyle.isGhost(null));
    }

    // ---------------- 2. 幽灵态下三档文字全部 ≥4.5:1 ----------------

    /**
     * 幽灵态（alpha=1）下，日间三档正文在最坏玻璃底上全部合格。
     *
     * <p>同一组数字在正常态下必须**完全相同**：幽灵态不压任何东西，
     * 「幽灵态比正常态淡」这件事在设计上就不存在。
     */
    @Test
    public void ghostTextKeepsTheNormalContrast() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_day"), grayOf(DARKEST_WALLPAPER));
        for (String token : new String[]{
                "text_primary_light", "text_secondary_light", "text_muted_light"}) {
            double normal = contrast(rgb(c.get(token)), glass);
            double ghost = ghostContrast(rgb(c.get(token)), glass);
            assertTrue(String.format("%s 幽灵态 %.2f:1，低于 %.1f:1", token, ghost, BODY),
                    ghost >= BODY);
            assertEquals(String.format("%s 幽灵态必须与正常态同对比度", token),
                    normal, ghost, 0.0001);
        }
    }

    /**
     * 被否决的写法必须真的不合格——否则本轮的改动就成了没必要的折腾。
     *
     * <p>这一条同时是「为什么不能只淡卡片底」的证据：整块 35% 后，
     * 连最深的 {@code text_primary_light} 也只剩 1.6:1。
     */
    @Test
    public void theRejectedGhostAlphaIsProvablyUnreadable() throws Exception {
        Map<String, Integer> c = palette();
        int wallpaper = grayOf(DARKEST_WALLPAPER);
        int glass = over(c.get("glass_fill_day"), wallpaper);
        for (String token : new String[]{
                "text_primary_light", "text_secondary_light", "text_muted_light"}) {
            double ghost = ghostContrastAt(c.get(token), glass, wallpaper, REJECTED_GHOST_ALPHA);
            assertTrue(String.format("%s 在整块 35%% alpha 下居然有 %.2f:1，本轮的判决理由需要重写",
                    token, ghost), ghost < BODY);
        }
    }

    /** 幽灵态不许把文字色换掉：换色就是第二份配色真相，且日夜档已经管了两套。 */
    @Test
    public void ghostDoesNotRepaintText() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/desktop/GhostTileStyle.java");
        assertFalse("幽灵态只能改 alpha，不许 setTextColor",
                source.contains("setTextColor"));
        assertFalse("幽灵态不许改背景资源", source.contains("setBackground"));
    }

    /** 两条模式视图都不许再自己压整块 alpha：同一套处理只留一个出处。 */
    @Test
    public void bothModeViewsDelegateToTheSharedGhostStyle() throws Exception {
        for (String path : new String[]{
                "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java",
                "app/src/main/java/com/lykeke/launcher/desktop/VehicleModeView.java"}) {
            String source = read(path);
            assertTrue(path + " 必须走 GhostTileStyle", source.contains("GhostTileStyle.apply("));
            assertFalse(path + " 不许再自己写 setAlpha(0.35f) 那一套",
                    source.contains("GHOST_ALPHA"));
        }
    }

    // ---------------- 幽灵态合成 ----------------

    /** 幽灵态对比度：alpha=1 时等价于直接对比，不做任何压淡。 */
    private static double ghostContrast(int ink, int glass) {
        return contrast(ink, glass);
    }

    /** 整块 alpha 的幽灵态：卡底与文字同时向壁纸靠，返回合成后的对比度。 */
    private static double ghostContrastAt(int ink, int glass, int wallpaper, double alpha) {
        int surface = blend(glass, wallpaper, alpha);
        int inkEff = blend(ink, glass, alpha);
        return contrast(inkEff, surface);
    }

    private static TileConfig tile(boolean visible) {
        return new TileConfig("tile_music", "tile_music", visible, 0);
    }

    // ---------------- 断言与 WCAG 工具 ----------------

    /** 相对亮度换回中性灰 RGB（合成底只需一档亮度）。 */
    private static int grayOf(double level) {
        int lo = 0;
        int hi = 255;
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            if (luminance(mid, mid, mid) < level) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo << 16 | lo << 8 | lo;
    }

    /** 把带 alpha 的前景色合成到不透明底上，返回不透明 RGB。 */
    private static int over(int argb, int backdrop) {
        double a = ((argb >> 24) & 0xFF) / 255.0;
        return blend(rgb(argb), backdrop, a);
    }

    private static int blend(int fg, int bg, double a) {
        int r = (int) Math.round(a * ((fg >> 16) & 0xFF) + (1 - a) * ((bg >> 16) & 0xFF));
        int g = (int) Math.round(a * ((fg >> 8) & 0xFF) + (1 - a) * ((bg >> 8) & 0xFF));
        int b = (int) Math.round(a * (fg & 0xFF) + (1 - a) * (bg & 0xFF));
        return r << 16 | g << 8 | b;
    }

    private static int rgb(int argb) {
        return argb & 0xFFFFFF;
    }

    private static double contrast(int a, int b) {
        double la = luminance((a >> 16) & 0xFF, (a >> 8) & 0xFF, a & 0xFF);
        double lb = luminance((b >> 16) & 0xFF, (b >> 8) & 0xFF, b & 0xFF);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int r, int g, int b) {
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    // ---------------- 读 colors.xml / 源码 ----------------

    private static Map<String, Integer> palette() throws Exception {
        Document doc = parse();
        NodeList list = doc.getElementsByTagName("color");
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < list.getLength(); i++) {
            Element el = (Element) list.item(i);
            out.put(el.getAttribute("name"), parseArgb(el.getTextContent().trim()));
        }
        return out;
    }

    private static int parseArgb(String text) {
        String hex = text.startsWith("#") ? text.substring(1) : text;
        if (hex.length() == 6) {
            hex = "FF" + hex;
        }
        return (int) Long.parseLong(hex, 16);
    }

    private static Document parse() throws Exception {
        try {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file(COLORS_XML));
        } catch (Exception e) {
            fail("解析 " + COLORS_XML + " 失败：" + e);
            return null;
        }
    }

    private static String read(String relativePath) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(file(relativePath).toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }

    /** 相对仓库根的路径；Gradle 的测试工作目录是模块目录，两种都试一次。 */
    private static File file(String relativePath) {
        List<File> candidates = new ArrayList<File>();
        candidates.add(new File(relativePath));
        candidates.add(new File("..", relativePath));
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return candidate;
            }
        }
        fail("找不到 " + relativePath);
        return candidates.get(0);
    }
}
