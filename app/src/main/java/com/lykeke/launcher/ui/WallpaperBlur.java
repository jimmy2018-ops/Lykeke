package com.lykeke.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.Log;

import com.lykeke.launcher.wallpaper.WallpaperFit;

/**
 *
 * <p><b>做法</b>：壁纸位图加载时，按 {@link BlurGeometry} 算出的档位<b>降采样</b>，
 * 再用 {@code Paint.FILTER_BITMAP_FLAG} <b>升采样回原尺寸</b>——这一步就是一次廉价的
 * box blur。结果缓存成<b>一张</b>位图，所有卡片从它身上各取自己那块区域当底
 * （见 {@link WallpaperRegionDrawable}）。
 *
 * <p><b>为什么用降采样再升采样</b>：API 19 没有 {@code RenderEffect}，
 * {@code RenderScript} 在老车机上不一定有驱动。降采样 + 双线性升采样是纯 CPU 的插值，
 * <b>一次做完就不再用</b>，比每帧 {@code StackBlur} 便宜两个数量级。
 *
 * <p><b>硬约束（派单 §2.1）</b>：
 * <ul>
 *   <li>模糊<b>只做一次</b>：只有 {@link #prepare} 这一个入口，且只由
 *       {@code WallpaperView} 在位图解码完成时调一次；</li>
 *   <li>全工程<b>只有一张</b>模糊位图：静态字段，换壁纸时替换、释放时回收；</li>
 *   <li>内存增量 ≤ {@value BlurGeometry#MAX_BLUR_BYTES} 字节：超了由
 *       {@link BlurGeometry} 退 RGB_565，再超就不做模糊；</li>
 *   <li>视频 / 动态壁纸不进这里（没有静态位图），落回既有的不模糊方案。</li>
 * </ul>
 *
 * <p><b>分层</b>：本类只做「一次模糊 + 缓存 + 取区域」，不读存储、不判业务、
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public final class WallpaperBlur {

    private static final String TAG = "WallpaperBlur";

    /** 全工程唯一的模糊位图；null 表示当前没有（视频 / 动态壁纸，或还没解码完）。 */
    private static volatile Bitmap blurred;

    /** 真正算过模糊的次数（用于「模糊只做一次」的取证）。 */
    private static volatile int prepareCalls;

    /**
     *
     * <p><b>为什么必须记下来</b>：{@link #region} 的头两个参数是「视口」，
     * 它与后四个参数「区域坐标」<b>必须在同一个参照系里</b>，否则取出来的块会整体偏移。
     * 模糊位图是壁纸视图按 <b>centerCrop</b> 铺满自己那块画布得到的，
     * 所以唯一正确的视口就是<b>壁纸视图当时的宽高</b>——不是屏幕宽高。
     *
     * <p>两者在状态栏 / 导航栏占位时并不相等（实测屏 1280×768、壁纸画布也是 1280×768，
     * 而**应用内容区只有 720 高**——状态栏 25 + 导航栏 48 被占掉）。
     * 拿内容区高当视口去换算，浮层那块底会整体上移 24px
     *
     * <p>这里在 {@link #prepare} 时记一次，之后所有取块都问它——<b>全工程一个参照系</b>。
     */
    private static volatile int viewportW;

    /** 见 {@link #viewportW}。 */
    private static volatile int viewportH;

    private WallpaperBlur() {
    }

    /**
     * 这张模糊位图的视口宽（壁纸视图铺图时的宽）；没有位图时返回 0。
     *
     * <p>取块的调用方一律用它当 {@link #region} 的头两个参数，
     * 这样「视口」与「区域坐标」天然同参照系，不必各自去猜屏幕还是内容区。
     */
    public static int viewportWidth() {
        return viewportW;
    }

    /** 这张模糊位图的视口高（壁纸视图铺图时的高）；没有位图时返回 0。 */
    public static int viewportHeight() {
        return viewportH;
    }

    /** 当前那张模糊位图；没有则返回 null。 */
    public static Bitmap current() {
        return blurred;
    }

    /** 真正执行过模糊的次数（单测与日志取证用）。 */
    public static int prepareCallCount() {
        return prepareCalls;
    }

    /**
     *
     * <p><b>只由壁纸位图解码完成时调用一次</b>：换壁纸时旧位图先被释放
     * （{@link #clear}），新位图到位后再调本方法，因此任何时刻全工程只有一张。
     *
     * @param source 壁纸位图；为 null / 已回收 / 尺寸非法时清空缓存并返回
     */
    public static void prepare(Bitmap source) {
        prepare(source, 0, 0);
    }

    /**
     *
     * <p>{@code canvasW / canvasH} 是<b>壁纸视图当时的宽高</b>——模糊位图就是按这个尺寸
     * centerCrop 铺出来的，所以它也是 {@link #region} 唯一正确的视口。
     * 传 0（或旧调用方走 {@link #prepare(Bitmap)}）时退回位图自身宽高：
     * 那种情况下壁纸画布与位图等比，取块仍然对得上。
     *
     * @param source  壁纸位图；为 null / 已回收 / 尺寸非法时清空缓存并返回
     * @param canvasW 壁纸视图宽（视口宽）；非正数时用位图宽
     * @param canvasH 壁纸视图高（视口高）；非正数时用位图高
     */
    public static void prepare(Bitmap source, int canvasW, int canvasH) {
        if (!isSourceUsable(source)) {
            return;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        BlurGeometry.BlurPlan plan = planFor(width, height);
        if (plan == null) {
            return;
        }
        Bitmap small = downsample(source, plan);
        // 只有 1.17 px（参考实现是 2.81 px，我们只有它的 0.42 倍），
        // 卡内于是几乎还是原来的锐度。补两遍之后是 2.74 px（0.97 倍）。
        // 详见 {@link BlurGeometry#BLUR_BOX_PASSES}。
        Bitmap blurredSmall = boxBlur(small, BlurGeometry.BLUR_BOX_PASSES);
        Bitmap next = blurInto(width, height, plan, blurredSmall);
        if (blurredSmall != small && blurredSmall != source) {
            blurredSmall.recycle();
        }
        if (small != source) {
            small.recycle();
        }
        publish(next, width, height, plan);
        viewportW = canvasW > 0 ? canvasW : width;
        viewportH = canvasH > 0 ? canvasH : height;
    }

    /** 校验源：null / 已回收 / 尺寸非正时清空缓存并返回 false。 */
    private static boolean isSourceUsable(Bitmap source) {
        if (source == null || source.isRecycled()) {
            clear();
            return false;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= 0 || height <= 0) {
            clear();
            return false;
        }
        return true;
    }

    /** 规划档位：算出降采样档位与内存预算；不可接受时清空缓存并返回 null。 */
    private static BlurGeometry.BlurPlan planFor(int width, int height) {
        BlurGeometry.BlurPlan plan =
                BlurGeometry.plan(width, height, BlurGeometry.resolveTier(width, height));
        if (!plan.acceptable) {
            // 这台机器做不了（内存预算内连 RGB_565 都放不下）：落回不模糊的既有方案
            Log.i(TAG, "skip blur: not acceptable " + width + "x" + height
                    + " tier=" + plan.tier);
            clear();
            return null;
        }
        return plan;
    }

    /**
     * 降采样到档位尺寸（返回结果<b>可能是入参本身</b>：源已经不比档位大时就直接用它）。
     *
     * <p><b>分两级</b>做，每级只缩一半。一次缩 8 倍时双线性只取 2×2 个源像素，
     * 出来是硬块（看着像马赛克）；连续缩三次，每级都先把上一级的结果糊匀，
     * 等效更接近真正的 box blur，代价只是多两次同样便宜的 createScaledBitmap。
     */
    private static Bitmap downsample(Bitmap source, BlurGeometry.BlurPlan plan) {
        Bitmap small = source;
        int curW = source.getWidth();
        int curH = source.getHeight();
        while (curW / 2 > plan.downW && curH / 2 > plan.downH) {
            int halfW = curW / 2;
            int halfH = curH / 2;
            Bitmap half = Bitmap.createScaledBitmap(small, halfW, halfH, true);
            if (small != source) {
                small.recycle();
            }
            small = half;
            curW = halfW;
            curH = halfH;
        }
        if (curW != plan.downW || curH != plan.downH) {
            Bitmap last = Bitmap.createScaledBitmap(small, plan.downW, plan.downH, true);
            if (small != source) {
                small.recycle();
            }
            small = last;
        }
        return small;
    }

    /**
     *
     * <p><b>为什么需要这一层</b>：单靠「降采样 + 双线性升采样」，
     * 等效模糊量只有 <b>1.17 px</b>（实测，{@code 仓库校验闸门}）——
     * 而 MIT 参考实现（{@code glasswork}，CSS
     * {@code backdrop-filter: blur(2px × --u=1.40625)}）是 <b>2.81 px</b>，
     * 我们只有它的 <b>0.42 倍</b>。卡内几乎还是原来的锐度，
     * 于是「卡内和卡外一样锐利」，读作一块<b>透明板</b>而不是一块玻璃。
     *
     * <p><b>为什么是盒式而不是高斯</b>：API 19 没有 {@code RenderEffect}
     * 与 {@code RenderScript}（老车机不一定有驱动）；
     * 逐像素高斯在 CPU 上太慢。盒式模糊<b>可分离</b>——
     * 一遍横向扫行、一遍纵向扫列，两遍就够。
     * 两遍宽度 3 的盒式模糊，等效 σ = √(2 × (3²−1)/12) = <b>1.41 px</b>（小图尺度），
     * 是三遍高斯的近似——而 CSS 的 {@code blur()} 本来就是高斯。
     *
     * <p><b>为什么在小图上做</b>：中间图是 640×460（原图 1280×920 的 1/2），
     * 扫描代价只有全图的 1/4。升采样回原尺寸之后，
     * 这层盒式模糊的等效量在<b>原图尺度</b>上是 2.74 px（参考的 0.97 倍）。
     *
     * <p><b>为什么不多加几遍</b>：三遍是 3.30 px（参考的 1.17 倍），
     *
     * <p><b>为什么三个通道必须分开模糊</b>：把 ARGB <b>打包成一个整数</b>再平均，
     * 算的是「打包值的平均」——那会把通道之间<b>串味</b>
     * （红通道的进位跑到绿通道上），画出来是一片彩噪。
     * 模糊是<b>逐通道线性</b>的，所以 R / G / B 各扫一遍、互不干扰。
     * alpha 不参与模糊（原图不透明，alpha 恒为 0xFF）。
     *
     * @param small 小图（降采样后）
     * @param passes 遍数（{@link BlurGeometry#BLUR_BOX_PASSES}）
     * @return 模糊后的小图（与入参同一尺寸）
     */
    private static Bitmap boxBlur(Bitmap small, int passes) {
        if (passes <= 0 || small == null || small.isRecycled()) {
            return small;
        }
        int width = small.getWidth();
        int height = small.getHeight();
        int[] pixels = new int[width * height];
        small.getPixels(pixels, 0, width, 0, 0, width, height);
        // 三个通道各自一份：一遍横向、一遍纵向。
        int[] red = new int[width];
        int[] green = new int[width];
        int[] blue = new int[width];
        for (int pass = 0; pass < passes; pass++) {
            // 横向
            for (int y = 0; y < height; y++) {
                int rowStart = y * width;
                for (int x = 0; x < width; x++) {
                    int argb = pixels[rowStart + x];
                    red[x] = (argb >> 16) & 0xFF;
                    green[x] = (argb >> 8) & 0xFF;
                    blue[x] = argb & 0xFF;
                }
                blurChannel(red);
                blurChannel(green);
                blurChannel(blue);
                for (int x = 0; x < width; x++) {
                    pixels[rowStart + x] = 0xFF000000
                            | (red[x] << 16) | (green[x] << 8) | blue[x];
                }
            }
            // 纵向
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    int argb = pixels[y * width + x];
                    red[y] = (argb >> 16) & 0xFF;
                    green[y] = (argb >> 8) & 0xFF;
                    blue[y] = argb & 0xFF;
                }
                blurChannel(red);
                blurChannel(green);
                blurChannel(blue);
                for (int y = 0; y < height; y++) {
                    pixels[y * width + x] = 0xFF000000
                            | (red[y] << 16) | (green[y] << 8) | blue[y];
                }
            }
        }
        Bitmap out = Bitmap.createBitmap(width, height, small.getConfig());
        out.setPixels(pixels, 0, width, 0, 0, width, height);
        return out;
    }

    /**
     * 一维盒式模糊（滑动窗口，窗口宽 3）。
     *
     * <p><b>为什么用前缀和而不是逐像素累加</b>：滑动窗口的每一步如果重算一遍
     * 窗口和，代价是 O(n × 窗口宽)；前缀和让每一步都是 O(1)。
     * 小图 640×460 的两遍扫描约 60 万次求和——IMX6 上是几毫秒。
     *
     * @param values 通道数据（就地改写）
     */
    private static void blurChannel(int[] values) {
        int n = values.length;
        if (n < 3) {
            return;
        }
        int[] prefix = new int[n + 1];
        prefix[0] = 0;
        for (int i = 0; i < n; i++) {
            prefix[i + 1] = prefix[i] + values[i];
        }
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int lo = i - 1;
            int hi = i + 1;
            if (lo < 0) {
                lo = 0;
            }
            if (hi > n - 1) {
                hi = n - 1;
            }
            out[i] = (prefix[hi + 1] - prefix[lo]) / (hi - lo + 1);
        }
        System.arraycopy(out, 0, values, 0, n);
    }

    /** 升采样回原尺寸：FILTER_BITMAP_FLAG 的双线性插值，这就是那次模糊。 */
    private static Bitmap blurInto(int width, int height, BlurGeometry.BlurPlan plan,
                                   Bitmap small) {
        Bitmap next = Bitmap.createBitmap(width, height,
                plan.argb8888 ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(next);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(small, null, new Rect(0, 0, width, height), paint);
        return next;
    }

    /** 落盘：换掉缓存里的那一张、记账、回收上一张、写一行日志。 */
    private static void publish(Bitmap next, int width, int height,
                                BlurGeometry.BlurPlan plan) {
        Bitmap previous = blurred;
        blurred = next;
        prepareCalls++;
        if (previous != null && previous != next) {
            previous.recycle();
        }
        Log.i(TAG, "blur prepared " + width + "x" + height
                + " tier=" + plan.tier + " down=" + plan.downW + "x" + plan.downH
                + " argb=" + plan.argb8888 + " bytes=" + plan.bytes
                + " calls=" + prepareCalls);
    }

    /** 清空缓存并回收那张模糊位图（换壁纸 / 释放壁纸位图时调用）。 */
    public static void clear() {
        Bitmap previous = blurred;
        blurred = null;
        // 视口跟着位图走：位图没了，旧视口就不再描述任何东西，留着会让下一次取块用错参照系。
        viewportW = 0;
        viewportH = 0;
        if (previous != null && !previous.isRecycled()) {
            previous.recycle();
        }
    }

    /**
     * 从共享的模糊位图上取一块区域当底（给卡片用）。
     *
     * 是<b>壁纸视图坐标</b>，而模糊位图是按 {@code centerCrop} 等比放大铺满后绘制的
     * （位图被放大到盖住整屏、超出部分居中裁掉），两者不是 1:1。
     * 原来直接拿视图坐标当位图坐标取块，取出来的是<b>另一块内容</b>——
     * 实拍 {@code .gbtmp/glass2.png} 里卡片内的模糊纹理与卡片外的壁纸明显错位。
     *
     * <p>现在先用 {@link WallpaperFit#centerCrop} 拿到绘制矩形，再按比例换算并钳进位图范围。
     *
     * @param viewW  壁纸视图宽（换算用）
     * @param viewH  壁纸视图高（换算用）
     * @param left   区域左（<b>视图</b>坐标）
     * @param top    区域上（<b>视图</b>坐标）
     * @param right  区域右（<b>视图</b>坐标）
     * @param bottom 区域下（<b>视图</b>坐标）
     * @return 区域底；取不到时返回 null
     */
    public static Drawable region(int viewW, int viewH,
                                  int left, int top, int right, int bottom) {
        Bitmap bitmap = blurred;
        if (bitmap == null || bitmap.isRecycled() || right <= left || bottom <= top) {
            return null;
        }
        if (viewW <= 0 || viewH <= 0) {
            return null;
        }
        // 换算只有一处实现（WallpaperFit#sourceRect）：视口与区域必须同参照系，
        // 这条不变量与它的可测版本放在一起，别让两处各算一遍慢慢漂开。
        int[] src = WallpaperFit.sourceRect(bitmap.getWidth(), bitmap.getHeight(),
                viewW, viewH, left, top, right, bottom);
        if (src == null) {
            return null;
        }
        return new WallpaperRegionDrawable(bitmap, src[0], src[1], src[2], src[3]);
    }
}
