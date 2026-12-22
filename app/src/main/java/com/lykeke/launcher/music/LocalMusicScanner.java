package com.lykeke.launcher.music;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.provider.MediaStore;

import com.lykeke.launcher.data.StorageVolumes;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * 本地音乐扫盘实现：<b>媒体库为主，U 盘直扫兜底</b>。
 *
 * <p><b>两段式</b>：
 * <ol>
 *   <li><b>主源</b>：查询 {@link MediaStore.Audio.Media#EXTERNAL_CONTENT_URI}（API 19 可用，
 *       本就包含 U 盘——前提是系统媒体库扫过它）。这一段的行为、字段、排序与本轮之前
 *       完全一致：先读完全部元数据行、按 {@link #TITLE_COMPARATOR} 排好，再分批回调。</li>
 *   <li><b>兜底</b>：媒体库没索引的卷（{@link FallbackRoots} 判定）再自己去走一遍文件系统，
 *       只认 {@link AudioFiles#EXTENSIONS} 里的 6 个扩展名，逐首读标签、逐批交出去。
 *       这一段<b>边扫边发</b>，不在内存里攒全量。</li>
 * </ol>
 *
 * <p><b>为什么第 1 段仍要先攒后发</b>：排序是既有行为（首屏列表按曲名），
 * 而 MediaStore 的游标顺序不保证。攒的是<b>元数据行</b>（7 个字段，不含任何文件内容），
 * 与「把上千个音频文件读进内存」不是一回事。第 2 段没有排序要求，所以真的边扫边发。
 *
 * <p><b>去重</b>：两条路可能指向同一首歌（媒体库记 {@code /storage/X/a.mp3}，
 * 直扫走 {@code /mnt/X/a.mp3}）。统一用 {@link AudioFiles#dedupeKey} 归一化后比对，
 * 归一做三件事：分隔符统一、折叠重复分隔符、小写化；遍历侧还会把根目录的
 * canonical 形式一并登记，把软链接两头的写法也并成一条。
 *
 * <p><b>可中断</b>：{@link #cancel()} 置一个 volatile 标志，两段循环每个文件 / 每行都查一次；
 * 被取消时已发出的批不撤回，{@code onFinished} 照常回调（否则界面会一直停在「扫描中」）。
 *
 * <p><b>线程</b>：查询、遍历、读标签全是 IO，<b>必须发生在调用方提供的
 * {@link Executor} 上</b>（老车机上绝不在主线程做 IO）；回调同样在该后台线程触发，
 * 界面侧需自行 post 到主线程。
 *
 * <p><b>过滤规则</b>：
 * <ul>
 *   <li>时长小于 {@link #MIN_DURATION_MS} 的（铃声 / 提示音 / 录音片段）直接丢弃；
 *       兜底段读到时长未知（裸文件没有标签）时<b>保留</b>——宁可多收一首，
 *       也不要因为标签缺失把用户的歌丢掉；</li>
 *   <li>无读取权限的目录：MediaStore 是内容提供者模型，权限不足时
 *       {@link ContentResolver#query} 整体失败或返回空，无法逐条归因到具体目录，
 *       因此不伪造「跳过了 N 个目录」这类计数。</li>
 * </ul>
 */
public class LocalMusicScanner implements ILocalMusicScanner {

    /** 时长下限：短于 30 秒视为铃声/提示音，不入库。 */
    public static final long MIN_DURATION_MS = 30_000L;

    /** 按标题（忽略大小写）排序，空标题排最后；同标题再按歌手，保证顺序稳定。 */
    public static final Comparator<LocalSong> TITLE_COMPARATOR = new Comparator<LocalSong>() {
        @Override
        public int compare(LocalSong a, LocalSong b) {
            int r = compareText(a.title, b.title);
            if (r != 0) {
                return r;
            }
            return compareText(a.artist, b.artist);
        }
    };

    private static final String[] PROJECTION = {
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
    };

    private final Context app;
    private final ContentResolver resolver;
    private final StorageVolumes volumes;

    /** 取消标志：两段循环都看它。 */
    private volatile boolean cancelled;

    /**
     * @param context 任意 Context；内部只留应用上下文
     * @param sdkInt  系统版本号，由调用方从能力门取（本类不读 {@code Build}）
     */
    public LocalMusicScanner(Context context, int sdkInt) {
        this.app = context == null ? null : context.getApplicationContext();
        this.resolver = app == null ? null : app.getContentResolver();
        this.volumes = app == null ? null : new StorageVolumes(app, sdkInt);
    }

    @Override
    public void scan(final ScanCallback cb) {
        if (cb == null) {
            return;
        }
        cancelled = false;
        SongBatcher batcher = new SongBatcher(cb);
        Set<String> seen = new HashSet<String>();
        List<LocalSong> indexed = queryAll();
        emitIndexed(indexed, batcher, seen);
        scanFallback(indexed, batcher, seen);
        batcher.finish();
    }

    /**
     * 在调用方提供的执行器上扫盘（后台线程）。
     *
     * <p>车机极简启动红线要求扫盘不得出现在主线程，实现本身不擅自起线程，
     * 由调用方把线程交进来；线程数在老车机上要可控。
     */
    public void scanOn(Executor executor, final ScanCallback cb) {
        if (executor == null || cb == null) {
            return;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                scan(cb);
            }
        });
    }

    /**
     * 请求中止当前扫描；未在扫描时无副作用。
     *
     * <p>中止是<b>协作式</b>的：正在读的那一个文件会读完，之后的循环不再继续。
     */
    public void cancel() {
        cancelled = true;
    }

    // ---------------- 第 1 段：媒体库 ----------------

    /** 查询 + 过滤 + 排序，返回媒体库全部曲目。只在后台线程调用。 */
    private List<LocalSong> queryAll() {
        List<LocalSong> out = new ArrayList<LocalSong>();
        Cursor c = openCursor();
        if (c == null) {
            return out;
        }
        try {
            readAll(c, out);
        } finally {
            c.close();
        }
        Collections.sort(out, TITLE_COMPARATOR);
        return out;
    }

    /** 打开游标；无权限或提供者异常时返回 null，按空结果处理。 */
    private Cursor openCursor() {
        if (resolver == null) {
            return null;
        }
        try {
            return resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    PROJECTION, null, null, null);
        } catch (SecurityException denied) {
            // 无存储权限：整体拿不到，按空结果结束，由调用方决定是否提示
            return null;
        } catch (RuntimeException ignored) {
            // 部分车机 MediaProvider 查询会抛 IllegalStateException
            return null;
        }
    }

    /** 逐行读入，时长不足或路径缺失的行跳过；取消标志逐行检查。 */
    private void readAll(Cursor c, List<LocalSong> out) {
        int idxId = c.getColumnIndex(MediaStore.Audio.Media._ID);
        int idxTitle = c.getColumnIndex(MediaStore.Audio.Media.TITLE);
        int idxArtist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST);
        int idxAlbum = c.getColumnIndex(MediaStore.Audio.Media.ALBUM);
        int idxDuration = c.getColumnIndex(MediaStore.Audio.Media.DURATION);
        int idxData = c.getColumnIndex(MediaStore.Audio.Media.DATA);
        int idxSize = c.getColumnIndex(MediaStore.Audio.Media.SIZE);
        while (c.moveToNext() && !cancelled) {
            LocalSong song = readRow(c, idxId, idxTitle, idxArtist,
                    idxAlbum, idxDuration, idxData, idxSize);
            if (song != null) {
                out.add(song);
            }
        }
    }

    /** 读一行；时长不足、路径缺失或关键列不存在时返回 null。 */
    private static LocalSong readRow(Cursor c, int idxId, int idxTitle, int idxArtist,
                                     int idxAlbum, int idxDuration, int idxData, int idxSize) {
        if (idxId < 0 || idxData < 0 || idxDuration < 0) {
            return null;
        }
        long duration = c.getLong(idxDuration);
        if (duration < MIN_DURATION_MS) {
            return null;
        }
        String path = c.getString(idxData);
        if (path == null || path.isEmpty()) {
            return null;
        }
        String title = text(c, idxTitle);
        String artist = text(c, idxArtist);
        long size = idxSize < 0 ? 0L : c.getLong(idxSize);
        return new LocalSong(c.getLong(idxId),
                title.isEmpty() ? MusicTags.UNKNOWN_TITLE : title,
                artist.isEmpty() ? MusicTags.UNKNOWN_ARTIST : artist,
                text(c, idxAlbum), duration, path, size);
    }

    /** 媒体库那一批依次发出，同时把去重键登记下来供兜底段比对。 */
    private static void emitIndexed(List<LocalSong> indexed, SongBatcher batcher, Set<String> seen) {
        for (LocalSong song : indexed) {
            seen.add(AudioFiles.dedupeKey(song.path));
            batcher.add(song);
        }
    }

    // ---------------- 第 2 段：U 盘直扫 ----------------

    /**
     * 直扫媒体库没索引的卷。
     *
     * <p>根目录来自 {@link StorageVolumes#storageRoots()}；不归媒体库管的那些
     * （{@link FallbackRoots#pick}）才走。逐首校验扩展名、去重、读标签、入批——
     * 全程不持有整卷文件列表。
     */
    private void scanFallback(List<LocalSong> indexed, SongBatcher batcher, Set<String> seen) {
        if (cancelled || volumes == null) {
            return;
        }
        List<String> roots = FallbackRoots.pick(volumes.storageRoots(), indexed);
        for (String root : roots) {
            if (cancelled) {
                return;
            }
            MusicFileWalker.walk(new File(root), new RootVisitor(batcher, seen, this));
        }
    }

    /**
     * 把遍历出来的文件收成一首歌。
     *
     * @return true 表示入批；重复路径或时长不足返回 false
     */
    private static boolean accept(File file, SongBatcher batcher, Set<String> seen) {
        String path = file.getAbsolutePath();
        if (!seen.add(AudioFiles.dedupeKey(path))) {
            return false;
        }
        LocalSong song = MusicTags.read(file);
        if (song == null) {
            return false;
        }
        if (song.durationMs > 0 && song.durationMs < MIN_DURATION_MS) {
            return false;
        }
        batcher.add(song);
        return true;
    }

    /**
     * 遍历回调：目录层面判取消，文件层面交给 {@link #accept}。
     *
     * <p>单独一个内部类而不是匿名类，是为了让取消判定与入批逻辑各自只有一处，
     * 也避免把两层循环挤进同一个 50 行的函数额度里。
     */
    private final class RootVisitor implements MusicFileWalker.Visitor {
        private final SongBatcher batcher;
        private final Set<String> seen;
        private final LocalMusicScanner owner;

        RootVisitor(SongBatcher batcher, Set<String> seen, LocalMusicScanner owner) {
            this.batcher = batcher;
            this.seen = seen;
            this.owner = owner;
        }

        @Override
        public boolean onDirectory(File directory, int depth) {
            return !owner.cancelled;
        }

        @Override
        public void onAudioFile(File file, int depth) {
            accept(file, batcher, seen);
        }
    }

    // ---------------- 公共小工具 ----------------

    private static String text(Cursor c, int idx) {
        if (idx < 0) {
            return "";
        }
        String v = c.getString(idx);
        return v == null ? "" : v.trim();
    }

    private static int compareText(String a, String b) {
        String x = a == null ? "" : a;
        String y = b == null ? "" : b;
        if (x.isEmpty() && y.isEmpty()) {
            return 0;
        }
        if (x.isEmpty()) {
            return 1;
        }
        if (y.isEmpty()) {
            return -1;
        }
        return x.compareToIgnoreCase(y);
    }

    /** 按 {@link #BATCH_SIZE} 分批所需的回调次数；总数 <= 0 时为 0。 */
    public static int batchCount(int total) {
        if (total <= 0) {
            return 0;
        }
        return (total + BATCH_SIZE - 1) / BATCH_SIZE;
    }
}
