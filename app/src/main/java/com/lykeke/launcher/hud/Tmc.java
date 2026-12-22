package com.lykeke.launcher.hud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * HUD 路况色带（TMC）合成。
 *
 * <p>把高德 TMC 段的原始整数序列翻译成一条横向色带并压成 JPEG，供 HUD 下行。
 * 等级语义由本类定义（{@code 0} 畅通 / {@code 1} 缓行 / {@code 2} 拥堵 / {@code 3} 严重拥堵，
 * 其余一律未知），因为高德真实载荷的取值语义未在真机验证 —— 钳制放在这里，
 * 上游 {@code amap} 包只做语法解析、原样透传。
 *
 * {@link HudResolution} 决定，不再是写死的 480×24。分辨率探测不到时
 * {@link #buildJpeg(int[], HudPalette, HudResolution)} 返回 {@code null}，
 * 调用方据此不下发 —— 宁可不画，也不用一个假尺寸把带子画歪。
 * {@link #BAR_WIDTH} / {@link #BAR_HEIGHT} 只是**没有分辨率信息时的历史默认值**，
 * 保留给预览页与既有单测，生产下行路径一律走分辨率重载。
 *
 * <p><b>纯函数分段</b>：{@link #layout(int[], int)} 只做算术，输入「等级序列 + 总宽度」，
 * 输出每一段的起始像素与宽度，不碰 {@code Bitmap}，可在 JVM 上直接单测。
 * 真正的绘制只是照着这份分段结果画矩形。
 *
 * <p>颜色取自工程既有色板（{@link HudPalette}，九个令牌全部映射到 {@code res/values/colors.xml}
 * 的既有条目），全部为代码内联值，不依赖任何图片资源。
 *
 * <p>体积控制复用 {@link Lane#toJpegUnderLimit(Bitmap, int)} 的降质阶梯，不另写一套。
 */
public final class Tmc {

    /** 畅通。 */
    public static final int LEVEL_CLEAR = 0;
    /** 缓行。 */
    public static final int LEVEL_SLOW = 1;
    /** 拥堵。 */
    public static final int LEVEL_JAM = 2;
    /** 严重拥堵。 */
    public static final int LEVEL_BLOCKED = 3;
    /** 未知（含越界值与负值）。 */
    public static final int LEVEL_UNKNOWN = -1;

    /** 色带最多呈现的段数。 */
    public static final int MAX_SEGMENTS = 64;
    /** 历史默认色带宽度（像素）：只在拿不到 HUD 分辨率时用（预览页 / 既有单测）。 */
    public static final int BAR_WIDTH = 480;
    /** 历史默认色带高度（像素）：同上。 */
    public static final int BAR_HEIGHT = 24;
    /** JPEG 体积上限（KB）：色带是单色条图，{@link Lane} 的 48KB 上限明显过大。 */
    public static final int MAX_JPEG_KB = 8;

    /** 段间 1px 分隔线宽度。 */
    private static final int GAP_PX = 1;

    private Tmc() {
    }

    /** 一段色带的像素落点（不可变值对象）。 */
    public static final class Segment {
        /** 等级，取值 {@code 0..3} 或 {@link #LEVEL_UNKNOWN}。 */
        public final int level;
        /** 起始像素（含）。 */
        public final int x;
        /** 宽度（像素），可能为 0（总宽度小于段数时）。 */
        public final int width;

        Segment(int level, int x, int width) {
            this.level = level;
            this.x = x;
            this.width = width;
        }

        @Override
        public String toString() {
            return "Segment{level=" + level + ", x=" + x + ", w=" + width + '}';
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Segment)) {
                return false;
            }
            Segment other = (Segment) o;
            return level == other.level && x == other.x && width == other.width;
        }

        @Override
        public int hashCode() {
            return (level * 31 + x) * 31 + width;
        }
    }

    /**
     * 把单个原始段值钳到已知等级。
     *
     * @param raw 原始值
     * @return {@code 0..3} 或 {@link #LEVEL_UNKNOWN}
     */
    public static int clampLevel(int raw) {
        return (raw >= LEVEL_CLEAR && raw <= LEVEL_BLOCKED) ? raw : LEVEL_UNKNOWN;
    }

    /**
     * 把原始段值钳到已知等级。
     *
     * @param raw 原始整数序列，可为 null
     * @return 长度等于 {@code min(raw.length, MAX_SEGMENTS)} 的新数组；
     *         {@code raw} 为 null 时返回空数组；每个元素只可能是 {@code 0..3} 或 {@link #LEVEL_UNKNOWN}
     */
    public static int[] normalize(int[] raw) {
        if (raw == null) {
            return new int[0];
        }
        int count = Math.min(raw.length, MAX_SEGMENTS);
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = clampLevel(raw[i]);
        }
        return out;
    }

    /** 等级序列是否没有内容（null 或长度 0）。 */
    public static boolean isEmpty(int[] levels) {
        return levels == null || levels.length == 0;
    }

    /**
     * 等级对应的色带颜色。
     *
     * @param level   等级；越界值与负值一律按未知处理
     * @param palette 一套配色，见 {@link HudPalette#from(android.content.Context)}
     */
    public static int colorOf(int level, HudPalette palette) {
        switch (level) {
            case LEVEL_CLEAR:
                return palette.tmcClear();
            case LEVEL_SLOW:
                return palette.tmcSlow();
            case LEVEL_JAM:
                return palette.tmcJam();
            case LEVEL_BLOCKED:
                return palette.tmcBlocked();
            default:
                return palette.tmcUnknown();
        }
    }

    /**
     * 等分宽度，余量逐段补 1px。
     *
     * @param segCount   段数，小于等于 0 时返回空数组
     * @param totalWidth 总宽度
     * @return 长度与 {@code segCount} 一致、元素和恒等于 {@code totalWidth} 的宽度序列；
     *         {@code totalWidth < segCount} 时前面若干段为 1、其余为 0，不抛异常
     */
    public static int[] segmentWidths(int segCount, int totalWidth) {
        if (segCount <= 0) {
            return new int[0];
        }
        int width = Math.max(0, totalWidth);
        int base = width / segCount;
        int rest = width % segCount;
        int[] out = new int[segCount];
        for (int i = 0; i < segCount; i++) {
            out[i] = base + (i < rest ? 1 : 0);
        }
        return out;
    }

    /**
     * 把「等级序列 + 总宽度」算成逐段的像素落点（<b>纯函数</b>）。
     *
     * <p>这是整个色带绘制的唯一几何真相：{@link #drawBar(int[], HudPalette, int, int)}
     * 只是照着返回值画矩形，不再自己算一遍偏移。
     *
     * <p>越界段值先按 {@link #clampLevel(int)} 钳到已知等级，因此返回的
     * {@code level} 只可能是 {@code 0..3} 或 {@link #LEVEL_UNKNOWN}。
     *
     * @param levels     等级序列，可为 null；超过 {@link #MAX_SEGMENTS} 的部分截断
     * @param totalWidth 总宽度（像素），负值按 0
     * @return 按 x 递增排列的分段；序列为空时返回空数组（不是 null）
     */
    public static Segment[] layout(int[] levels, int totalWidth) {
        if (isEmpty(levels)) {
            return new Segment[0];
        }
        int count = Math.min(levels.length, MAX_SEGMENTS);
        int[] widths = segmentWidths(count, totalWidth);
        Segment[] out = new Segment[count];
        int x = 0;
        for (int i = 0; i < count; i++) {
            out[i] = new Segment(clampLevel(levels[i]), x, widths[i]);
            x += widths[i];
        }
        return out;
    }

    /**
     * 自绘色带位图（历史默认尺寸）。
     *
     * @param levels  等级序列
     * @param palette 一套配色
     * @return 宽 {@link #BAR_WIDTH}、高 {@link #BAR_HEIGHT} 的位图
     */
    public static Bitmap drawBar(int[] levels, HudPalette palette) {
        return drawBar(levels, palette, BAR_WIDTH, BAR_HEIGHT);
    }

    /**
     * 自绘色带位图。
     *
     * @param levels  等级序列；调用方负责先 {@link #normalize(int[])}，本方法对越界值也按未知画
     * @param palette 一套配色，见 {@link HudPalette#from(android.content.Context)}
     * @param width   位图宽度（像素），小于 1 时按 1 处理
     * @param height  位图高度（像素），小于 1 时按 1 处理
     * @return 指定尺寸的位图；空序列返回整条未知色
     */
    public static Bitmap drawBar(int[] levels, HudPalette palette, int width, int height) {
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint paint = new Paint();
        paint.setStyle(Paint.Style.FILL);

        paint.setColor(palette.tmcUnknown());
        canvas.drawRect(0, 0, w, h, paint);

        Segment[] segments = layout(levels, w);
        for (int i = 0; i < segments.length; i++) {
            Segment s = segments[i];
            if (s.width <= 0) {
                continue;
            }
            paint.setColor(colorOf(s.level, palette));
            canvas.drawRect(s.x, 0, s.x + s.width, h, paint);
            if (i < segments.length - 1 && s.width > GAP_PX) {
                paint.setColor(palette.tmcGap());
                canvas.drawRect(s.x + s.width - GAP_PX, 0, s.x + s.width, h, paint);
            }
        }
        return bmp;
    }

    /**
     * 色带 → JPEG（历史默认尺寸）。
     *
     * @param levels  等级序列，可为 null
     * @param palette 一套配色
     * @return JPEG 字节；体积优先满足 {@link #MAX_JPEG_KB}
     */
    public static byte[] buildJpeg(int[] levels, HudPalette palette) {
        return buildJpeg(levels, palette, BAR_WIDTH, BAR_HEIGHT);
    }

    /**
     * 色带 → JPEG，尺寸由 HUD 分辨率决定。
     *
     * @param levels     等级序列，可为 null
     * @param palette    一套配色
     * @param resolution HUD 分辨率；<b>为 null 时返回 null</b>（探测不到就不画）
     * @return JPEG 字节；分辨率为 null 时返回 null
     */
    public static byte[] buildJpeg(int[] levels, HudPalette palette, HudResolution resolution) {
        if (resolution == null) {
            return null;
        }
        return buildJpeg(levels, palette, resolution.barWidth(), resolution.barHeight());
    }

    /**
     * 色带 → JPEG，尺寸显式给定。
     *
     * @param levels  等级序列，可为 null
     * @param palette 一套配色
     * @param width   位图宽度
     * @param height  位图高度
     * @return JPEG 字节；体积优先满足 {@link #MAX_JPEG_KB}
     */
    public static byte[] buildJpeg(int[] levels, HudPalette palette, int width, int height) {
        Bitmap bmp = drawBar(levels, palette, width, height);
        try {
            return Lane.toJpegUnderLimit(bmp, MAX_JPEG_KB);
        } finally {
            bmp.recycle();
        }
    }

    /** 渲染出口：单测注入假实现，生产走 {@link #canvasRenderer(HudPalette)}。 */
    public interface Renderer {
        byte[] render(int[] levels);
    }

    /**
     * 生产出口（历史默认尺寸）：Canvas 自绘 + 限体积压缩。
     *
     * @param palette 配色，由装配方（{@code HudTmcRelay}）从 {@code Context} 解出来传入
     */
    public static Renderer canvasRenderer(final HudPalette palette) {
        return new Renderer() {
            @Override
            public byte[] render(int[] levels) {
                return buildJpeg(levels, palette);
            }
        };
    }
}
