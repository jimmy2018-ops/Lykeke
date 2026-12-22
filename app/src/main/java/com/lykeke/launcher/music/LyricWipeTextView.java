package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.LineHeightSpan;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatTextView;

import com.lykeke.launcher.R;

import java.util.List;

/**
 * 歌词擦除高亮文本。
 *
 * <p><b>两条互斥的擦除路径</b>：
 * <ol>
 *   <li><b>整行擦除</b>（{@link #setProgress(float)}）：横向
 *       {@link LinearGradient}，已唱部分高亮、未唱部分暗色，播放时只平移渐变矩阵
 *       —— 不重新创建 Shader，也不每帧 invalidate 整段文字，老车机上比 ClipDrawable 方案省一次全页重绘。</li>
 *   <li><b>按字擦除</b>（{@link #setWords(List, long)}）：有逐字时间戳时，
 *       高亮跟着<b>字</b>走——唱到哪个字就亮到哪个字。</li>
 * </ol>
 * 两条路互斥：走哪条由调用方按「这一行有没有逐字数据」决定。
 * <b>没有逐字数据时整行擦除的行为一个字都没改</b>（渐变矩阵的平移量、钳制规则、
 * 跳过无效 invalidate 的判据全部照旧）。
 *
 * <p>API 19 兼容：不用 {@code android.graphics.BlendMode}、
 * 不用硬件加速专属 API；渐变平移靠 {@link Matrix#setTranslate(float, float)}。
 *
 * <p>生命周期：onDetachedFromWindow 里把 Shader 从 Paint 上摘掉并置空引用，
 * 避免 View 被复用/缓存时 Paint 持有已废弃的 Shader。
 */
public class LyricWipeTextView extends AppCompatTextView {

    /** 已唱部分（高亮）颜色；默认值在 {@link #init()} 里从令牌解出。 */
    private int litColor;
    /** 未唱部分（暗）颜色；默认值同样在 {@link #init()} 里从令牌解出。 */
    private int dimColor;

    private LinearGradient gradient;
    private final Matrix shaderMatrix = new Matrix();

    /** 当前进度，0~1。 */
    private float progress;
    /** 上一次应用的进度，用于跳过无效 invalidate。 */
    private float appliedProgress = -1f;
    /** 文字宽度，onSizeChanged 时刷新。 */
    private float textWidth;

    /** 目标行高像素；{@code <= 0} 表示不做行高约束。 */
    private int lineHeightPx;

    /** 现在走的是不是「按字擦除」这条路。 */
    private boolean wordMode;
    /** 按字擦除时上一次亮到的字数；-1 表示还没应用过。 */
    private int appliedLitChars = -1;

    public LyricWipeTextView(Context context) {
        super(context);
        init();
    }

    public LyricWipeTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LyricWipeTextView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        // 已唱高亮取既有色板的主文字令牌；未上 Shader 时先用它当纯色兜底，避免歌词行看不见
        litColor = getResources().getColor(R.color.lyric_lit_default);
        // 未唱部分：40% 灰（令牌 lyric_dim）。在这里取一次存成字段，不在 onDraw 里查资源
        dimColor = getResources().getColor(R.color.lyric_dim);
        setTextColor(litColor);
    }

    /** 设置已唱 / 未唱两档颜色，并重建渐变。 */
    public void setWipeColors(int lit, int dim) {
        this.litColor = lit;
        this.dimColor = dim;
        gradient = null;
        appliedProgress = -1f;
        // 按字擦除时高亮的颜色是**盖在 Span 里**的，换色必须重盖一次，
        // 否则换档之后字还是旧的颜色。
        if (wordMode) {
            applyWordHighlight(appliedLitChars);
            return;
        }
        requestLayout();
        invalidate();
    }

    /**
     * 设置播放进度（<b>整行擦除</b>）。
     *
     * <p><b>没有逐字数据时，行为与加逐字之前逐像素一致</b>：渐变矩阵的平移量、
     * 钳制规则、跳过无效 invalidate 的判据全部照旧，一个字节都没改。
     *
     * <p>走按字擦除的那一路时，本方法先把那套 Span 撤掉、退回整行擦除——
     * 两条路互斥，不撤的话暗色会被渐变再盖一层，读不出来。
     *
     * @param p 0~1；越界会被钳制到 [0,1]
     */
    public void setProgress(float p) {
        if (wordMode) {
            clearWordMode();
        }
        float clamped = p;
        if (clamped < 0f) {
            clamped = 0f;
        } else if (clamped > 1f) {
            clamped = 1f;
        }
        if (clamped == appliedProgress) {
            return;
        }
        progress = clamped;
        appliedProgress = clamped;
        if (gradient != null && textWidth > 0f) {
            // 只平移渐变，不动文字内容
            shaderMatrix.setTranslate(-textWidth * (1f - clamped), 0f);
            gradient.setLocalMatrix(shaderMatrix);
        }
        invalidate();
    }

    /** 当前进度（已钳制）。 */
    public float getProgress() {
        return progress;
    }

    // ---------------- 按字擦除（增强 LRC / KRC 的逐字时间戳） ----------------

    /**
     * 按字推进的擦除：唱到哪个字就亮到哪个字。
     *
     * <p><b>为什么要有这一条</b>：整行擦除只回答「唱到这一行的百分之几」，
     * 唱到<b>哪个字</b>看不出来。逐字时间戳（{@code <起始,时长,0>}）在场时，
     * 高亮就该跟着字走。
     *
     * <p><b>怎么亮</b>：一个字在它的起始时刻一到就整字变亮（不做「半个字亮一半暗」
     * ——半个字没法上色，硬切会看着像破碎）。整行的底色是未唱档（暗），
     * 已唱段盖一枚 {@link ForegroundColorSpan}。
     *
     * <p><b>什么时候才真的换</b>：亮到的字数变了才重盖一次 Span
     * （一个字唱完才变一次，一行大约十次），
     * 没变就直接返回——不为同一个边界反复重排文字。
     *
     * @param words      字级时间表（绝对毫秒）；null / 空表时退回整行擦除
     * @param positionMs 当前播放位置（绝对毫秒）
     */
    public void setWords(List<LyricWord> words, long positionMs) {
        if (words == null || words.isEmpty()) {
            // 没有逐字数据：退回整行擦除（调用方随后会调 setProgress）
            clearWordMode();
            return;
        }
        int litChars = LyricWordTimeline.litCharCount(words, positionMs);
        if (wordMode && litChars == appliedLitChars) {
            return;
        }
        wordMode = true;
        applyWordHighlight(litChars);
    }

    /**
     * 盖一次高亮 Span：前 {@code litChars} 个字亮，其余暗。
     *
     * <p><b>为什么要重设整段文本</b>：{@code TextView} 可能把 {@link Spannable}
     * 拷一份再挂上去（它要防着「上一次的文本被后来的改动影响」），
     * 所以在原来那个对象上改 Span 不一定看得见。
     * 每次都重设一次，看到的就是改完之后的那一份。
     */
    private void applyWordHighlight(int litChars) {
        CharSequence text = getText();
        if (text == null || text.length() == 0) {
            // 文本还没挂上：什么都不做，**也不记 appliedLitChars**——
            // 记了就等于「已经盖过了」，下一次 setWords 会跳过重盖，
            // 新句子的第一个字就永远不亮。
            return;
        }
        appliedLitChars = litChars;
        Spannable spannable = text instanceof Spannable
                ? (Spannable) text : new SpannableString(text);
        removeWordSpans(spannable);
        if (litChars > 0) {
            spannable.setSpan(new ForegroundColorSpan(litColor), 0,
                    Math.min(litChars, spannable.length()),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        // 底色是未唱档（暗）：已唱段由 Span 盖成亮色。
        setTextColor(dimColor);
        super.setText(spannable, BufferType.SPANNABLE);
        applyLineHeightSpan();
        // 按字擦除不再走渐变：两条路互斥
        if (gradient != null) {
            getPaint().setShader(null);
            gradient = null;
        }
        invalidate();
    }

    /** 撤掉按字擦除：Span 摘掉、字色退回亮色、渐变交回下一次 onDraw 重建。 */
    private void clearWordMode() {
        if (!wordMode) {
            return;
        }
        wordMode = false;
        appliedLitChars = -1;
        CharSequence text = getText();
        if (text instanceof Spannable) {
            Spannable spannable = (Spannable) text;
            removeWordSpans(spannable);
            super.setText(spannable, BufferType.SPANNABLE);
            // 行高 Span 必须重挂：上面那次 super.setText 绕过了本类的 setText 重写，
            // 而 TextView 挂新文本时会把旧 Span 一起换掉——不补挂，行高就散了。
            applyLineHeightSpan();
        }
        setTextColor(litColor);
        gradient = null;
        invalidate();
    }

    /** 摘掉所有逐字高亮 Span（避免叠加上一次的边界）。 */
    private static void removeWordSpans(Spannable spannable) {
        ForegroundColorSpan[] old = spannable.getSpans(0, spannable.length(),
                ForegroundColorSpan.class);
        for (ForegroundColorSpan span : old) {
            spannable.removeSpan(span);
        }
    }

    /**
     * 固定歌词行高，切歌换行时整块文字不再上下跳。
     *
     * <p>行高由调用方（{@code MusicPageView}）从相邻两行歌词的实际行高量出来传入，
     * 不引入新的 dimens：三行文字本来就该一样高，量已有的一行比另配一个数值更不容易落后于主题。
     * 后续每次 {@link #setText(CharSequence, BufferType)} 都会重新挂一次，
     * 否则歌词一换行 Span 就随旧文本一起没了。
     *
     * @param px 目标行高像素；{@code <= 0} 表示关闭约束（量不到行高时的退化路径）
     */
    public void setLineHeightPx(int px) {
        this.lineHeightPx = px;
        applyLineHeightSpan();
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        super.setText(text, type);
        // 换行后必须重挂：TextView 会把文本拷成新的 Spannable，旧 Span 不保证跟过来
        applyLineHeightSpan();
        // 换了文本 = 换了新的一句：上一次盖的高亮边界已经不对了，
        // 必须让下一次 setWords 重新盖一次（否则新句子的第一个字不会亮）。
        appliedLitChars = -1;
    }

    /**
     * 把行高 Span 同步到当前文本。
     *
     * <p>文本还不是 {@link Spannable} 时包一层，再走 {@code super.setText} 设回去
     * ——用 super 而不是 {@link #setText(CharSequence, BufferType)}，避免又绕回本方法。
     */
    private void applyLineHeightSpan() {
        CharSequence text = getText();
        if (!(text instanceof Spannable)) {
            if (lineHeightPx <= 0 || text == null || text.length() == 0) {
                return;
            }
            Spannable wrapper = new SpannableString(text);
            putSpan(wrapper);
            super.setText(wrapper, BufferType.SPANNABLE);
            requestLayout();
            invalidate();
            return;
        }
        Spannable spannable = (Spannable) text;
        boolean hadSpan = removeLineHeightSpans(spannable);
        boolean added = putSpan(spannable);
        if (hadSpan || added) {
            requestLayout();
            invalidate();
        }
    }

    /** 原地挂 Span；文本为空或未启用时不挂，返回是否真的挂上了。 */
    private boolean putSpan(Spannable spannable) {
        if (lineHeightPx <= 0 || spannable.length() == 0) {
            return false;
        }
        spannable.setSpan(new EqualLineHeightSpan(lineHeightPx), 0, spannable.length(),
                Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
        return true;
    }

    /** 摘掉所有旧行高 Span；返回是否摘到了东西。叠加会放大行高，必须保持最多一个。 */
    private static boolean removeLineHeightSpans(Spannable spannable) {
        LineHeightSpan[] old = spannable.getSpans(0, spannable.length(), LineHeightSpan.class);
        for (LineHeightSpan span : old) {
            spannable.removeSpan(span);
        }
        return old.length > 0;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        textWidth = w;
        gradient = null;
        appliedProgress = -1f;
        // 按字擦除时 Paint 上不该留着旧的渐变：尺寸变了那一支渐变也不再对位
        if (wordMode) {
            getPaint().setShader(null);
        }
    }

    @Override
    protected void onDraw(android.graphics.Canvas canvas) {
        ensureGradient();
        super.onDraw(canvas);
    }

    /** 渐变只在文字宽度已知后创建一次，之后只改矩阵。 */
    private void ensureGradient() {
        // 按字擦除时不用渐变：两条路互斥
        if (wordMode) {
            return;
        }
        if (gradient != null || textWidth <= 0f) {
            return;
        }
        gradient = new LinearGradient(0f, 0f, textWidth, 0f,
                new int[]{litColor, litColor, dimColor, dimColor},
                new float[]{0f, 0f, 1f, 1f},
                Shader.TileMode.CLAMP);
        TextPaint paint = getPaint();
        paint.setShader(gradient);
        shaderMatrix.setTranslate(-textWidth * (1f - progress), 0f);
        gradient.setLocalMatrix(shaderMatrix);
    }

    @Override
    protected void onDetachedFromWindow() {
        // 摘掉 Shader：Paint 长期持有渐变对象会随 View 缓存一起泄漏
        TextPaint paint = getPaint();
        if (paint != null) {
            paint.setShader(null);
        }
        gradient = null;
        shaderMatrix.reset();
        appliedProgress = -1f;
        super.onDetachedFromWindow();
    }
}
