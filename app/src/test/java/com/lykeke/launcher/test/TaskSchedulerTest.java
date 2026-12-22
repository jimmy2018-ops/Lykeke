package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.task.ScheduledTask;
import com.lykeke.launcher.task.TaskScheduler;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * 定时任务调度器单元测试（P7，对应 docs/ARCHITECTURE.md 3.4 节）。
 *
 * <p>覆盖接线关心的四件事：增 / 改 / 删不会出现重复或覆盖错任务、每次操作都
 * 同步落盘（熄火断电不丢）、重启后能从闪存把任务读回来、序列化对脏数据足够宽容。
 *
 * <p>注意：单测跑在 JVM 上，android 桩的 TextUtils 一律返回 false（见
 * build.gradle 的 unitTests.returnDefaultValues），所以本类只断言
 * 纯 Java 逻辑，不依赖 {@link android.text.TextUtils} 的判定；任务字段一律逐个比对，
 * 不用 equals（ScheduledTask.equals 内部调了 TextUtils.equals，桩下恒为 false）。
 */
public class TaskSchedulerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private TaskScheduler scheduler;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        scheduler = new TaskScheduler(storage);
    }

    private static ScheduledTask task(String id, int delaySeconds, String pkg) {
        return new ScheduledTask(id, delaySeconds, pkg, pkg + ".MainActivity", true, pkg);
    }

    @Test
    public void addTask_listsAndPersists() {
        assertTrue(scheduler.addTask(task("task-com.a", 10, "com.a")));

        List<ScheduledTask> tasks = scheduler.getTasks();
        assertEquals(1, tasks.size());
        assertEquals("task-com.a", tasks.get(0).getId());
        assertEquals(10, tasks.get(0).getDelaySeconds());
        assertEquals("com.a", tasks.get(0).getTargetPackage());
        // 落盘的不是空串，证明写进去了
        assertTrue(prefs.getString(TaskScheduler.KEY_TASKS, "").length() > 0);
    }

    @Test
    public void addTask_nullRejected() {
        assertFalse(scheduler.addTask(null));
        assertTrue(scheduler.getTasks().isEmpty());
    }

    /** 同名任务不能互相覆盖：第二条自动追加后缀。 */
    @Test
    public void addTask_duplicateIdGetsUniqueSuffix() {
        assertTrue(scheduler.addTask(task("task-com.a", 10, "com.a")));
        assertTrue(scheduler.addTask(task("task-com.a", 20, "com.b")));

        List<ScheduledTask> tasks = scheduler.getTasks();
        assertEquals(2, tasks.size());
        assertEquals("task-com.a_2", tasks.get(1).getId());
        assertEquals("com.b", tasks.get(1).getTargetPackage());
    }

    @Test
    public void updateTask_overwritesSameId() {
        assertTrue(scheduler.addTask(task("task-com.a", 10, "com.a")));
        assertTrue(scheduler.updateTask(task("task-com.a", 30, "com.a")));

        List<ScheduledTask> tasks = scheduler.getTasks();
        assertEquals(1, tasks.size());
        assertEquals(30, tasks.get(0).getDelaySeconds());
    }

    @Test
    public void updateTask_unknownIdBehavesLikeAdd() {
        assertTrue(scheduler.updateTask(task("task-com.a", 10, "com.a")));
        assertEquals(1, scheduler.getTasks().size());
    }

    @Test
    public void removeTask_removesAndPersists() {
        scheduler.addTask(task("task-com.a", 10, "com.a"));

        assertTrue(scheduler.removeTask("task-com.a"));
        assertTrue(scheduler.getTasks().isEmpty());
        // 全删光之后落盘的是空串，不是残留的旧内容
        assertEquals("", prefs.getString(TaskScheduler.KEY_TASKS, "leftover"));
    }

    @Test
    public void removeTask_unknownIdReturnsFalse() {
        assertFalse(scheduler.removeTask("task-com.nope"));
        assertFalse(scheduler.removeTask(null));
    }

    /** 熄火断电不丢：另一个实例从同一份闪存把任务读回来。 */
    @Test
    public void reload_readsBackPersistedTasks() {
        scheduler.addTask(task("task-com.a", 10, "com.a"));
        scheduler.addTask(task("task-com.b", 25, "com.b"));

        TaskScheduler restored = new TaskScheduler(storage);
        List<ScheduledTask> tasks = restored.getTasks();
        assertEquals(2, tasks.size());
        assertNotNull(restored.findTask("task-com.a"));
        assertNotNull(restored.findTask("task-com.b"));
    }

    @Test
    public void findTask_returnsNullForMissing() {
        assertNull(scheduler.findTask("task-com.nope"));
        assertNull(scheduler.findTask(null));
    }

    @Test
    public void setTaskEnabled_persistsAcrossReload() {
        scheduler.addTask(task("task-com.a", 10, "com.a"));

        assertTrue(scheduler.setTaskEnabled("task-com.a", false));
        assertFalse(scheduler.findTask("task-com.a").isEnabled());

        // 开关也落盘了，重启后还是禁用态
        TaskScheduler restored = new TaskScheduler(storage);
        assertFalse(restored.findTask("task-com.a").isEnabled());
    }

    @Test
    public void filterReschedulable_skipsDisabledAndIllegal() {
        scheduler.addTask(task("task-com.a", 10, "com.a"));
        scheduler.addTask(task("task-com.b", 20, "com.b"));
        scheduler.setTaskEnabled("task-com.b", false);

        List<ScheduledTask> pending = ScheduledTask.filterReschedulable(scheduler.getTasks());
        assertEquals(1, pending.size());
        assertEquals("task-com.a", pending.get(0).getId());
    }

    /** 返回的是快照，调用方清空它不影响调度器内部列表。 */
    @Test
    public void getTasks_isDefensiveCopy() {
        scheduler.addTask(task("task-com.a", 10, "com.a"));
        scheduler.getTasks().clear();
        assertEquals(1, scheduler.getTasks().size());
    }

    @Test
    public void serialization_roundTripsAllFields() {
        ScheduledTask original = new ScheduledTask("task-x", 42, "com.a", "com.a.Main", false, "音乐");
        ScheduledTask restored = ScheduledTask.deserialize(original.serialize());

        assertNotNull(restored);
        assertEquals(original.getId(), restored.getId());
        assertEquals(original.getDelaySeconds(), restored.getDelaySeconds());
        assertEquals(original.getTargetPackage(), restored.getTargetPackage());
        assertEquals(original.getTargetActivity(), restored.getTargetActivity());
        assertEquals(original.isEnabled(), restored.isEnabled());
        assertEquals(original.getLabel(), restored.getLabel());
    }

    @Test
    public void deserializeList_skipsCorruptLines() {
        String raw = new ScheduledTask("task-ok", 5, "com.a", "com.a.Main", true, "好的").serialize()
                + "\nBROKEN|LINE\n|||\n";
        List<ScheduledTask> tasks = ScheduledTask.deserializeList(raw);

        assertEquals(1, tasks.size());
        assertEquals("task-ok", tasks.get(0).getId());
    }

    @Test
    public void clampDelay_clampsToConfiguredRange() {
        assertEquals(ScheduledTask.MIN_DELAY, ScheduledTask.clampDelay(-5));
        assertEquals(ScheduledTask.MAX_DELAY, ScheduledTask.clampDelay(99));
        assertEquals(30, ScheduledTask.clampDelay(30));
    }

    @Test
    public void serializeList_emptyProducesEmptyString() {
        assertEquals("", ScheduledTask.serializeList(null));
        assertEquals("", ScheduledTask.serializeList(new java.util.ArrayList<ScheduledTask>()));
    }
}
