package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.lykeke.launcher.R;

import java.io.File;

/**
 * 内置壁纸图片索引表与解码工具（纯静态，无状态）。
 *
 * <p>索引 0~11 与 {@code res/drawable-nodpi/wallpaper_preset_0~11.jpg} 一一对应，
 * 文件名按字典序排列后落在同一序号上，越界索引钳制到合法区间。
 * 图片由用户提供的模型生成图转码而来（1280 宽 JPEG q88，12 张共约 2.9 MB），无版权限制。
 * 资源 ID 用硬编码数组：API 19 上 {@code getResources().getIdentifier()} 每次都要查表反射，明显更慢。
 *
 * <p>解码一律走 {@link Bitmap.Config#RGB_565}（老车机内存敏感），降采样同时看目标宽与目标高
 * （{@link WallpaperFit#sampleSize}）：只按宽度算的话，横向长图铺到矮屏上会解出一张
 * 远大于屏幕的位图。任何失败（资源缺失、内存不足）返回 {@code null}，由调用方回落到矢量自绘。
 */
public final class WallpaperBitmaps {

    /** 索引 → drawable 资源 ID。顺序即文件名字典序，勿随意调整。 */
    private static final int[] RES_IDS = {
            R.drawable.wallpaper_preset_0,
            R.drawable.wallpaper_preset_1,
            R.drawable.wallpaper_preset_2,
            R.drawable.wallpaper_preset_3,
            R.drawable.wallpaper_preset_4,
            R.drawable.wallpaper_preset_5,
            R.drawable.wallpaper_preset_6,
            R.drawable.wallpaper_preset_7,
            R.drawable.wallpaper_preset_8,
            R.drawable.wallpaper_preset_9,
            R.drawable.wallpaper_preset_10,
            R.drawable.wallpaper_preset_11,
    };

    private WallpaperBitmaps() {
    }

    /** 索引钳制到 0~11 后返回对应的 drawable 资源 ID。 */
    public static int resolve(int index) {
        if (index < 0) {
            return RES_IDS[0];
        }
        if (index >= RES_IDS.length) {
            return RES_IDS[RES_IDS.length - 1];
        }
        return RES_IDS[index];
    }

    /**
     * 按目标宽度解码（只约束宽度，高度不设限）。
     *
     * @deprecated 壁纸铺满屏要按宽高一起算降采样，请用 {@link #decode(Context, int, int, int)}。
     */
    @Deprecated
    public static Bitmap decode(Context context, int index, int reqWidth) {
        return decode(context, index, reqWidth, 0);
    }

    /**
     * 在后台线程解码壁纸位图（RGB_565 + 按目标宽高降采样）。
     *
     * <p>降采样后仍要能盖住目标尺寸：{@code WallpaperView} 走 centerCrop，
     * 解出来的图比目标小就会被放大糊掉。
     *
     * @param index    壁纸索引（越界钳制）
     * @param reqWidth 目标像素宽；传 0 或负数表示该维度不设约束
     * @param reqHeight 目标像素高；传 0 或负数表示该维度不设约束
     * @return 解码成功的位图；失败返回 {@code null}
     */
    public static Bitmap decode(Context context, int index, int reqWidth, int reqHeight) {
        if (context == null) {
            return null;
        }
        int resId = resolve(index);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(context.getResources(), resId, bounds);

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inSampleSize = WallpaperFit.sampleSize(bounds.outWidth, bounds.outHeight,
                reqWidth, reqHeight);
        try {
            return BitmapFactory.decodeResource(context.getResources(), resId, options);
        } catch (OutOfMemoryError e) {
            // 老车机内存吃紧：放弃图片，交给矢量自绘兜底
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 解码用户自选图片（P1-4）：与 {@link #decode(Context, int, int, int)} 同一套
     * RGB_565 + 按目标宽高降采样 + OOM 兜底，只是数据源从资源换成磁盘文件。
     *
     * <p>文件不存在 / 是目录 / 0 字节时直接返回 {@code null}，连解码器都不进：
     * 老车机读一次坏文件要白等一次 IO，而且 {@code BitmapFactory} 对空文件本来也解不出来。
     *
     * @param file      自选图片文件
     * @param reqWidth  目标像素宽；传 0 或负数表示该维度不设约束
     * @param reqHeight 目标像素高；传 0 或负数表示该维度不设约束
     * @return 解码成功的位图；失败返回 {@code null}，绝不抛异常
     */
    public static Bitmap decodeFile(File file, int reqWidth, int reqHeight) {
        if (file == null || !file.isFile() || file.length() <= 0L) {
            return null;
        }
        String path = file.getAbsolutePath();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;   // 不是可识别的图片（损坏 / 改后缀）：不硬解
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inSampleSize = WallpaperFit.sampleSize(bounds.outWidth, bounds.outHeight,
                reqWidth, reqHeight);
        try {
            return BitmapFactory.decodeFile(path, options);
        } catch (OutOfMemoryError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
