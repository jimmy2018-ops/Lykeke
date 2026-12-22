package com.lykeke.launcher.hud;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * HUD 图文下发。
 *
 * <p>车机上把图送到 HUD 屏，常见三条路：蓝牙通道（{@link SppHudChannel}）、
 * 语音底座的推送通道、以及本机的 HTTP 取图 —— HUD 端自己发起 HTTP 请求来拿图。
 *
 * <p>第三条是最稳的：图片落在本机文件里，由 HUD 端主动拉，
 * 不涉及大文件在蓝牙上分片，也不依赖双方写操作的时序。
 * 这里把图写进固定的目录，并用广播通知，让 HUD 端知道有更新。
 *
 * <p>这些都是公开的 IPC 机制，不涉及任何权限绕过。对方的广播 action
 * 各家不同，所以做成可配置的；配置为空时只落盘不广播，
 * HUD 端按固定路径取图即可。
 */
public final class HudDelivery {

    private static final String TAG = "HudDelivery";

    /** 供 HUD 端拉取的文件名，需与 HUD 端约定一致。 */
    public static final String FILE_NAME = "hud_lane.jpg";

    private HudDelivery() {
    }

    /** 下发结果。 */
    public static class Result {
        /** 图是否成功落盘。 */
        public final boolean saved;
        /** 图的绝对路径。 */
        public final String path;
        /** 字节数。 */
        public final int bytes;
        /** 广播是否发出。 */
        public final boolean broadcast;
        /** 失败原因，saved 为 true 时为 null。 */
        public final String error;

        Result(boolean saved, String path, int bytes, boolean broadcast, String error) {
            this.saved = saved;
            this.path = path;
            this.bytes = bytes;
            this.broadcast = broadcast;
            this.error = error;
        }
    }

    /**
     * 把 JPEG 写到本机固定路径，供 HUD 端取用。
     *
     * @param ctx    上下文
     * @param jpeg   图片数据
     * @param dir    存放目录，一般取应用外部目录，车机上的 HUD 进程读得到
     * @param action 广播 action；为空则只落盘
     */
    public static Result deliver(Context ctx, byte[] jpeg, File dir, String action) {
        if (jpeg == null || jpeg.length == 0) {
            return new Result(false, null, 0, false, "图片数据为空");
        }
        File target = new File(dir, FILE_NAME);
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return new Result(false, target.getAbsolutePath(), 0, false,
                        "无法创建目录 " + dir.getAbsolutePath());
            }
            // 先写临时文件再改名：HUD 端如果正在读，
            // 不会读到写了一半的图
            File tmp = new File(dir, FILE_NAME + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(jpeg);
                fos.flush();
                fos.getFD().sync();
            } finally {
                closeQuietly(fos);
            }
            if (target.exists() && !target.delete()) {
                return new Result(false, target.getAbsolutePath(), 0, false,
                        "旧文件删不掉，请检查目录权限");
            }
            if (!tmp.renameTo(target)) {
                return new Result(false, target.getAbsolutePath(), 0, false,
                        "临时文件改名失败");
            }
        } catch (Exception e) {
            return new Result(false, target.getAbsolutePath(), 0, false, describe(e));
        }

        boolean sent = false;
        if (action != null && !action.trim().isEmpty()) {
            try {
                Intent i = new Intent(action.trim());
                // 有些接收方读的是 EXTRA_STREAM 而不是 file:// URI
                i.putExtra("path", target.getAbsolutePath());
                i.putExtra("file", target.getAbsolutePath());
                i.setData(Uri.fromFile(target));
                i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                ctx.sendBroadcast(i);
                sent = true;
            } catch (Exception e) {
                Log.w(TAG, "广播发送失败: " + describe(e));
            }
        }
        return new Result(true, target.getAbsolutePath(), jpeg.length, sent, null);
    }

    /** 取默认存放目录。外部目录优先，车机重启后不丢。 */
    public static File defaultDir(Context ctx) {
        return ctx.getExternalFilesDir(null);
    }

    private static void closeQuietly(OutputStream s) {
        try {
            s.close();
        } catch (Exception ignored) {
            // 忽略关闭异常
        }
    }

    private static String describe(Exception e) {
        Throwable t = e.getCause() != null ? e.getCause() : e;
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }
}