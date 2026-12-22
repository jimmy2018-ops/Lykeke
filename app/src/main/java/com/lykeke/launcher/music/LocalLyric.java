package com.lykeke.launcher.music;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Collections;
import java.util.List;

/**
 * 本地歌词文件（data 层）。
 *
 * <p>只认与音频同名的 {@code .lrc} 边车文件（{@code /sdcard/Music/x.mp3}
 * 对应 {@code /sdcard/Music/x.lrc}）。车机上不保证有网，因此在线歌词不作为依赖：
 * 没有边车文件就返回空列表，界面显示「歌词为空」。
 *
 * <p>不做任何网络请求，也不写文件。
 */
public final class LocalLyric {

    /** 边车文件扩展名。 */
    public static final String LRC_EXT = ".lrc";

    private static final int MAX_LINES = 400;

    private LocalLyric() {
    }

    /**
     * 音频路径 → 歌词边车路径。纯函数，可单测。
     *
     * @param audioPath 音频绝对路径
     * @return 同名 .lrc 路径；入参为空或没有扩展名时返回 null
     */
    public static String sidecarPath(String audioPath) {
        if (audioPath == null || audioPath.isEmpty()) {
            return null;
        }
        int dot = audioPath.lastIndexOf('.');
        int sep = Math.max(audioPath.lastIndexOf('/'), audioPath.lastIndexOf('\\'));
        if (dot <= sep + 1) {
            return null;
        }
        return audioPath.substring(0, dot) + LRC_EXT;
    }

    /** 该音频是否有同名歌词文件。 */
    public static boolean hasLyric(String audioPath) {
        String lrc = sidecarPath(audioPath);
        return lrc != null && new File(lrc).isFile();
    }

    /**
     * 读取并解析歌词。
     *
     * @param audioPath 音频绝对路径
     * @return 按时间排序的歌词行；文件缺失或读失败返回空列表（不返回 null）
     */
    public static List<LyricLine> read(String audioPath) {
        String lrc = sidecarPath(audioPath);
        if (lrc == null) {
            return Collections.emptyList();
        }
        File file = new File(lrc);
        if (!file.isFile()) {
            return Collections.emptyList();
        }
        String raw = readText(file);
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<LyricLine> lines = Lrc.parse(raw);
        return lines.size() > MAX_LINES ? lines.subList(0, MAX_LINES) : lines;
    }

    /**
     * 读文本内容。车机上的歌词文件常见 UTF-8，少数老文件是 GBK：
     * 先按 UTF-8 读，出现替换字符再按 GBK 重读一次。
     */
    private static String readText(File file) {
        String utf8 = decode(file, "UTF-8");
        if (utf8 != null && utf8.indexOf('\uFFFD') < 0) {
            return utf8;
        }
        String gbk = decode(file, "GBK");
        if (gbk != null && gbk.indexOf('\uFFFD') < 0) {
            return gbk;
        }
        return utf8 != null ? utf8 : gbk;
    }

    private static String decode(File file, String charset) {
        StringBuilder sb = new StringBuilder((int) Math.min(file.length(), 1 << 16));
        InputStreamReader reader = null;
        try {
            reader = new InputStreamReader(new FileInputStream(file), charset);
            char[] buf = new char[1024];
            int read;
            while ((read = reader.read(buf)) > 0) {
                sb.append(buf, 0, read);
                if (sb.length() > (1 << 19)) {
                    break;
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            close(reader);
        }
    }

    private static void close(InputStreamReader reader) {
        if (reader == null) {
            return;
        }
        try {
            reader.close();
        } catch (Exception ignored) {
            // 读取失败已经返回 null，关闭异常不影响结果
        }
    }
}
