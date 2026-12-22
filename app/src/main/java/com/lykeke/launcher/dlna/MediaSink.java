package com.lykeke.launcher.dlna;

import java.io.IOException;
import java.io.OutputStream;

/**
 * 当前这首歌的字节来源（平台层接口）。
 *
 * <p><b>为什么要有它</b>：投屏设备拉歌走本机 HTTP 服务（{@link DlnaMediaServer}），
 * 服务端只该吐「当前这一首」的字节。真实实现从播放缓存 / 文件读，测试用假实现给固定字节，
 * 这样 {@code Range} 切分与响应头构造都能在 JVM 上单测，不需要真的读文件。
 *
 * <p><b>只服务当前这一首</b>：实现方返回的永远是「此刻正在投的这首」，
 * 不做全盘目录枚举，路径上再叠一次性 token，避免把存储暴露给同网段。
 */
public interface MediaSink {

    /**
     * 当前这首歌的总字节数。
     *
     * @return 字节数；当前没有可投的歌返回负数（服务端据此回 404）
     */
    long size();

    /**
     * 当前这首歌的 MIME 类型，用于 {@code Content-Type}。
     *
     * @return MIME 串；无法判定时返回 {@code application/octet-stream}
     */
    String mimeType();

    /**
     * 把 {@code [start, end]}（闭区间）区间的字节写进 {@code out}。
     *
     * <p>实现方应把区间裁剪到实际可读范围：越界的起始按 0、越界的结尾按总长减一，
     * 写不出任何字节时安静结束，不抛。服务端负责把区间算好再调这里。
     *
     * @param start 起始字节（含）
     * @param end   结束字节（含）
     * @param out   输出流，由调用方负责关闭
     * @throws IOException 读源失败
     */
    void writeRange(long start, long end, OutputStream out) throws IOException;
}
