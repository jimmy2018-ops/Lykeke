package com.lykeke.launcher.desktop;

import android.content.res.Resources;
import android.graphics.Paint;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>本类存在的唯一理由</b>：Dock 壳（胶囊）已经是用户认可的玻璃基准，
 * 但壳里那几格（应用格 / 温度格 / 风量格 / 媒体格 / 快捷按钮 / 图标槽）
 * 各自散着几处「自己画底」与「自己画焦点框」：
 * <ul>
 *   <li>焦点框宽各写各的：{@code 2.5f}（硬编码 px）/ {@code 1.5f} / {@code 2dp}（呼吸环）三档并存；</li>
 *   <li>重排选中底还有一支<b>遗留的蓝</b>（{@code badge_bg_normal} = {@code #2638BDF8}），
 *       与「全站只有黑白双档」的配色铁律冲突；</li>
 *   <li>焦点环的圆角是 {@code min(w,h) × 0.22} 这个<b>比例值</b>，
 *       换一档屏就换一个圆角——它不是材质参数，是随手写的比例。</li>
 * </ul>
 * 这几处散值就是「Dock 像玻璃、别的地方不像」的另一半原因：
 * <b>壳是玻璃的，壳里的子件却各画各的。</b>
 *
 * <p><b>本类的口径（对齐界面规范.md §12「基准 = Dock」）</b>：
 * <ol>
 *   <li><b>子件常态不画底</b>——Dock 壳已经是玻璃，子件再加一层底就成了两层玻璃。
 *       常态透明是<b>保持现状</b>，不是改动。</li>
 *   <li><b>焦点环宽统一走 {@code glass_focus_width}</b>（1.2dp / 1.6dp / 2dp 三档）
 *       ——与卡片焦点框、与 {@code FocusBreathMotion} 的呼吸环同一支令牌，
 *       呼吸环叠在它上面时两者必须同宽，否则会看到「粗细两圈」。</li>
 *   <li><b>焦点环色统一走 {@code sg_focus_ring_*}</b>（日间纯黑 / 夜间纯白），
 *       <b>不再有蓝</b>。</li>
 *   <li><b>重排选中底统一走 {@code sg_focus_halo_*}</b>（环外反向底），
 *       替掉那支遗留的蓝。</li>
 * </ol>
 *
 * <p><b>分层</b>：纯 UI 取色 / 取尺寸工具，不 import {@code domain} / {@code data} / {@code net}，
 * 不持有 View，不读存储，不判系统版本。
 */
final class DockCellChrome {

    /**
     * 焦点环的圆角系数：<b>0.22</b>（与既有自绘子件一致，本轮不改成别的值）。
     *
     * <p><b>为什么保留这个比例值</b>：它是子件<b>图标槽</b>的形制
     * （一个圆角方块套一个线性图标），不是材质参数。
     * 材质参数是「宽 / 色 / 底」这三项——本类统一的是那三项。
     */
    static final float CORNER_RATIO = 0.22f;

    private DockCellChrome() {
    }

    /**
     * 焦点环宽（px）：走 {@code glass_focus_width}，与卡片焦点框同一支令牌。
     *
     * @param res 资源表；为 null 时返回 0
     * @return 描边宽度（px）
     */
    static float focusStrokePx(Resources res) {
        if (res == null) {
            return 0f;
        }
        return res.getDimension(R.dimen.glass_focus_width);
    }

    /**
     * 焦点环色（按档）：{@code sg_focus_ring_*}——日间纯黑 / 夜间纯白。
     *
     * @param res  资源表；为 null 时返回 0
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    static int focusRingColor(Resources res, int mode) {
        return SoftGlassCardLook.focusColor(res, mode);
    }

    /**
     * 重排选中底色（按档）：{@code sg_focus_halo_*}——焦点环<b>之外</b>那一圈反向底。
     *
     * <p><b>为什么替掉那支蓝</b>：旧值 {@code badge_bg_normal} = {@code #2638BDF8}
     * 是「蓝强调」体系的残留（旧强调蓝 15%），与界面规范 §1.4
     * 「全站仅剩的彩色只在状态四色与空调冷暖色」直接冲突。
     * 选中的语义是「当前项」，当前项就该是<b>墨色</b>（日间黑 / 夜间白）。
     *
     * @param res  资源表；为 null 时返回 0
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    static int selectedBgColor(Resources res, int mode) {
        return SoftGlassCardLook.focusHaloColor(res, mode);
    }

    /**
     * 把焦点环画到一个 {@link Paint} 上：宽一次给齐。
     *
     * <p><b>为什么要收成一处</b>：宽（2.5f 硬编码 px）、色（各自取）、圆角（0.22 比例）
     * 三样凑成一次「画焦点框」的动作，三处各写一遍就会走样——
     * 上一轮就出现过「呼吸环 2dp、自绘环 2.5px、选中描边 1.5px」三档并存。
     *
     * <p><b>色由调用方给</b>：本类只管<b>宽</b>与<b>圆角</b>这两个尺寸参数；
     * 颜色分「既有浅 / 深两档外观」（老色档）与「柔和玻璃 外观」（按档墨色）两条路，
     * 由调用方按自己那一档给过来——本类不替调用方决定走哪条。
     *
     * @param paint     目标画笔（会被置成 STROKE 样式）
     * @param res       资源表；为 null 时不动
     * @param ringColor 焦点环色（调用方按当前外观给）
     */
    static void applyFocusRing(Paint paint, Resources res, int ringColor) {
        if (paint == null || res == null) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(focusStrokePx(res));
        paint.setColor(ringColor);
    }

    /**
     * 子件的圆角半径（px）：{@code min(w, h) × 0.22}。
     *
     * @param width  格宽（px）
     * @param height 格高（px）
     * @return 圆角半径（px）
     */
    static float cornerRadius(float width, float height) {
        return Math.min(width, height) * CORNER_RATIO;
    }

    /**
     * 子件常态的底色：<b>透明</b>。
     *
     * <p><b>为什么常态不画底</b>：Dock 壳已经是玻璃（{@code sg_main_glass_*} + 发丝边），
     * 子件再画一层底就成「玻璃里的玻璃」——那正是「别的地方不像 Dock」的另一种形态：
     * 壳是薄玻璃，子件却是厚玻璃，视觉上分不出主次。
     *
     * @return 平台常量 {@code Color.TRANSPARENT}
     */
    static int idleFillColor() {
        return android.graphics.Color.TRANSPARENT;
    }

    /**
     * 当前是不是夜间档（给「日间白 / 夜间黑」取色用）。
     *
     * @param mode 日夜档
     * @return true 表示夜间档
     */
    static boolean night(int mode) {
        return SoftGlassScheme.night(mode);
    }
}
