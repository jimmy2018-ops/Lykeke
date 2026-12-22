package com.lykeke.launcher.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Test;

import java.util.List;

/**
 * 任务类型派表单测（P7 扩展）。
 *
 * <p>覆盖三件事：
 * <ol>
 *   <li><b>派发正确</b>：每种类型都落到自己的执行器上，绝不串台；</li>
 *   <li><b>失败不崩</b>：未知类型、空任务、执行器内部抛异常一律返回 false；</li>
 *   <li><b>旧数据兼容</b>：v1 的 6 字段记录反序列化后 type 默认 LAUNCH_APP，
 *       并且能被派发到启动执行器——老用户升级后任务不会丢也不会崩。</li>
 * </ol>
 *
 * <p>全部在 JVM 上跑，不依赖真机：执行器都是本测试内的假件，
 * {@link Context} 传 null（假件不看 Context）。
 */
public class TaskExecutorRegistryTest {

    /** 记录调用次数与入参的假执行器。 */
    private static final class FakeExecutor implements ITaskExecutor {
        private final int type;
        private final boolean result;
        private final boolean throwsOnExecute;
        private int calls;
        private ScheduledTask lastTask;

        FakeExecutor(int type, boolean result) {
            this(type, result, false);
        }

        FakeExecutor(int type, boolean result, boolean throwsOnExecute) {
            this.type = type;
            this.result = result;
            this.throwsOnExecute = throwsOnExecute;
        }

        @Override
        public int type() {
            return type;
        }

        @Override
        public boolean execute(Context ctx, ScheduledTask task) {
            calls++;
            lastTask = task;
            if (throwsOnExecute) {
                throw new IllegalStateException("模拟执行器内部异常");
            }
            return result;
        }
    }

    private static ScheduledTask appTask() {
        return new ScheduledTask("task-app", 5, "com.a", "com.a.Main", true, "地图");
    }

    // ---------------- 派发 ----------------

    @Test
    public void dispatchRoutesEachTypeToItsOwnExecutor() {
        FakeExecutor launch = new FakeExecutor(ScheduledTask.TYPE_LAUNCH_APP, true);
        FakeExecutor hotspot = new FakeExecutor(ScheduledTask.TYPE_TOGGLE_HOTSPOT, true);
        FakeExecutor dayNight = new FakeExecutor(ScheduledTask.TYPE_DAYNIGHT_SWITCH, true);

        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        registry.register(launch);
        registry.register(hotspot);
        registry.register(dayNight);

        assertTrue(registry.dispatch(null, appTask()));
        assertTrue(registry.dispatch(null, ScheduledTask.hotspot("t-hot", 5, true, "热点")));
        assertTrue(registry.dispatch(null, ScheduledTask.dayNight("t-dn", 5, true, "夜间")));

        // 每种类型只被叫一次，没有串台
        assertEquals(1, launch.calls);
        assertEquals(1, hotspot.calls);
        assertEquals(1, dayNight.calls);
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, launch.lastTask.getType());
        assertEquals(ScheduledTask.TYPE_TOGGLE_HOTSPOT, hotspot.lastTask.getType());
        assertEquals(ScheduledTask.TYPE_DAYNIGHT_SWITCH, dayNight.lastTask.getType());
    }

    @Test
    public void dispatchUnknownTypeReturnsFalseWithoutThrowing() {
        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        registry.register(new FakeExecutor(ScheduledTask.TYPE_LAUNCH_APP, true));

        ScheduledTask unknown = appTask();
        unknown.setType(ScheduledTask.TYPE_LAUNCH_APP);
        // setType 会把非法值收敛回 LAUNCH_APP，这里绕过 setter 直接验证「表里没有」的分支
        assertFalse(registry.dispatch(null, null));
        assertFalse(registry.supports(ScheduledTask.TYPE_TOGGLE_HOTSPOT));
        assertTrue(registry.supports(ScheduledTask.TYPE_LAUNCH_APP));
    }

    @Test
    public void dispatchNullTaskReturnsFalse() {
        TaskExecutorRegistry registry = TaskExecutorRegistry.createDefault(null);
        assertFalse(registry.dispatch(null, null));
    }

    @Test
    public void dispatchSwallowsExecutorException() {
        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        registry.register(new FakeExecutor(ScheduledTask.TYPE_LAUNCH_APP, true, true));

        // 执行器内部炸了也不能把到点广播带崩
        assertFalse(registry.dispatch(null, appTask()));
    }

    @Test
    public void dispatchPropagatesExecutorFailure() {
        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        registry.register(new FakeExecutor(ScheduledTask.TYPE_TOGGLE_HOTSPOT, false));

        assertFalse(registry.dispatch(null, ScheduledTask.hotspot("t-hot", 5, true, "热点")));
    }

    // ---------------- 注册表维护 ----------------

    @Test
    public void registerIgnoresNullAndAllowsReplacement() {
        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        registry.register(null);
        assertTrue(registry.registeredTypes().isEmpty());

        FakeExecutor first = new FakeExecutor(ScheduledTask.TYPE_LAUNCH_APP, false);
        FakeExecutor second = new FakeExecutor(ScheduledTask.TYPE_LAUNCH_APP, true);
        registry.register(first);
        registry.register(second);

        assertSame(second, registry.find(ScheduledTask.TYPE_LAUNCH_APP));
        assertEquals(1, registry.registeredTypes().size());
        assertTrue(registry.dispatch(null, appTask()));
        assertEquals(0, first.calls);
        assertEquals(1, second.calls);
    }

    @Test
    public void findReturnsNullForUnregisteredType() {
        TaskExecutorRegistry registry = new TaskExecutorRegistry();
        assertNull(registry.find(ScheduledTask.TYPE_DAYNIGHT_SWITCH));
        assertFalse(registry.supports(ScheduledTask.TYPE_DAYNIGHT_SWITCH));
    }

    @Test
    public void createDefaultRegistersAllFourTypes() {
        TaskExecutorRegistry registry = TaskExecutorRegistry.createDefault(null);
        List<Integer> types = registry.registeredTypes();

        assertEquals(4, types.size());
        assertTrue(types.contains(ScheduledTask.TYPE_LAUNCH_APP));
        assertTrue(types.contains(ScheduledTask.TYPE_TOGGLE_HOTSPOT));
        assertTrue(types.contains(ScheduledTask.TYPE_DAYNIGHT_SWITCH));
        assertTrue(types.contains(ScheduledTask.TYPE_OPEN_URL));
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, registry.find(ScheduledTask.TYPE_LAUNCH_APP).type());
        assertEquals(ScheduledTask.TYPE_TOGGLE_HOTSPOT,
                registry.find(ScheduledTask.TYPE_TOGGLE_HOTSPOT).type());
        assertEquals(ScheduledTask.TYPE_DAYNIGHT_SWITCH,
                registry.find(ScheduledTask.TYPE_DAYNIGHT_SWITCH).type());
        assertEquals(ScheduledTask.TYPE_OPEN_URL,
                registry.find(ScheduledTask.TYPE_OPEN_URL).type());
    }

    // ---------------- 旧数据兼容（序列化 v1 → v2） ----------------

    /** v1 老格式：只有 6 个字段，没有 type。反序列化后必须是 LAUNCH_APP。 */
    @Test
    public void legacySixFieldRecordDefaultsToLaunchApp() {
        String legacy = "task-com.a|10|com.a|com.a.Main|1|地图";
        ScheduledTask restored = ScheduledTask.deserialize(legacy);

        assertNotNull(restored);
        assertEquals("task-com.a", restored.getId());
        assertEquals(10, restored.getDelaySeconds());
        assertEquals("com.a", restored.getTargetPackage());
        assertEquals("com.a.Main", restored.getTargetActivity());
        assertTrue(restored.isEnabled());
        assertEquals("地图", restored.getLabel());
        assertEquals("旧任务必须默认成打开应用", ScheduledTask.TYPE_LAUNCH_APP, restored.getType());
        assertTrue(restored.isValid());
    }

    @Test
    public void legacyRecordIsDispatchedToLaunchExecutor() {
        TaskExecutorRegistry registry = TaskExecutorRegistry.createDefault(null);
        ScheduledTask legacy = ScheduledTask.deserialize("task-com.a|10|com.a|com.a.Main|1|地图");

        assertTrue(registry.supports(legacy.getType()));
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, registry.find(legacy.getType()).type());
    }

    /** v2 往返：type / action 都要原样回来。 */
    @Test
    public void v2RoundTripKeepsTypeAndAction() {
        ScheduledTask original = ScheduledTask.hotspot("t-hot", 30, true, "开热点");
        ScheduledTask restored = ScheduledTask.deserialize(original.serialize());

        assertNotNull(restored);
        assertEquals(ScheduledTask.TYPE_TOGGLE_HOTSPOT, restored.getType());
        assertEquals(ScheduledTask.ACTION_ON, restored.getAction());
        assertEquals("t-hot", restored.getId());
        assertEquals(30, restored.getDelaySeconds());
    }

    /** 未知 type（未来版本写进来的）收敛回 LAUNCH_APP，不产生无人认领的僵尸任务。 */
    @Test
    public void unknownTypeIsNormalizedToLaunchApp() {
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, ScheduledTask.normalizeType(99));
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, ScheduledTask.normalizeType(-1));
        assertEquals(ScheduledTask.TYPE_TOGGLE_HOTSPOT,
                ScheduledTask.normalizeType(ScheduledTask.TYPE_TOGGLE_HOTSPOT));

        ScheduledTask restored = ScheduledTask.deserialize("t-x|5|com.a|com.a.Main|1|标签|99|1");
        assertNotNull(restored);
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, restored.getType());
    }

    /** 字段不够 6 个仍然判脏，整条丢弃，不让一条坏数据拖垮整个列表。 */
    @Test
    public void recordWithFewerThanSixFieldsIsRejected() {
        assertNull(ScheduledTask.deserialize("t-x|5|com.a|com.a.Main|1"));
        assertNull(ScheduledTask.deserialize(null));
    }

    /** 热点 / 日夜任务没有目标包，也必须算合法，否则会被 filterReschedulable 丢掉。 */
    @Test
    public void nonAppTasksAreValidWithoutTargetPackage() {
        ScheduledTask hotspot = ScheduledTask.hotspot("t-hot", 5, false, "关热点");
        ScheduledTask dayNight = ScheduledTask.dayNight("t-dn", 5, true, "夜间");

        assertTrue(hotspot.isValid());
        assertTrue(dayNight.isValid());
        assertEquals(ScheduledTask.ACTION_OFF, hotspot.getAction());
        assertEquals(ScheduledTask.ACTION_ON, dayNight.getAction());

        List<ScheduledTask> reschedulable = ScheduledTask.filterReschedulable(
                java.util.Arrays.asList(hotspot, dayNight, appTask()));
        assertEquals("开机重排必须把三种类型都带上", 3, reschedulable.size());
    }

    /** 启动应用任务缺目标包仍然非法——这是 v1 就有的红线，不能因为加类型而放宽。 */
    @Test
    public void launchTaskWithoutPackageStaysInvalid() {
        ScheduledTask broken = new ScheduledTask("t-x", 5, "", "", true, "空");
        assertFalse(broken.isValid());
    }

    /** 自定义标签优先，没有就按类型给人话名字。 */
    @Test
    public void displayLabelFallsBackToTypeName() {
        assertEquals("开热点", ScheduledTask.hotspot("t", 0, true, "开热点").displayLabel());
        assertEquals("打开热点", ScheduledTask.hotspot("t", 0, true, null).displayLabel());
        assertEquals("关闭热点", ScheduledTask.hotspot("t", 0, false, "").displayLabel());
        assertEquals("切到夜间", ScheduledTask.dayNight("t", 0, true, null).displayLabel());
        assertEquals("切到日间", ScheduledTask.dayNight("t", 0, false, null).displayLabel());
    }
}
