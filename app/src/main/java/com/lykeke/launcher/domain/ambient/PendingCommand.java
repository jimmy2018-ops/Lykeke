package com.lykeke.launcher.domain.ambient;

import java.util.concurrent.ScheduledFuture;

/**
 * 一条已提交请求的上下文（§2.24.5A 职责抽取：从 AmbientLightController 分离命令上下文）。
 *
 * <p>本类封装单个命令的全部状态，跨线程传递；字段读写受 AmbientLightController 的 stateLock 保护。
 */
final class PendingCommand {
    final CommandTicket ticket;
    final AmbientFeature feature;
    final AmbientZoneId zone;
    final Object value;
    final long deadlineNanos;

    /** 每条命令自带的完成信号：写入结果后 countDown，调用方在锁外等它。 */
    final java.util.concurrent.CountDownLatch completion =
            new java.util.concurrent.CountDownLatch(1);

    /** 写调用授权点是否已通过（仅 worker 读写，受 stateLock 保护）。 */
    boolean granted;

    /** 命令结果（null 表示尚未有结果）。 */
    CommandOutcome result;

    /** deadline 定时任务句柄（终态路径清理）。 */
    ScheduledFuture<?> timeoutHandle;

    PendingCommand(
            CommandTicket ticket, AmbientFeature feature, AmbientZoneId zone,
            Object value, long deadlineNanos) {
        this.ticket = ticket;
        this.feature = feature;
        this.zone = zone;
        this.value = value;
        this.deadlineNanos = deadlineNanos;
    }
}
