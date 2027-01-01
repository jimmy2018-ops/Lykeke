package com.lykeke.launcher.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.HexDigest;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 歌词获取调度（domain 层）。
 *
 * <p>按「离线优先」的三级顺序取词，前一级拿不到才走下一级：
 * <ol>
 *   <li>音频同名边车 {@code .lrc}（{@link LocalLyric}）——用户自己放的最准；</li>
 *   <li>缓存目录 {@code <cacheDir>/lyrics/} 下按「歌名 + 歌手」哈希命名的文件；</li>
 *   <li>在线源列表 {@link ILyricProvider}，按注册顺序逐个尝试，命中即停。</li>
 * </ol>
 *
 * <p>在线结果必须过两道闸才落盘：{@link Lrc#isUsable} 判有效歌词（挡掉「纯音乐，请欣赏」
 * 这类占位行），{@link Match#score} 判曲目匹配（挡掉同名翻唱 / 伴奏）。任一源抛异常
 * 只跳过该源——车机上某个接口挂掉不能连带把歌词整条链路弄崩。
 *
 * <p>线程：{@link #load} 是同步的，必须在后台线程调用；{@link #loadAsync} 自己起一条
 * 低优先级 IO 线程，并把结果切回主线程。本类不联网、不碰界面。
 */
public class LyricFetcher {

    /** 缓存子目录，位于 {@code getCacheDir()} 下。 */
    public static final String CACHE_DIR = "lyrics";

    /** 歌词来自音频边车文件。 */
    public static final String SOURCE_LOCAL = "local";

    /** 歌词来自本地缓存。 */
    public static final String SOURCE_CACHE = "cache";

    /** 没有取到歌词。 */
    public static final String SOURCE_NONE = "";

    /** 缓存文件读取上限：正常歌词远小于此，超限说明文件已损坏。 */
    private static final int MAX_CACHE_BYTES = 256 * 1024;

    /** 缓存目录总量上限：10MB。超过就按最后修改时间淘汰最旧的。 */
    static final long CACHE_LIMIT_BYTES = 10L * 1024L * 1024L;

    private final File cacheDir;
    private final List<ILyricProvider> providers;
    private ExecutorService io;
    private Handler main;

    /**
     * 生产构造：缓存落 {@code getCacheDir()/lyrics/}，在线源为 {@link OnlineLyricProvider}。
     *
     * <p>在线源排最后：边车与缓存都拿不到才会联网，断网车机上等于不联网。
     */
    public LyricFetcher(Context context) {
        this(new File(context.getApplicationContext().getCacheDir(), CACHE_DIR),
                Collections.<ILyricProvider>singletonList(new OnlineLyricProvider()));
    }

    /**
     * 可注入构造，供单测与后续接入真实在线源。
     *
     * @param cacheDir  缓存目录，可为 null（此时不读写缓存）
     * @param providers 在线源，按尝试顺序；null 或空表示没有在线源
     */
    public LyricFetcher(File cacheDir, List<ILyricProvider> providers) {
        this.cacheDir = cacheDir;
        List<ILyricProvider> copy = new ArrayList<ILyricProvider>();
        if (providers != null) {
            copy.addAll(providers);
        }
        this.providers = Collections.unmodifiableList(copy);
    }

    /**
     * 同步取词，必须在后台线程调用。
     *
     * @param audioPath   音频绝对路径，可为 null（此时跳过边车歌词）
     * @param title       歌名，可为 null
     * @param artist      歌手，未知传空串或 null
     * @param durationSec 时长（秒），0 表示未知
     * @return 取词结果，永远不会为 null；没取到时 {@link Result#lines} 为空列表
     */
    public Result load(String audioPath, String title, String artist, int durationSec) {
        List<LyricLine> local = LocalLyric.read(audioPath);
        if (Lrc.isUsable(local)) {
            return new Result(local, SOURCE_LOCAL);
        }
        return loadOnline(title, artist, durationSec);
    }

    /**
     *
     * <p><b>为什么需要它</b>：云盘里的音频没有本地边车文件——它此刻可能还没下载到本机，
     * 即便下了也在 {@code getCacheDir()/cloud/} 里且没有同名 {@code .lrc}。
     * 传下载缓存路径给 {@link #load} 也只会白做一次文件存在性检查，
     * 而且语义上"云盘文件的边车"这件事根本不存在。这条路只查缓存与在线源。
     *
     * <p>同步方法，必须在后台线程调用。
     *
     * @param title       歌名，可为 null
     * @param artist      歌手，未知传空串或 null
     * @param durationSec 时长（秒），0 表示未知
     * @return 取词结果，永不为 null；没取到时 {@link Result#lines} 为空列表
     */
    public Result loadOnline(String title, String artist, int durationSec) {
        List<LyricLine> cached = readCache(title, artist);
        if (Lrc.isUsable(cached)) {
            return new Result(cached, SOURCE_CACHE);
        }
        return fetchOnline(title, artist, durationSec);
    }

    /**
     * 后台取词，结果切回主线程回调。
     *
     * <p>页面销毁时调用 {@link #close()} 释放线程，避免反复进出音乐页堆积线程。
     *
     * @param cb 回调，可为 null（只取不回调，用于预热）
     */
    public void loadAsync(final String audioPath, final String title, final String artist,
                          final int durationSec, final Callback cb) {
        executor().execute(new Runnable() {
            @Override
            public void run() {
                final Result result = load(audioPath, title, artist, durationSec);
                if (cb == null) {
                    return;
                }
                mainHandler().post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(result);
                    }
                });
            }
        });
    }

    /** 停止后台线程；已提交的任务会执行完。重复调用无副作用。 */
    public void close() {
        if (io != null) {
            io.shutdown();
            io = null;
        }
    }

    /**
     * 缓存文件名：歌名 + 歌手归一化后的 MD5。
     *
     * <p>用哈希而不是原文做文件名，既避开 Windows / FAT32 的非法字符，
     * 也不会在目录里暴露歌名。纯函数，可单测。
     */
    public static String cacheKey(String title, String artist) {
        String raw = Match.normalize(Match.clean(title)) + "|" + Match.normalize(Match.cleanArtist(artist));
        return HexDigest.md5(raw);
    }

    /** 逐个源尝试，第一个通过校验的命中即写缓存并返回。 */
    private Result fetchOnline(String title, String artist, int durationSec) {
        String safeTitle = title == null ? "" : title.trim();
        String safeArtist = artist == null ? "" : artist.trim();
        if (safeTitle.isEmpty()) {
            return Result.none();
        }
        for (ILyricProvider provider : providers) {
            if (provider == null) {
                continue;
            }
            ILyricProvider.Hit hit = tryFetch(provider, safeTitle, safeArtist, durationSec);
            if (hit == null) {
                continue;
            }
            writeCache(safeTitle, safeArtist, hit.lines);
            return new Result(hit.lines, provider.name());
        }
        return Result.none();
    }

    /** 调一个源并校验；源抛异常或结果不合格时返回 null，不中断整条链。 */
    private static ILyricProvider.Hit tryFetch(ILyricProvider provider, String title,
                                               String artist, int durationSec) {
        try {
            ILyricProvider.Hit hit = provider.fetchHit(title, artist, durationSec);
            return matches(title, artist, durationSec, hit) ? hit : null;
        } catch (Exception e) {
            // 单个源失败（断网、接口改版、解析异常）只影响它自己
            return null;
        }
    }

    /** 命中校验：歌词有效 + 曲目对得上。 */
    private static boolean matches(String title, String artist, int durationSec,
                                   ILyricProvider.Hit hit) {
        if (hit == null || hit.lines == null || !Lrc.isUsable(hit.lines)) {
            return false;
        }
        String candTitle = hit.title == null ? "" : hit.title.trim();
        // 源没报候选曲目元信息时无从比对，按源自己的断言放行
        if (candTitle.isEmpty()) {
            return true;
        }
        String candArtist = hit.artist == null ? "" : hit.artist.trim();
        if (candArtist.isEmpty()) {
            // 只有歌名可比的源：歌名必须一致或互相包含，歌手未知不参与打分
            return titleMatched(title, candTitle);
        }
        return Match.score(title, artist, durationSec, candTitle, candArtist, hit.durationSec)
                >= Match.MIN_SCORE;
    }

    /** 归一化后歌名是否一致或互相包含。 */
    private static boolean titleMatched(String title, String candTitle) {
        String a = Match.normalize(Match.clean(title));
        String b = Match.normalize(Match.clean(candTitle));
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        return a.equals(b) || a.contains(b) || b.contains(a);
    }

    /** 读缓存；文件缺失或内容已损坏（解析不出有效歌词）时删掉并返回空列表。 */
    private List<LyricLine> readCache(String title, String artist) {
        File file = cacheFile(title, artist);
        if (file == null || !file.isFile()) {
            return Collections.emptyList();
        }
        String raw = readText(file);
        List<LyricLine> lines = Lrc.parse(raw, title);
        if (Lrc.isUsable(lines)) {
            return lines;
        }
        // 断电写坏的半截文件：删掉，下次重新取词
        file.delete();
        return Collections.emptyList();
    }

    /** 写缓存：先写 .tmp 再改名，避免熄火断电留下半截文件；写完做一次淘汰。 */
    private void writeCache(String title, String artist, List<LyricLine> lines) {
        File target = cacheFile(title, artist);
        if (target == null || lines == null || lines.isEmpty()) {
            return;
        }
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        if (!writeText(tmp, Lrc.toLrc(lines))) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(target)) {
            // 部分车机 FAT32 分区不支持覆盖式改名
            target.delete();
            if (!tmp.renameTo(target)) {
                tmp.delete();
                return;
            }
        }
        LyricCacheEviction.trim(cacheDir, CACHE_LIMIT_BYTES, target.getName());
    }

    /** 缓存文件路径；缓存目录不可用时返回 null。 */
    private File cacheFile(String title, String artist) {
        if (cacheDir == null) {
            return null;
        }
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs() && !cacheDir.isDirectory()) {
            return null;
        }
        return new File(cacheDir, cacheKey(title, artist) + LocalLyric.LRC_EXT);
    }

    private static String readText(File file) {
        StringBuilder sb = new StringBuilder(4096);
        InputStreamReader reader = null;
        try {
            reader = new InputStreamReader(new FileInputStream(file), "UTF-8");
            char[] buf = new char[2048];
            int read;
            while ((read = reader.read(buf)) > 0) {
                sb.append(buf, 0, read);
                if (sb.length() > MAX_CACHE_BYTES) {
                    return null;
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                    // 读失败已返回 null，关闭异常不影响结果
                }
            }
        }
    }

    private static boolean writeText(File file, String text) {
        OutputStreamWriter writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
            writer.write(text);
            writer.flush();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (Exception ignored) {
                    // 写失败已返回 false，关闭异常不影响结果
                }
            }
        }
    }

    private ExecutorService executor() {
        if (io == null) {
            io = Executors.newSingleThreadExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "lykeke-lyric");
                    t.setPriority(Thread.MIN_PRIORITY + 2);
                    return t;
                }
            });
        }
        return io;
    }

    private Handler mainHandler() {
        if (main == null) {
            main = new Handler(Looper.getMainLooper());
        }
        return main;
    }

    /** 取词结果回调，在主线程触发。 */
    public interface Callback {
        void onResult(Result result);
    }

    /** 一次取词的结果：歌词行 + 来源标记。 */
    public static final class Result {
        /** 按时间升序的歌词行；没取到时为不可变空列表。 */
        public final List<LyricLine> lines;

        /** 来源：{@link #SOURCE_LOCAL} / {@link #SOURCE_CACHE} / 源名 / {@link #SOURCE_NONE}。 */
        public final String source;

        public Result(List<LyricLine> lines, String source) {
            this.lines = lines == null ? Collections.<LyricLine>emptyList()
                    : Collections.unmodifiableList(new ArrayList<LyricLine>(lines));
            this.source = source == null ? SOURCE_NONE : source;
        }

        static Result none() {
            return new Result(null, SOURCE_NONE);
        }

        /** 是否取到了歌词。 */
        public boolean hasLyric() {
            return !lines.isEmpty();
        }
    }
}
