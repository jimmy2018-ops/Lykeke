package com.lykeke.launcher.task;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import com.lykeke.launcher.R;

/**
 * 定时任务到点广播接收器（P7，对应 docs/ARCHITECTURE.md 3.4 节数据流末端）。
 *
 * <p>职责边界：这是 data/平台层的系统广播入口，只做三件事：
 * 1. 校验广播 action 与 taskId；
 * 2. 从 {@link TaskScheduler} 按 id 取任务，交给 {@link TaskExecutorRegistry}
 *    按 {@link ScheduledTask#getType()} 派发（启动应用 / 开关热点 / 切换日夜）；
 * 3. 执行失败时按任务类型弹对应 Toast 并跳过，绝不让广播把车机桌面搞崩。
 *
 * <p>不在本类里做任何业务判断：任务合法性、延迟钳制、id 冲突全在
 * {@link TaskScheduler} / {@link ScheduledTask} 里；「怎么执行」在执行器里。
 * 本类只负责「把结果翻译成一句人话」。
 */
public class ScheduledTaskReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (TaskScheduler.ACTION_FIRE.equals(action)) {
            handleFire(context, intent);
            return;
        }
        // 开机重排：静态注册收的是系统 BOOT_COMPLETED，动态注册用本应用私有 action
        if (TaskScheduler.ACTION_BOOT.equals(action) || Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            handleBoot(context, intent);
        }
    }

    /** 到点：按 id 取任务 → 按类型派发；失败弹对应 Toast 并跳过。 */
    private void handleFire(Context context, Intent intent) {
        String taskId = intent.getStringExtra(TaskScheduler.EXTRA_TASK_ID);
        if (taskId == null || taskId.length() == 0) {
            return;
        }
        TaskScheduler scheduler = TaskScheduler.getInstance(context);
        if (scheduler == null) {
            return;
        }
        ScheduledTask task = scheduler.findTask(taskId);
        if (task == null || !task.isValid()) {
            return;
        }
        boolean done = scheduler.onAlarmFired(context, taskId);
        if (!done) {
            toast(context, failureText(context, task));
        }
    }

    /**
     * 按任务类型给一句人话失败原因：启动应用失败与热点失败不是一回事，
     * 用户看到「可能未安装」去查热点任务会一头雾水。
     */
    private String failureText(Context context, ScheduledTask task) {
        switch (task.getType()) {
            case ScheduledTask.TYPE_TOGGLE_HOTSPOT:
                return context.getString(R.string.task_hotspot_failed, task.displayLabel());
            case ScheduledTask.TYPE_DAYNIGHT_SWITCH:
                return context.getString(R.string.task_daynight_failed, task.displayLabel());
            case ScheduledTask.TYPE_OPEN_URL:
                return context.getString(R.string.task_url_failed, task.displayLabel());
            default:
                return context.getString(R.string.task_launch_failed, task.displayLabel());
        }
    }

    /**
     * 开机重排：三种任务类型一视同仁，只取 enabled 任务，
     * 其余交给 {@link TaskScheduler#rescheduleAll(Context)} 过滤。
     *
     * <p>实际重排逻辑集中在 {@link TaskScheduler.BootRescheduleReceiver}，
     * 静态注册与动态注册两条开机路径共用同一份实现，不各写一遍。
     *
     * 两条路都走同一个入口，所以开机任务在这里只出现一次——不在服务里另立第二条。
     */
    private void handleBoot(Context context, Intent intent) {
        new TaskScheduler.BootRescheduleReceiver().onReceive(context, intent);
        TaskScheduler.getInstance(context).scheduleBootTasks(context);
    }

    private void toast(Context context, String text) {
        try {
            Toast.makeText(context.getApplicationContext(), text, Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {
            // 车机上 Toast 也可能因为窗口令牌失效抛异常，绝不能因此崩
        }
    }
}
