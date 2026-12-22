package com.lykeke.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * 封面外圈的径向辉光（UI 表现层，自绘）。
 *
 * <p><b>干什么</b>：从封面缩略图采样一个「主色」，再以封面中心为圆心画一圈
 * {@link RadialGradient} 辉光，让封面与背景之间有层次，不至于一块图硬贴在深色桌面上。
 *
 * <p><b>为什么不放 desktop 包</b>：桌面音乐卡（{@code desktop/MusicCardView}）与
 * 全屏歌词页（{@code music/MusicPageView}）都要用同一套辉光，两处不想各写一份。
 * {@code ui} 是两者共同的下层包，且本类只读 {@link Bitmap} 与 {@link View} 的几何，
 * 不碰 domain / data，符合「纯绘制工具放 ui」的既有口径（同 {@code ui/PagePanelStyle}）。
 *
 * <p><b>API 19 可用</b>：{@link Bitmap#createScaledBitmap}、{@link Canvas}、
 * {@link RadialGradient} 均为 API 1 起提供。
 *
 * <p><b>零资源改动</b>：从封面取色，不新增 color 条目；封面缺失时回落到调用方
 * 传入的 accent 主色。
 */
public final class CoverGlowPainter {

    /** 采样网格边长：8×8 够看出主色，又不至于把大图整个解出来。 */
    private static final int SAMPLE_SIZE = 8;

    /** 辉光半径相对封面短边的倍数。 */
    private static final float RADIUS_RATIO = 0.85f;

    /** 辉光起始透明度（0~255）：30% 左右，压得住背景又不糊住封面。 */
    private static final int GLOW_ALPHA = 77;

    /**
     * 不透明 alpha 位，见 {@link #averageOf(int[], int, int)}。
     *
     * <p><b>它不是颜色，不搬 colors.xml</b>：这是位掩码（ARGB 的 A 通道置满），
     * 写成 {@code 0xFF << 24} 表达「把 alpha 拉满」比写一个看起来像纯黑的色值准确——
     * 搬进色板反而会被后来人当成「辉光底色 #000000」误用。
     */
    private static final int OPAQUE = 0xFF << 24;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int fallbackColor;

    /** 当前主色；封面变化时换一次。 */
    private int color;

    /**
     *
     * <p><b>为什么要它</b>：{@code CoverLoader} 每次回调都把同一个 {@link Bitmap} 交过来
     * （切日夜档、重排版式、磁贴从隐藏变可见都会重推一遍），而采样要新建一张 8×8 缩图。
     * 同一张图重复采样在老车机上是白扔掉一次 {@code createScaledBitmap} + 一次 GC。
     * 用<b>引用相等</b>判：同一实例直接复用上次的颜色，换图才重采。
     *
     * <p>持的是弱引用：封面缓存被回收之后本类不该成为它的最后持有者。
     */
    private java.lang.ref.WeakReference<Bitmap> sampledCover;

    /** 着色器按「颜色 + 半径」建一次，两个都不变就复用。 */
    private RadialGradient shader;
    private int shaderColor;
    private float shaderRadius;

    /**
     * @param fallbackColor 封面缺失时的回落色（调用方传 {@code R.color.accent}）
     */
    public CoverGlowPainter(int fallbackColor) {
        this.fallbackColor = fallbackColor;
        this.color = fallbackColor;
        glowPaint.setStyle(Paint.Style.FILL);
    }

    /** 当前主色，供调用方判断是否需要重绘。 */
    public int color() {
        return color;
    }

    /**
     * 有没有真的采到过封面主色（而不是回落色）。
     *
     * 夜间档的回落色是<b>白</b>——一圈 30% 白在纯黑页面上就是一大团灰雾，
     * 把黑胶占位图整个罩住。辉光本来是「从封面采到的颜色往外散」，
     * 没有封面就没有可散的东西，此时应当<b>不画</b>，而不是拿主题色硬顶。
     *
     * <p>本方法只回答「有没有真封面」，画不画由调用方决定——
     * 桌面音乐卡（{@code desktop/MusicCardView}）继续按老口径用回落色画，
     * 那条路径的视觉不受本轮影响。
     *
     * @return true 表示 {@link #color()} 是从真实封面采到的
     */
    public boolean hasSampledCover() {
        return sampledCover != null && sampledCover.get() != null;
    }

    /** 回落色（封面缺失时用的那一个）。 */
    public int fallbackColor() {
        return fallbackColor;
    }

    /**
     *
     * <p>只在「当前主色就是旧回落色」时同步换掉——已经采到封面主色时不能覆盖，
     * 否则每切一次日夜就把专辑配色冲成黑白。
     *
     * @param color 新的回落色（当档墨色）
     */
    public void setFallbackColor(int color) {
        if (fallbackColor == color) {
            return;
        }
        if (this.color == this.fallbackColor) {
            this.color = color;
        }
        this.fallbackColor = color;
        this.shader = null;
    }

    /**
     * 封面换了：重采主色。
     *
     * <p>{@code null} 或零尺寸（加载中 / 加载失败 / 占位图）时回落到 accent 色，
     * 不抛异常、不留上一次的色——否则换歌之后辉光还挂着上一首的颜色。
     *
     * <p>同一个 {@link Bitmap} 实例重复传入时不重采（见 {@link #sampledCover}）。
     *
     * @param cover 封面位图，可为 null
     */
    public void onCoverChanged(Bitmap cover) {
        if (cover != null && isSameAsSampled(cover)) {
            return;                        // 同一张图：颜色与着色器都没变，一次都不动
        }
        color = resolveTint(cover, fallbackColor);
        sampledCover = cover == null ? null : new java.lang.ref.WeakReference<Bitmap>(cover);
        shader = null;
    }

    /** 是不是上一次采样用的那一张图（引用相等；弱引用已失效时算「不是」）。 */
    private boolean isSameAsSampled(Bitmap cover) {
        Bitmap last = sampledCover == null ? null : sampledCover.get();
        return last == cover;
    }

    /**
     * 决定辉光该用哪个颜色（纯函数，零 Android 实例化，供 JVM 单测直接调用）。
     *
     * <p><b>降级口径</b>：封面缺失 / 已回收 / 尺寸非法时一律<b>回落主题强调色</b>，
     * 不返回透明也不抛异常。为什么是主题色而不是透明：透明等于「这张卡没有辉光」，
     * 用户在等待封面加载时会看到一块死板的白卡；主题色至少维持「这是正在播放的那张卡」
     * 的视觉定位，加载完成后自然换成封面的主色。
     *
     * @param cover         封面，可为 null
     * @param fallbackColor 回落色（调用方传主题强调色）
     * @return 不透明颜色；任何异常路径都返回 {@code fallbackColor}
     */
    public static int resolveTint(Bitmap cover, int fallbackColor) {
        return sampleDominantColor(cover, fallbackColor);
    }

    /**
     * 采样封面主色：缩到 {@value #SAMPLE_SIZE}×{@value #SAMPLE_SIZE} 后取平均。
     *
     * <p>缩图而不是全图遍历：封面可能是 1000×1000 的在线大图，全图遍历要几百毫秒，
     * 老车机上足够掉一帧；缩到 8×8 后只有 64 个像素要算。
     *
     * @param cover         封面，可为 null
     * @param fallbackColor 取不到时的回落色
     * @return 不透明主色；任何异常路径都返回 {@code fallbackColor}
     */
    public static int sampleDominantColor(Bitmap cover, int fallbackColor) {
        if (cover == null || cover.isRecycled() || cover.getWidth() <= 0 || cover.getHeight() <= 0) {
            return fallbackColor;
        }
        int count = SAMPLE_SIZE * SAMPLE_SIZE;
        int[] pixels = new int[count];
        try {
            Bitmap small = Bitmap.createScaledBitmap(cover, SAMPLE_SIZE, SAMPLE_SIZE, true);
            if (small == null) {
                return fallbackColor;
            }
            small.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE);
            if (small != cover) {
                small.recycle();
            }
        } catch (OutOfMemoryError | IllegalArgumentException error) {
            return fallbackColor;          // 老车机内存紧或图已坏：不回落到色就算成功
        }
        return averageOf(pixels, count, fallbackColor);
    }

    /**
     * 一组 ARGB 像素的平均色（纯函数，零 Android 依赖，供 JVM 单测直接调用）。
     *
     * <p>只对 RGB 求平均，alpha 一律置为不透明——辉光靠自己的 {@code Paint} 控透明度，
     * 把源图的 alpha 平均进来会让半透明 PNG 算出一圈没颜色的光。
     *
     * <p>不调 {@link Color#rgb}：那是 Android 的静态方法，纯 JVM 单测里被
     * {@code testOptions.unitTests.returnDefaultValues} 打成 0；手工移位既零依赖，
     * 也不用为了测一个平均色去起 Robolectric。
     *
     * @param argb          像素数组，可为 null
     * @param count         有效像素数；{@code <= 0} 时返回 {@code fallbackColor}
     * @param fallbackColor 无有效像素时的回落色
     * @return 不透明平均色
     */
    public static int averageOf(int[] argb, int count, int fallbackColor) {
        if (argb == null || count <= 0) {
            return fallbackColor;
        }
        int valid = Math.min(count, argb.length);
        if (valid <= 0) {
            return fallbackColor;
        }
        long sumR = 0L;
        long sumG = 0L;
        long sumB = 0L;
        for (int i = 0; i < valid; i++) {
            int pixel = argb[i];
            sumR += (pixel >> 16) & 0xFF;
            sumG += (pixel >> 8) & 0xFF;
            sumB += pixel & 0xFF;
        }
        int r = (int) (sumR / valid);
        int g = (int) (sumG / valid);
        int b = (int) (sumB / valid);
        return OPAQUE | (r << 16) | (g << 8) | b;
    }

    /**
     * 以 anchor 中心为圆心画辉光（三参旧口径：anchor 的坐标按它相对父容器的
     * {@code getLeft()/getTop()} 直接当画布坐标）。
     *
     * <p><b>必须在子 View 之前调用</b>：辉光是「封面后面那一层」，调用方要在
     * {@code dispatchDraw} 里<b>先</b>画它、<b>再</b> {@code super.dispatchDraw(canvas)}。
     * 一圈 30% 不透明的绿色糊在唱片表面，看着像「封面发绿」，不像光晕。
     * 这一条写在这里是因为它不能由本类自己保证（本类拿不到 dispatchDraw 的时序）。
     *
     * <p><b>保留这一口径是为了桌面音乐卡那条既有调用点零变化</b>
     * （{@code desktop/MusicCardView} 的封面在父链上累加为零偏移，
     * 三参与五参在这一个调用点上算出同一个圆心）。音乐全屏页不再用它——
     * 封面嵌在多层容器里，父链累加不为零，必须走五参。
     *
     * @param canvas 画布（调用方坐标系）
     * @param anchor 封面视图
     * @param color  主色；传 0 表示用最近一次采到的色
     */
    public void draw(Canvas canvas, View anchor, int color) {
        if (anchor == null) {
            draw(canvas, anchor, color, 0, 0);      // 交给五参的 null guard 统一收口
            return;
        }
        draw(canvas, anchor, color, anchor.getLeft(), anchor.getTop());
    }

    /**
     * 以 anchor 中心为圆心画辉光，anchor 的左上角在画布坐标系里的位置由
     * {@code (originX, originY)} 给出。
     *
     * <p><b>为什么画笔要显式收原点</b>：{@link View#getLeft()} / {@link View#getTop()}
     * 是<b>相对父容器</b>的坐标，而画布是<b>画布持有者</b>的坐标系。封面嵌在
     * 「封面容器 → 正在播放块 → 左栏 → 主体 → 内容层 → 页根」多层容器里时，
     * 直接拿 {@code anchor.getLeft()} 当画布坐标会把辉光整体画高一百多像素
     * 把封面左上角换算到画布持有者的坐标系后传进来——{@code ViewOffset.in} 的返回值
     * <b>已包含 anchor 自己的 left/top</b>，所以这里只加半宽，不再重复加
     * {@code anchor.getLeft()}（否则就是两倍偏移）。
     *
     * @param canvas    画布（调用方坐标系）
     * @param anchor    封面视图
     * @param color     主色；传 0 表示用最近一次采到的色
     * @param originX  anchor 左上角在画布坐标系里的 x
     * @param originY  anchor 左上角在画布坐标系里的 y
     */
    public void draw(Canvas canvas, View anchor, int color, int originX, int originY) {
        if (canvas == null || anchor == null || anchor.getWidth() <= 0 || anchor.getHeight() <= 0) {
            return;
        }
        int tint = color == 0 ? this.color : color;
        float radius = Math.min(anchor.getWidth(), anchor.getHeight()) * RADIUS_RATIO;
        if (radius <= 0f) {
            return;
        }
        float cx = originX + anchor.getWidth() / 2f;
        float cy = originY + anchor.getHeight() / 2f;
        glowPaint.setShader(ensureShader(tint, cx, cy, radius));
        canvas.drawCircle(cx, cy, radius, glowPaint);
    }

    /** 辉光半径像素（供调用方划脏区）。 */
    public static float radiusPx(View anchor) {
        if (anchor == null || anchor.getWidth() <= 0 || anchor.getHeight() <= 0) {
            return 0f;
        }
        return Math.min(anchor.getWidth(), anchor.getHeight()) * RADIUS_RATIO;
    }

    /** 着色器按「颜色 + 圆心 + 半径」建一次；任一变化就重建。 */
    private RadialGradient ensureShader(int tint, float cx, float cy, float radius) {
        boolean same = shader != null && shaderColor == tint
                && Math.abs(shaderRadius - radius) <= 0.5f;
        if (!same) {
            int glow = Color.argb(GLOW_ALPHA, Color.red(tint), Color.green(tint), Color.blue(tint));
            shader = new RadialGradient(cx, cy, radius, glow, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP);
            shaderColor = tint;
            shaderRadius = radius;
        }
        return shader;
    }
}
