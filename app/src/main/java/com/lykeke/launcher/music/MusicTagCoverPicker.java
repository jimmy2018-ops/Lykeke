package com.lykeke.launcher.music;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import com.lykeke.launcher.R;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * 「换封面」的**系统文件选择器**桥（UI 层的薄接线，无状态机）。
 *
 * <p><b>为什么走系统选择器而不是自造选图控件</b>：§8.14.6 那一族的纪律
 * （不造字符盘）在选图这一侧同源——系统 {@code ACTION_GET_CONTENT} 已经能翻目录、
 * 认缩略图、兼容各家 ROM 的 SAF；自造一个只是把那些坑重做一遍，
 * 还要自己接权限与存储路径。
 *
 * <p><b>只暂存一枚 URI，不落盘</b>：选中的图在保存时才被读成字节，
 * 读完即用即弃（封面最终要写进 MP3 的 ID3，本地不留副本）。
 *
 * <p><b>与 {@code wallpaper/WallpaperImagePicker} 同一副骨架</b>：
 * {@code ACTION_GET_CONTENT} 的结果只能由 Activity 的 {@code onActivityResult} 收到，
 * 而发起选择的可能是弹层里的视图——因此做一层静态桥：
 * 宿主把结果交进来，页面在结果返回前被销毁也不会丢，下次打开照样补收。
 */
public final class MusicTagCoverPicker {

    /** 本模块独占的请求码；其它模块用别的码，不会串。 */
    public static final int REQUEST_PICK_COVER = 0x5103;

    /** 待消费的 URI；同一时刻最多一枚，后到的覆盖先到的。 */
    private static volatile Uri pending;

    private MusicTagCoverPicker() {
    }

    /**
     * 组装选择器 Intent：只收可打开的单张图片，不限定来源应用。
     *
     * @param context 任意 Context
     * @return 选择器 Intent
     */
    public static Intent buildIntent(Context context) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        return Intent.createChooser(intent, title(context));
    }

    /** 选择器标题（走资源，避免在代码里写中文串）。 */
    private static String title(Context context) {
        return context == null ? "" : context.getString(R.string.music_tag_cover_pick);
    }

    /**
     * 宿主 Activity 在 {@code onActivityResult} 里转发进来。
     *
     * @param requestCode 请求码
     * @param resultCode  结果码
     * @param data        结果数据
     * @return true 表示这是本模块的选择结果（已被收下），调用方可据此跳过自身逻辑
     */
    public static boolean deliver(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_COVER) {
            return false;
        }
        Uri uri = (resultCode == Activity.RESULT_OK && data != null) ? data.getData() : null;
        pending = uri;      // 用户取消时置空，避免上一次的旧图被误用
        return true;
    }

    /** 取走待消费的 URI（取走即清空）；没有结果时返回 null。 */
    public static Uri consume() {
        Uri uri = pending;
        pending = null;
        return uri;
    }

    /**
     * 读 URI 里的图片字节（PNG / JPEG 原样）。
     *
     * <p><b>为什么要压到 1MB 以内</b>：ID3 的标签体上限就是 1MB
     * （{@code Id3Frames#MAX_TAG_BYTES}），封面超出时 {@code Id3Writer}
     * 会**丢掉封面、保住文字**——用户会以为封面没换。所以这里先按尺寸压一遍，
     * 让大多数用户选的图能真的写进去。
     *
     * <p><b>压过仍然太大怎么办</b>：那就按原样返回，由写入侧决定丢不丢
     * （界面会如实显示「封面太大了，标题已经改好了」那一句）。
     *
     * @param context 任意 Context
     * @param uri     图片 URI
     * @return 图片字节；读不到返回 null
     */
    public static byte[] readBytes(Context context, Uri uri) {
        if (context == null || uri == null) {
            return null;
        }
        InputStream in = null;
        try {
            in = context.getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            byte[] raw = readAll(in);
            byte[] scaled = downscale(context, uri, raw);
            return scaled == null ? raw : scaled;
        } catch (Exception e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        } finally {
            close(in);
        }
    }

    /**
     * 大图压到 1MB 以内（按最长边 1024px 缩）。
     *
     * @param context 任意 Context
     * @param uri     图片 URI（用于读尺寸）
     * @param raw     原始字节
     * @return 压好的字节；不需要压时返回 null（调用方用原图）
     */
    private static byte[] downscale(Context context, Uri uri, byte[] raw) {
        if (raw.length <= MAX_COVER_BYTES) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            Bitmap bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (bitmap == null) {
                return null;
            }
            int longest = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (longest > MAX_COVER_EDGE) {
                float scale = (float) MAX_COVER_EDGE / (float) longest;
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                        Math.max(1, Math.round(bitmap.getWidth() * scale)),
                        Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
                bitmap.recycle();
                bitmap = scaled;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
            bitmap.recycle();
            byte[] bytes = out.toByteArray();
            return bytes.length <= MAX_COVER_BYTES ? bytes : null;
        } catch (RuntimeException e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** 读一个流的内容（上限 4MB，防止选到巨大的文件把内存吃光）。 */
    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) > 0) {
            total += read;
            if (total > MAX_RAW_BYTES) {
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /** 关流不抛。 */
    private static void close(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (Exception ignored) {
            // 关不掉不影响已经读到的字节
        }
    }

    /** 封面字节上限：与 {@code Id3Frames#MAX_TAG_BYTES} 同档（1MB）。 */
    private static final int MAX_COVER_BYTES = 1 << 20;

    /** 压缩后的最长边（px）。 */
    private static final int MAX_COVER_EDGE = 1024;

    /** 原始文件读取上限（4MB）：再大的图压完也超 1MB，直接放弃。 */
    private static final int MAX_RAW_BYTES = 4 << 20;
}
