package com.lykeke.launcher.lan;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 共享文件的下载与删除（domain 层）：{@link LanTransferServer} 的两个破坏性动作。
 *
 * <p><b>为什么单独一个类</b>：服务器类管连接、路由、上传与落盘；这两个动作只关心
 * 「名字换不换得到一个真文件」和「怎么把字节写出去」，各是各的事，混在一处会让
 * 那个已经承载 accept 循环的类继续变长。
 *
 * <p>名字一律过 {@link SharedFileGuard}：解析不出「确实落在这一个收件目录里的普通文件」
 * 就回 404，不做任何「清洗后照用」的容错。<b>下载绝不整份读进内存</b>——收件目录里
 * 可能是几百 MB 的视频，一次读进堆会顶爆老车机 80MB 的内存上限，所以先出头、
 * 再 8KB 分块流式写正文。写中途对端断开只记一行日志：那是这一个客户端的事，
 * 不能让 accept 循环跟着停下。
 */
final class LanSharedFileService {

    private static final String TAG = "LanShared";

    /** 下载正文的分块大小：8KB，与上传路径同一口径（各自持有，不为此新增跨类常量）。 */
    private static final int IO_BUFFER = 8192;

    private LanSharedFileService() {
    }

    /**
     * 下载一个已收文件：先出响应头，再用 8KB 缓冲流式写进 socket。
     *
     * <p>对端中途断开只记一行日志，不影响 accept 循环；守卫解析不出文件就回 404。
     *
     * @param dir     收件目录
     * @param rawName 已从查询串取出、已做过百分号解码的文件名
     * @param out     响应输出流
     */
    static void download(File dir, String rawName, OutputStream out) throws IOException {
        File file = SharedFileGuard.resolve(dir, rawName);
        if (file == null) {
            out.write(HttpResponder.empty(404));
            return;
        }
        long length = file.length();
        out.write(HttpResponder.downloadHead(file.getName(), length));
        InputStream source = null;
        try {
            source = new BufferedInputStream(new FileInputStream(file));
            byte[] buf = new byte[IO_BUFFER];
            for (long sent = 0; sent < length; ) {
                int n = source.read(buf, 0, (int) Math.min(buf.length, length - sent));
                if (n <= 0) {
                    break;
                }
                out.write(buf, 0, n);
                sent += n;
            }
            out.flush();
        } catch (IOException e) {
            Log.w(TAG, "下载中断: " + e.getClass().getSimpleName());
        } finally {
            closeQuietly(source);
        }
    }

    /**
     * 删除一个已收文件（只由 POST 分支调用，GET 会被浏览器预取误删）。
     *
     * <p>名字过 {@link SharedFileGuard}：不合法一律 404 且不碰任何文件；{@code .part}
     * 与目录同样解析不出来。删不掉（只读卡等）回 500 并把原因写进 JSON。
     *
     * @param dir     收件目录
     * @param rawName 已从查询串取出、已做过百分号解码的文件名
     * @param out     响应输出流
     */
    static void delete(File dir, String rawName, OutputStream out) throws IOException {
        File file = SharedFileGuard.resolve(dir, rawName);
        if (file == null) {
            out.write(HttpResponder.json(404, HttpResponder.errorJson("文件不存在")));
        } else if (file.delete()) {
            out.write(HttpResponder.json("{\"ok\":true}"));
        } else {
            out.write(HttpResponder.json(500, HttpResponder.errorJson("删除失败")));
        }
    }

    private static void closeQuietly(Closeable c) {
        if (c == null) {
            return;
        }
        try {
            c.close();
        } catch (IOException ignored) {
            // 关闭失败不影响主流程
        }
    }
}
