package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;

/**
 *
 * 曲库页内容区那一行标题「曲库」（{@code tv_music_library_title}）在<b>日间档</b>
 * 只有 <b>1.45:1</b>——纯黑字压在一张夜景壁纸上，远低于 §10.1 第 3 条的
 * 4.5:1 红线（夜间档同一行 18.84:1 正常）。
 *
 * <p><b>根因不是「按档定色」本身，而是「谁在最后写那一笔」</b>：
 * 改前 {@code MusicLibraryPalette#apply()} 的顺序是
 * <ol>
 *   <li>{@code PageGlassInk.apply(page, night)} —— 按实测面亮度挑墨色；</li>
 *   <li>{@code applyColor(tv_music_library_title, ROLE_TEXT_PRIMARY, mode)}
 *       —— <b>又按档刷回黑字</b>，把 ① 挑出来的白字覆盖掉了。</li>
 * </ol>
 * 于是那一行字<b>从来没被自适应墨色接管过</b>，它一直是「按档定色」。
 *
 * {@code PageGlassInk.apply(page, night)} 那一行<b>根本没够到这一屏的字</b>。
 * 它的遍历规则是「跳过自带底的那一段」（{@code hasOwnSurface}），
 * 而曲库页的页根 {@code MusicLibraryPageView} <b>只有一个子节点</b>
 * ——inflate 出来的布局根，而那个布局根<b>自己就铺着整页玻璃底</b>
 * （{@code LayerDrawable}，{@code PageGlassSurface.apply} 铺的）。
 * 于是整棵子树在第一层就被跳过，
 * {@code APPLY root=MusicLibraryPageView childCount=1} →
 * {@code SKIP LinearLayout bg=LayerDrawable} → <b>零条 TEXT 记录</b>）。
 *
 * <p><b>所以修法不能是「把顺序调一下」</b>：调顺序也改不动一个<b>从没被走到</b>的分支。
 * 正确做法是让<b>本类自己</b>给那一行挑墨色，而且<b>这一步是整页上色的最后一步</b>
 * ——之后再没有任何一处改它的字色。
 *
 * <p><b>层序为什么只有一层</b>：内容区标题<b>直接压在整页那层玻璃上</b>
 * （它自己不画底），底下就是壁纸——壁纸不进合成（它是「底」而不是「一层玻璃」）。
 * 与 {@link MusicLibraryNavRail#adaptiveInk} 同一口径。
 *
 * <p><b>零新增色值</b>：候选墨色一律由 {@link GlassTextInk} 从既有
 * {@code sg_text_primary_*} 双档令牌取；玻璃值经 {@link GlassArea} 取。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包 / 本工程的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibraryTitleInk {

    private MusicLibraryTitleInk() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 给内容区标题挑墨色：<b>按实测面亮度在纯黑 / 纯白里挑</b>。
     *
     * <p><b>采样按「字占的那一段」</b>：这一行标题的视图横跨整行（{@code match_parent}），
     * 而字只有两个。按整块视图采，量到的是「整行压着什么」，
     * 不是「<b>这两个字</b>压着什么」——
     *
     * <p><b>采不到就按档兜底</b>（纯 JVM 单测、没有壁纸、视频壁纸时）：
     * 挑不出就退回「夜间白字 / 日间黑字」，不抛也不留空——
     * 与 {@link GlassTextInk#primaryOnGlass} 同一口径。
     *
     * @param title 内容区标题；null 时什么都不做
     * @param night true 表示夜间档
     */
    static void apply(View title, boolean night) {
        if (!(title instanceof TextView)) {
            return;
        }
        TextView text = (TextView) title;
        Resources res = text.getResources();
        int[] primary = GlassTextInk.primaryCandidates(res);
        int[] layers = {
                GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0),
        };
        text.setTextColor(GlassTextInk.primaryOnGlass(
                text, night, primary[0], primary[1], layers, text));
    }

    /**
     * 标题那一行现在是什么墨色（自测与诊断用）。
     *
     * @param title 内容区标题；null 时返回 0
     * @return 当前字色（ARGB）
     */
    static int currentColor(View title) {
        return title instanceof TextView ? ((TextView) title).getCurrentTextColor() : 0;
    }

    /**
     * 这一行标题在<b>日间档</b>该压着的候选主文字色（纯黑那一支）。
     *
     * <p>单测用它断言「墨色确实被换成了按实测挑的那一支」，
     * 而不必跑模拟器。
     *
     * @param res 资源表
     * @return 日间档的纯黑主文字色
     */
    static int dayPrimary(Resources res) {
        return res.getColor(R.color.sg_text_primary_day);
    }
}
