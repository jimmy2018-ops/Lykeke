package com.lykeke.launcher.task;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * 定时任务调度器（P7，对应 docs/ARCHITECTURE.md 3.4 节）。
 *
 * <p>分层边界：本类是 domain 层，只负责任务增删改查、合法性校验、列表落盘与
 * 「向 AlarmManager 下发/取消闹钟」的编排；{@link AlarmManager} 与
 * {@link PendingIntent} 的实例化只发生在 {@link #setAlarm(ScheduledTask, long)} /
 * {@link #cancelAlarm(String)} 这几个明确的系统交互方法里，业务类不得直接 new AlarmManager。
 *
 * <p>到点执行不在这里：本类只把任务交给 {@link TaskExecutorRegistry} 按
 * {@link ScheduledTask#getType()} 派发，具体做什么由 {@link ITaskExecutor} 的实现决定
 * （启动应用 / 开关热点 / 切换日夜）。
 *
 * <p>老车机防护：任何一次增删改都立即通过 {@link StorageRepository} 的 commit()
 * 同步落盘，防止熄火瞬间断电丢配置。开机后由 {@link BootRescheduleReceiver}
 * 收到 ACTION_BOOT_COMPLETED 后调 {@link #rescheduleAll(Context)}，
 * 只重排 {@link ScheduledTask#filterReschedulable} 筛出来的 enabled 任务，
 * 三种任务类型一视同仁。
 *
 * <p>API 19 兼容：只用 {@link AlarmManager#setExact(long, long, PendingIntent)} +
 * {@code RTC_WAKEUP}，不使用 setAlarmClock（API 21+）。
 */
public class TaskScheduler {

    /** 落盘 key：整包任务列表。 */
    public static final String KEY_TASKS = "scheduled_tasks";

    /**
     * 落盘 key：任务 id → 触发时机（差距表 #130）。
     *
     * <p><b>为什么另开一个键</b>：与设计器那几个叠加键同一条理由——
     * {@link ScheduledTask} 的串是定长格式，往里加段会让降级回老版本的任务列表
     * 整串判坏（数据全丢）。另开一个键之后，老版本看到的仍是不认识的键、直接忽略，
     * 任务本身一个字节没变。
     *
     * <p><b>只写非出厂项</b>：时机为 {@link TaskTrigger#TRIGGER_TIMER} 的任务不写进来，
     * 用户没改过时闪存里就没有这个键，与升级前逐字节相同。
     */
    public static final String KEY_TRIGGERS = "scheduled_task_triggers";

    /** 到点广播 action，与 ScheduledTaskReceiver 对齐。 */
    public static final String ACTION_FIRE = "com.lykeke.launcher.action.TASK_FIRE";

    /** 开机重排广播 action。 */
    public static final String ACTION_BOOT = "com.lykeke.launcher.action.TASK_BOOT_RESCHEDULE";

    /** Intent extra：任务 id。 */
    public static final String EXTRA_TASK_ID = "task_id";

    private static volatile TaskScheduler instance;

    private final StorageRepository storage;
    private final List<ScheduledTask> tasks = new ArrayList<ScheduledTask>();

    /** 任务 id → 触发时机（差距表 #130）；缺项即出厂档「延迟到点」。 */
    private TaskTrigger.Table triggers = TaskTrigger.parse(null);
    /** 任务类型派发表，首次到点或首次查询时装配；volatile 供广播线程读。 */
    private volatile TaskExecutorRegistry executors;

    public TaskScheduler(StorageRepository storage) {
        this.storage = storage != null ? storage : new StorageRepository(null);
        reload();
    }

    /** 进程内单例（与 WallpaperController / CustomKeyManager 同一模式）。 */
    public static TaskScheduler getInstance(StorageRepository storage) {
        if (instance == null) {
            synchronized (TaskScheduler.class) {
                if (instance == null) {
                    instance = new TaskScheduler(storage);
                }
            }
        }
        return instance;
    }

    /**
     * 供 {@link ScheduledTaskReceiver} 等系统实例化组件使用的单例入口：
     * 内部自取 StorageRepository，业务类不需要知道怎么造 storage。
     */
    public static TaskScheduler getInstance(Context context) {
        if (instance == null) {
            synchronized (TaskScheduler.class) {
                if (instance == null) {
                    StorageRepository storage = context != null
                            ? StorageRepository.getInstance(context) : null;
                    instance = new TaskScheduler(storage);
                }
            }
        }
        return instance;
    }

    // ---------------- 查询 ----------------

    /** 任务列表快照，调用方不得修改。 */
    public synchronized List<ScheduledTask> getTasks() {
        return new ArrayList<ScheduledTask>(tasks);
    }

    /** 按 id 取任务，找不到返回 null。 */
    public synchronized ScheduledTask findTask(String id) {
        if (id == null) {
            return null;
        }
        for (int i = 0; i < tasks.size(); i++) {
            ScheduledTask t = tasks.get(i);
            if (id.equals(t.getId())) {
                return t;
            }
        }
        return null;
    }

    /** 从落盘重新读取任务列表。 */
    public synchronized void reload() {
        tasks.clear();
        if (storage != null) {
            String raw = storage.getString(KEY_TASKS, "");
            tasks.addAll(ScheduledTask.deserializeList(raw));
            triggers = TaskTrigger.parse(storage.getString(KEY_TRIGGERS, ""));
        }
    }

    // ---------------- 触发时机（差距表 #130） ----------------

    /**
     * 某条任务的触发时机。
     *
     * @param id 任务 id
     * @return {@link TaskTrigger#TRIGGER_TIMER}（出厂档）或 {@link TaskTrigger#TRIGGER_BOOT}
     */
    public synchronized int triggerOf(String id) {
        return triggers.triggerOf(id);
    }

    /**
     * 改某条任务的触发时机并立即落盘。
     *
     * <p>与既有「改了立刻 commit()」口径一致（熄火即断电）。改成出厂档时把该 id
     * 从映射里删掉，闪存里不留「显式写了 timer」这种废话项。
     *
     * @param id      任务 id
     * @param trigger 时机；非法值收敛到出厂档
     * @return true 表示确实写入成功
     */
    public synchronized boolean setTrigger(String id, int trigger) {
        if (id == null || id.length() == 0 || findTask(id) == null || storage == null) {
            return false;
        }
        List<ScheduledTask> all = getTasks();
        int[] current = triggers.triggersOf(all);
        int safe = TaskTrigger.normalize(trigger);
        for (int i = 0; i < all.size(); i++) {
            if (id.equals(all.get(i).getId())) {
                current[i] = safe;
            }
        }
        String[] ids = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            ids[i] = all.get(i).getId();
        }
        String encoded = TaskTrigger.serialize(ids, current);
        boolean ok = storage.putString(KEY_TRIGGERS, encoded.length() == 0 ? null : encoded);
        if (ok) {
            triggers = TaskTrigger.parse(encoded);
        }
        return ok;
    }

    /**
     * 这次开机该执行哪些任务（开机任务一档，见 {@link TaskTrigger#runsOnBoot}）。
     *
     * @return 按清单顺序挑出的任务；没有开机任务时为空表
     */
    public synchronized List<ScheduledTask> bootTasks() {
        return TaskTrigger.bootTasks(getTasks(), triggers.triggersOf(getTasks()));
    }

    /**
     * 开机广播里的第二步：把「开机任务」按各自的延迟挂上一次性闹钟。
     *
     * <p><b>为什么不直接执行</b>：{@code BOOT_COMPLETED} 广播的处理窗口只有十秒，
     * 在广播里 {@code startActivity} 或改热点都可能超时被系统杀掉；统一折成闹钟之后，
     * 「开机后等 N 秒」这条语义也自然得到了（用户配的延迟就是给系统留的起身时间）。
     *
     * @param context 任意 Context
     * @return 实际挂上的条数
     */
    public synchronized int scheduleBootTasks(Context context) {
        if (context == null) {
            return 0;
        }
        List<ScheduledTask> pending = bootTasks();
        int scheduled = 0;
        for (int i = 0; i < pending.size(); i++) {
            if (arm(context, pending.get(i))) {
                scheduled++;
            }
        }
        return scheduled;
    }

    // ---------------- 增删改 ----------------

    /**
     * 新增任务。id 为空或目标包为空直接拒绝（返回 false）；
     * id 与已有任务冲突时自动追加数字后缀，绝不覆盖已有任务。
     */
    public synchronized boolean addTask(ScheduledTask task) {
        if (task == null || !task.isValid()) {
            return false;
        }
        task.setId(ScheduledTask.resolveUniqueId(task.getId(), tasks));
        tasks.add(task);
        return commit();
    }

    /**
     * 更新任务（按 id 匹配）。id 不存在时视为新增，由 {@link #addTask} 统一处理冲突。
     */
    public synchronized boolean updateTask(ScheduledTask task) {
        if (task == null || !task.isValid()) {
            return false;
        }
        for (int i = 0; i < tasks.size(); i++) {
            ScheduledTask t = tasks.get(i);
            if (task.getId().equals(t.getId())) {
                tasks.set(i, task);
                return commit();
            }
        }
        return addTask(task);
    }

    /** 删除任务，返回是否真的删掉了。 */
    public synchronized boolean removeTask(String id) {
        if (id == null) {
            return false;
        }
        for (int i = 0; i < tasks.size(); i++) {
            if (id.equals(tasks.get(i).getId())) {
                tasks.remove(i);
                return commit();
            }
        }
        return false;
    }

    /** 启用/禁用单个任务，改完立即落盘。 */
    public synchronized boolean setTaskEnabled(String id, boolean enabled) {
        ScheduledTask t = findTask(id);
        if (t == null) {
            return false;
        }
        t.setEnabled(enabled);
        return commit();
    }

    // ---------------- 调度 ----------------

    /**
     * 把单条任务挂到 AlarmManager。
     *
     * @param context 任意 Context，内部取 applicationContext
     * @param task    目标任务，必须是合法任务
     * @param triggerAt 触发时刻（SystemClock.elapsedRealtime 基准，毫秒）
     * @return true 表示已下发
     */
    public boolean scheduleTask(Context context, ScheduledTask task, long triggerAt) {
        if (context == null || task == null || !task.isValid()) {
            return false;
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return false;
        }
        return setAlarm(am, app, task, triggerAt);
    }

    /**
     * 取消单条任务的闹钟。PendingIntent 必须与下发时同 id 同 action，
     * 否则取消不掉（API 19 没有 AlarmManager.cancel 的按 tag 重载）。
     */
    public boolean cancelTask(Context context, String taskId) {
        if (context == null || taskId == null) {
            return false;
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return false;
        }
        return cancelAlarm(am, app, taskId);
    }

    /**
     * 开机后重排：只取 enabled 且合法的任务（见 {@link ScheduledTask#filterReschedulable}）。
     * 每条按「当前时刻 + 延迟秒数」重新挂一个 exact 闹钟，实现「重启后到点仍会响」。
     *
     * <p><b>只重排「延迟到点」那一档</b>（差距表 #130）：触发时机是「每次开机」的任务
     * 由 {@link #scheduleBootTasks} 单独挂，两处都挂会让它在每次上电之后响两次。
     */
    public int rescheduleAll(Context context) {
        if (context == null) {
            return 0;
        }
        ScheduledTask[] pendingTask = timerTasks();
        long now = SystemClock.elapsedRealtime();
        int scheduled = 0;
        for (ScheduledTask task : pendingTask) {
            long triggerAt = now + task.getDelaySeconds() * 1000L;
            if (scheduleTask(context, task, triggerAt)) {
                scheduled++;
            }
        }
        return scheduled;
    }

    /** 按触发时机筛出「该挂延迟闹钟」的任务（出厂档，不含开机任务）。 */
    private synchronized ScheduledTask[] timerTasks() {
        List<ScheduledTask> pending = ScheduledTask.filterReschedulable(getTasks());
        List<ScheduledTask> out = new ArrayList<ScheduledTask>(pending.size());
        for (int i = 0; i < pending.size(); i++) {
            ScheduledTask task = pending.get(i);
            if (TaskTrigger.usesTimer(triggers.triggerOf(task.getId()))) {
                out.add(task);
            }
        }
        return out.toArray(new ScheduledTask[0]);
    }

    // ---------------- 页面编辑编排（保存 / 删除 / 开关都一并处理闹钟） ----------------

    /**
     * 保存任务并立即重挂闹钟（新增与修改同一入口）。
     *
     * <p>列表落盘走 {@link #commit()}（内部即同步 commit），目标应用为空、
     * id 冲突等校验全部交给 {@link ScheduledTask} / {@link #addTask}。
     */
    public synchronized boolean save(Context context, ScheduledTask task) {
        if (task == null) {
            return false;
        }
        if (task.getId() == null || task.getId().length() == 0) {
            task.setId(ScheduledTask.resolveUniqueId("task-" + System.currentTimeMillis(), tasks));
        }
        if (!updateTask(task)) {
            return false;
        }
        return arm(context, task);
    }

    /** 删除任务并取消它的闹钟。 */
    public synchronized boolean remove(Context context, String id) {
        boolean removed = removeTask(id);
        if (removed && context != null) {
            cancelTask(context, id);
        }
        return removed;
    }

    /** 开关任务：开启时按延迟重挂闹钟，关闭时取消闹钟。 */
    public synchronized boolean setEnabled(Context context, String id, boolean enabled) {
        if (!setTaskEnabled(id, enabled)) {
            return false;
        }
        ScheduledTask task = findTask(id);
        return task != null && arm(context, task);
    }

    /**
     * 按任务的延迟秒数挂一个 exact 闹钟；处于禁用态时反而取消已有闹钟。
     *
     * @return 闹钟是否成功处理
     */
    public boolean arm(Context context, ScheduledTask task) {
        if (context == null || task == null || !task.isValid()) {
            return false;
        }
        if (!task.isEnabled()) {
            return cancelTask(context, task.getId());
        }
        long triggerAt = SystemClock.elapsedRealtime() + task.getDelaySeconds() * 1000L;
        return scheduleTask(context, task, triggerAt);
    }

    // ---------------- 落盘 ----------------

    /** 任务列表 commit() 同步落盘。 */
    public synchronized boolean commit() {
        if (storage == null) {
            return false;
        }
        return storage.putString(KEY_TASKS, ScheduledTask.serializeList(tasks));
    }

    // ---------------- 系统交互（唯一允许碰 AlarmManager 的地方） ----------------

    private boolean setAlarm(AlarmManager am, Context app, ScheduledTask task, long triggerAt) {
        PendingIntent pi = buildPendingIntent(app, task.getId(), false);
        if (pi == null) {
            return false;
        }
        try {
            // API 19 起 setExact 可用；老车机 4.4.2 就在这一档。
            am.setExact(AlarmManager.RTC_WAKEUP, System.currentTimeMillis()
                    + Math.max(0L, triggerAt - SystemClock.elapsedRealtime()), pi);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean cancelAlarm(AlarmManager am, Context app, String taskId) {
        PendingIntent pi = buildPendingIntent(app, taskId, true);
        if (pi == null) {
            return false;
        }
        try {
            am.cancel(pi);
            pi.cancel();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 构造到点广播的 PendingIntent。cancel 时用 FLAG_NO_CREATE 语义：
     * 已存在的才返回，不存在直接返回 null，避免取消时反而创建出一个永不触发的实例。
     */
    private PendingIntent buildPendingIntent(Context app, String taskId, boolean forCancel) {
        Intent intent = new Intent(ACTION_FIRE);
        intent.setPackage(app.getPackageName());
        intent.putExtra(EXTRA_TASK_ID, taskId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (forCancel) {
            flags |= PendingIntent.FLAG_NO_CREATE;
        }
        return PendingIntent.getBroadcast(app, taskId.hashCode(), intent, flags);
    }

    // ---------------- 到点执行 ----------------

    /**
     * 闹钟到点：按 id 取任务 → 交给 {@link TaskExecutorRegistry} 按类型派发。
     *
     * <p>执行器失败时返回 false，由 {@link ScheduledTaskReceiver} 弹 Toast 并跳过，不得崩。
     * 本类不再关心「执行的是什么」，三种任务类型走同一入口。
     *
     * @param context 广播带来的 Context，也是执行器唯一的系统服务入口
     * @param taskId  任务 id
     */
    public boolean onAlarmFired(Context context, String taskId) {
        if (context == null) {
            return false;
        }
        ScheduledTask task = findTask(taskId);
        if (task == null || !task.isValid()) {
            return false;
        }
        return getExecutorRegistry(context).dispatch(context, task);
    }

    /**
     * 取派发表。首次调用时按传入的 Context 装配默认执行器（启动应用 / 热点 / 日夜），
     * 之后复用同一份，避免每次到点都重建反射对象。
     */
    public TaskExecutorRegistry getExecutorRegistry(Context context) {
        TaskExecutorRegistry local = executors;
        if (local == null) {
            synchronized (this) {
                local = executors;
                if (local == null) {
                    local = TaskExecutorRegistry.createDefault(context);
                    executors = local;
                }
            }
        }
        return local;
    }

    // ---------------- 内部小工具 ----------------

    /** 开机广播接收器：只做「重排未执行任务」，不做任何网络/扫盘。 */
    public static class BootRescheduleReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (context == null || intent == null
                    || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
                return;
            }
            // 三种任务类型一视同仁：rescheduleAll 内部按 enabled 过滤后逐条重挂
            TaskScheduler.getInstance(context).rescheduleAll(context);
        }
    }

}
