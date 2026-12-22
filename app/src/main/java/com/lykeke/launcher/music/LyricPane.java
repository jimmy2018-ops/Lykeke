package com.lykeke.launcher.music;

import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.Collections;
import java.util.List;

/**
 *
 * 歌词的渲染、当前行的擦除进度、<b>歌词为空时那句人话</b>，
 * 加起来是三四十行，与「正在放什么」那条线（封面 / 进度 / 控制）没有交集。
 * 留在页面里只会把 {@code MusicPageView} 顶过 500 行门槛
 * （它开工时已经 496 行纯代码）。
 *
 * <p><b>歌词为空时说什么</b>：旧版当前行显示 {@code no_lyric}（「歌词为空」）——
 * 那是一句系统状态，不是人话：驾驶员看到它不知道是自己下载的版本没带词，
 * 还是车机没取到词。新版说清两件事：
 * <ul>
 *   <li><b>是什么</b>：{@code music_lyric_absent}「这首歌还没有歌词」；</li>
 *   <li><b>怎么办</b>：{@code music_lyric_absent_hint}「换一首带词的歌，歌词会显示在这里」。</li>
 * </ul>
 * 两句都挂在歌词块里（{@code tv_music_page_lyric_hint}），不是留在别的页面上——
 * 右栏因此不会是一片空白（派单 §1.2 第 4 条）。
 *
 * 摆在 680px 高的栏里上下各空 280px（用户原话：「音乐界面怎么那么难看」）。
 * 现在是<b>上两行 / 当前行 / 下两行</b>，每一行占满栏高的一格——
 * 铺开的是**真的歌词**（上一句、下一句都提前看得见），不是拿元素把空处填满。
 *
 * <p><b>行高</b>：五行统一行高，避免切歌换行时整块文字上下跳。
 * 目标行高取五行里最大的那个（当前行是标题档字号、另四行是正文档），
 * 量不到时返回 0，等于不启用。
 *
 * 当前行走「按字推进」的高亮（{@link LyricWipeTextView#setWords}）；
 * 没有逐字数据时走原来的整行擦除（{@link LyricWipeTextView#setProgress}），
 * <b>行为与加逐字之前逐像素一致</b>。
 *
 * 上下键在歌词表里走、确认键跳到选中那一行。
 * 出口是 {@link SeekSink}——本类只说「要跳到第几毫秒」，
 * 真正 seek 由控制器做（界面层不碰播放器）。
 *
 * <p><b>五行的窗口跟着「正在看的那一行」走</b>：没选中时跟着正在唱的那一行；
 * 选中之后跟着选中的那一行。这样「选中的行」永远出现在中间那一格，
 * 焦点框也就永远标在中间那一格——不需要为「选中态」另做一套版式。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class LyricPane {

    /** 歌词反控播放器的出口：跳到指定毫秒。 */
    interface SeekSink {

        /**
         * 跳到指定位置。
         *
         * @param positionMs 目标毫秒
         */
        void onSeekTo(long positionMs);
    }

    /** 五行都不存在时（布局被改坏）本类全程零动作，不抛异常。 */
    private final TextView prev2;
    private final TextView prev;
    private final LyricWipeTextView current;
    private final TextView next;
    private final TextView next2;
    /** 歌词为空时那句人话（默认 GONE）。 */
    private final TextView hint;

    /** 反控播放器的出口；null 时确认键不动作（未接线的安全降级）。 */
    private SeekSink seekSink;
    /** 当前选中的行号；{@link LyricSelection#NONE} 表示没选中。 */
    private int selectedIndex = LyricSelection.NONE;
    /** 当前这一轮渲染用的歌词表（算跳转目标要用）。 */
    private List<LyricLine> lines = Collections.emptyList();

    /**
     * @param root 装得下这五行歌词的容器（一般是音乐页本身）
     */
    LyricPane(View root) {
        this.prev2 = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_lyric_prev2);
        this.prev = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_lyric_prev);
        this.current = root == null ? null
                : (LyricWipeTextView) root.findViewById(R.id.tv_music_page_lyric_current);
        this.next = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_lyric_next);
        this.next2 = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_lyric_next2);
        this.hint = root == null ? null : (TextView) root.findViewById(R.id.tv_music_page_lyric_hint);
        if (current != null) {
            current.setLineHeightPx(lineHeightPx());
            bindSelection();
        }
    }

    /**
     * 把当前行那一格接成「选中站」。
     *
     * <p><b>为什么焦点落在中间那一格</b>：它既是「正在唱的那一句」，
     * 也是「正在挑的那一句」——同一格，不必为选中态另找地方放焦点。
     *
     * <p><b>方向键为什么不在这里接</b>：{@code TextView} 自己不消费
     * {@code DPAD_UP} / {@code DPAD_DOWN}，按键会照常冒到页面，
     * 由 {@link MusicPageView#onKeyDown} 转发给 {@link #onKeyDown(int, KeyEvent)}——
     * 一处判定，不在两个地方各接一遍。
     */
    private void bindSelection() {
        current.setFocusable(true);
        current.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmSelection();
            }
        });
        current.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                onFocusChanged(hasFocus);
            }
        });
    }

    /**
     *
     * @param sink 跳到指定毫秒的出口；null 时确认键不动作
     */
    void setSeekSink(SeekSink sink) {
        this.seekSink = sink;
    }

    /**
     * 五行歌词：上两行 / 当前行（擦除）/ 下两行。
     *
     * @param lines      歌词时间轴；为 null / 空表时按「没有歌词」处理
     * @param positionMs 当前播放位置
     */
    void render(List<LyricLine> lines, int positionMs) {
        render(lines, positionMs, true);
    }

    /**
     * 五行歌词（带「有没有在放」）。
     *
     * 于是右栏说「这首歌还没有歌词」——而左栏同一时刻说的是「点一首歌开始播放」。
     * 两句摆在一起自相矛盾：根本没有「这首歌」，谈不上它有没有词。
     * 没在放时右栏只说一句「从左边挑一首开始放」，不冒充「这首没词」。
     *
     * @param lines      歌词时间轴；null / 空表按「没有歌词」处理
     * @param positionMs 当前播放位置
     * @param hasTrack   当前是否真有一首在放
     */
    void render(List<LyricLine> lines, int positionMs, boolean hasTrack) {
        this.lines = lines == null ? Collections.<LyricLine>emptyList() : lines;
        if (current == null) {
            return;
        }
        if (!hasTrack) {
            renderIdle();
            return;
        }
        if (this.lines.isEmpty()) {
            renderAbsent();
            return;
        }
        int sung = LyricTimeline.indexOf(this.lines, positionMs);
        // 旧写法直接拿 -1 取文本，当前行是空串——屏上只剩「下一行」两句话贴着下半屏，
        // 中间那一格整块空白（实拍：一首 29 秒才出词的歌，起播那一刻就是这样）。
        // 现在把前奏按「第 0 句还没开始唱」处理：当前行就是第 0 句、擦除进度 0，
        // 上下句照常摆——屏上是「马上要唱的这一句」被点亮在中间，而不是一块空白。
        int sungIndex = sung < 0 ? 0 : sung;
        // 选中的那一行一旦被唱到（位置追上它），选中态就交还给「跟着唱」。
        if (selectedIndex != LyricSelection.NONE && selectedIndex <= sungIndex) {
            selectedIndex = LyricSelection.NONE;
            applySelectionLook();
        }
        int focus = selectedIndex == LyricSelection.NONE ? sungIndex : selectedIndex;
        setText(prev2, LyricTimeline.textAt(this.lines, focus - 2));
        setText(prev, LyricTimeline.textAt(this.lines, focus - 1));
        setText(next, LyricTimeline.textAt(this.lines, focus + 1));
        setText(next2, LyricTimeline.textAt(this.lines, focus + 2));
        LyricLine focusLine = focus >= 0 && focus < this.lines.size() ? this.lines.get(focus) : null;
        current.setText(focusLine == null ? "" : focusLine.text);
        current.setVisibility(View.VISIBLE);
        applyWipe(focusLine, focus, positionMs);
        showHint(false);
    }

    /**
     * 刷当前行的高亮：有逐字数据按字推进，没有就整行擦除。
     *
     * <p><b>两条路互斥</b>：{@link LyricWipeTextView} 内部自己保证
     * 走了哪条就把另一条撤掉，这里只决定走哪条。
     *
     * @param focusLine  当前格显示的那一行；可为 null
     * @param focusIndex 那一行在歌词表里的下标
     * @param positionMs 当前播放位置
     */
    private void applyWipe(LyricLine focusLine, int focusIndex, int positionMs) {
        if (focusLine != null && focusLine.hasWords()) {
            current.setWords(focusLine.words, positionMs);
            return;
        }
        current.setProgress(LyricTimeline.progressOf(lines, focusIndex, positionMs));
    }

    /** 还没有任何一首在放：右栏只说「怎么开始」，不说「这首没词」。 */
    private void renderIdle() {
        // 空闲态没有「行」可选：选中态必须清掉，
        // 否则空闲文案会挂着选中底色（界面规范 §8.9.5「选中态只属于有词的页」）。
        selectedIndex = LyricSelection.NONE;
        applySelectionLook();
        setText(prev2, "");
        setText(prev, "");
        setText(next, "");
        setText(next2, "");
        current.setText(R.string.music_lyric_idle);
        current.setVisibility(View.VISIBLE);
        current.setProgress(1f);
        showHint(false);
    }

    /**
     * 歌词为空：当前行说人话，下一行说怎么办。
     *
     * <p>不显示的是「歌词为空」四个字——它不回答用户的任何一个问题。
     */
    private void renderAbsent() {
        setText(prev2, "");
        setText(prev, "");
        setText(next, "");
        setText(next2, "");
        current.setText(R.string.music_lyric_absent);
        current.setVisibility(View.VISIBLE);
        // 整行唱完（progress=1）时不该有「擦除」效果——那会让这句人话被分两截
        current.setProgress(1f);
        showHint(true);
    }

    /** 亮出 / 收起那句「换一首带词的歌」。 */
    private void showHint(boolean visible) {
        if (hint != null) {
            hint.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 改一行歌词的文本；null / 空串视为「这一行没有内容」，整行收起。
     *
     * 歌刚起播时前面没有上一句、后面也没有下两句——那些行虽然文字为空，
     * 却仍然各占 64dp，于是右栏变成「两句词 + 三块空白」，看着比没有歌词还空。
     * 收起来之后剩下的行会重新居中，一屏就两句词也不显得散。
     */
    private static void setText(TextView view, String text) {
        if (view == null) {
            return;
        }
        boolean empty = text == null || text.trim().isEmpty();
        view.setText(empty ? "" : text);
        view.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    /**
     * 五行歌词统一行高：取五行里最大的 {@link TextView#getLineHeight()}。
     *
     * <p>为什么不只量上一行：上一行 / 下一行是正文档，当前行是标题档加粗，
     * 当前行的自然行高大得多。拿正文档当目标会小于当前行的原始行高，
     * 而 {@link EqualLineHeightSpan} 只撑不压，于是每次算出差额 0，功能变成空转。
     * 一律量不到时返回 0，等于不启用。
     */
    private int lineHeightPx() {
        return Math.max(lineHeightOf(current),
                Math.max(Math.max(lineHeightOf(prev), lineHeightOf(prev2)),
                        Math.max(lineHeightOf(next), lineHeightOf(next2))));
    }

    /** 单个视图的行高；null 视为 0。 */
    private static int lineHeightOf(TextView view) {
        return view == null ? 0 : view.getLineHeight();
    }

    /**
     * 按档上色：当前行擦除的双色 + 其余四行的弱文字档。
     *
     * <p>当前行的「已唱」段走当档强调色（界面规范 §8.9「歌词区……当前行
     * {@code sg_accent_*}，其余弱文字档」）。
     *
     * 与上下四行<b>用同一个弱文字色</b>（{@code sg_text_muted}）。夜里 accent 是白、
     * muted 是浅灰，两者只差一档——于是当前行与下一行在屏上<b>一模一样</b>，
     * 驾驶员根本分不出正在唱哪一句（实拍实测：两行像素最亮值都是 {@code #CC}）。
     * 现在当前行的「未唱」段抬到<b>次文字档</b>（比其余四行亮一档），
     * 其余四行仍是弱文字档——「当前行最亮、上下两行依次退后」的层次才立得住。
     *
     * @param accent     当前行「已唱」段的颜色（当档强调色）
     * @param muted      其余四行的弱文字色
     * @param currentDim 当前行「未唱」段的颜色（当档次文字，必须比 {@code muted} 亮一档）
     */
    void setColors(int accent, int muted, int currentDim) {
        // 其余四行压到 muted 的 60%：夜里 muted(#CCCCCC) 与 accent(#FFFFFF) 只差一档，
        // 四行与当前行在屏上几乎一样亮，看不出「正在唱哪一句」。压一档之后
        // 层次是「当前行（白/强调） > 其余四行（灰）」——不新增色值，只改 alpha。
        int others = withAlpha(muted, OTHERS_ALPHA);
        if (prev2 != null) {
            prev2.setTextColor(others);
        }
        if (prev != null) {
            prev.setTextColor(others);
        }
        if (next != null) {
            next.setTextColor(others);
        }
        if (next2 != null) {
            next2.setTextColor(others);
        }
        if (current != null) {
            current.setWipeColors(accent, currentDim);
        }
        if (hint != null) {
            hint.setTextColor(muted);
        }
    }

    /** 按实测背景亮度自适应重挑歌词区主/次/弱墨色（无模糊底时跳过）。 */
    void applyAdaptiveColors(boolean night) {
        TextView anchor = (hint != null && hint.getVisibility() == View.VISIBLE) ? hint : current;
        if (anchor == null || anchor.getResources() == null) {
            return;
        }
        android.content.res.Resources res = anchor.getResources();
        int[] layers = com.lykeke.launcher.ui.GlassTextInk.glassLayers(
                res, night, com.lykeke.launcher.ui.GlassArea.MAIN);
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] secondary = com.lykeke.launcher.ui.GlassTextInk.secondaryCandidates(res);
        int[] muted = com.lykeke.launcher.ui.GlassTextInk.mutedCandidates(res);
        int pInk = com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                anchor, night, primary[0], primary[1], layers, anchor);
        int sInk = com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                anchor, night, secondary[0], secondary[1], primary[0], primary[1], layers, anchor);
        int mInk = com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                anchor, night, muted[0], muted[1], primary[0], primary[1], layers, anchor);
        setColors(pInk, mInk, sInk);
    }

    /** 其余四行的透明度（0~255）：60%，比弱文字档再退一档，让当前行立住。 */
    private static final int OTHERS_ALPHA = 0x99;

    /** 只换 alpha，RGB 一个字节不动（不新增色值）。 */
    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }


    /**
     *
     * <p><b>上下键</b>：在歌词表里移动选中行（两端自指，见 {@link LyricSelection#move}）。
     * <b>确认键</b>：跳到选中那一行（{@code DPAD_CENTER} / {@code ENTER} 都被
     * {@link LyricWipeTextView} 的点击回调接走了，本方法只兜方向键）。
     *
     * <p><b>为什么焦点要落在歌词上</b>：车机有触摸屏，但方向盘只有方控——
     * 不给歌词一个焦点站，方向键就到不了歌词，「选中某行跳过去」这条路径
     * 就没有入口。
     *
     * @param keyCode 键码
     * @param event   事件；null 时当普通按键处理
     * @return true 表示本类消费了这次按键
     */
    boolean onKeyDown(int keyCode, KeyEvent event) {
        if (current == null || !current.isFocused()) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            moveSelection(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            moveSelection(1);
            return true;
        }
        return false;
    }

    /** 上下键：移动选中行。 */
    private void moveSelection(int delta) {
        int next = LyricSelection.move(lines, selectedIndex, delta);
        if (next == LyricSelection.NONE) {
            return;
        }
        selectedIndex = next;
        applySelectionLook();
    }

    /** 确认键：跳到选中那一行。 */
    private void confirmSelection() {
        long target = LyricSelection.seekTargetMs(lines, selectedIndex);
        if (target < 0L || seekSink == null) {
            return;
        }
        seekSink.onSeekTo(target);
    }

    /**
     * 焦点进出歌词块。
     *
     * <p><b>获得焦点</b>：把「正在看的那一行」定在正在唱的那一行——
     * 一进来就与屏上看到的一致，不该凭空跳到别的行。
     *
     * <p><b>失去焦点</b>：清掉选中态，歌词回到「跟着唱」。
     * 留着选中态的话，用户走到别处之后右栏还停在某一句不动，
     * 看着像卡住了。
     */
    private void onFocusChanged(boolean hasFocus) {
        if (!hasFocus) {
            selectedIndex = LyricSelection.NONE;
        }
        applySelectionLook();
    }

    /**
     * 选中态的样子：焦点框走既有令牌（{@code bg_music_btn_*}），
     * <b>不新增色值</b>。
     *
     * <p><b>为什么是 selector</b>：{@code bg_music_btn_day/_night} 自带
     * {@code state_focused} 那一支（2dp 墨环 + 环外反向亮带），
     * 焦点框由平台自己推——本类不另画焦点环。
     *
     * <p><b>为什么没选中时把底撤掉</b>：那一支的常态支是 NAV 玻璃，
     * 一直挂着等于给当前行多加了一层底，界面规范里没有这一层。
     */
    private void applySelectionLook() {
        if (current == null) {
            return;
        }
        boolean selected = selectedIndex != LyricSelection.NONE;
        if (!selected) {
            current.setBackgroundResource(0);
            return;
        }
        int night = com.lykeke.launcher.ui.PageNightMode.mode();
        int drawable = night == 1 ? R.drawable.bg_music_btn_night : R.drawable.bg_music_btn_day;
        current.setBackgroundResource(drawable);
    }

    /**
     * 当前选中的行号（接线与自测用）。
     *
     * @return 行号；没有选中时是 {@link LyricSelection#NONE}
     */
    int selectedIndex() {
        return selectedIndex;
    }
}
