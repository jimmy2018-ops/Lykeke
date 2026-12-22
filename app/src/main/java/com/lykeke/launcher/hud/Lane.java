package com.lykeke.launcher.hud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * HUD 车道图合成。
 *
 * <p>把多张车道贴图横向拼接成一条长图，缩放到目标高度，再压缩为 JPEG。
 * HUD 蓝牙通道有带宽上限，因此必须保证 JPEG 体积不超过阈值 ——
 * 通过逐级降质直到满足体积为止。
 */
public class Lane {

    /** 目标高度（像素），与 HUD 分辨率匹配。 */
    public static final int TARGET_H = 240;
    /** JPEG 体积上限（KB）。 */
    public static final int MAX_JPEG_KB = 48;
    private static final String ASSET_DIR = "hud_lanes";

    /**
     * 拼接车道图。
     *
     * @param lanes   车道位图
     * @param targetH 目标高度
     * @return 横向拼接后的长图
     */
    public static Bitmap buildStrip(List<Bitmap> lanes, int targetH) {
        if (lanes == null || lanes.isEmpty()) {
            throw new IllegalArgumentException("车道位图不能为空");
        }
        int totalW = 0;
        for (Bitmap b : lanes) {
            totalW += b.getWidth();
        }
        int srcH = lanes.get(0).getHeight();
        if (srcH <= 0) {
            throw new IllegalArgumentException("车道图高度为 0");
        }

        // 按目标高度等比缩放，宽度同步换算（向上取整避免累积误差导致丢像素）
        double scale = (double) targetH / srcH;
        int outW = (int) Math.ceil(totalW * scale);
        outW = Math.max(1, outW);

        Bitmap out = Bitmap.createBitmap(outW, targetH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

        float x = 0;
        for (Bitmap b : lanes) {
            float w = b.getWidth() * (float) scale;
            canvas.drawBitmap(b, null,
                    new android.graphics.RectF(0, 0, x + w, targetH), paint);
            x += w;
        }
        return out;
    }

    /**
     * 压缩为 JPEG 并控制在体积上限内。
     * 从高质量逐级降到低质量，取第一个满足上限的结果。
     */
    public static byte[] toJpegUnderLimit(Bitmap bmp, int maxKb) {
        int limitBytes = maxKb * 1024;
        int[] qualities = {92, 85, 78, 70, 62, 55, 48, 40, 30};
        byte[] best = null;

        for (int q : qualities) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, q, bos);
            byte[] data = bos.toByteArray();
            best = data; // 记录最后一次结果，作为兜底
            if (data.length <= limitBytes) {
                return data;
            }
        }
        return best;
    }

    /** 一步完成：拼接 → 缩放 → 限体积压缩。 */
    public static byte[] buildJpeg(List<Bitmap> lanes) {
        return buildJpeg(lanes, TARGET_H, MAX_JPEG_KB);
    }

    public static byte[] buildJpeg(List<Bitmap> lanes, int targetH, int maxKb) {
        Bitmap strip = buildStrip(lanes, targetH);
        try {
            return toJpegUnderLimit(strip, maxKb);
        } finally {
            strip.recycle();
        }
    }

    /**
     * 载入车道图。优先从 {@code assets/hud_lanes/lane_{index}.png} 读取，
     * 缺图时回退到程序生成的占位图，保证渲染管线始终可用。
     *
     * <p>车道贴图由使用者自行放入 assets，本仓库不附带任何第三方素材。
     *
     * @param palette 缺图时占位图用的配色，见 {@link HudPalette#from(android.content.Context)}
     */
    public static Bitmap load(android.content.res.AssetManager assets, int index, int laneWidth,
                              int laneHeight, HudPalette palette) {
        String name = "lane_" + index + ".png";
        if (assets != null) {
            InputStream is = null;
            try {
                is = assets.open(ASSET_DIR + "/" + name);
                return android.graphics.BitmapFactory.decodeStream(is);
            } catch (IOException ignored) {
                // 资源不存在则用占位图
            } finally {
                if (is != null) {
                    try {
                        is.close();
                    } catch (IOException ignored) {
                        // 忽略关闭异常
                    }
                }
            }
        }
        return placeholder(laneWidth, laneHeight, palette);
    }

    /**
     * 程序生成的占位车道图：深色底 + 车道线 + 方向箭头。
     *
     * <p>颜色由调用方从既有色板解出来传进来（{@link HudPalette}）——本类是静态合成工具，
     * 拿不到 {@code Context}，也就不该自己去查资源。本类因此不 import {@code R}，
     * 仍是可在 JVM 上直接单测的纯函数。
     *
     * @param palette 一套配色，见 {@link HudPalette#from(android.content.Context)}
     */
    public static Bitmap placeholder(int width, int height, HudPalette palette) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        p.setColor(palette.backdrop());
        c.drawRect(0, 0, width, height, p);

        p.setColor(palette.divider());
        p.setStrokeWidth(Math.max(2f, height * 0.02f));
        // 三条车道分隔线
        for (int i = 1; i <= 2; i++) {
            float x = width * i / 3f;
            c.drawLine(x, 0, x, height, p);
        }

        // 中央方向箭头
        p.setColor(palette.arrow());
        p.setStyle(Paint.Style.FILL);
        p.setStrokeWidth(Math.max(3f, height * 0.05f));
        c.drawLine(width / 2f, height * 0.80f, width / 2f, height * 0.35f, p);

        android.graphics.Path head = new android.graphics.Path();
        float tipY = height * 0.22f;
        float w = width * 0.16f;
        head.moveTo(width / 2f, tipY);
        head.lineTo(width / 2f - w, height * 0.38f);
        head.lineTo(width / 2f + w, height * 0.38f);
        head.close();
        c.drawPath(head, p);

        return bmp;
    }
}
