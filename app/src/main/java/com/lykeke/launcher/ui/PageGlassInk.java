package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 *
 * 其他页面都是旧的黑白底色图效果，甚至有些是纯硬玻璃质感来的」。
 * 查出来的根因不是「某几屏忘了做」，而是<b>有两套做法并存</b>：
 *
 * <ol>
 *   <li><b>{@link PageGlassBinder}</b>：铺玻璃（页根 + 布局根两层），跟日夜档重铺。
 *       —— 驾驶模式页 / 定时任务页 / 更新页 / HUD 扫描页 / 应用选择弹层 /
 *       小部件选择弹层 / 壁纸选择页 / 音乐页走这一条；</li>
 *   <li><b>{@code PagePanelStyle.applyPageInset(root, night)}</b>：铺<b>不透明实底</b>
 *       （{@code ThemeColors.background()}，日间浅灰 / 夜间深蓝黑）+ 字色按档。
 *       —— 关于页 / 按键映射页 / 特权页 / 存储清理页 / 释放内存页 / 文件管理页 /
 *       胎压设置页 / 局域网传输页 / 悬浮 Dock 设置页 / 系统设置直达页
 *       走这一条（10 屏）。</li>
 * </ol>
 *
 * <p>第 2 条那一族**没有模糊底、没有折射、没有发丝边**——它是一块纯色板，
 * 读作「旧的黑白底色效果」，正是用户点名的那一半。
 * 第 1 条那一族走的是 {@link PageGlassSurface}：模糊底 + 真位移折射 +
 * 1dp 发丝边 + 顶高光 + 卡面底。
 *
 * <p><b>本类补上那一族缺的最后一样东西：字色</b>。
 * 玻璃底是<b>近透明</b>的（MAIN 区 10.2%，§7 硬上限），字真正压着的是<b>壁纸</b>——
 * 用户自选图，明暗不可控。按档定色（夜间一律白字）等于假设「底一定是暗的」，
 * 实测曲库页空态卡那一行副行只有 <b>1.43:1</b>、标题 <b>2.78:1</b>
 * 所以「底要薄（玻璃要真）」与「字要读得清」必须<b>各归各的判据</b>：
 * 底按规范走，墨色按<b>实测面亮度</b>挑（与桌面卡片主文字同一条链）。
 *
 * <p><b>哪几行字归本管</b>：<b>直接压在整页玻璃上</b>的那些——
 * 标题行、常驻状态行、按键提示行。
 * <b>压在页内面板上的不归本管</b>：那些面板自带底（{@code applySection} 的
 * {@code bg_page_panel_*}），底是不透明的，字色按档走
 * {@link PageTextPalette} 就够；按整页玻璃去挑反而会挑错。
 * 所以本类走树时<b>跳过带底的那一段</b>。
 *
 * <p><b>零新增色值</b>：候选墨色全部来自既有 {@code sg_text_*} 双档令牌
 * （{@link GlassTextInk#primaryCandidates} 等三支），
 * 玻璃值一律经 {@link GlassArea} 取。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包的类，
 * 不 import {@code domain} / {@code data} / {@code net}，不读存储。
 */
public final class PageGlassInk {

    private PageGlassInk() {
    }

    /**
     * 给<b>直接压在整页玻璃上</b>的文字按实测面亮度挑墨色。
     *
     * <p><b>为什么是「整棵视图树」而不是逐个控件</b>：一页里有几十行字，
     * 逐个挑就是几十处判定、几十处会漂开；
     * 树遍历一次、按角色（主 / 次 / 弱）统一挑，是同一条判据的批量版。
     *
     * <p><b>采样按「字真正占的那一段」</b>（{@link GlassTextInk#textRectOf}）：
     * 一行文字的视图可能横跨整行，而<b>字只有那么几个</b>；
     * 按整块采样量到的是「整行压着什么」，不是「这几个字压着什么」。
     *
     * <p><b>采不到就按档兜底</b>（纯 JVM 单测、没有壁纸、视频壁纸时）：
     * 挑不出就退回「夜间白字 / 日间黑字」，不抛也不留空。
     *
     * @param root  页根（整页玻璃就铺在它身上）；null 时什么都不做
     * @param night true 表示夜间档
     */
    public static void apply(View root, boolean night) {
        if (root == null) {
            return;
        }
        Context context = root.getContext();
        if (context == null) {
            return;
        }
        Resources res = root.getResources();
        int[] primary = GlassTextInk.primaryCandidates(res);
        int[] secondary = GlassTextInk.secondaryCandidates(res);
        int[] muted = GlassTextInk.mutedCandidates(res);
        // 字底下压着的那几层（自下而上）：整页玻璃是 MAIN 一层。
        int[] layers = GlassTextInk.glassLayers(res, night, GlassArea.MAIN);
        tint(root, context, night, primary, secondary, muted, layers);
    }

    /**
     * 递归上色：按当前字色属于哪一档<b>角色</b>重新挑墨色。
     *
     * <p><b>角色怎么认</b>：走 {@link PageTextPalette.Palette} 的反查表
     * （{@code fg} / {@code fg_secondary} / {@code muted_fg} 与它们的日间值）——
     * 认得出就按那一档重挑；
     * 认不出（品牌色 / 状态色 / 自定义色）<b>原样保留</b>，
     * 不做「统一成一个色调」的粗暴处理（与 {@link PageTextPalette} 同一口径）。
     */
    private static void tint(View view, Context context, boolean night, int[] primary,
                             int[] secondary, int[] muted, int[] layers) {
        if (view instanceof TextView) {
            repaint((TextView) view, context, night, primary, secondary, muted, layers);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                // **跳过带底的那一段**：那些是页内面板（applySection / applyOpaqueGlassPanel），
                // 底是不透明的，字色按档走 PageTextPalette 就够。
                // 按整页玻璃去挑反而会挑错——面板在日间档是浅底要黑字，
                // 整页玻璃在日间档压着的是白壁纸也可能挑黑字；
                // 到了夜间档，面板是黑底要白字，整页玻璃压着夜景也要白字——
                // 两者碰巧同向时看不出差别，**不同向时就会白字压浅底**。
                if (hasOwnSurface(child)) {
                    continue;
                }
                tint(child, context, night, primary, secondary, muted, layers);
            }
        }
    }

    /**
     * 这一段<b>自带底</b>吗（自带底 = 它的字有自己的底可压，不归整页玻璃管）。
     *
     *
     * <p>改前只判 {@code getBackground() != null}，而 {@link PageGlassSurface#apply}
     * 正是把玻璃底铺在<b>页根与布局根</b>上，于是遍历一开始就在布局根那一层被跳过——
     * 整页一行字都没挑过。
     *
     * 让字重新走自适应。实拍结论：<b>更糟，已回退</b>。
     * 因为本类采的是 {@link BackdropLuminance} 那张<b>未压暗的壁纸模糊图</b>，
     * 而整页玻璃之上通常还压着一层遮罩（最近任务页压在桌面壁纸的左上角亮条上，
     * 采样读到亮面 → 挑黑字）。实测：
     *
     * <table border="1">
     *   <tr><th>版本</th><th>夜档墨色</th><th>压着的底</th><th>读数</th></tr>
     *   <tr><td>改前（本判据原样）</td><td>{@code rgb(26,26,26)}</td>
     *       <td>{@code rgb(13,17,20)}</td><td>约 1.1:1</td></tr>
     *   <tr><td>把整页玻璃排除掉</td><td>{@code rgb(0,0,0)}</td>
     *       <td>{@code rgb(13,17,20)}</td><td>约 1.0:1（更差）</td></tr>
     *   <tr><td>以夜档<b>直接开页</b>（对照）</td><td>{@code rgb(248,250,252)}</td>
     *       <td>{@code rgb(13,17,20)}</td><td>约 18:1</td></tr>
     * </table>
     *
     * <p>结论：这条缺陷的根因在<b>采样没有把遮罩算进去</b>，不在这个判据上。
     * 改采样影响面覆盖全部二级页，本轮不动，登记为待定（见
     *
     * @param view 视图；null 时返回 false
     * @return true 表示这一段自带底，整页玻璃不该去挑它里面的字色
     */
    private static boolean hasOwnSurface(View view) {
        return view != null && view.getBackground() != null;
    }

    /**
     * 给一个 TextView 按角色重挑墨色。
     *
     * <p>主文字：按实测面亮度在纯黑 / 纯白里挑对比度高的那个。
     * 次 / 弱文字：本色够不着 <b>4.5:1</b> 就升级到主文字那一档
     * （与 {@link EmptyStateInk#SECONDARY_MIN_RATIO} 同一个门槛）。
     *
     * <p><b>强调色与状态色原样保留</b>：它们表达的是「这一项是什么状态」，
     * 不是「这套界面长什么样」——换成另一支灰就把状态抹掉了
     * （与 {@link SoftGlassScheme#statusRes} 的分档口径同一理由）。
     */
    private static void repaint(TextView text, Context context, boolean night, int[] primary,
                                int[] secondary, int[] muted, int[] layers) {
        PageTextPalette.Palette palette = PageTextPalette.Palette.from(context);
        if (palette == null) {
            return;
        }
        int role = palette.roleOf(text.getCurrentTextColor());
        int color;
        if (role == PageTextPalette.ROLE_PRIMARY) {
            color = GlassTextInk.primaryOnGlass(
                    text, night, primary[0], primary[1], layers, text);
        } else if (role == PageTextPalette.ROLE_SECONDARY) {
            color = GlassTextInk.mutedInkOnGlass(
                    text, night, secondary[0], secondary[1],
                    primary[0], primary[1], layers, text);
        } else if (role == PageTextPalette.ROLE_MUTED) {
            color = GlassTextInk.mutedInkOnGlass(
                    text, night, muted[0], muted[1],
                    primary[0], primary[1], layers, text);
        } else {
            return;   // 强调色 / 状态色 / 认不出的颜色：原样保留
        }
        text.setTextColor(color);
    }
}
