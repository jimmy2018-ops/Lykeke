package com.lykeke.launcher.task;

import android.content.Context;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 任务类型派发表（domain 层，P7 扩展）。
 *
 * <p>按 {@link ScheduledTask#getType()} 找到对应的 {@link ITaskExecutor} 并执行。
 * 新增一种任务类型只需实现 {@link ITaskExecutor} 并在这里登记，调度、落盘、
 * 开机重排、广播接收全都不用改——这是把原来写死在
 * {@code TaskScheduler.onAlarmFired} 里的「只有延迟启动」拆开的目的。
 *
 * <p>约束：
 * <ul>
 *   <li>同一类型只能登记一个执行器，重复登记时后登记的覆盖先登记的（便于测试替换）；</li>
 *   <li>没有登记执行器的类型直接返回 false，绝不抛异常；</li>
 *   <li>执行器内部抛出的任何异常都在这里兜住并返回 false，不让广播接收器崩。</li>
 * </ul>
 *
 * <p>分层：本类不碰 View、不碰 SharedPreferences、不碰 AlarmManager，
 * 只做「按类型查表 + 调 execute」。
 */
public class TaskExecutorRegistry {

    private final Map<Integer, ITaskExecutor> executors = new HashMap<Integer, ITaskExecutor>();

    /** 空表：不注册任何执行器，供单测验证「未知类型不崩」。 */
    public TaskExecutorRegistry() {
    }

    /**
     * 生产装配：登记四种内置任务类型。
     *
     * @param context 任意 Context，供热点 / 网址执行器取系统服务；可为 null（单测态）
     */
    public static TaskExecutorRegistry createDefault(Context context) {
        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        registry.register(new LaunchAppExecutor());
        registry.register(new HotspotExecutor(context));
        registry.register(new DayNightExecutor());
        registry.register(new OpenUrlExecutor(context));
        return registry;
    }

    /** 登记（或替换）一个执行器；null 直接忽略。 */
    public synchronized void register(ITaskExecutor executor) {
        if (executor == null) {
            return;
        }
        executors.put(Integer.valueOf(executor.type()), executor);
    }

    /** 按类型取执行器，没有则返回 null。 */
    public synchronized ITaskExecutor find(int type) {
        return executors.get(Integer.valueOf(type));
    }

    /** 已登记的类型清单，顺序不保证，供界面列可选任务类型用。 */
    public synchronized List<Integer> registeredTypes() {
        List<Integer> types = new ArrayList<Integer>(executors.keySet());
        return types;
    }

    /** 某类型是否有执行器认领。 */
    public synchronized boolean supports(int type) {
        return executors.containsKey(Integer.valueOf(type));
    }

    /**
     * 派发执行。
     *
     * @return true 表示执行器确实执行成功；任务为空、类型无执行器、执行器抛异常
     *         或返回 false 时均为 false
     */
    public boolean dispatch(Context ctx, ScheduledTask task) {
        if (task == null) {
            return false;
        }
        ITaskExecutor executor = find(task.getType());
        if (executor == null) {
            return false;
        }
        try {
            return executor.execute(ctx, task);
        } catch (Exception e) {
            // 执行器内部异常不得上抛：到点广播里崩一次，用户就再也收不到后续任务
            return false;
        }
    }
}
