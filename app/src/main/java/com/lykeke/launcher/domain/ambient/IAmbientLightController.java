package com.lykeke.launcher.domain.ambient;

import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 氛围灯控制器契约（domain 层接口，纯 Java）。
 *
 * <p>职责（ARCHITECTURE.md §2.24.5A）：
 * <ul>
 *   <li>暴露 capabilities()、snapshot()、各功能 request*、refreshFromVehicle()、
 *       onConnected()、onDisconnected()、release()。</li>
 *   <li>单线程 worker 队列（容量 16）+ scheduler，最多 17 个在场请求。</li>
 *   <li>所有 machine 调用由私有锁串行保护，锁内不得 adapter/storage/wait。</li>
 *   <li>Deadline 从提交覆盖队列/adapter/save/readback。</li>
 *   <li>refreshFromVehicle() 只读 adapter，不读 preferences，不更新 observed。</li>
 *   <li>release() 幂等；onConnected()/onDisconnected() 会话管理。</li>
 *   <li>Reservation 机制：save 前必须 reservation，release 后拒绝操作。</li>
 * </ul>
 *
 * <p>线程模型：调用方可多线程，但所有 machine 交互由 controller 内部单线程串行。
 * Controller 负责外部调用与内部机器的同步。
 */
public interface IAmbientLightController {

    // ---- 控制器状态与信息 ----

    /**
     * 当前能力描述（来自适配器，不缓存）。
     * PENDING 适配器返回 {@link AmbientCapabilities#EMPTY}。
     */
    AmbientCapabilities capabilities();

    /**
     * 当前快照（ preferences / observed / inFlight / recentEnds）。
     * 返回不可变快照。
     */
    AmbientStateSnapshot snapshot();

    // ---- 各功能请求 ----

    /**
     * 请求颜色（分区）。
     *
     * @param zone   分区身份（由适配器 capabilities 给出）
     * @param value  颜色值；null 或 UNKNOWN → 返回 FAILED
     * @param timeoutMsDeadline 提交 deadline（含排队+adapter+save+readback）
     * @return CommandOutcome；QUEUED 仅表示进入队列，不代表成功
     */
    CommandOutcome requestColor(AmbientZoneId zone, DomainIntValue value, long timeoutMsDeadline);

    /**
     * 请求亮度（分区）。
     */
    CommandOutcome requestBrightness(AmbientZoneId zone, DomainIntValue value, long timeoutMsDeadline);

    /**
     * 请求分区开关。
     */
    CommandOutcome requestZonePower(AmbientZoneId zone, boolean on, long timeoutMsDeadline);

    /**
     * 请求总开关。
     *
     * @param on  true=开, false=关, null=unset（不写入 preference）
     */
    CommandOutcome requestMasterPower(Boolean on, long timeoutMsDeadline);

    /**
     * 请求音乐同步模式。
     *
     * @param mode  模式值（0=关闭, 1=开启等，待真车验证）；null 或 UNKNOWN → 返回 FAILED
     */
    CommandOutcome requestMusicSync(DomainIntValue mode, long timeoutMsDeadline);

    // ---- 读取与同步 ----

    /**
     * 从车端读取当前状态（不读 preferences，不更新 observed，不产生命令）。
     * 仅读取 masterPower 和各分区的 color/brightness/zonePower。
     *
     * @param timeoutMsDeadline 提交 deadline
     * @return CommandOutcome；QUEUED 仅表示进入队列
     */
    CommandOutcome refreshFromVehicle(long timeoutMsDeadline);

    // ---- 会话管理 ----

    /**
     * 适配器连接成功（开始新会话，所有旧在场 ticket 失效）。
     */
    void onConnected();

    /**
     * 适配器断开（所有在场 ticket 立即失效为 DISCONNECTED）。
     * 幂等。
     */
    void onDisconnected();

    /**
     * 释放资源与预留权限。
     * 幂等；调用后所有后续请求拒绝（包括 refreshFromVehicle）。
     */
    void release();

    // ---- 辅助 ----

    /**
     * 当前是否已释放（release() 后返回 true）。
     */
    boolean isReleased();
}
