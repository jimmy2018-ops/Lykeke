package com.lykeke.launcher.wallpaper;

import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 用平台解码器读宽高的视频校验实现（data 层）。
 *
 * <p>{@link MediaMetadataRetriever} 是 API 10 起的公开类，只读容器头里的宽高，不解码画面，
 * 也不新增权限。部分车机上 {@code setDataSource} 要 100~300ms，故异步入口扔进单线程池、
 * 结果投回主线程——与 {@link VideoLibrary} 同一套路。
 *
 * <p>异常一律吞掉转 {@link ValidationResult#unknown()}：损坏文件、编码不支持、没存储权限
 * 在老车机上都是常态，不该让选壁纸这一步崩掉，放行后由播放失败路径兜底。
 */
public class MediaVideoValidator implements VideoValidator {

    /** 读宽高的接缝：生产走平台 retriever，单测换桩。 */
    interface SizeReader {
        /** @return {@code [宽, 高]}；读不到返回 null */
        int[] read(String path);
    }

    /** 回调投递接缝：生产投主线程，单测可同步执行。 */
    interface Poster {
        void post(Runnable task);
    }

    private static volatile MediaVideoValidator instance;

    private final SizeReader reader;
    private final Executor io;
    private final Poster poster;

    /** 生产构造：平台 retriever + 单线程池 + 主线程回调。 */
    public MediaVideoValidator() {
        this(new RetrieverReader(), singleThreadIo(), new MainPoster());
    }

    MediaVideoValidator(SizeReader reader, Executor io, Poster poster) {
        this.reader = reader;
        this.io = io;
        this.poster = poster;
    }

    public static MediaVideoValidator getInstance() {
        if (instance == null) {
            synchronized (MediaVideoValidator.class) {
                if (instance == null) {
                    instance = new MediaVideoValidator();
                }
            }
        }
        return instance;
    }

    @Override
    public ValidationResult validate(String path) {
        if (path == null || path.isEmpty()) {
            return ValidationResult.unknown();
        }
        try {
            int[] size = reader.read(path);
            return size == null || size.length < 2
                    ? ValidationResult.unknown() : ValidationResult.of(size[0], size[1]);
        } catch (Exception unreadable) {
            return ValidationResult.unknown();
        }
    }

    @Override
    public void validateAsync(final String path, final Callback cb) {
        if (cb == null) {
            return;
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                final ValidationResult result = validate(path);
                poster.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onValidated(path, result);
                    }
                });
            }
        });
    }

    /** 元数据字符串 → 宽高；任一项不可解析按读不到处理（返回 null）。 */
    static int[] parseSize(String width, String height) {
        try {
            int w = Integer.parseInt(width.trim());
            int h = Integer.parseInt(height.trim());
            return w > 0 && h > 0 ? new int[]{w, h} : null;
        } catch (NumberFormatException notANumber) {
            return null;
        } catch (NullPointerException missing) {
            return null;              // 部分车机 ROM 对不支持的容器直接回 null
        }
    }

    private static Executor singleThreadIo() {
        return Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "lykeke-video-validator");
                thread.setPriority(Thread.MIN_PRIORITY + 2);
                return thread;
            }
        });
    }

    /** 平台 retriever 读宽高：release 放 finally，且吞掉 release 自身的异常。 */
    private static final class RetrieverReader implements SizeReader {
        @Override
        public int[] read(String path) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(path);
                return parseSize(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            } finally {
                try {
                    retriever.release();   // API 34 起声明 IOException，老版本不声明，故按 Exception 兜
                } catch (Exception ignored) {
                    // 释放失败不影响判定结果
                }
            }
        }
    }

    /** 主线程投递：与 VideoLibrary 一致，回调统一回 UI 线程。 */
    private static final class MainPoster implements Poster {
        private final Handler main = new Handler(Looper.getMainLooper());

        @Override
        public void post(Runnable task) {
            main.post(task);
        }
    }
}
