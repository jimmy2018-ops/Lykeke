package com.lykeke.launcher.music;

import android.graphics.Paint;
import android.text.style.LineHeightSpan;

/**
 * 把一行文字的行高固定到指定像素（歌词等行高用）。
 *
 * <p>三行歌词原本各自由字体度量决定高度：一行带英文/标点、一行纯中文、
 * 一行全大写，{@code descent - ascent} 各不相同，于是每切一行整块文本就上下跳一次。
 * 这个 Span 把每行的行高钉成同一个值，切行时不再有位移。
 *
 * <p>算法（{@code LineHeightSpan} 的标准用法）：
 * <ol>
 *   <li>先量本行原始高度 {@code origin = descent - ascent}（用系统传入的当前值，
 *       不假设构造时的字体状态——同一段文本可能带着别的 Span 进来）；</li>
 *   <li>目标高度取 {@code max(要求高度, 原始高度)}：只撑不压，压扁会把字裁掉；</li>
 *   <li>多出来的高度上下各分一半，奇数像素的余数给下方，避免逐行累计丢像素；</li>
 *   <li>只改 {@code ascent} / {@code descent}。{@code top} / {@code bottom} 是字体外框，
 *       动它会裁掉超出基线范围的笔画（拼音、下伸部）。</li>
 * </ol>
 *
 * <p>本类不持有 View、不读资源，只依赖 {@code android.graphics.Paint} 与
 * {@code android.text.style.LineHeightSpan}，因此可以在纯 JVM 单测里直接算。
 */
public class EqualLineHeightSpan implements LineHeightSpan {

    /** 目标行高（像素）；{@code <= 0} 表示不启用，{@link #chooseHeight} 直接返回。 */
    private final int heightPx;

    /**
     * @param heightPx 目标行高像素；{@code <= 0} 时本 Span 不做任何修改（退化安全，
     *                 调用方量不到行高时传 0 即可关闭功能）
     */
    public EqualLineHeightSpan(int heightPx) {
        this.heightPx = heightPx;
    }

    /** 目标行高像素，便于调用方比对是否要重建 Span。 */
    public int getHeightPx() {
        return heightPx;
    }

    @Override
    public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int v,
                             Paint.FontMetricsInt fm) {
        // 没有 FontMetrics（理论上不会出现，防御一下）或未启用时不改任何字段
        if (fm == null || heightPx <= 0) {
            return;
        }
        int origin = fm.descent - fm.ascent;
        int target = Math.max(heightPx, origin);
        int delta = target - origin;
        if (delta == 0) {
            return;
        }
        fm.ascent -= delta / 2;
        // 奇数余数给下方：上方取整、下方补足，target 始终能被还原
        fm.descent += delta - delta / 2;
    }
}
