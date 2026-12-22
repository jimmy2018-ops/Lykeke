package com.lykeke.launcher.wallpaper;

import android.graphics.Bitmap;

/**
 *
 * <p><b>为什么单独成类</b>：一块位图上按矩形取像素是本工程里唯一的读像素路径，
 * 而 {@link WallpaperView} 已经在 500 行上下。抽出来之后，取像素的策略
 * （按行读、抽列、封顶）只有这一份实现。
 *
 * <p><b>为什么要抽列封顶</b>：老车机是 32 位 ARM，逐点 {@code getPixel} 是几万次 JNI 往返。
 * 这里每行只调一次 {@code getPixels} 拿整行，再按步长抽列，且总采样点数封顶
 * {@value #MAX_SAMPLES}：换壁纸时在 UI 线程上做这件事，不能让它拖住首帧。
 *
 * <p>亮度换算不在这里：那是 {@link BackdropInk} 的活（纯 Java，可 JVM 单测）。
 */
final class BackdropPixelReader {

    /** 采样点总数上限：4096 个点足够代表一块文字区域，又不会在老车机上卡 UI。 */
    private static final int MAX_SAMPLES = 4096;

    private BackdropPixelReader() {
    }

    /**
     * 按矩形读像素并抽样。
     *
     * @param bitmap 源位图（调用方保证未回收）
     * @param x0     矩形左上 x（位图坐标）
     * @param y0     矩形左上 y
     * @param w      矩形宽（至少 1）
     * @param h      矩形高（至少 1）
     * @return 抽样到的 ARGB；参数非法或读失败返回 {@code null}
     */
    static int[] read(Bitmap bitmap, int x0, int y0, int w, int h) {
        if (bitmap == null || bitmap.isRecycled() || w < 1 || h < 1) {
            return null;
        }
        int step = stepFor(w, h);
        int sampleW = (w + step - 1) / step;
        int sampleH = (h + step - 1) / step;
        int[] out = new int[sampleW * sampleH];
        int[] row = new int[w];
        int cursor = 0;
        try {
            for (int y = 0; y < h; y += step) {
                bitmap.getPixels(row, 0, w, x0, y0 + y, w, 1);
                for (int x = 0; x < w; x += step) {
                    out[cursor++] = row[x];
                }
            }
        } catch (RuntimeException e) {
            return null;   // 位图已被回收 / 越界等异常态：交回 null，调用方走兜底
        }
        return cursor == out.length ? out : java.util.Arrays.copyOf(out, cursor);
    }

    /** 找到最小的步长，使抽样点数不超过上限。 */
    private static int stepFor(int w, int h) {
        int step = 1;
        while ((w / step) * (h / step) > MAX_SAMPLES) {
            step++;
        }
        return step;
    }
}
