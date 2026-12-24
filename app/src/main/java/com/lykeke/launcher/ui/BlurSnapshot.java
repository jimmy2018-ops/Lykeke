package com.lykeke.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import com.lykeke.launcher.log.AppLog;

/**
 * 桌面像素快照采集（UI 表现层，差距表 #27 / #28）。
 *
 * <p><b>补的是什么</b>：更好的背景模糊是「先截一张桌面的像素快照、再糊快照」，玻璃后面
 * 本类补的是前一条路——{@link #capture} 把目标视图画进一张降采样的位图，
 * 再交 {@link PanelBlurPainter} 去糊。
 *
 * <p><b>为什么用 {@link View#draw(Canvas)} 而不是截屏 API</b>：{@code View#draw} 是
 * 公开 API（API 1 起）、只要视图在自己的窗口里就能画，<b>不申请任何权限</b>；
 * 而 {@code MediaProjection} 要授权对话框、{@code PixelCopy} 是 API 24 起。
 * 老车机（下限 API 19）上这条路是唯一不需要特权的。
 *
 * <p><b>三个必须处理的现实问题</b>：
 * <ol>
 *   <li><b>不能画自己</b>：目标视图里若有「正在被我们贴的玻璃」，{@code draw} 会把上一帧的
 *       玻璃一起画进去，一轮下来越糊越糊。{@link #capture} 只画调进来的那个视图，
 *       调用方负责传「背景层」而不是「自己」；</li>
 *   <li><b>OOM</b>：老车机堆小，分配失败一律返回 {@code null} 并记一行日志，
 *       由 {@link BlurSource} 已经判过的降级链接管；</li>
 *   <li><b>降采样</b>：按 {@link BlurSource#SNAPSHOT_SCALE} 先缩，峰值降到 1/4。</li>
 * </ol>
 *
 * <p><b>分层</b>：只碰 {@code android.graphics.*} 与 {@code android.view.View}，
 * 不 import {@code domain} / {@code data}，不读任何业务数据。
 */
public final class BlurSnapshot {

    private static final String TAG = "BlurSnapshot";

    private BlurSnapshot() {
    }

    /**
     * 把目标视图画进一张降采样的位图。
     *
     * @param source 要截的视图（应当是「背景层」，不要传正在贴玻璃的那个视图）；null 返回 null
     * @return 未糊的位图；视图未测量 / 尺寸为 0 / OOM 时返回 {@code null}
     */
    public static Bitmap capture(View source) {
        return capture(source, BlurSource.SNAPSHOT_SCALE);
    }

    /**
     * 指定降采样倍数地截一张。
     *
     * @param source 要截的视图
     * @param scale  降采样倍数（≥1；1 表示原尺寸）
     * @return 位图；任何一步失败返回 {@code null}
     */
    public static Bitmap capture(View source, int scale) {
        if (source == null) {
            return null;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= 0 || height <= 0) {
            return null;                    // 还没排版：画出来是一张 0×0 的图
        }
        int divisor = Math.max(1, scale);
        int targetW = Math.max(1, width / divisor);
        int targetH = Math.max(1, height / divisor);
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.scale(targetW / (float) width, targetH / (float) height);
            source.draw(canvas);
            return bitmap;
        } catch (OutOfMemoryError e) {
            AppLog.w(TAG, "快照 OOM，回落壁纸 / 半透明");
            recycleQuietly(bitmap);
            return null;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "快照失败：" + e.getClass().getSimpleName());
            recycleQuietly(bitmap);
            return null;
        }
    }

    /** 回收；已回收 / null 都忽略。 */
    private static void recycleQuietly(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            try {
                bitmap.recycle();
            } catch (RuntimeException ignored) {
                // 回收失败不影响结果，也不值得抛到 UI 层
            }
        }
    }
}
