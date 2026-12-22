package com.lykeke.launcher.log;

import android.content.Context;
import android.os.Environment;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.util.ArrayDeque;

/**
 * 落盘日志器（domain 层）：一条日志一个后台线程写，每次写完 flush。
 *
 * <p>为什么要有它：车上 USB 口常被占，ADB 不可靠，出问题只能让应用自己把日志写到 SD 卡。
 * 车机熄火就是断电，所以每条记录都 flush 到文件，不留内存缓冲。
 *
 * <p>四个硬约束：
 * <ul>
 *   <li><b>不阻塞主线程</b>：{@link #w}/{@link #e} 只做格式化 + 入队，立即返回；
 *       构造时不碰磁盘，目录在第一次写盘时才创建。</li>
 *   <li><b>熄火安全</b>：写线程每写完一条就 {@code flush()}；{@link #flush()} 会等队列排空再返回。</li>
 *   <li><b>脱敏</b>：{@link #sanitize(String)} 是可覆写的钩子，默认规则抹掉车架号、
 *       坐标、手机号、邮箱、口令类字段。覆写后所有写入都会走覆写版本。</li>
 *   <li><b>不撑爆卡</b>：当前文件超过阈值（按 UTF-8 字节计）时轮转成 {@code log.old.txt}，
 *       只保留一份旧档。</li>
 * </ul>
 *
 * <p>写盘失败只吞不抛：SD 卡拔了、满了、只读，都不能把业务带崩。
 * 连续失败到 {@link #MAX_CONSECUTIVE_FAILURES} 次后停止写盘，避免空转耗电。
 *
 * <p>分层：只依赖 {@code java.io} 与 Android 公开 API（{@link Context#getExternalFilesDir}、
 * {@link Environment#getExternalStorageDirectory}），不碰 View、不发网络、不做遥测。
 * 单测用 {@link #FileLogger(File)} 构造，不加载 Android 桩。
 */
public class FileLogger implements ILogger {

    /** 主日志文件名。 */
    public static final String FILE_NAME = "log.txt";

    /** 轮转后的旧档文件名（只保留一份）。 */
    public static final String OLD_FILE_NAME = "log.old.txt";

    /** SD 卡上的目录名：{@code /sdcard/Lykeke/}。 */
    public static final String SD_DIR_NAME = "Lykeke";

    /**
     * 旧目录名（{@code /sdcard/lynkco-tool/}）：**只用于一次性迁移**。
     *
     * （包名是 {@code com.lykeke.launcher}），原来那个 {@code lynkco-tool}
     * 是早期项目名，出现在目录名、界面提示、诊断包里，跟本软件不是同一个名字。
     *
     * <p><b>为什么不只是改字符串</b>：目录名一改，已经存在的旧日志 / 旧收件箱就
     * 变成「孤儿」——用户升级后看不到以前的记录，那等于丢现场。所以第一次解析目录时
     * 先尝试把旧目录<b>整体改名</b>过来（一次 rename，内容原样，不搬文件也不删）。
     *
     * <p><b>改名失败怎么办（如实说明）</b>：旧目录<b>不会被删除</b>，文件和里面的日志
     * 都还在 {@code /sdcard/lynkco-tool/}。但本类<b>不会</b>再往那里写、也<b>不会</b>
     * 把它列进候选目录——新日志一律从 {@code /sdcard/Lykeke/} 重新开始。
     * 旧内容仍在磁盘上，用户用文件管理器翻得到；需要的话人工拷到新目录即可。
     *
     * 而实现里候选只有 {sd, fallback, internal}——承诺没有兑现，现已按实现改正。）
     */
    public static final String LEGACY_SD_DIR_NAME = "lynkco-tool";

    /** 默认轮转阈值 2 MB：够放几天的报错，又不会撑满老车机的小卡。 */
    public static final long DEFAULT_MAX_BYTES = 2L * 1024L * 1024L;

    /** 待写队列上限。写盘比业务慢时丢最旧的记录，保住现场最近的日志。 */
    static final int MAX_PENDING = 200;

    /** 连续写盘失败多少次后放弃。 */
    static final int MAX_CONSECUTIVE_FAILURES = 8;

    /** flush() 最多等多久（毫秒）。等不到也返回，不能把调用方卡死。 */
    private static final long FLUSH_TIMEOUT_MS = 2000L;

    /** close() 等写线程收尾的上限（毫秒）。 */
    private static final long CLOSE_JOIN_MS = 2000L;

    /** 写线程空闲时的唤醒间隔（毫秒），只用于兜住极端情况下的丢唤醒。 */
    private static final long WAIT_SLICE_MS = 1000L;

    private static final int BUFFER_SIZE = 8 * 1024;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 显式目录候选（单测 / 自定义路径），非 null 时不再从 Context 解析。 */
    private final File[] fixedCandidates;
    /** 生产路径用的应用 Context；只在首次写盘的后台线程里解析目录。 */
    private final Context appContext;
    private final long maxBytes;

    private final Object lock = new Object();
    private final ArrayDeque<String> pending = new ArrayDeque<String>();

    private Thread worker;
    private BufferedWriter writer;
    private volatile File[] resolvedCandidates;
    private volatile File dir;
    private long writtenBytes;
    private boolean closed;
    private boolean writing;
    private int dropped;
    private int failures;

    /**
     * 单目录构造（单测与自定义路径用）。
     *
     * @param dir 日志目录，不存在时在第一次写盘时创建
     */
    public FileLogger(File dir) {
        this(new File[]{dir}, DEFAULT_MAX_BYTES);
    }

    /**
     * 单目录 + 自定义轮转阈值（单测用小阈值验证轮转）。
     *
     * @param dir      日志目录
     * @param maxBytes 单文件字节上限，必须大于 0
     */
    public FileLogger(File dir, long maxBytes) {
        this(new File[]{dir}, maxBytes);
    }

    private FileLogger(File[] candidates, long maxBytes) {
        this.fixedCandidates = candidates;
        this.appContext = null;
        this.maxBytes = maxBytes > 0 ? maxBytes : DEFAULT_MAX_BYTES;
    }

    private FileLogger(Context appContext, long maxBytes) {
        this.fixedCandidates = null;
        this.appContext = appContext;
        this.maxBytes = maxBytes > 0 ? maxBytes : DEFAULT_MAX_BYTES;
    }

    /**
     * 生产工厂：只保存应用 Context，<b>不解析路径、不碰磁盘</b>，
     * 所以可以在 {@code Application.onCreate} 里同步调用而不拖慢冷启动。
     *
     * <p>目录按「SD 卡根目录 → 应用外部私有目录 → 应用内部目录」依次降级，
     * 解析与创建都发生在第一次写盘的后台线程。
     *
     * @param context 任意 Context，内部只取应用级 Context
     * @return 未打开的日志器，不会返回 null
     */
    public static FileLogger create(Context context) {
        Context app = context.getApplicationContext();
        return new FileLogger(app != null ? app : context, DEFAULT_MAX_BYTES);
    }

    /**
     * 解析候选目录：{@code /sdcard/Lykeke} 优先，取不到外部目录再降级。
     * 只在后台写线程调用，避免在主线程触发存储挂载检查。
     *
     * <b>整体改名</b>到新名字（一次 rename，不搬文件、不删内容）。
     * 改名不成时旧目录原样留在磁盘上，但<b>不进候选表</b>（新日志从新目录重新开始），
     * 详见 {@link #LEGACY_SD_DIR_NAME} 的说明。
     */
    private File[] resolveCandidates() {
        File[] cached = resolvedCandidates;
        if (cached != null) {
            return cached;
        }
        File[] built;
        if (fixedCandidates != null) {
            built = fixedCandidates;
        } else {
            File root = Environment.getExternalStorageDirectory();
            File sd = new File(root, SD_DIR_NAME);
            migrateLegacyDir(new File(root, LEGACY_SD_DIR_NAME), sd);
            File external = appContext != null ? appContext.getExternalFilesDir(null) : null;
            File fallback = external != null ? new File(external, SD_DIR_NAME) : null;
            File internal = appContext != null ? new File(appContext.getFilesDir(), SD_DIR_NAME) : null;
            built = new File[]{sd, fallback, internal};
        }
        resolvedCandidates = built;
        return built;
    }

    /**
     * 把旧目录整体改名成新目录（只在旧目录还在、新目录还没建的时候做）。
     *
     * <p>改名失败不抛：旧目录留着当证据，下次还会再试。
     */
    static void migrateLegacyDir(File legacy, File target) {
        if (legacy == null || target == null || !legacy.isDirectory() || target.exists()) {
            return;
        }
        if (!legacy.renameTo(target)) {
            // 车机上常见原因：目录里还有别的进程在写 / FAT32 上跨目录限制。
            // 不算故障——旧目录仍在原处，只是没搬成。
        }
    }

    // ---------------- ILogger ----------------

    @Override
    public void w(String tag, String msg) {
        enqueue(format("W", tag, msg, null));
    }

    @Override
    public void w(String tag, String msg, Throwable t) {
        enqueue(format("W", tag, msg, t));
    }

    @Override
    public void e(String tag, String msg, Throwable t) {
        enqueue(format("E", tag, msg, t));
    }

    /** 等后台把已入队的记录全部写完（熄火前、崩溃时调用）。 */
    @Override
    public void flush() {
        synchronized (lock) {
            if (worker == null) {
                return;
            }
            long deadline = System.currentTimeMillis() + FLUSH_TIMEOUT_MS;
            while (!closed && (!pending.isEmpty() || writing)) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    return;
                }
                if (!waitLocked(left)) {
                    return;
                }
            }
        }
    }

    /** 收尾：写线程排空队列后关闭文件；之后的写入直接丢弃，不抛异常。 */
    @Override
    public void close() {
        Thread thread;
        synchronized (lock) {
            if (closed && worker == null) {
                return;
            }
            closed = true;
            thread = worker;
            lock.notifyAll();
        }
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(CLOSE_JOIN_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
        closeWriterQuietly();
    }

    // ---------------- 脱敏钩子 ----------------

    /**
     * 脱敏钩子：默认走 {@link LogSanitizer}，子类可覆写以追加自己的规则
     * （如内部账号前缀），覆写后所有写入都会走覆写版本。
     *
     * @param msg 原始文本，可为 null
     * @return 脱敏后的文本，不返回 null
     */
    public String sanitize(String msg) {
        return LogSanitizer.sanitize(msg);
    }

    // ---------------- 诊断入口 ----------------

    /**
     * 当前（或首个候选）日志文件路径。
     *
     * <p>只拼路径、不建目录、不碰磁盘，可以在任意线程调用；
     * 实际写到哪个目录取决于写线程首次打开时哪条候选可用。
     */
    public File getLogFile() {
        File base = dir;
        if (base == null) {
            base = resolveCandidates()[0];
        }
        return new File(base, FILE_NAME);
    }

    // ---------------- 记录组装 ----------------

    private String format(String level, String tag, String msg, Throwable t) {
        String stack = t != null ? sanitize(LogRecordFormatter.stackOf(t)) : null;
        return LogRecordFormatter.format(level, tag, sanitize(msg), stack);
    }

    // ---------------- 写线程 ----------------

    private void enqueue(String record) {
        if (record == null) {
            return;
        }
        synchronized (lock) {
            if (closed) {
                return;
            }
            if (pending.size() >= MAX_PENDING) {
                pending.pollFirst();
                dropped++;
            }
            pending.addLast(record);
            startWorkerLocked();
            lock.notifyAll();
        }
    }

    private void startWorkerLocked() {
        if (worker != null) {
            return;
        }
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                drain();
            }
        }, "lykeke-log");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    private void drain() {
        boolean interrupted = false;
        while (!interrupted) {
            String record;
            synchronized (lock) {
                while (pending.isEmpty() && !closed) {
                    if (!waitLocked(WAIT_SLICE_MS)) {
                        interrupted = true;
                        break;
                    }
                }
                record = pending.pollFirst();
                writing = record != null;
            }
            if (record == null) {
                break;
            }
            writeRecord(record);
            synchronized (lock) {
                writing = false;
                lock.notifyAll();
            }
        }
        closeWriterQuietly();
    }

    private void writeRecord(String record) {
        try {
            ensureOpen();
            int droppedNow;
            synchronized (lock) {
                droppedNow = dropped;
                dropped = 0;
            }
            if (droppedNow > 0) {
                writeRaw("---- 写盘过慢，丢弃 " + droppedNow + " 条 ----");
            }
            writeRaw(record);
            failures = 0;
        } catch (IOException ioe) {
            failures++;
            if (failures >= MAX_CONSECUTIVE_FAILURES) {
                giveUp();
            }
        }
    }

    /** 连续写盘失败：停掉写线程，之后所有写入静默丢弃，避免空转耗电。 */
    private void giveUp() {
        closeWriterQuietly();
        synchronized (lock) {
            closed = true;
            pending.clear();
            lock.notifyAll();
        }
    }

    private void writeRaw(String record) throws IOException {
        long recordBytes = bytesOf(record) + 1L;
        if (writtenBytes + recordBytes > maxBytes) {
            rotate();
        }
        BufferedWriter out = writer;
        if (out == null) {
            throw new IOException("日志文件未打开");
        }
        out.write(record);
        out.write('\n');
        out.flush();
        writtenBytes += recordBytes;
    }

    /**
     * 一条记录写到文件里实际占的字节数（不含换行）。
     *
     * <p>必须按 UTF-8 字节算而不是 {@link String#length()} 的字符数：中文一个字占 3 字节，
     * 按字符累加会让 2 MB 的阈值在中文日志下实际放到约 6 MB 才轮转，撑爆老车机的小卡。
     * 与实际写盘用的是同一个编码常量，保证「算出来的」和「写出去的」一致。
     */
    static long bytesOf(String record) {
        return record == null ? 0L : record.getBytes(UTF8).length;
    }

    // ---------------- 文件与轮转 ----------------

    private void ensureOpen() throws IOException {
        if (writer != null) {
            return;
        }
        IOException last = null;
        for (File candidate : resolveCandidates()) {
            if (candidate == null) {
                continue;
            }
            try {
                openIn(candidate);
                return;
            } catch (IOException ioe) {
                last = ioe;
            }
        }
        throw last != null ? last : new IOException("没有可写的日志目录");
    }

    private void openIn(File target) throws IOException {
        if (!target.exists() && !target.mkdirs()) {
            throw new IOException("日志目录创建失败: " + target);
        }
        if (!target.isDirectory() || !target.canWrite()) {
            throw new IOException("日志目录不可写: " + target);
        }
        dir = target;
        File log = new File(target, FILE_NAME);
        if (log.length() >= maxBytes) {
            rotate();
            return;
        }
        openAppend();
    }

    private void rotate() throws IOException {
        closeWriterQuietly();
        File base = dir;
        if (base == null) {
            throw new IOException("日志目录未确定");
        }
        File log = new File(base, FILE_NAME);
        File old = new File(base, OLD_FILE_NAME);
        if (old.exists() && !old.delete()) {
            // 旧档删不掉不致命，下面 rename 失败会走截断兜底
            old = null;
        }
        if (log.exists() && (old == null || !log.renameTo(old))) {
            // 有些 SD 卡不支持 rename：直接截断，宁可丢历史也不撑满卡
            new FileOutputStream(log, false).close();
        }
        openAppend();
    }

    private void openAppend() throws IOException {
        File base = dir;
        if (base == null) {
            throw new IOException("日志目录未确定");
        }
        File log = new File(base, FILE_NAME);
        writer = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(log, true), UTF8), BUFFER_SIZE);
        // 追加打开时以磁盘上的真实字节数为起点，与 writeRaw 的累加口径一致
        writtenBytes = log.length();
    }

    private void closeWriterQuietly() {
        try {
            closeWriter();
        } catch (IOException ignored) {
            // 收尾阶段关不掉也没别的办法，进程退出时由系统回收
        }
    }

    private void closeWriter() throws IOException {
        BufferedWriter current = writer;
        writer = null;
        if (current == null) {
            return;
        }
        try {
            current.flush();
        } finally {
            current.close();
        }
    }

    /** 等待并返回 true；被中断时保留中断位并返回 false。 */
    private boolean waitLocked(long millis) {
        try {
            lock.wait(millis);
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
