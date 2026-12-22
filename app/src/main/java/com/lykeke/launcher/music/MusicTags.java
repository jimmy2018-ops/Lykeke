package com.lykeke.launcher.music;

import android.media.MediaMetadataRetriever;

import java.io.File;

/**
 * 直接读音频文件的标签（业务领域层）：U 盘兜底扫盘拿不到 MediaStore 元数据时的替代。
 *
 * <p><b>为什么不用 MediaStore</b>：这条路存在的全部理由就是「媒体库没索引这个卷」，
 * 索引里没有的行，元数据自然也查不到。只能用 {@link MediaMetadataRetriever}
 * 当场读文件头——它对 ID3 / Vorbis / MP4 标签都支持，是平台上唯一不引第三方库的做法。
 *
 * <p><b>读不到标签不算失败</b>：老 U 盘上裸文件很多（没有 ID3），这时曲名退回文件名、
 * 歌手退回「未知歌手」，时长记为未知。<b>绝不能因为读不到元数据就把这首歌丢掉</b>——
 * 用户插 U 盘的目的是听歌，不是看标签。
 *
 * <p><b>线程</b>：读文件头是 IO，<b>必须在后台线程调用</b>。
 */
final class MusicTags {

    /** MediaStore 的 _id 口径：U 盘直扫的文件没有索引行，统一填 0。 */
    static final long NO_MEDIA_ID = 0L;

    /** 读不出时长时的取值。 */
    static final long UNKNOWN_DURATION = 0L;

    /** 读不到曲名 / 歌手时的兜底文案（与 {@link LocalMusicScanner} 口径一致）。 */
    static final String UNKNOWN_TITLE = "未知曲目";
    static final String UNKNOWN_ARTIST = "未知歌手";

    private MusicTags() {
    }

    /**
     * 读一个音频文件，组装成 {@link LocalSong}。
     *
     * @param file 音频文件；null 返回 null
     * @return 曲目；文件读不了也返回带文件名的条目（不为 null 时绝不丢歌）
     */
    static LocalSong read(File file) {
        if (file == null) {
            return null;
        }
        String path = file.getAbsolutePath();
        Tag tag = readTags(path);
        return new LocalSong(NO_MEDIA_ID,
                tag.title.isEmpty() ? titleOf(path) : tag.title,
                tag.artist.isEmpty() ? UNKNOWN_ARTIST : tag.artist,
                tag.album,
                tag.durationMs,
                path,
                file.length());
    }

    /**
     * 读标签；任何异常（文件损坏、格式不支持、retriever 不可用）都退化成空标签。
     *
     * <p>不能用 try-with-resources：{@link MediaMetadataRetriever} 到 API 29 才实现
     * {@code AutoCloseable}，API 19 上编译不过，只能显式 {@code release()}。
     */
    private static Tag readTags(String path) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            Tag tag = new Tag();
            tag.title = text(retriever, MediaMetadataRetriever.METADATA_KEY_TITLE);
            tag.artist = text(retriever, MediaMetadataRetriever.METADATA_KEY_ARTIST);
            tag.album = text(retriever, MediaMetadataRetriever.METADATA_KEY_ALBUM);
            tag.durationMs = duration(retriever);
            return tag;
        } catch (RuntimeException ignored) {
            return new Tag();
        } finally {
            releaseQuietly(retriever);
        }
    }

    private static String text(MediaMetadataRetriever retriever, int key) {
        try {
            String value = retriever.extractMetadata(key);
            return value == null ? "" : value.trim();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static long duration(MediaMetadataRetriever retriever) {
        try {
            String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (value == null) {
                return UNKNOWN_DURATION;
            }
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return UNKNOWN_DURATION;
        } catch (RuntimeException ignored) {
            return UNKNOWN_DURATION;
        }
    }

    private static void releaseQuietly(MediaMetadataRetriever retriever) {
        try {
            retriever.release();
        } catch (RuntimeException ignored) {
            // 文件已被拔盘时 release 可能抛，忽略
        } catch (java.io.IOException ignored) {
            // 同上：释放失败不影响已取到的标签
        }
    }

    /**
     * 从路径推曲名：取文件名、去掉扩展名。
     *
     * <p>纯函数，供单测直调。以下情形都返回 {@link #UNKNOWN_TITLE}：
     * 没有文件名（路径以分隔符结尾）、文件名以点开头且只有扩展名（{@code .mp3}，
     * 是临时文件不是歌）、去完扩展名后为空。
     *
     * @param path 绝对路径或文件名；null 返回 {@link #UNKNOWN_TITLE}
     * @return 曲名，永不为 null / 空串
     */
    static String titleOf(String path) {
        if (path == null) {
            return UNKNOWN_TITLE;
        }
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        } else if (dot == 0) {
            // 整个文件名就是「.扩展名」，没有可用的曲名部分
            name = "";
        }
        name = name.trim();
        return name.isEmpty() ? UNKNOWN_TITLE : name;
    }

    /** 一次读取的全部标签，字段为空串表示没读到。 */
    private static final class Tag {
        String title = "";
        String artist = "";
        String album = "";
        long durationMs = UNKNOWN_DURATION;
    }
}
