package com.lykeke.launcher.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>测的是「开机任务与定时任务不能互相冒充」</b>：两条都挂在同一个
 * {@code AlarmManager} 上，一旦筛错，用户看到的是「每次上电都弹一次打开应用」
 * （开机任务被当成定时任务重排）或「配了开机任务却一次都没执行」。
 * 四条边界（出厂档 / 开机档 / 禁用 / 非法任务）都在这里逐条断言。
 */
public class TaskTriggerTest {

    // ---------------- 1. 时机枚举 ----------------

    /** 两个时机号都合法，越界收敛到出厂档。 */
    @Test
    public void triggerEnumerationIsClosed() {
        assertTrue(TaskTrigger.isValid(TaskTrigger.TRIGGER_TIMER));
        assertTrue(TaskTrigger.isValid(TaskTrigger.TRIGGER_BOOT));
        assertFalse(TaskTrigger.isValid(7));
        assertEquals(TaskTrigger.TRIGGER_TIMER, TaskTrigger.normalize(7));
        assertEquals(TaskTrigger.TRIGGER_BOOT, TaskTrigger.normalize(TaskTrigger.TRIGGER_BOOT));
    }

    /** 开机任务只在「开机 + 启用 + 合法」三条同时成立时执行。 */
    @Test
    public void bootRunsOnlyWhenEnabledAndValid() {
        assertTrue(TaskTrigger.runsOnBoot(TaskTrigger.TRIGGER_BOOT, true, true));
        assertFalse(TaskTrigger.runsOnBoot(TaskTrigger.TRIGGER_BOOT, false, true));
        assertFalse(TaskTrigger.runsOnBoot(TaskTrigger.TRIGGER_BOOT, true, false));
        assertFalse("定时任务不该在开机时直接执行", TaskTrigger.runsOnBoot(
                TaskTrigger.TRIGGER_TIMER, true, true));
    }

    /** 「挂延迟闹钟」只对出厂档成立（两条都挂会让开机任务响两次）。 */
    @Test
    public void timerTriggerOnlyForTimerTasks() {
        assertTrue(TaskTrigger.usesTimer(TaskTrigger.TRIGGER_TIMER));
        assertFalse(TaskTrigger.usesTimer(TaskTrigger.TRIGGER_BOOT));
        assertTrue("脏值按出厂档处理", TaskTrigger.usesTimer(42));
    }

    // ---------------- 2. 筛开机任务 ----------------

    /** 三类任务里只有开机任务被挑出来，顺序保持原样。 */
    @Test
    public void bootTasksPicksOnlyBootOnes() {
        List<ScheduledTask> tasks = Arrays.asList(
                task("a", true), task("b", true), task("c", false), task("d", true));
        int[] triggers = {
                TaskTrigger.TRIGGER_BOOT, TaskTrigger.TRIGGER_TIMER,
                TaskTrigger.TRIGGER_BOOT, TaskTrigger.TRIGGER_BOOT};
        List<ScheduledTask> picked = TaskTrigger.bootTasks(tasks, triggers);
        assertEquals(2, picked.size());
        assertEquals("a", picked.get(0).getId());
        assertEquals("d", picked.get(1).getId());
    }

    /** 时机数组缺失（老存档）时一条开机任务都没有，全部按出厂档。 */
    @Test
    public void missingTriggersYieldNoBootTasks() {
        List<ScheduledTask> tasks = Arrays.asList(task("a", true), task("b", true));
        assertEquals(0, TaskTrigger.bootTasks(tasks, null).size());
        assertEquals(0, TaskTrigger.bootTasks(tasks, new int[0]).size());
    }

    /** 任务清单为空时返回空表，不崩。 */
    @Test
    public void emptyTaskListYieldsEmptyBootList() {
        assertEquals(0, TaskTrigger.bootTasks(null, new int[]{1}).size());
        assertEquals(0, TaskTrigger.bootTasks(new ArrayList<ScheduledTask>(), null).size());
    }

    /** 非法任务（空 id）即使标了开机也不执行。 */
    @Test
    public void invalidTaskIsNeverBooted() {
        ScheduledTask broken = new ScheduledTask("", 5, "com.x", null, true, "");
        List<ScheduledTask> picked = TaskTrigger.bootTasks(
                Arrays.asList(broken), new int[]{TaskTrigger.TRIGGER_BOOT});
        assertEquals(0, picked.size());
    }

    // ---------------- 3. 序列化：只写非出场档 ----------------

    /** 全是出厂档时串为空（闪存里就该没有这个键）。 */
    @Test
    public void allTimerTriggersSerializeToEmpty() {
        String encoded = TaskTrigger.serialize(new String[]{"a", "b"},
                new int[]{TaskTrigger.TRIGGER_TIMER, TaskTrigger.TRIGGER_TIMER});
        assertEquals("", encoded);
    }

    /** 只有开机任务被写进串里。 */
    @Test
    public void onlyBootTriggersAreWritten() {
        String encoded = TaskTrigger.serialize(new String[]{"a", "b"},
                new int[]{TaskTrigger.TRIGGER_TIMER, TaskTrigger.TRIGGER_BOOT});
        assertEquals("b:1", encoded);
    }

    /** 往返：写出去再读回来，时机一致。 */
    @Test
    public void serializeRoundTrips() {
        String encoded = TaskTrigger.serialize(new String[]{"a", "b", "c"},
                new int[]{TaskTrigger.TRIGGER_BOOT, TaskTrigger.TRIGGER_TIMER,
                        TaskTrigger.TRIGGER_BOOT});
        TaskTrigger.Table table = TaskTrigger.parse(encoded);
        assertEquals(2, table.size());
        assertEquals(TaskTrigger.TRIGGER_BOOT, table.triggerOf("a"));
        assertEquals(TaskTrigger.TRIGGER_TIMER, table.triggerOf("b"));
        assertEquals(TaskTrigger.TRIGGER_BOOT, table.triggerOf("c"));
    }

    /** 表里没有的 id 一律按出厂档。 */
    @Test
    public void missingIdIsTimer() {
        TaskTrigger.Table table = TaskTrigger.parse("a:1");
        assertEquals(TaskTrigger.TRIGGER_TIMER, table.triggerOf("zzz"));
        assertEquals(TaskTrigger.TRIGGER_TIMER, table.triggerOf(null));
    }

    /** 空 id / 空时机被跳过，不整串判坏。 */
    @Test
    public void badEntriesAreSkippedNotFatal() {
        TaskTrigger.Table table = TaskTrigger.parse("a:1;:1;b:;c:9;d:0");
        assertEquals(2, table.size());
        assertEquals(TaskTrigger.TRIGGER_BOOT, table.triggerOf("a"));
        assertEquals("时机 0 = 出厂档，按合法值收下", TaskTrigger.TRIGGER_TIMER, table.triggerOf("d"));
    }

    /** 串为 null / 空时返回空表。 */
    @Test
    public void nullSerializedTextYieldsEmptyTable() {
        assertNotNull(TaskTrigger.parse(null));
        assertEquals(0, TaskTrigger.parse(null).size());
        assertEquals(0, TaskTrigger.parse("").size());
    }

    /** 全角 / 空白项不被误读成 id。 */
    @Test
    public void whitespaceEntryIsIgnored() {
        assertEquals(0, TaskTrigger.parse("  :1").size());
        assertEquals(0, TaskTrigger.parse(":").size());
    }

    /** 按任务清单顺序取时机数组，缺项补出厂档。 */
    @Test
    public void triggersOfFollowsTaskOrder() {
        TaskTrigger.Table table = TaskTrigger.parse("b:1");
        int[] out = table.triggersOf(Arrays.asList(task("a", true), task("b", true),
                task("c", true)));
        assertEquals(3, out.length);
        assertEquals(TaskTrigger.TRIGGER_TIMER, out[0]);
        assertEquals(TaskTrigger.TRIGGER_BOOT, out[1]);
        assertEquals(TaskTrigger.TRIGGER_TIMER, out[2]);
    }

    /** 空清单返回空数组。 */
    @Test
    public void triggersOfNullListIsEmpty() {
        assertEquals(0, TaskTrigger.parse("a:1").triggersOf(null).length);
    }

    /** 逐条按序读出来（写出去的非出厂项原样读回）。 */
    @Test
    public void tableIndexAccess() {
        TaskTrigger.Table table = TaskTrigger.parse("a:1;c:1");
        assertEquals(2, table.size());
        assertEquals("a", table.idAt(0));
        assertEquals("c", table.idAt(1));
        assertEquals(TaskTrigger.TRIGGER_BOOT, table.triggerAt(0));
        assertNull(table.idAt(5));
        assertEquals(TaskTrigger.TRIGGER_TIMER, table.triggerAt(5));
    }

    // ---------------- 4. 文案 ----------------

    /** 两句时机文案各自不同，且都说得清。 */
    @Test
    public void describeIsHuman() {
        assertEquals("延迟到点", TaskTrigger.describe(TaskTrigger.TRIGGER_TIMER));
        assertEquals("每次开机", TaskTrigger.describe(TaskTrigger.TRIGGER_BOOT));
        assertEquals("延迟到点", TaskTrigger.describe(42));
    }

    private static ScheduledTask task(String id, boolean enabled) {
        ScheduledTask task = new ScheduledTask(id, 10, "com.x", null, enabled, id);
        task.setType(ScheduledTask.TYPE_LAUNCH_APP);
        return task;
    }
}
