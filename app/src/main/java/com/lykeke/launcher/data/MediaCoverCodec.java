package com.lykeke.launcher.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.lykeke.launcher.dashboard.MediaCoverBudget;
import com.lykeke.launcher.dashboard.MediaCastInfo;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.InvocationTargetException;

/**
 * 封面字节 → 厂商接口能吃的形态（data 层，{@link DimMediaCastClient} 的辅助类）。
 *
 * <p><b>为什么不把压缩写在 main 里</b>：本工程在 API 19 上也要能跑，
 * {@code Bitmap} 的每次解码都是堆分配。把「解码 + 按 {@link MediaCoverBudget} 缩边」
 * 收在一个类里，好处是只有一处碰 {@code BitmapFactory}，也便于整块关掉。
 *
 * <p><b>两条出口</b>，因为厂商接口的封面参数只有这两种可能：
 * <ul>
 *   <li>{@code byte[]} 参数 → 原样过预算（见 {@link #asBytes}），不重压；</li>
 *   <li>{@code Bitmap} 参数 → 先按 {@link MediaCoverBudget#fitEdge} 算目标边，
 *       用 {@code inSampleSize} 粗降到 2 倍以内再 {@code createScaledBitmap} 精缩一次，
 *       最后 {@link #encodedHint} 记录该边长按像素口径的占用。</li>
 * </ul>
 *
 * <p><b>宁可不显示封面</b>：解码失败、缩到下限仍装不下，一律返回 null 让调用方跳过。
 * 一张封面换一次 {@code TransactionTooLargeException} 不划算。
 *
 * <p><b>不抛异常</b>：全部 catch，失败只记类型名。
 */
final class MediaCoverCodec {

    private static final String TAG = "DimMediaCast";

    /** 解码失败时用的最小可读边（像素）；低于它不谈可读性。 */
    private static final int DECODE_FLOOR_PX = 64;

    private MediaCoverCodec() {
    }

    /**
     * 字节口径准入：装得下就原样交出去，装不下返回 null（调用方跳过封面）。
     *
     * @param cover  已压好的字节；null / 空 → null
     * @param budget 预算；null 按标准预算
     * @return 可送进跨进程调用的字节；不该传时 null
     */
    static byte[] asBytes(byte[] cover, MediaCoverBudget budget) {
        if (cover == null || cover.length == 0) {
            return null;
        }
        MediaCoverBudget effective = budget != null ? budget : MediaCoverBudget.standard();
        return effective.clip(cover);
    }

    /**
     * 像素口径：把字节解成一张预算内的 {@link Bitmap}。
     *
     * @param cover  已压好的字节；null / 空 → null
     * @param budget 预算；null 按标准预算
     * @return 缩好的位图；解不出或缩到下限仍超预算时 null
     */
    static Bitmap asBitmap(byte[] cover, MediaCoverBudget budget) {
        if (cover == null || cover.length == 0) {
            return null;
        }
        MediaCoverBudget effective = budget != null ? budget : MediaCoverBudget.standard();
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(cover, 0, cover.length, bounds);
            int edge = effective.fitEdge(bounds.outWidth, bounds.outHeight);
            if (edge <= 0) {
                AppLog.w(TAG, "封面超出预算，跳过");
                return null;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, edge);
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeByteArray(cover, 0, cover.length, options);
            return decoded == null ? null : scaleTo(decoded, edge);
        } catch (OutOfMemoryError oom) {
            // 老车机堆小，解一张大图就可能 OOM：宁可不显示封面，也不能把桌面带走
            AppLog.w(TAG, "封面解码内存不足，跳过");
        } catch (Throwable t) {
            AppLog.w(TAG, "封面解码失败: " + typeOf(t));
        }
        return null;
    }

    /**
     * 这张字节按像素口径会被估成多少字节（用于记账「实际传递量」）。
     *
     * <p>为什么用一个估算而不是真去读 {@code Bitmap.getByteCount()}：调用点拿不到
     * 位图对象（它已经交给厂商接口了），而 {@code edge²×4} 正是 Parcel 的传输量口径。
     *
     * @param cover 已压好的字节；null → 0
     * @return 估算的传输字节数；解不出尺寸时按字节长度返回
     */
    static int encodedHint(byte[] cover, MediaCoverBudget budget) {
        if (cover == null || cover.length == 0) {
            return 0;
        }
        MediaCoverBudget effective = budget != null ? budget : MediaCoverBudget.standard();
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(cover, 0, cover.length, bounds);
            int edge = effective.fitEdge(bounds.outWidth, bounds.outHeight);
            return edge > 0 ? MediaCoverBudget.pixelBytes(edge) : 0;
        } catch (Throwable t) {
            return cover.length;
        }
    }

    /** 用 2 的幂粗降：{@code inSampleSize} ≤ 2 时不缩，避免为省一次缩放反而糊掉小图。 */
    static int sampleSizeFor(int width, int height, int targetEdge) {
        if (width <= 0 || height <= 0 || targetEdge <= 0) {
            return 1;
        }
        int longest = Math.max(width, height);
        int sample = 1;
        while (longest / (sample * 2) >= targetEdge) {
            sample *= 2;
        }
        return sample;
    }

    /** 精缩到目标最长边；已经够小就原样返回（不白白多分配一张）。 */
    private static Bitmap scaleTo(Bitmap source, int targetEdge) {
        int width = source.getWidth();
        int height = source.getHeight();
        int longest = Math.max(width, height);
        if (longest <= targetEdge || longest <= 0) {
            return source;
        }
        float ratio = (float) targetEdge / (float) longest;
        int targetW = Math.max(1, Math.round(width * ratio));
        int targetH = Math.max(1, Math.round(height * ratio));
        Bitmap scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true);
        if (scaled != source) {
            source.recycle();
        }
        return scaled;
    }

    /**
     * 把「有封面 / 没封面」压成一个便宜的指纹，用于判断「这张图与上次是不是同一张」。
     *
     * <p><b>为什么不是引用比较</b>：值对象不该被实现长期钉住（见
     * {@link com.lykeke.launcher.dashboard.IDashboardMediaCast} 的「不吸内存」）。
     * <b>为什么不是全量 hashCode</b>：全量要扫一遍几十万字节，而这里只需要区分
     * 「同一首的重复推送」与「切歌了」，采样足够。
     *
     * @param cover 封面字节；null / 空 → 0（表示没有封面）
     * @return 指纹；0 专指「没有封面」
     */
    static long fingerprint(byte[] cover) {
        if (cover == null || cover.length == 0) {
            return 0L;
        }
        int step = Math.max(1, cover.length / 16);
        long hash = cover.length;
        for (int i = 0; i < cover.length; i += step) {
            hash = hash * 31L + (cover[i] & 0xFF);
        }
        return hash == 0L ? 1L : hash;
    }

    /** 内容指纹：歌名/歌手/播放态/封面合起来，用于「内容没变就别重推」。 */
    static long contentKey(MediaCastInfo info) {
        if (info == null) {
            return 0L;
        }
        long hash = info.title.hashCode();
        hash = hash * 31L + info.artist.hashCode();
        hash = hash * 31L + info.state;
        hash = hash * 31L + fingerprint(info.cover);
        return hash;
    }

    /** 异常类型名：真实原因在 {@code getCause()} 里，日志只记类型名（不记歌名）。 */
    private static String typeOf(Throwable t) {
        Throwable cause = t instanceof InvocationTargetException
                ? ((InvocationTargetException) t).getCause() : t;
        return cause != null ? cause.getClass().getSimpleName() : t.getClass().getSimpleName();
    }
}
