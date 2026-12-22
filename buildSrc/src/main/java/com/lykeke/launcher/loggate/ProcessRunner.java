package com.lykeke.launcher.loggate;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 宿主机侧唯一执行外部命令的地方：带硬超时、带输出上限，绝不把构建卡在子进程上。
 *
 * <p>只用 JDK 的 ProcessBuilder，不引入第三方库。超时由一条守护线程到点强杀子进程，
 * 因此即使 adb 一声不响地挂住，读循环也会随子进程结束而返回；已读到的半截输出保留，
 * 但 {@link Result#timedOut} 必须为真，调用方据此报错，不许当成成功。</p>
 */
final class ProcessRunner {

    private static final int KILL_GRACE_SECONDS = 2;

    private ProcessRunner() {
    }

    /** 子进程执行结果。 */
    static final class Result {

        final int exitCode;
        final String output;
        final boolean timedOut;
        final boolean truncated;

        Result(int exitCode, String output, boolean timedOut, boolean truncated) {
            this.exitCode = exitCode;
            this.output = output;
            this.timedOut = timedOut;
            this.truncated = truncated;
        }

        boolean ok() {
            return !timedOut && !truncated && exitCode == 0;
        }

        /** 只要没到硬超时就算命令跑完了：输出被上限截断不影响已取到的部分。 */
        boolean finished() {
            return !timedOut;
        }
    }

    /**
     * 执行一条命令并等待结束。
     *
     * @param command   完整命令行，第一个元素是可执行文件
     * @param timeoutMs 硬超时；到点强杀子进程
     * @param maxChars  输出字符上限，超出后停止读取并丢弃余量
     */
    static Result exec(List<String> command, long timeoutMs, int maxChars) {
        Process process = start(command);
        Watchdog watchdog = Watchdog.arm(process, timeoutMs);
        Capture capture = new Capture(process, maxChars);
        try {
            capture.pump();
        } finally {
            watchdog.disarm();
            finish(process, watchdog);
        }
        return new Result(exitCodeOf(process), new String(capture.bytes(), java.nio.charset.StandardCharsets.UTF_8),
                watchdog.fired(), capture.truncated());
    }

    private static Process start(List<String> command) {
        try {
            return new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new LogGateException("命令启动失败：" + command.get(0) + " —— " + e.getMessage(), e);
        }
    }

    /** 进程被强杀时给它留给收尸的时间，随后释放句柄。 */
    private static void finish(Process process, Watchdog watchdog) {
        if (watchdog.fired()) {
            kill(process);
        }
        process.destroy();
        try {
            process.waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void kill(Process process) {
        process.destroy();
        try {
            if (!process.waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    private static int exitCodeOf(Process process) {
        try {
            return process.exitValue();
        } catch (IllegalThreadStateException stillRunning) {
            return -1;
        }
    }

    /** 到点强杀子进程；读循环因此拿到 EOF，不会永久阻塞。 */
    private static final class Watchdog {

        private final Process process;
        private final long timeoutMs;
        private volatile boolean fired;
        private Thread thread;

        private Watchdog(Process process, long timeoutMs) {
            this.process = process;
            this.timeoutMs = timeoutMs;
        }

        static Watchdog arm(Process process, long timeoutMs) {
            Watchdog dog = new Watchdog(process, timeoutMs);
            Thread thread = new Thread(dog::run, "loggate-watchdog");
            thread.setDaemon(true);
            dog.thread = thread;
            thread.start();
            return dog;
        }

        private void run() {
            try {
                Thread.sleep(timeoutMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            fired = true;
            process.destroy();
        }

        void disarm() {
            thread.interrupt();
        }

        boolean fired() {
            return fired;
        }
    }

    /** 边读边攒，到上限就停：日志采集永远不会把整台机器的内存拖进构建。 */
    private static final class Capture {

        private final Process process;
        private final int maxChars;
        private final ByteArrayOutputStream sink = new ByteArrayOutputStream();
        private boolean truncated;

        private Capture(Process process, int maxChars) {
            this.process = process;
            this.maxChars = maxChars;
        }

        void pump() {
            byte[] chunk = new byte[8192];
            int budget = maxChars;
            try (InputStream in = process.getInputStream()) {
                int read = in.read(chunk);
                while (read > 0) {
                    if (budget <= 0) {
                        truncated = true;
                        break;
                    }
                    int usable = Math.min(read, budget);
                    sink.write(chunk, 0, usable);
                    budget -= usable;
                    read = in.read(chunk);
                }
            } catch (IOException e) {
                truncated = true;
            }
        }

        byte[] bytes() {
            return sink.toByteArray();
        }

        boolean truncated() {
            return truncated;
        }
    }

    static List<String> command(String executable, String... args) {
        List<String> list = new ArrayList<String>();
        list.add(executable);
        list.addAll(Arrays.asList(args));
        return list;
    }

    static boolean isExecutable(File path) {
        return path != null && path.isFile() && path.canRead();
    }
}
