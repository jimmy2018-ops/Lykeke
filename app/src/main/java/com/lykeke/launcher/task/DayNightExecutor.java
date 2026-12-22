package com.lykeke.launcher.task;

import android.content.Context;
import android.util.Log;

import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;

/**
 * 日夜模式切换执行器（domain 层，P7 扩展）。
 *
 * <p>到点把界面切到任务要求的那一档：{@link ScheduledTask#ACTION_ON} 夜间、
 * {@link ScheduledTask#ACTION_OFF} 日间。动作取值与 {@link DayNightHelper#MODE_DAY} /
 * {@link DayNightHelper#MODE_NIGHT} 一致，不做二次映射。
 *
 * <p>复用已有的 {@link DayNightController}（P6 交付）：它是日夜模式的唯一状态源，
 * 自己会落盘、会通知界面，本执行器只负责「按任务动作调一次 setManualMode」，
 * 绝不另起一套主题切换逻辑。
 *
 * <p>分层：只碰 domain 层的控制器，不碰 View、不碰 SharedPreferences、不判系统版本。
 */
public class DayNightExecutor implements ITaskExecutor {

    private static final String TAG = "DayNightExecutor";

    @Override
    public int type() {
        return ScheduledTask.TYPE_DAYNIGHT_SWITCH;
    }

    @Override
    public boolean execute(Context ctx, ScheduledTask task) {
        if (ctx == null || task == null || task.getType() != ScheduledTask.TYPE_DAYNIGHT_SWITCH) {
            return false;
        }
        int mode = task.getAction() == ScheduledTask.ACTION_ON
                ? DayNightHelper.MODE_NIGHT : DayNightHelper.MODE_DAY;
        try {
            DayNightController.getInstance(ctx).setManualMode(mode);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "日夜模式切换失败");
            return false;
        }
    }
}
