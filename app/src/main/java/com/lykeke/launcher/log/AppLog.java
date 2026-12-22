package com.lykeke.launcher.log;

import android.content.Context;

/**
 * 进程级日志入口（domain 层）：全应用共用一份 {@link FileLogger}。
 *
 * <p>为什么需要这一层：{@link FileLogger} 要拿 Context 才能定位 SD 卡目录，但绝大多数
 * 业务代码（网络、广播、播放）手里只有 Application Context 或什么都没有。集中在这里
 * 初始化一次，别处只调 {@code AppLog.w(...)} / {@code AppLog.e(...)}。
 *
 * <p>启动约束（见 docs/ARCHITECTURE.md 第 4 节）：
 * {@link #init(Context)} 只拼路径、建对象、挂崩溃处理器，不创建目录、不打开文件，
 * 所以放在 {@code Application.onCreate} 里也不会拖慢冷启动；真正的目录创建与第一次
 * 写盘发生在第一次有日志时的后台线程。
 *
 * <p>未初始化时所有写入变成空操作，绝不 NPE——崩溃发生在初始化之前也不能再崩一次。
 */
public final class AppLog {

    private static volatile ILogger logger;
    private static volatile boolean crashHandlerInstalled;

    private AppLog() {
    }

    /**
     * 初始化落盘日志并注册崩溃处理器；重复调用无副作用。
     *
     * @param context 任意 Context；内部只取应用级目录
     * @return 初始化后的日志器，不会返回 null
     */
    public static ILogger init(Context context) {
        return init(context, null);
    }

    /**
     *
     * <p><b>为什么在这里转手</b>：{@code safety/SafeModeGate} 要知道「崩了第几次」，
     * 而崩溃处理器全进程只能有一个。与其让安全模式自己去抢那个位置（会把这里的落盘
     * 处理器顶掉），不如在这里把旁观者转给 {@link CrashHandler}——落盘与交还原处理器的
     * 三步一个字不改，安全模式只是多收到一次通知。
     *
     * <p><b>只在第一次初始化时生效</b>：重复调 {@code init} 不会重复挂旁观者，
     * 与 {@link #crashHandlerInstalled} 同一口径。
     *
     * @param context  任意 Context
     * @param observer 崩溃旁观者，可为 null
     * @return 初始化后的日志器，不会返回 null
     */
    public static ILogger init(Context context, CrashHandler.Observer observer) {
        ILogger current = logger;
        if (current != null) {
            return current;
        }
        synchronized (AppLog.class) {
            if (logger == null) {
                logger = FileLogger.create(context);
            }
            current = logger;
        }
        installCrashHandlerOnce(current, observer);
        return current;
    }

    /** 当前日志器；未初始化返回 null，调用方需允许 null 或改用静态写入方法。 */
    public static ILogger get() {
        return logger;
    }

    /**
     * 当前日志文件的落点；诊断包要按真实位置去捡日志，不能自己再猜一遍路径。
     *
     * <p><b>为什么放在这里</b>：日志目录按「SD 卡 → 应用外部私有目录 → 应用内部目录」
     * 逐级降级，真实落在哪由 {@link FileLogger} 的写线程首次打开时决定（见
     * {@link FileLogger#getLogFile()}）。诊断包若自己拼一遍候选路径，两边迟早不一致。
     * 所以这条通路只开在这里，调用方拿到的是一个确定的文件。
     *
     * @return 日志文件；未初始化或实现不是 {@link FileLogger} 时返回 null
     */
    public static java.io.File logFile() {
        ILogger current = logger;
        return current instanceof FileLogger ? ((FileLogger) current).getLogFile() : null;
    }

    public static void w(String tag, String msg) {
        ILogger current = logger;
        if (current != null) {
            current.w(tag, msg);
        }
    }

    public static void w(String tag, String msg, Throwable t) {
        ILogger current = logger;
        if (current != null) {
            current.w(tag, msg, t);
        }
    }

    public static void e(String tag, String msg, Throwable t) {
        ILogger current = logger;
        if (current != null) {
            current.e(tag, msg, t);
        }
    }

    /** 熄火 / 退出前调用，把队列里的记录写完。未初始化时为空操作。 */
    public static void flush() {
        ILogger current = logger;
        if (current != null) {
            current.flush();
        }
    }

    /** 收尾关闭；未初始化时为空操作。 */
    public static void close() {
        ILogger current = logger;
        if (current != null) {
            current.close();
        }
    }

    private static void installCrashHandlerOnce(ILogger current) {
        installCrashHandlerOnce(current, null);
    }

    private static void installCrashHandlerOnce(ILogger current, CrashHandler.Observer observer) {
        synchronized (AppLog.class) {
            if (crashHandlerInstalled) {
                return;
            }
            crashHandlerInstalled = true;
        }
        CrashHandler.install(current, observer);
    }
}
