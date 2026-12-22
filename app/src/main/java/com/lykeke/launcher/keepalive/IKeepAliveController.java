package com.lykeke.launcher.keepalive;

/**
 * 系统保活统一编排契约（domain 层，正规手段）。
 *
 * <p>本应用被设为默认桌面后一旦被杀，用户回到车机将直接面对黑屏/系统桌面，
 * 代价极高。所以保活必须<b>统一编排</b>，而不是散落在各个 Service 里各做各的。
 * 本接口只定义编排入口，具体用了哪些正规手段由实现决定：
 * <ul>
 *   <li>{@code START_STICKY}：常驻服务被系统回收后自动重建（{@link KeepAliveService}）；</li>
 *   <li>前台服务：API 26+ 用常驻通知把服务提到前台（能力门判定）；</li>
 *   <li>开机自启：{@code BOOT_COMPLETED} + 默认桌面，开机自动拉起；</li>
 *   <li>{@code onTaskRemoved} 重启：用户从最近任务划掉时补一次重启；</li>
 *   <li>{@code AlarmManager} 周期自检：轻量闹钟定期确认常驻服务还在。</li>
 * </ul>
 *
 * <p><b>明确不做</b>：1 像素 Activity、双进程互拉、无声音乐、第三方推送拉活等
 * 违反 Google Play 政策的手段一律不用——车机是封闭环境，正规手段足够。
 *
 * <p>分层：本接口在 domain 层，不 import 任何 View/Widget，也不碰
 * {@code android.os.Build}（能力分档一律走
 * {@link com.lykeke.launcher.domain.ICapabilityGate}）。
 */
public interface IKeepAliveController {

    /**
     * 进程启动时调用：恢复上次的完整性现场并按开关挂上全部保活手段。
     * 幂等，重复调用无副作用。
     */
    void start();

    /**
     * 正常停止：摘掉常驻服务与所有闹钟，并把「在途标记」清干净，
     * 下次启动不会被误判成「上次被杀」。
     */
    void stop();

    /** 是否处于保活编排中（{@link #start()} 之后、{@link #stop()} 之前）。 */
    boolean isRunning();

    /**
     * 用户从最近任务划掉本应用时调用：调度一次常驻服务重启，
     * 把被划掉后系统短暂的后台限制窗口熬过去。
     */
    void onTaskRemoved();

    /**
     * 保活总开关。关闭后常驻服务与闹钟全部摘除，且开机不再自动拉起。
     * 开关状态即时落盘，熄火断电不丢。
     */
    void setEnabled(boolean enabled);

    /** 保活总开关当前值；从未设置过时默认开启（本应用是桌面，被回收代价最高）。 */
    boolean isEnabled();

    /** 保活编排状态回调。 */
    interface Listener {

        /** 已调度一次常驻服务重启（用户划掉任务时）。 */
        void onRestartScheduled();

        /** 检测到上次进程非正常结束，关键状态已恢复（不是黑屏空态）。 */
        void onIntegrityRestored();
    }
}
