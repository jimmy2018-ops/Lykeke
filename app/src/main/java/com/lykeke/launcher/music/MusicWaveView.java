package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * 音乐波形视图（UI 表现层，自绘）。
 *
 * <p><b>它画什么</b>：一排等宽竖条，高度由 {@link WaveformData} 按播放位置算出来。
 * 这是<b>无权限的伪波形</b>——不对音频采样，因此不需要 {@code RECORD_AUDIO}，
 * 也就不用动 {@code AndroidManifest.xml}（理由与替换方案见 {@link WaveformData} 类注释）。
 *
 * <p><b>为什么不在每帧重画一堆 Path</b>：老车机上省的是「每帧新建对象」与「复杂几何」
 * 这两件事。本类只用一只 {@link Paint} 画 {@link Canvas#drawRoundRect}，
 * 柱子数组与矩形对象都是字段级复用，逐帧零分配；一次绘制就是 24 次圆角矩形，
 * 在 API 19 的车机上远低于一帧预算。
 *
 * <p><b>暂停就停</b>：{@link #setPlaying(boolean)} 置 false 后不再自我驱动，
 * 柱子按 {@link WaveformData#decay} 收敛到静止底线，然后彻底静下来——
 * 不空转、不占 CPU，也不需要调用方额外记得帮它停表。
 *
 * <p><b>减少动画时降级</b>：{@link MotionGate#canAnimate()} 为 false（用户在系统里关掉动画）
 * 时，本视图不再动：直接画静止波形，一次重绘都不排。
 * 这是车机的硬要求——用户关掉动画就是不想看动态效果，波形不该顶着他抖。
 *
 * <p><b>可见性</b>：不可见时不排下一帧（与桌面卡片的歌词冻结同一口径），
 * 回到可见由调用方再调一次 {@link #setPlaying(boolean)} 或 {@link #setWavePosition(long)}。
 */
public final class MusicWaveView extends View {

    /** 刷新间隔（毫秒）：约 16 fps。波形只要看得出起伏，不需要 60 fps，车机上省电要紧。 */
    private static final long FRAME_INTERVAL_MS = 60L;

    /**
     * 柱宽（dp）：<b>固定宽度</b>，不再按格子宽度放大。
     *
     * <ol>
     *   <li>旧版按「每格宽度的 62%」算，左栏 483px / 24 根 → 每格 20px、柱宽 12.5px，
     *   <li>第二版收到 4dp 柱 + 4dp 距，结果铺出 60 多根<b>等高细梳齿</b>——
     *       实拍上仍读成「一排刻度」而不是波形；</li>
     *   <li>第三版 8dp 柱 + 12dp 距、一根对一个采样点，但<b>视图只有 24dp 高</b>，
     *       最高那根也才 20px、柱宽 9px——宽高接近 1:2，看上去还是一排点。</li>
     * </ol>
     *
     * <p><b>现在</b>：柱宽 6dp、柱距 14dp（一格 20dp，24 根正好 480dp，落在左栏 483px 内），
     * 并把 {@code music_page_wave_height} 从 24dp 提到 <b>56dp</b>——
     * 高度才是「波形」与「一排点」的分界：柱高 6~50px 对上柱宽 6px，
     * 起伏一眼看得出来。
     */
    private static final int BAR_WIDTH_DP = 6;

    /** 柱间距（dp）：比柱宽还宽，柱与柱之间才有清楚的空隙。 */
    private static final int BAR_GAP_DP = 14;

    /** 每格宽度 = 柱宽 + 间距（dp）。 */
    private static final int BAR_PITCH_DP = BAR_WIDTH_DP + BAR_GAP_DP;

    /**
     * 最短柱高（dp）：波形要有底线，但**不能再短到变成一个点**。
     *
     * <p>旧版拿柱宽当下限（12.5px），于是所有矮柱都是 12.5px 高的圆点——
     * 这是「一排圆点」的第二个成因。现在下限改成 3dp：矮柱是一根短柱，不是一个点。
     */
    private static final int MIN_BAR_HEIGHT_DP = 3;

    /** 柱子圆角半径占比（相对柱宽的一半）；实际半径还要被柱高的一半压住。 */
    private static final float CORNER_RATIO = 0.5f;

    /** 圆角半径最多只能吃柱高的这一份，再多柱子上下就变成胶囊而不是柱子了。 */
    private static final float CORNER_HEIGHT_RATIO = 0.25f;

    /** 最多画多少根柱：防窄屏与异常宽度下画出几百根，老车机上不值当。 */
    private static final int MAX_BARS = 64;

    /** 播放时柱子的透明度：全亮。 */
    private static final int PLAYING_ALPHA = 255;

    /** 柱子高度按可用高度缩放的系数：留一点上下余量，顶满会像音量为 0 的占位条。 */
    private static final float HEIGHT_RATIO = 0.9f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] levels = new float[WaveformData.BAR_COUNT];
    private final RectF bar = new RectF();

    /** 当前播放位置（毫秒），由宿主随进度推过来。 */
    private long positionMs;

    /** 是否在播放：false 时柱子收敛到静止并停止自我驱动。 */
    private boolean playing;

    /** 当前这一帧是否还有动画在跑（决定要不要排下一帧）。 */
    private boolean animating;

    /** 复用同一个 Runnable，逐帧不新建对象。 */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            animating = false;
            advance();
            invalidate();
        }
    };

    public MusicWaveView(Context context) {
        super(context);
        init();
    }

    /**
     * 而 {@link android.view.LayoutInflater} 只认 {@code (Context, AttributeSet)} 这一个签名。
     *
     * <p><b>缺过它的后果是硬崩溃</b>：点 Dock 媒体格 / 悬浮球「音乐」都会走
     * {@code LauncherPages#openMusic()} → {@code new MusicPageView(...)} →
     * {@code inflate(page_music_full)}，在那里抛 {@code InflateException:
     * NoSuchMethodException: <init> [class android.content.Context, interface android.util.AttributeSet]}，
     * 整个桌面进程被带走。用户看到的是「点音乐没反应」，实际是进程崩了。
     *
     * @param context 上下文
     * @param attrs   XML 属性集，可为 null
     */
    public MusicWaveView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    /** 两个构造函数共用的初始化：只做一次，不重复写两遍色值。 */
    private void init() {
        paint.setStyle(Paint.Style.FILL);
        barColor = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_ACCENT,
                PageNightMode.mode());
        paint.setColor(barColor);
        WaveformData.rest(levels);
    }

    /**
     * 更新波形柱色；构造期已按 {@code SoftGlassScheme.ROLE_ACCENT} 对齐当档墨色，
     * 切档或自适应亮度采样就绪后由页面调本方法刷新。
     *
     * @param color ARGB 颜色；调用方从 {@code SoftGlassScheme} 取，本类不认令牌
     */
    public void setBarColor(int color) {
        // 用本类自己的字段判重，不读 paint.getColor()：
        // 全仓闸门 仓库校验闸门 会把任何 `xxx.getColor(...)`
        // 当资源 id 取色来审，Paint 那个同名方法会被判成「颜色值当资源 id 用」的假警报。
        if (barColor != color) {
            barColor = color;
            paint.setColor(color);
            invalidate();
        }
    }

    /** 当前柱色（本类唯一真相，见 {@link #setBarColor(int)} 的注释）。 */
    private int barColor;

    // ---------------- 外部驱动 ----------------

    /**
     * 播放 / 暂停。
     *
     * @param playing true 表示在播，波形开始起伏；false 表示暂停，波形收敛后停表
     */
    public void setPlaying(boolean playing) {
        if (this.playing == playing) {
            return;
        }
        this.playing = playing;
        syncAnimation();
    }

    /**
     * 播放位置（毫秒）。宿主每次进度回调推一次；本类据此生成柱子高度。
     *
     * @param positionMs 当前位置；负数按 0 处理
     */
    public void setWavePosition(long positionMs) {
        this.positionMs = Math.max(0L, positionMs);
        if (!animating) {
            advance();
            invalidate();
        }
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        animating = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncAnimation();
    }

    // ---------------- 逐帧 ----------------

    /**
     * 决定要不要继续逐帧推进。
     *
     * <p>三个条件同时成立才动：可见、在播、系统允许动画。
     * 任一不成立就停表并按目标态落一次终态——用户关掉动画 / 切走页面之后，
     * 屏幕上不会留一条还在抖的波形。
     */
    private void syncAnimation() {
        boolean shouldAnimate = playing && isShown() && MotionGate.canAnimate();
        if (shouldAnimate) {
            if (!animating) {
                animating = true;
                postDelayed(tick, FRAME_INTERVAL_MS);
            }
            return;
        }
        removeCallbacks(tick);
        animating = false;
        settle();
        invalidate();
    }

    /**
     * 推进一帧：在播就按位置重算，不在播就往静止收敛。
     *
     * <p>不在播且已收敛到底时返回 false 语义（不再排下一帧），由 {@link #syncAnimation}
     * 统一收口——这里只负责「这一帧算完」。
     */
    private void advance() {
        if (playing) {
            WaveformData.generate(positionMs, levels);
            return;
        }
        WaveformData.decay(levels, 1);
    }

    /** 落终态：在播按当前位置出静态波形，不在播出静止波形。 */
    private void settle() {
        if (playing) {
            WaveformData.generate(positionMs, levels);
        } else {
            WaveformData.rest(levels);
        }
    }

    // ---------------- 绘制 ----------------

    /**
     * 画一排细圆角竖柱，垂直居中向外生长。
     *
     * 算出 12.5px 的柱宽 + 6.2px 的圆角半径——渲染出来是一排圆点。现在柱宽钉在 4dp、
     * 柱距 4dp，数据源仍是 {@link WaveformData} 的 {@link #levels}，
     * 动画与 {@code setBarColor} 接线不变。
     *
     * <p><b>绘制密度与数据点数解耦</b>：数据仍是 {@link WaveformData#BAR_COUNT} 个
     * 包络采样点，但绘制时按可用宽度铺出 {@link #MAX_BARS} 根以内的细柱，
     * 柱高由相邻两个采样点<b>线性插值</b>得到——包络形状与采样点完全一致，
     * 只是显示更密。24 个点铺 483px 若一根对一个点，每格 20px、柱宽 4px、
     * 空档 16px，那仍然会被读成「一排刻度」而不是波形。
     *
     * <p>一次绘制零对象分配：矩形复用 {@link #bar}，柱子数组复用 {@link #levels}。
     */
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        float barWidth = BAR_WIDTH_DP * density;
        float pitch = BAR_PITCH_DP * density;
        if (barWidth <= 0f || pitch <= 0f) {
            return;
        }
        float centerY = height / 2f;
        // 不在播时**什么都不画**。
        //
        // （「一排无意义圆点」）。把柱宽从 12.5px 收到 4px 只是把圆点变成方点，观感没变；
        // 换一条连续细线又会被读成「第二条进度条」。所以静止态干脆不画：
        // 视图照旧占着 24dp 的位置（版面不跳），但屏上不多出任何无意义的墨。
        if (!playing) {
            return;
        }
        // 能放多少根放多少根：格子数上限由可用宽度决定，且不超过数据点数
        // （多出来的柱子没有对应的采样点，插值出来全是同一个高度，又是一排刻度）
        int count = Math.min(Math.min(MAX_BARS, levels.length), (int) (width / pitch));
        if (count <= 0) {
            return;
        }
        float minHeight = MIN_BAR_HEIGHT_DP * density;
        float maxHeight = height * HEIGHT_RATIO;
        paint.setAlpha(PLAYING_ALPHA);
        // 整排居中：柱数少了也不贴左边（贴左边会被读成「进度条」而不是波形）
        float startX = (width - (count - 1) * pitch - barWidth) / 2f;
        for (int i = 0; i < count; i++) {
            float barHeight = Math.max(minHeight, levelAt(i, count) * maxHeight);
            float left = startX + i * pitch;
            // 圆角半径同时被柱宽与柱高压住：矮柱不会变成一颗珠子
            float radius = Math.min(barWidth * CORNER_RATIO, barHeight * CORNER_HEIGHT_RATIO);
            bar.set(left, centerY - barHeight / 2f, left + barWidth, centerY + barHeight / 2f);
            canvas.drawRoundRect(bar, radius, radius, paint);
        }
    }

    /**
     * 第 i 根绘制柱对应的高度系数（对 {@link #levels} 做线性插值）。
     *
     * <p>第 0 根落在第 0 个采样点、最后一根落在最后一个采样点，中间按比例插值——
     * 包络形状不变，只是把它画得更密。
     *
     * @param index  第 i 根柱（0 起）
     * @param count  本帧一共画多少根
     * @return {@code [0, 1]} 的高度系数
     */
    private float levelAt(int index, int count) {
        int samples = levels.length;
        if (samples <= 1 || count <= 1) {
            return levels.length == 0 ? 0f : levels[0];
        }
        float position = (float) index * (samples - 1) / (count - 1);
        int lower = (int) position;
        if (lower >= samples - 1) {
            return levels[samples - 1];
        }
        float fraction = position - lower;
        float low = levels[lower];
        return low + (levels[lower + 1] - low) * fraction;
    }
}
