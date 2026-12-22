package com.lykeke.launcher.wallpaper;

/**
 * 壁纸等比缩放与降采样计算（纯 Java，零 Android 依赖）。
 *
 * <p>壁纸一律按 <b>centerCrop（等比放大铺满 + 居中裁掉超出部分）</b> 绘制：
 * 1080×600 的原图铺到 1024×600 的矮比例屏上，左右各裁掉约 28px，
 * 图片不变形、中心内容始终在屏幕正中。绝不能按宽高各自拉伸（fitXY），
 * 那样车轮会被压扁。
 *
 * <p>降采样同时看目标宽与目标高：只按宽度算的话，横向长图铺到矮屏上会解出一张
 * 远大于屏幕的位图，老车机的堆内存经不起这种浪费。
 *
 * <p>{@link #sampleSize(int, int, int, int)} 与 {@link #centerCrop(int, int, int, int)}
 * 只吃整数、只吐数值，JVM 单测可直验；{@code RectF} 等 Android 类型留在调用方。
 */
public final class WallpaperFit {

    private WallpaperFit() {
    }

    /**
     * 计算 2 的幂降采样系数：解出来的图仍要能盖住目标尺寸（centerCrop 需要），
     * 再大就是浪费内存。
     *
     * @param srcW 原图宽，非正数时返回 1
     * @param srcH 原图高，非正数时返回 1
     * @param reqW 目标宽；非正数表示该维度不设约束
     * @param reqH 目标高；非正数表示该维度不设约束
     * @return 降采样系数（1、2、4……）
     */
    public static int sampleSize(int srcW, int srcH, int reqW, int reqH) {
        if (srcW <= 0 || srcH <= 0) {
            return 1;
        }
        if (reqW <= 0 && reqH <= 0) {
            return 1;
        }
        int sample = 1;
        while (true) {
            int next = sample * 2;
            int halfW = srcW / next;
            int halfH = srcH / next;
            boolean wideEnough = reqW <= 0 || halfW >= reqW;
            boolean tallEnough = reqH <= 0 || halfH >= reqH;
            if (!wideEnough || !tallEnough) {
                return sample;
            }
            sample = next;
        }
    }

    /**
     * centerCrop 的目标矩形（相对视图左上角）。
     *
     * @param srcW  原图宽
     * @param srcH  原图高
     * @param viewW 视图宽
     * @param viewH 视图高
     * @return 目标矩形；任一尺寸非正时返回全零矩形，调用方据此跳过绘制
     */
    public static Rect centerCrop(int srcW, int srcH, int viewW, int viewH) {
        if (srcW <= 0 || srcH <= 0 || viewW <= 0 || viewH <= 0) {
            return new Rect(0f, 0f, 0f, 0f);
        }
        float scale = Math.max(viewW / (float) srcW, viewH / (float) srcH);
        float drawW = srcW * scale;
        float drawH = srcH * scale;
        float left = (viewW - drawW) * 0.5f;
        float top = (viewH - drawH) * 0.5f;
        return new Rect(left, top, left + drawW, top + drawH);
    }

    /**
     * 取块换算：把「视口坐标里的一个矩形」换算成「位图里的源矩形」。
     *
     * <p>这是 {@code ui/WallpaperBlur#region} 那套换算的<b>纯计算部分</b>，
     * 单独放出来是为了让它能进 JVM 单测：<b>视口与区域必须同参照系</b>这件事，
     * 只有拿同一个区域分别用两个不同视口去换算、比较源矩形差多少，才算说得清。
     *
     * 铺出来的，所以换算必须用画布尺寸当视口。若某个调用方拿另一个尺寸
     * （应用内容区 / 屏幕）当视口，换出来的源矩形会整体偏移
     * {@code (画布高 − 那个高) / 2} 行——实测 768 与 720 差 24px，
     * 而这 24px 正是浮层模糊底整体上移的量。
     *
     * @param srcW   位图宽
     * @param srcH   位图高
     * @param viewW  视口宽（模糊位图当初铺出来时那块画布的宽）
     * @param viewH  视口高（同上）
     * @param left   区域左（<b>视口</b>坐标）
     * @param top    区域上（<b>视口</b>坐标）
     * @param right  区域右（<b>视口</b>坐标）
     * @param bottom 区域下（<b>视口</b>坐标）
     * @return {@code {x0, y0, x1, y1}}（位图坐标，已钳进位图范围）；取不到时返回 null
     */
    public static int[] sourceRect(int srcW, int srcH, int viewW, int viewH,
                                   int left, int top, int right, int bottom) {
        if (srcW <= 0 || srcH <= 0 || viewW <= 0 || viewH <= 0 || right <= left || bottom <= top) {
            return null;
        }
        Rect dst = centerCrop(srcW, srcH, viewW, viewH);
        if (dst.width() <= 0 || dst.height() <= 0) {
            return null;
        }
        int srcLeft = Math.round((left - dst.left) * srcW / (float) dst.width());
        int srcTop = Math.round((top - dst.top) * srcH / (float) dst.height());
        int srcRight = Math.round((right - dst.left) * srcW / (float) dst.width());
        int srcBottom = Math.round((bottom - dst.top) * srcH / (float) dst.height());
        // 钳进位图范围：centerCrop 裁掉的边缘不该被当成越界
        int x0 = Math.max(0, srcLeft);
        int y0 = Math.max(0, srcTop);
        int x1 = Math.min(srcW, srcRight);
        int y1 = Math.min(srcH, srcBottom);
        if (x1 <= x0 || y1 <= y0) {
            return null;
        }
        return new int[]{x0, y0, x1, y1};
    }

    /** 绘制矩形（纯值对象，避免把 Android 的 RectF 带进纯计算）。 */
    public static final class Rect {

        public final float left;
        public final float top;
        public final float right;
        public final float bottom;

        Rect(float left, float top, float right, float bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        /** 宽。 */
        public float width() {
            return right - left;
        }

        /** 高。 */
        public float height() {
            return bottom - top;
        }
    }
}
