package com.lykeke.launcher.ui;

import android.graphics.Bitmap;

import com.lykeke.launcher.log.AppLog;

/**
 * 纯 Java 高斯（三次盒式近似）模糊的取图 / 回写（UI 表现层，差距表 #27 / #28）。
 *
 * <p><b>它是什么</b>：{@link PanelBlurPainter} 那条 {@code RenderScript} 路径在裁掉了
 * RS 驱动的车机固件上不可用，本类就是那台机器的第二条路——纯 Java、零系统服务、
 * 零权限。数学在 {@link BlurKernel}（可单测），本类只做「取像素 → 交出去 → 写回」。
 *
 * <p><b>为什么这条路不是默认的</b>：512×512 的三次盒式模糊在 IMX6 上约 200~400ms，
 * 比 RS 慢一个数量级。它只该在「RS 不可用」时顶上，且必须满足
 * {@link BlurSource} 判过的内存预算——否则 OOM 比慢更糟。
 *
 * <p><b>失败一律返回 null</b>：位图不可读、像素数组分配不出、写回失败，全部返回 null
 * 并记一行日志；上层据此退回半透明遮罩，不崩、不白屏。
 */
public final class BlurGaussian {

    private static final String TAG = "BlurGaussian";

    private BlurGaussian() {
    }

    /**
     * 对位图做模糊，返回<b>新位图</b>（入参不动）。
     *
     * @param src    源位图；null / 已回收 / 尺寸为 0 返回 null
     * @param radius 半径（像素）；≤0 时返回源位图本身（不复制）
     * @return 模糊结果；任何一步失败返回 null
     */
    public static Bitmap blur(Bitmap src, int radius) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) {
            return null;
        }
        if (radius <= 0) {
            return src;
        }
        int width = src.getWidth();
        int height = src.getHeight();
        Bitmap target = null;
        try {
            int[] pixels = new int[width * height];
            src.getPixels(pixels, 0, width, 0, 0, width, height);
            BlurKernel.blur(pixels, width, height, radius);
            target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            target.setPixels(pixels, 0, width, 0, 0, width, height);
            return target;
        } catch (OutOfMemoryError e) {
            AppLog.w(TAG, "纯 Java 模糊 OOM，回落半透明遮罩");
            recycleQuietly(target);
            return null;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "纯 Java 模糊失败：" + e.getClass().getSimpleName());
            recycleQuietly(target);
            return null;
        }
    }

    /**
     * 半径折算：把「成品上的半径」折成「缩略图上的半径」。
     *
     * 放大回去的视觉模糊量必须恒定，所以半径要按缩放比缩小。
     *
     * @param wantedPx       成品上的半径（像素）
     * @param sourceEdge     原图长边（像素）
     * @param scaledEdge     缩略图长边（像素）
     * @return 缩略图上的半径，至少 1；参数非法时返回 {@link BlurKernel#MAX_RADIUS} 的保守值 1
     */
    public static int scaledRadius(int wantedPx, int sourceEdge, int scaledEdge) {
        if (wantedPx <= 0 || sourceEdge <= 0 || scaledEdge <= 0 || scaledEdge >= sourceEdge) {
            return Math.max(1, wantedPx);
        }
        float ratio = (float) sourceEdge / scaledEdge;
        int scaled = Math.round(wantedPx / Math.max(ratio, 1f));
        return Math.max(1, Math.min(BlurKernel.MAX_RADIUS, scaled));
    }

    private static void recycleQuietly(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            try {
                bitmap.recycle();
            } catch (RuntimeException ignored) {
                // 回收失败不影响结果
            }
        }
    }
}
