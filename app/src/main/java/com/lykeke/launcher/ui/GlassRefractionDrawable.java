package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.Log;

/**
 *
 * <p><b>它替代的是哪一层</b>：第 160 ~ 202 轮的「边缘折射」沿边走一道亮度斜坡
 * （{@link GlassSpecularDrawable#drawRefraction}），<b>从来没采过背景</b>，
 * 实拍因此是「亮边」而不是「弯折」。本类把那一层换成<b>真的挪像素</b>：
 * 从这张卡压着的那块模糊壁纸上采样，贴边一圈被压缩，
 * 于是边缘的亮度变化来自「背景本身被挤压」，而不是我们叠的亮色。
 *
 * <p><b>为什么用 {@code drawBitmapMesh}</b>：它 API 1 就有、硬件加速画布支持；
 * {@code RenderEffect} 要 31、{@code RuntimeShader} 要 33，四类车机最高只有 28，
 * 那两条路一台都跑不了。网格顶点由 {@link GlassRefraction} 算（纯函数，可 JVM 单测）。
 *
 * <p><b>为什么缓存成一张位图</b>：这张卡压着的背景是<b>静态的</b>（壁纸不随时间动），
 * 几何也只在尺寸变化时才变。网格绘制 + 三通道色散因此只在
 * 「首次绘制 / 尺寸变了 / 圆角变了」时付一次，之后每帧只是一次 {@code drawBitmap}。
 * 每帧重算网格在 IMX6 上不可接受——这是老车机能扛住真折射的关键。
 *
 * <p><b>色散怎么合成</b>：三遍网格各用一张 {@link ColorMatrixColorFilter} 只留一个通道，
 * 后两遍用 {@link PorterDuff.Mode#ADD} 叠上去。全部发生在<b>软件画布</b>上
 * （{@code Canvas(Bitmap)}），ADD 在 API 19 上成立；每帧那一次 {@code drawBitmap}
 * 才落在硬件画布上。
 *
 * <p><b>降级三条</b>（一条都不会崩、不会白块）：
 * <ol>
 *   <li>底图不是 {@link WallpaperRegionDrawable}（视频壁纸 / 还没解码）→ {@link #usable()} 为 false；</li>
 *   <li>{@link GlassRefractionStats} 测出连续超帧预算 → 同上，并记一条日志。</li>
 * </ol>
 * 三种情况下调用方都保留 {@link GlassSpecularDrawable} 那条渐变模拟。
 *
 * <p><b>零新增色值</b>：本类只采样既有壁纸位图，一个色值都不写。
 *
 * 用户报「四个边要有条明显的白色带——别人参考图都没有，显得特别有塑料感」。
 * 本类原来在<b>降级那一支</b>沿四条边整圈画了一道 45% 白的「棱」
 * （{@code drawEdgeGlint}）——那是白带的<b>第二处</b>来源。
 * 现在整段删掉：降级那一支只画「未弯折的壁纸」，
 * 它的边由 {@link GlassSpecularDrawable} 那一层的<b>方向性高光</b>交代
 */
public final class GlassRefractionDrawable extends Drawable {

    private static final String TAG = "GlassRefraction";

    /** 采样源；null 表示这张卡没有可用的模糊壁纸，本层不可用。 */
    private final Bitmap wallpaper;

    /** 采样源矩形（壁纸位图坐标）。 */
    private final Rect source;

    /** 网格密度分档的下限（8 / 12 / 16），构造时按系统版本定死。 */
    private final int baseGrid;

    /** 色散量（0 表示只做位移）。 */
    private final double split;

    /** 圆角半径（px）；胶囊形态由调用方传「高度 ÷ 2」。 */
    private float radius;

    private final Paint blit = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint sample = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** 不色散那一支用的画笔：无滤镜，整通道原样出。 */
    private final Paint plainPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint redPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint greenPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint bluePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final RectF bounds = new RectF();
    private final Rect from = new Rect();
    private final Rect to = new Rect();

    /** 位移向量（卡片局部坐标）；几何不变就不重算。 */
    private float[] offsets;
    /** 三个通道各一份顶点数组（相互只差一个系数）。 */
    private float[] vertsRed;
    private float[] vertsGreen;
    private float[] vertsBlue;

    /** 缓存的结果位图；null 表示还没算或已放弃。 */
    private Bitmap result;

    /**
     *
     * <p>源位图为了给越界的顶点留出真像素，<b>多裁了一圈边</b>；
     * 网格在那个坐标系里算，合成后再裁回卡片那一块。
     */
    private int cropOffsetX;
    private int cropOffsetY;

    /** 本次裁剪是不是带了边（没带时偏移为 0，合成后不必再裁）。 */
    private boolean cropHasMargin;

    /** 缓存对应的几何。 */
    private int cachedWidth;
    private int cachedHeight;
    private float cachedRadius = -1f;

    /** 已放弃（内存不够 / 被降级）：此后恒画不出东西，调用方走渐变模拟。 */
    private boolean abandoned;

    /** 降级那条分支有没有记过日志（日志只记一次，不每帧刷）。 */
    private boolean degradedLogged;

    /**
     *
     * 唯一的硬证据是<b>同一屏两张 raw 截图的逐像素差</b>——一张有折射、
     * 一张临时摘掉折射层。摘掉之后必须<b>让那一屏重画一次</b>，
     * 而折射层是 {@code LayerDrawable} 里的<b>一层</b>，外面没有人能直接找到它。
     *
     * <p><b>为什么用弱引用</b>：这张表是<b>强引用</b>就会把每一块玻璃的位图钉住不回收——
     * 不能转头又钉一个。弱引用 + 遍历时判空是这里唯一安全的形态。
     */
    private static final java.util.List<java.lang.ref.WeakReference<GlassRefractionDrawable>> LIVE =
            new java.util.ArrayList<java.lang.ref.WeakReference<GlassRefractionDrawable>>();

    /** 登记一个活着的折射层（构造时调一次）。 */
    private void registerLive() {
        synchronized (LIVE) {
            LIVE.add(new java.lang.ref.WeakReference<GlassRefractionDrawable>(this));
        }
    }

    /**
     *
     * <p>配合 {@link GlassRefractionStats#setSuspended(boolean)} 用：
     * 先挂起折射层，再调本方法，那些层就会在下一帧走「未弯折」那一支；
     * 反过来也一样。取证脚本因此能拍到<b>同一屏、同一时刻、只差折射层</b>的两张图。
     *
     * @return 本次成功失效的层数
     */
    public static int invalidateAll() {
        java.util.ArrayList<GlassRefractionDrawable> alive =
                new java.util.ArrayList<GlassRefractionDrawable>();
        synchronized (LIVE) {
            for (java.lang.ref.WeakReference<GlassRefractionDrawable> ref : LIVE) {
                GlassRefractionDrawable drawable = ref.get();
                if (drawable != null) {
                    alive.add(drawable);
                }
            }
        }
        for (GlassRefractionDrawable drawable : alive) {
            drawable.invalidateSelf();
        }
        return alive.size();
    }

    /**
     *
     * @return 弱引用还指得到对象的层数
     */
    public static int liveCount() {
        int count = 0;
        synchronized (LIVE) {
            for (java.lang.ref.WeakReference<GlassRefractionDrawable> ref : LIVE) {
                if (ref.get() != null) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 建一份真折射层。
     *
     * @param radius 圆角半径（px）；胶囊传高度 ÷ 2
     * @param sdkInt 系统版本（由能力门传进来，本类不读 {@code Build}）
     * @param base   这张卡压着的那块模糊壁纸；不是 {@link WallpaperRegionDrawable} 时本层不可用
     */
    public GlassRefractionDrawable(float radius, int sdkInt, Drawable base) {
        this(radius, GlassRefraction.gridFor(sdkInt), GlassRefraction.splitFor(sdkInt), base);
    }

    /**
     * 全参构造（{@link ConstantState} 复原用）。
     *
     * @param radius   圆角半径（px）
     * @param baseGrid 网格下限
     * @param split    色散量
     * @param base     采样源
     */
    private GlassRefractionDrawable(float radius, int baseGrid, double split, Drawable base) {
        this.radius = Math.max(0f, radius);
        this.baseGrid = baseGrid;
        this.split = split;
        if (base instanceof WallpaperRegionDrawable) {
            WallpaperRegionDrawable region = (WallpaperRegionDrawable) base;
            this.wallpaper = region.bitmap();
            this.source = new Rect(region.source());
        } else {
            this.wallpaper = null;
            this.source = null;
        }
        redPaint.setColorFilter(channelFilter(1f, 0f, 0f));
        greenPaint.setColorFilter(channelFilter(0f, 1f, 0f));
        bluePaint.setColorFilter(channelFilter(0f, 0f, 1f));
        // 三遍画的是同一块区域、各只带一个通道。若靠 Xfermode 在**同一张位图**上叠，
        // API 19 的软件渲染路径不认它——结果仍是「后一遍整片覆盖前一遍」，
        // 红 / 蓝通道空空、卡片整块泛绿。
        // 现在三遍各画到**自己的一张位图**（默认 SRC_OVER 就够，因为每张都是空的），
        // 再由 {@link #mergeChannels} 在整数数组上拼回完整色。
        registerLive();
    }

    /**
     * 本层能不能真的画（底图可用且没被降级）。
     *
     * @return true 表示可画；false 时调用方保留渐变模拟
     */
    public boolean usable() {
        return !abandoned && wallpaper != null && !wallpaper.isRecycled() && source != null;
    }

    /**
     * 换圆角（Dock 高度换档时胶囊圆角跟着变）。
     *
     * @param next 新半径（px）
     */
    public void setRadius(float next) {
        float wanted = Math.max(0f, next);
        if (Math.abs(wanted - radius) < 0.5f) {
            return;
        }
        radius = wanted;
        invalidateSelf();
    }

    /** 当前色散量（取证与单测读）。 */
    public double dispersion() {
        return split;
    }

    /** 当前网格下限（取证与单测读）。 */
    public int baseGrid() {
        return baseGrid;
    }

    /**
     * 只保留一个通道的色彩矩阵滤镜。
     *
     * @param r 红行权重（1 = 保留，0 = 抹掉）
     * @param g 绿行权重
     * @param b 蓝行权重
     * @return 色彩滤镜
     */
    private static ColorMatrixColorFilter channelFilter(float r, float g, float b) {
        return new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                r, 0, 0, 0, 0,
                0, g, 0, 0, 0,
                0, 0, b, 0, 0,
                0, 0, 0, 0, 255
        }));
    }

    @Override
    protected void onBoundsChange(Rect b) {
        bounds.set(b);
        clip.reset();
        float r = effectiveRadius(b.width(), b.height());
        clip.addRoundRect(bounds, r, r, Path.Direction.CW);
        updateSampleBox(b.width(), b.height());
    }

    /** 算好「壁纸的哪一块 → 卡片整块」这个映射（退化画法与裁剪都用它）。 */
    private void updateSampleBox(int width, int height) {
        if (wallpaper == null || source == null || width <= 0 || height <= 0) {
            from.setEmpty();
            to.setEmpty();
            return;
        }
        from.set(Math.max(0, source.left), Math.max(0, source.top),
                Math.min(wallpaper.getWidth(), source.right),
                Math.min(wallpaper.getHeight(), source.bottom));
        to.set(0, 0, width, height);
    }

    /** 圆角半径：钳到短边的一半。 */
    private float effectiveRadius(int width, int height) {
        return Math.max(0f, Math.min(radius, Math.min(width, height) / 2f));
    }

    @Override
    public void draw(Canvas canvas) {
        if (bounds.isEmpty() || !usable()) {
            return;
        }
        if (!GlassRefractionStats.enabled()) {
            // 降级闸已经翻成关闭：把缓存直接扔掉，**这一帧就画退化画法**。
            //
            // **为什么必须每帧查、且必须丢缓存**：降级是运行中发生的
            // （连续超帧预算），已经贴在视图上的 drawable 不会因此被重建。
            // 只 `return` 不画的话，上一帧的折射结果还留在屏幕上，
            // falling back，截图与降级前<b>逐像素相同</b>）。
            // 现在丢缓存 + 画退化画法，降级那一刻画面立刻回到「未被弯折的背景」，
            //
            // （{@code enabled()} 同时看 degraded 与 suspended），
            // 所以 A/B 对照拍出来的「摘掉折射」那张图，与「降级」那张图
            // 走的是完全相同的绘制分支——对照才有意义。
            dropResult();
            GlassFrameMeter.install();
            drawPlain(canvas);
            if (!degradedLogged) {
                degradedLogged = true;
                //
                // 改前这两件事共用一句 `degraded: ...`——但它们**成因完全不同**：
                // · 挂起 = 取证脚本主动发广播摘掉折射层（`GlassStateProbeReceiver` 的 suspend）；
                // · 降级 = 降级闸判这台机器扛不住（`GlassRefractionStats#note` 返回 true）。
                //
                // 共用一句的代价是**验收判据失效**：派单要求「logcat 里 `degraded` 出现 0 次」，
                // `GLASSSUSPEND suspend=1` 之后同一毫秒内——那是取证 A/B 自己开的，
                // 跟「这台机器扛不扛得住」毫无关系。
                //
                // 现在分成两条：真降级由 `GlassFrameMeter#flush` 打（那里才知道闸翻了），
                // 挂起由这里打。验收时 `degraded` 出现 0 次**才有意义**。
                Log.w(TAG, "suspended (evidence switch): drawing plain (un-bent) backdrop");
            }
            return;
        }
        long start = System.nanoTime();
        GlassFrameMeter.install();
        if (!ensureResult()) {
            // 重算失败（内存不够 / OOM）：仍要画出「未被弯折的那块背景」，
            // 否则这一层在 LayerDrawable 里就是个洞——卡片底下会直接透出桌面。
            drawPlain(canvas);
            GlassFrameMeter.record(System.nanoTime() - start);
            return;
        }
        int save = canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmap(result, bounds.left, bounds.top, blit);
        canvas.restoreToCount(save);
        //
        // **为什么要有这一格**：改前只看得到「画出来好不好看」，答不出
        // 「这一帧走的是哪条分支」。有了它，取证时能分清三种长得一样的失败：
        // ① 折射层压根没建出来（底不是共享模糊位图 / 能力门挡）；
        // ② 建出来了但被降级闸关掉（画的是未弯折的底）；
        // ③ 建了也画了，但位移太弱看着像半玻璃。
        GlassRefractionStats.countFrameBent();
        // 把「本块本帧花了多久」交给逐帧计量：它按帧累加，
        // 一屏十几块各 2~3ms 会被正确算成「这一帧玻璃占了 30ms」。
        // **不在这里判超预算**——单块永远判不出整帧（见 GlassFrameMeter 类注释）。
        GlassFrameMeter.record(System.nanoTime() - start);
    }

    /** 扔掉缓存的结果位图（降级时用，降级是终局所以不会再有下一次重算）。 */
    private void dropResult() {
        if (result != null && !result.isRecycled()) {
            result.recycle();
        }
        result = null;
        cachedWidth = 0;
        cachedHeight = 0;
    }

    /**
     * 退化画法：直接从壁纸那块采样，不位移（圆角仍裁）。
     *
     *
     * <p>那一层是<b>沿四条边整圈</b>画的「外沿亮（45% 白）→ 往里转暗」的带子——
     * （第一处是 {@code GlassSpecularDrawable#drawBevel} 里那道棱线，
     * 第三处是 {@code GlassSpecularDrawable#drawRefraction} 的亮色内圈）。
     *
     * <p><b>为什么降级时也不保留</b>：降级是<b>兜底</b>，不是「退化成没有玻璃」；
     * 但兜底<b>不许</b>换一种材质。降级这一支画的是「未弯折的壁纸」，
     * 它的边照样靠<b>方向性高光</b>交代（{@link GlassSpecularDrawable} 那一层
     * 参考实现的降级路径同样没有整圈白带。
     */
    private void drawPlain(Canvas canvas) {
        if (from.width() <= 0 || from.height() <= 0) {
            return;
        }
        int originX = Math.round(bounds.left);
        int originY = Math.round(bounds.top);
        to.offset(originX, originY);
        int save = canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmap(wallpaper, from, to, sample);
        canvas.restoreToCount(save);
        to.offset(-originX, -originY);
    }

    /**
     * 确保结果位图就绪（必要时重算一次）。
     *
     * @return true 表示可以画；false 表示已放弃
     */
    private boolean ensureResult() {
        int width = Math.round(bounds.width());
        int height = Math.round(bounds.height());
        if (width <= 0 || height <= 0) {
            return false;
        }
        return result != null && cachedWidth == width && cachedHeight == height
                || rebuild(width, height);
    }

    /** 重算一次：裁底 → 三通道网格合成。 */
    private boolean rebuild(int width, int height) {
        Bitmap cropped = cropWallpaper(width, height);
        Bitmap next = cropped == null ? null : composite(cropped, width, height);
        if (cropped != null) {
            cropped.recycle();
        }
        if (next == null) {
            // 分配不出来（OOM）就不再试：换一台内存更松的车机也不会变好，
            // 而每次重绘再试一次只会把主线程拖进 OOM 循环。
            Log.w(TAG, "region bitmap alloc failed " + width + "x" + height
                    + ", falling back to gradient specular");
            abandoned = true;
            return false;
        }
        publish(next, width, height);
        return true;
    }

    /**
     * 从壁纸位图上裁出这张卡的那一块，放大到卡片尺寸<b>再多一圈边</b>。
     *
     * 网格把贴边那一圈顶点<b>往外推</b>，推出去的顶点落在源位图<b>外面</b>——
     * 那些像素采样到<b>透明</b>。
     * {@link #mergeChannels} 又把 alpha 强行填成 {@code 0xFF}，
     * 于是「透明」变成<b>不透明的黑</b>：整块玻璃外圈是一条黑边。
     *
     * 摘掉折射那一侧 lum 0.22~0.41，开着折射那一侧 0.056——<b>差了近 5 倍</b>。
     * 「液态玻璃现在看着只是模糊 + 半透明」。
     *
     * <p><b>修法</b>：裁的时候<b>多裁一圈边</b>（宽度 = 最大位移量），
     * 网格顶点的采样点就<b>永远落在真实像素上</b>，透明像素一个都不会出现。
     * 这一圈多出来的边在合成后<b>被裁掉</b>（{@link #composite} 只取卡片那一块）。
     *
     * @param width  卡片宽
     * @param height 卡片高
     * @return 裁好的位图（含边）；取不到区域或分配失败时返回 null
     */
    private Bitmap cropWallpaper(int width, int height) {
        if (from.width() <= 0 || from.height() <= 0) {
            return null;
        }
        int margin = marginFor(width, height);
        // 源矩形要往外扩一圈；扩出位图的部分按「贴着位图边」处理（不能越界）。
        int srcLeft = Math.max(0, from.left - margin);
        int srcTop = Math.max(0, from.top - margin);
        int srcRight = Math.min(wallpaper.getWidth(), from.right + margin);
        int srcBottom = Math.min(wallpaper.getHeight(), from.bottom + margin);
        int srcWidth = srcRight - srcLeft;
        int srcHeight = srcBottom - srcTop;
        if (srcWidth <= 0 || srcHeight <= 0) {
            return null;
        }
        Bitmap cropped = allocate(srcWidth, srcHeight);
        if (cropped == null) {
            return null;
        }
        Rect source = new Rect(srcLeft, srcTop, srcRight, srcBottom);
        Rect dest = new Rect(0, 0, srcWidth, srcHeight);
        new Canvas(cropped).drawBitmap(wallpaper, source, dest, sample);
        // 记下这块「带边的源」里，卡片那一块的左上角在哪儿（供合成时裁回）。
        //
        // **注意**：扩出去的边只有一边够宽时（比如卡片贴着位图边缘），
        // 实际偏移不等于 margin——这里按<b>实际裁到哪儿</b>算，
        // 否则网格的顶点会落在卡片那一块的左边，整块内容就偏了。
        cropOffsetX = from.left - srcLeft;
        cropOffsetY = from.top - srcTop;
        cropHasMargin = true;
        return cropped;
    }

    /**
     * 这一圈边要多宽（px）：<b>最大位移量</b>，再多一点余量。
     *
     * <p>最大位移 = {@code EDGE_AMOUNT × rim}，色散那一档还要再乘
     * {@code 1 + split}（红通道伸得最远）。
     */
    private int marginFor(int width, int height) {
        int rim = GlassRefraction.rimWidth(width, height);
        double amount = GlassRefraction.EDGE_AMOUNT * rim * (1.0 + split);
        return (int) Math.ceil(amount) + 2;
    }

    /** 分配一张 ARGB_8888 位图；OOM 时返回 null（由调用方降级，不抛）。 */
    private static Bitmap allocate(int width, int height) {
        try {
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError oom) {
            return null;
        }
    }

    /**
     * 三通道网格合成到一张新位图上（{@code cropped} 由调用方回收）。
     *
     * <p><b>为什么用「三张单通道位图 + CPU 合成」而不是在 Canvas 上叠三遍</b>：
     * <b>不认 Paint 的 Xfermode</b>——三遍用 {@code ADD} 叠上去，结果仍是「最后一遍覆盖前面」，
     * 卡片整块泛绿（红、蓝通道凭空空掉）。那不是参数问题，是那条路径不支持。
     *
     * <p>所以改成：三遍各画到<b>自己的一张位图</b>（每张已经是单通道灰度图），
     * 再由 {@link #mergeChannels} 在整数数组上把三个通道拼回去。
     * 这条路的代价是一次 {@code width×height} 的整型循环——
     * 但它只在「尺寸/圆角变化」时跑一次，之后每帧只是一次 {@code drawBitmap}，
     * 而 {@code drawBitmapMesh} 这条老路径上本来也没有别的选择。
     *
     * @param cropped 裁好的壁纸块（网格绘制的源）
     * @param width   卡片宽
     * @param height  卡片高
     * @return 合成结果；分配失败时返回 null
     */
    private Bitmap composite(Bitmap cropped, int width, int height) {
        int srcWidth = cropped.getWidth();
        int srcHeight = cropped.getHeight();
        // 折射带宽度按**卡片短边**算（那是玻璃的尺度），
        // 但网格的格距按**带边的源**算（那是采样的尺度）。
        int rim = GlassRefraction.rimWidth(width, height);
        int cols = GlassRefraction.meshColumns(srcWidth, rim, baseGrid);
        int rows = GlassRefraction.meshRows(srcHeight, rim, baseGrid);
        prepareVerts(cols, rows, rim, width, height, cropOffsetX, cropOffsetY,
                srcWidth, srcHeight);
        Bitmap merged;
        if (split <= 0.0) {
            // 不色散：一遍网格就够，通道本来就是完整的
            merged = drawMeshToBitmap(cropped, cols, rows, vertsGreen, plainPaint);
        } else {
            Bitmap red = drawMeshToBitmap(cropped, cols, rows, vertsRed, redPaint);
            Bitmap green = drawMeshToBitmap(cropped, cols, rows, vertsGreen, greenPaint);
            Bitmap blue = drawMeshToBitmap(cropped, cols, rows, vertsBlue, bluePaint);
            merged = mergeChannels(red, green, blue, cropped.getWidth(), cropped.getHeight());
            recycleAll(red, green, blue);
        }
        if (merged == null) {
            return null;
        }
        if (cropOffsetX == 0 && cropOffsetY == 0) {
            return merged;
        }
        // 把卡片那一块从「带边的源」里裁回来。
        Bitmap card = allocate(width, height);
        if (card == null) {
            merged.recycle();
            return null;
        }
        Rect cardBox = new Rect(cropOffsetX, cropOffsetY,
                cropOffsetX + width, cropOffsetY + height);
        new Canvas(card).drawBitmap(merged, cardBox, new Rect(0, 0, width, height), sample);
        merged.recycle();
        return card;
    }

    /**
     * 把一遍网格画到一张新位图上。
     *
     *
     * <p><b>根因（实测查出来的）</b>：网格把贴边那一圈顶点<b>往外推</b>，
     * 推出去的顶点落在源位图<b>外面</b>——那些像素采样到<b>透明</b>。
     * 而 {@link #mergeChannels} 又把 alpha 强行填成 {@code 0xFF}，
     * 于是「透明」变成<b>不透明的黑</b>。
     *
     * <p><b>后果有多严重</b>：整块玻璃的<b>外圈</b>因此是一条黑边，
     * 卡面中央也跟着暗下去（实测桌面天气卡：摘掉折射那一侧 lum 0.22~0.41，
     * 开着折射那一侧 0.056——差了近 5 倍）。
     * <b>玻璃的边是黑的，玻璃感就没了</b>。
     *
     * <p><b>修法</b>：把越界的顶点<b>钳回位图内</b>
     * （{@link GlassRefraction#buildVertices} 的钳位），
     * 于是每一个采样点都在源位图里，透明像素一个都不会出现。
     */
    private Bitmap drawMeshToBitmap(Bitmap cropped, int cols, int rows, float[] verts,
                                    Paint paint) {
        Bitmap target = allocate(cropped.getWidth(), cropped.getHeight());
        if (target == null) {
            return null;
        }
        new Canvas(target).drawBitmapMesh(cropped, cols, rows, verts, 0, null, 0, paint);
        return target;
    }

    /**
     * 把三张单通道位图拼成一张完整色。
     *
     * <p>三张图各自只带一个通道（另两个通道已被 {@code ColorMatrixColorFilter} 抹成 0），
     * 所以「红取第一张的红、绿取第二张的绿、蓝取第三张的蓝」就是原色。
     * 直接读整数数组，不走任何 Xfermode——这条路在 API 19 上行为确定。
     *
     * @param red   红通道图
     * @param green 绿通道图
     * @param blue  蓝通道图
     * @param width 宽
     * @param height 高
     * @return 合成结果；任一入参为 null 或分配失败时返回 null
     */
    private static Bitmap mergeChannels(Bitmap red, Bitmap green, Bitmap blue,
                                        int width, int height) {
        if (red == null || green == null || blue == null) {
            recycleAll(red, green, blue);
            return null;
        }
        int[] redPixels = new int[width * height];
        int[] greenPixels = new int[width * height];
        int[] bluePixels = new int[width * height];
        red.getPixels(redPixels, 0, width, 0, 0, width, height);
        green.getPixels(greenPixels, 0, width, 0, 0, width, height);
        blue.getPixels(bluePixels, 0, width, 0, 0, width, height);
        int[] merged = new int[width * height];
        for (int index = 0; index < merged.length; index++) {
            int r = redPixels[index] & 0x00FF0000;
            int g = greenPixels[index] & 0x0000FF00;
            int b = bluePixels[index] & 0x000000FF;
            // alpha 取满：三通道几何完全一致，任一通道有像素就说明这一格有内容
            merged[index] = 0xFF000000 | r | g | b;
        }
        Bitmap out = allocate(width, height);
        if (out == null) {
            return null;
        }
        out.setPixels(merged, 0, width, 0, 0, width, height);
        return out;
    }

    /** 批量回收（null 与已回收的跳过）。 */
    private static void recycleAll(Bitmap... bitmaps) {
        for (Bitmap bitmap : bitmaps) {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    /**
     * 算位移向量与三个通道的顶点表（只在几何变化时重算位移向量）。
     *
     * <p><b>为什么位移向量只算一次、通道只做乘法</b>：三个通道的几何完全相同、只差一个系数，
     * 每个通道各算一遍 SDF 与梯度是 3 倍的无谓开销。
     *
     * @param cols    列数
     * @param rows    行数
     * @param rim     折射带宽度
     * @param width   卡片宽
     * @param height  卡片高
     * @param originX 卡片那一块在「带边的源」里的左上角横坐标（px）
     * @param originY 卡片那一块在「带边的源」里的左上角纵坐标（px）
     */
    private void prepareVerts(int cols, int rows, int rim, int width, int height,
                              int originX, int originY, int srcWidth, int srcHeight) {
        int stride = (cols + 1) * 2;
        int needed = stride * (rows + 1);
        if (offsets == null || offsets.length < needed) {
            offsets = new float[needed];
            vertsRed = new float[needed];
            vertsGreen = new float[needed];
            vertsBlue = new float[needed];
            cachedRadius = -1f;
        }
        if (cachedRadius != radius) {
            // 位移向量按**卡片**在源里的实际位置算（SDF 是卡片的圆角矩形），
            // 网格的格距按**源尺寸**算（网格要均匀铺满整块源）。
            GlassRefraction.fillOffsets(offsets, cols, rows, srcWidth, srcHeight,
                    width, height, radius, rim, originX, originY);
            cachedRadius = radius;
        }
        // 顶点表铺满整块「带边的源」：左上角是 (0, 0)，网格铺 srcWidth × srcHeight。
        GlassRefraction.buildVertices(vertsRed, offsets, cols, rows, 0f, 0f,
                srcWidth, srcHeight, 1.0 + split);
        GlassRefraction.buildVertices(vertsGreen, offsets, cols, rows, 0f, 0f,
                srcWidth, srcHeight, 1.0);
        GlassRefraction.buildVertices(vertsBlue, offsets, cols, rows, 0f, 0f,
                srcWidth, srcHeight, 1.0 - split);
    }

    /** 换上新结果、回收旧的。 */
    private void publish(Bitmap next, int width, int height) {
        Bitmap previous = result;
        result = next;
        cachedWidth = width;
        cachedHeight = height;
        if (previous != null && previous != next) {
            previous.recycle();
        }
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void setAlpha(int alpha) {
        blit.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        blit.setColorFilter(colorFilter);
        invalidateSelf();
    }

    /**
     * 常量状态（API 19 上必须有：{@code LayerDrawable} 构造时逐层取它，拿不到就 NPE）。
     *
     * <p>返回的状态<b>不共享结果位图</b>——新实例自己算一遍，
     * 这样两层的缓存不会互相回收对方的位图。
     */
    @Override
    public Drawable.ConstantState getConstantState() {
        return new RefractionState(this);
    }

    /** 只装「壁纸引用 + 源矩形 + 参数」，不持有结果位图。 */
    private static final class RefractionState extends Drawable.ConstantState {

        private final Bitmap wallpaper;
        private final Rect source;
        private final float radius;
        private final int baseGrid;
        private final double split;

        RefractionState(GlassRefractionDrawable source) {
            this.wallpaper = source.wallpaper;
            this.source = source.source == null ? null : new Rect(source.source);
            this.radius = source.radius;
            this.baseGrid = source.baseGrid;
            this.split = source.split;
        }

        @Override
        public Drawable newDrawable() {
            return newDrawable(null);
        }

        @Override
        public Drawable newDrawable(Resources res) {
            Drawable base = wallpaper == null || source == null ? null
                    : new WallpaperRegionDrawable(wallpaper, source.left, source.top,
                            source.right, source.bottom);
            return new GlassRefractionDrawable(radius, baseGrid, split, base);
        }

        @Override
        public int getChangingConfigurations() {
            return 0;
        }
    }
}
