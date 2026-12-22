package com.lykeke.launcher.music;

import com.lykeke.launcher.dlna.MediaSink;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;

/**
 *
 * <p><b>为什么自己写而不是用 {@code DlnaPlatform#newFileSink}</b>：
 * 那个工厂在构造时就固定了文件与 MIME。而投屏是**会话制**的——
 * 换歌之后同一个媒体服务要吐的是**新那一首**的字节。
 * 把「当前文件」做成可变字段，媒体服务就只建一次、
 * 换歌时只换这一个字段（不必重建控制器、不必丢设备列表）。
 *
 * <p><b>按区间读，不整份读进内存</b>：老车机 80MB 内存上限，
 * 一首 10MB 的歌不该整份进内存。
 */
final class MusicCastSink implements MediaSink {

    /** 当前这首歌的文件；null = 没有可投的歌（服务端据此回 404）。 */
    private File file;

    /** 当前这首歌的 MIME。 */
    private String mimeType = "audio/mpeg";

    /**
     * 换成当前这一首。
     *
     * @param path 歌曲路径；null 表示没有可投的歌
     */
    void setTrack(String path) {
        file = path == null ? null : new File(path);
        mimeType = mimeOf(path);
    }

    /** 由文件后缀猜 MIME（认不出来就用默认的 audio/mpeg）。 */
    static String mimeOf(String path) {
        if (path == null) {
            return "audio/mpeg";
        }
        String lower = path.toLowerCase();
        if (lower.endsWith(".m4a") || lower.endsWith(".aac")) {
            return "audio/mp4";
        }
        if (lower.endsWith(".ogg")) {
            return "audio/ogg";
        }
        if (lower.endsWith(".wav")) {
            return "audio/wav";
        }
        if (lower.endsWith(".flac")) {
            return "audio/flac";
        }
        return "audio/mpeg";
    }

    @Override
    public long size() {
        return file != null && file.isFile() ? file.length() : -1L;
    }

    @Override
    public String mimeType() {
        return mimeType;
    }

    @Override
    public void writeRange(long start, long end, OutputStream out) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("媒体文件不存在");
        }
        long length = file.length();
        long from = Math.max(0L, Math.min(start, length));
        long to = Math.max(from, Math.min(end, length - 1L));
        RandomAccessFile source = new RandomAccessFile(file, "r");
        try {
            source.seek(from);
            byte[] buffer = new byte[8192];
            long remaining = to - from + 1L;
            while (remaining > 0L) {
                int want = (int) Math.min(buffer.length, remaining);
                int read = source.read(buffer, 0, want);
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                remaining -= read;
            }
        } finally {
            source.close();
        }
    }
}
