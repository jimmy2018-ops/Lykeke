package com.lykeke.launcher.task;

import android.content.Context;

/**
 * 定时任务执行器契约（domain 层，P7 扩展）。
 *
 * <p>一个实现只认一种 {@link ScheduledTask#getType()}，只做「到点执行一次」，
 * 不碰闹钟、不碰落盘、不碰 View。任务的合法性、调度与重排由 {@link TaskScheduler}
 * 负责，按类型派发由 {@link TaskExecutorRegistry} 负责。
 *
 * <p>分层：实现类可以调系统服务（{@code WifiManager} / {@code PackageManager} /
 * 日夜控制器），但<b>不得</b>引用任何 UI 类型，也不得自己读写 SharedPreferences。
 *
 * <p>约定：{@link #execute} 不抛异常。系统拒绝、能力缺失、目标不存在等情况一律
 * 返回 false 并把原因写进日志（脱敏，不含定位 / 车架号 / 账号），由调用方决定
 * 是否提示用户。绝不允许一个失败的任务把广播接收器带崩。
 */
public interface ITaskExecutor {

    /**
     * 本执行器处理的任务类型。
     *
     * @return {@link ScheduledTask#TYPE_LAUNCH_APP} 等类型常量
     */
    int type();

    /**
     * 执行一次任务。
     *
     * @param ctx  任意 Context，实现内部应取 applicationContext
     * @param task 待执行任务，调用方已保证 {@link ScheduledTask#isValid()} 为 true
     * @return true 表示确实执行成功；false 表示未执行或失败，调用方据此提示
     */
    boolean execute(Context ctx, ScheduledTask task);
}
