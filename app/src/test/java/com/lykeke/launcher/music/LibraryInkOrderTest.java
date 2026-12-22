package com.lykeke.launcher.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * 曲库页内容区那一行标题「曲库」在<b>日间档</b>只有 <b>1.45:1</b>——
 * 纯黑字压在一张夜景壁纸上，远低于 §10.1 第 3 条的 4.5:1 红线
 * （同一行夜间档 18.84:1 正常）。
 *
 * <p><b>根因有两层</b>：
 * <ol>
 *   <li><b>表层</b>：{@code MusicLibraryPalette#apply()} 里
 *       {@code applyColor(tv_music_library_title, …)} 排在
 *       {@code PageGlassInk.apply(page, night)} <b>之后</b>，
 *       把按实测挑出来的墨色又按档刷回黑字；</li>
 *   <li><b>底层</b>：{@code PageGlassInk.apply(page, night)} <b>根本没够到这一屏的字</b>——
 *       它的遍历规则是「跳过自带底的那一段」，而本页页根只有一个子节点
 *       （inflate 出来的布局根），那个布局根自己就铺着整页玻璃底，
 *       于是整棵子树在第一层就被跳过，<b>一个 TextView 都没走到</b>
 *       → {@code SKIP LinearLayout bg=LayerDrawable} → 零条 TEXT 记录）。</li>
 * </ol>
 *
 * <p><b>所以「调顺序」修不了</b>：调顺序也改不动一个从没被走到的分支。
 * 正确做法是让标题的墨色<b>自己</b>挑，且那一步是整页上色的<b>最后一步</b>。
 *
 * <p><b>为什么用源码断言</b>：这类缺陷的本质是「上色的先后顺序反了」，
 * 源码断言比实拍早得多、也便宜得多；
 */
public class LibraryInkOrderTest {

    /** 曲库页的上色那一处。 */
    private static final String PALETTE =
            "app/src/main/java/com/lykeke/launcher/music/MusicLibraryPalette.java";
    /** 左侧导航轨。 */
    private static final String NAV_RAIL =
            "app/src/main/java/com/lykeke/launcher/music/MusicLibraryNavRail.java";
    /** 标题墨色那一处。 */
    private static final String TITLE_INK =
            "app/src/main/java/com/lykeke/launcher/music/MusicLibraryTitleInk.java";

    /**
     * 内容区标题的墨色<b>不许</b>再由 {@code applyColor} 按档刷。
     *
     * <p>改前那一行是：
     * <pre>applyColor(R.id.tv_music_library_title, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);</pre>
     * 它排在 {@code PageGlassInk.apply} 之后，把自适应墨色覆盖掉。
     */
    @Test
    public void theTitleIsNoLongerPaintedByTier() throws IOException {
        String code = codeOnly(read(PALETTE));
        assertFalse("内容区标题不许再由 applyColor 按档刷色"
                        + "（那一笔会把自适应墨色覆盖回黑字）",
                code.contains("applyColor(R.id.tv_music_library_title"));
    }

    /**
     * 自适应墨色那一步必须排在整页上色的<b>最末</b>。
     *
     * <p>「之后不再有任何一处改这一行字的字色」是 §12B 那条口径的字面意思。
     *
     * <p><b>判据只取 {@code apply()} 这个方法体</b>：文件后面还有 {@code applyColor}
     * 这个<b>方法自己的声明</b>（那是工具方法，不是上色动作），
     * 连它一起搜会误判。
     */
    @Test
    public void theAdaptiveInkIsTheVeryLastStep() throws IOException {
        String code = codeOnly(read(PALETTE));
        String body = bodyOf(code, "voidapply()");
        assertTrue("取不到 apply() 的方法体", body.length() > 0);
        int adaptive = body.indexOf("MusicLibraryTitleInk.apply(");
        assertTrue("曲库页必须有一次自适应墨色（自适应墨色是最后一步）", adaptive >= 0);
        // 之后不许再出现任何一次写字色的调用
        String after = body.substring(adaptive);
        assertFalse("自适应墨色之后不许再改字色（之后有："
                        + firstColourWrite(after) + "）",
                firstColourWrite(after) >= 0);
    }

    /**
     * 取某个方法体（从方法签名到下一个同深度的方法头为止）。
     *
     * @param code     去注释去空白后的源码
     * @param signature 方法签名片段（无空白）
     * @return 方法体；取不到时返回空串
     */
    private static String bodyOf(String code, String signature) {
        int start = code.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int brace = code.indexOf('{', start);
        if (brace < 0) {
            return "";
        }
        int depth = 0;
        for (int i = brace; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(brace + 1, i);
                }
            }
        }
        return "";
    }

    /** 一次「写字色」的动作（setTextColor / applyColor）。 */
    private static int firstColourWrite(String code) {
        int a = code.indexOf("setTextColor");
        int b = code.indexOf("applyColor(");
        if (a < 0) {
            return b;
        }
        if (b < 0) {
            return a;
        }
        return Math.min(a, b);
    }

    /**
     * 标题墨色那一处必须走「按实测面亮度挑」那条链。
     *
     * <p>不许自己写死纯黑 / 纯白——那正是缺陷本身。
     */
    @Test
    public void theTitleInkGoesThroughTheMeasuredChain() throws IOException {
        String code = codeOnly(read(TITLE_INK));
        assertTrue("标题墨色必须走 GlassTextInk.primaryOnGlass（按实测面亮度挑）",
                code.contains("GlassTextInk.primaryOnGlass"));
        assertFalse("标题墨色不许写死色值", code.matches("(?s).*0x[0-9A-Fa-f]{8}.*"));
    }

    /**
     * 左侧导航轨的<b>当前项</b>也不许再按档定色。
     *
     * <p>导航轨不画底（§8.11.2），那两个字直接压在整页玻璃上——
     * 改前当前项取 {@code sg_accent_*}（日间纯黑），实测只有 1.46:1。
     */
    @Test
    public void theNavRailCurrentItemIsAlsoAdaptive() throws IOException {
        String code = codeOnly(read(NAV_RAIL));
        assertFalse("当前项不许再按 ROLE_ACCENT 定色（实测日间档只有 1.46:1）",
                code.contains("SoftGlassScheme.ROLE_ACCENT"));
        assertTrue("当前项必须走自适应主文字那一档",
                code.contains("adaptivePrimaryInk"));
    }

    /** 去掉注释与空白后的源码（只看真代码）。 */
    private static String codeOnly(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        boolean inString = false;
        while (i < n) {
            char c = source.charAt(i);
            if (inString) {
                if (c == '"' && (i == 0 || source.charAt(i - 1) != '\\')) {
                    inString = false;
                }
                out.append(c);
                i++;
                continue;
            }
            if (c == '"') {
                inString = true;
                out.append(c);
                i++;
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
                continue;
            }
            if (!Character.isWhitespace(c)) {
                out.append(c);
            }
            i++;
        }
        return out.toString();
    }

    /** 读仓库里的一个文件（相对仓库根）。 */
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
