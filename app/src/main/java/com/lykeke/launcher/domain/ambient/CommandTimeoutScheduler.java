package com.lykeke.launcher.domain.ambient;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 命令超时调度器（§2.24.5A 职责抽取：从 AmbientLightController 分离超时调度逻辑）。
 *
 * <p>职责：
 * <ul>
 *   <li>为每个命令按 deadline 调度超时回调</li>
 *   <li>提供取消超时任务的统一入口</li>
 *   <li>封装 ScheduledThreadPoolExecutor 的使用细节</li>
 * </ul>
 *
 * <p>本类纯 Java，零 android import，可在 JVM 单测中使用。
 */
final class CommandTimeoutScheduler {

    private final ScheduledThreadPoolExecutor scheduler;

    /**
     * @param scheduler 超时调度器（由调用方创建并传入，本类不拥有生命周期）
     */
    CommandTimeoutScheduler(ScheduledThreadPoolExecutor scheduler) {
        this.scheduler = scheduler;
    }

    /**
     * 按 deadline 调度一次超时回调。
     *
     * @param callback    到期时执行的回调
     * @param deadlineNanos 单调时钟下的 deadline（纳秒）
     * @param now         当前单调时钟（纳秒）
     * @return 超时任务句柄，null 表示调度器已关停
     */
    ScheduledFuture<?> schedule(Runnable callback, long deadlineNanos, long now) {
        long delayNanos = Math.max(0L, deadlineNanos - now);
        try {
            return scheduler.schedule(callback, delayNanos, TimeUnit.NANOSECONDS);
        } catch (RejectedExecutionException e) {
            // 已释放：不再排队
            return null;
        }
    }

    /**
     * 取消一个超时任务（幂等：null 或已取消句柄不报错）。
     *
     * @param handle schedule() 返回的句柄
     */
    void cancel(ScheduledFuture<?> handle) {
        if (handle != null) {
            handle.cancel(false);
        }
    }
}
