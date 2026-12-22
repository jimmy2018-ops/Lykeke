package com.lykeke.launcher.log;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 崩溃落盘（domain 层）：把未捕获异常写进 {@link ILogger} 后再交还原处理器。
 *
 * <p>为什么需要它：车上 USB 口常被占用，ADB 抓不到 logcat；应用崩了如果没有落盘，
 * 用户只能描述「刚才闪退了」，没法定位。装上本处理器后，崩溃线程名、异常类型与完整栈
 * 都会写进 {@code log.txt}，下次开机取卡就能看。
 *
 * <p>三个必须守住的细节：
 * <ul>
 *   <li><b>先落盘再退出</b>：写完 {@code flush()} + {@code close()}，等文件真正关闭后才交给
 *       原处理器（Android 默认处理器会直接杀进程，不 flush 就丢最后几条）；</li>
 *   <li><b>只处理一次</b>：{@link AtomicBoolean} 防重入，异常处理器自己再抛异常时直接走原路径，
 *       不会无限递归；</li>
 *   <li><b>处理器本身绝不抛异常</b>：{@code OutOfMemoryError} 时拼字符串也可能失败，
 *       整段记录包在 {@code try/catch(Throwable)} 里，保证原处理器一定被调用。</li>
 * </ul>
 *
 * <p>分层：只依赖 {@link ILogger} 与 {@code java.lang}，不碰 View、不读系统服务。
 * 脱敏由 {@link ILogger} 实现负责（见 {@link ILogger} 契约），本类不重复实现规则。
 */
public final class CrashHandler implements Thread.UncaughtExceptionHandler {

    /** 崩溃记录的固定 tag，取日志时按它过滤即可。 */
    public static final String TAG = "Crash";

    /** 异常消息上限，防止异常 message 里带一坨二进制。 */
    private static final int MAX_MESSAGE_CHARS = 512;

    private static final int EXIT_CODE = 1;

    /**
     *
     * <p><b>为什么要这个接口</b>：连续崩溃熔断（{@code safety/SafeModeGate}）需要知道
     * 崩了第几次，而 {@link CrashHandler} 已经占着唯一的处理器位置。与其在保活或别处
     * 再挂一个处理器（两个处理器互相覆盖，谁后挂谁生效），不如在这里开一个只读旁路口：
     * 落盘与交还原处理器的三步一个字不动，只是顺手多叫一个人。
     *
     * <p><b>实现约束</b>：本接口的实现<b>绝不抛异常</b>，也<b>绝不拖慢崩溃路径</b>
     * （只做一次落盘计数）。处理器这侧已经用 {@code try/catch(Throwable)} 兜住，
     * 但实现自己也不该指望别人兜。
     */
    public interface Observer {

        /**
         * 刚发生了一次未捕获异常。
         *
         * @param thread 崩溃线程，可能为 null
         * @param error  异常，可能为 null
         */
        void onCrash(Thread thread, Throwable error);
    }

    private final ILogger logger;
    private final Thread.UncaughtExceptionHandler previous;
    private final AtomicBoolean handling = new AtomicBoolean(false);
    private final Observer observer;

    /**
     * @param logger   落盘通道，可为 null（null 时只交还原处理器，不落盘）
     * @param previous 原默认处理器，可为 null（null 时自行结束进程）
     */
    public CrashHandler(ILogger logger, Thread.UncaughtExceptionHandler previous) {
        this(logger, previous, null);
    }

    /**
     * @param observer 崩溃旁观者，可为 null；null 时行为与三参构造完全一致
     */
    public CrashHandler(ILogger logger, Thread.UncaughtExceptionHandler previous,
                        Observer observer) {
        this.logger = logger;
        this.previous = previous;
        this.observer = observer;
    }

    /**
     * 注册为进程默认崩溃处理器。
     *
     * @param logger 落盘通道
     * @return 已注册的处理器，方便单测直接调用
     */
    public static CrashHandler install(ILogger logger) {
        return install(logger, null);
    }

    /**
     * 注册为进程默认崩溃处理器，并挂一个旁观者。
     *
     * @param logger   落盘通道
     * @param observer 崩溃旁观者，可为 null
     * @return 已注册的处理器，方便单测直接调用
     */
    public static CrashHandler install(ILogger logger, Observer observer) {
        CrashHandler handler = new CrashHandler(logger,
                Thread.getDefaultUncaughtExceptionHandler(), observer);
        Thread.setDefaultUncaughtExceptionHandler(handler);
        return handler;
    }

    @Override
    public void uncaughtException(Thread thread, Throwable error) {
        if (handling.compareAndSet(false, true)) {
            notifyObserver(thread, error);
            recordQuietly(thread, error);
        }
        handOff(thread, error);
    }

    /**
     * 通知旁观者。
     *
     * <p><b>顺序在落盘之前</b>：落盘会 {@code flush()} 并排队等 IO，慢的时候几百毫秒；
     * 崩溃计数是「下次启动能不能进安全模式」的唯一依据，宁肯它先落到，也不要让一次
     * 卡住的 IO 把整条崩溃路径拖到被系统强杀、计数根本没写。
     *
     * <p>旁观者抛异常一律吞掉：处理器自己崩掉会把原现场盖掉。
     */
    private void notifyObserver(Thread thread, Throwable error) {
        if (observer == null) {
            return;
        }
        try {
            observer.onCrash(thread, error);
        } catch (Throwable ignored) {
            // 旁观者的责任已经交出去了，它自己出问题不许影响崩溃主路径
        }
    }

    /** 原处理器优先；没有就自己杀进程，保证崩溃后不带着坏状态继续跑。 */
    private void handOff(Thread thread, Throwable error) {
        if (previous != null) {
            previous.uncaughtException(thread, error);
            return;
        }
        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(EXIT_CODE);
    }

    private void recordQuietly(Thread thread, Throwable error) {
        try {
            if (logger == null) {
                return;
            }
            logger.e(TAG, describe(thread, error), error);
            logger.flush();
            logger.close();
        } catch (Throwable ignored) {
            // 崩溃路径上再抛异常只会把原现场盖掉，吞掉继续交还原处理器
        }
    }

    /**
     * 崩溃首行：线程名 + 异常类型 + 截断后的 message。
     * 栈由 {@link ILogger#e} 的 Throwable 参数追加，这里不重复拼。
     */
    static String describe(Thread thread, Throwable error) {
        String threadName = thread != null && thread.getName() != null
                ? thread.getName() : "unknown";
        if (error == null) {
            return "线程 " + threadName + " 崩溃: 未知异常";
        }
        String type = error.getClass().getName();
        String message = error.getMessage();
        if (message == null) {
            return "线程 " + threadName + " 崩溃: " + type;
        }
        if (message.length() > MAX_MESSAGE_CHARS) {
            message = message.substring(0, MAX_MESSAGE_CHARS) + "...(截断)";
        }
        return "线程 " + threadName + " 崩溃: " + type + ": " + message;
    }
}
