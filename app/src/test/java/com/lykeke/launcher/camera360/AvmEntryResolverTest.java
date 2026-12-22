package com.lykeke.launcher.camera360;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;

import com.lykeke.launcher.data.KeyActionProbes;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么必须靠单测</b>：模拟器上没有任何环视应用，探测必然失败——
 * 「变绿了」这件事在本轮<b>不可能</b>作为证据。所以判据本身要在这里逐格钉死：
 * <ul>
 *   <li>只有广播接收方（无包名）→ 可用；</li>
 *   <li>只有包名（无广播）→ 可用；</li>
 *   <li>两者都无 → 不可用；</li>
 *   <li>两者都有 → 可用，且<b>走协议那条路</b>（主判据优先）；</li>
 *   <li>接收方只有本包 → <b>不可用</b>（排除本包，不许自问自答）；</li>
 *   <li><b>探测与执行同一个判据</b>：同一份假环境下，探测说能 ⇔ 执行真的动手且返回 true；
 *       探测说不能 ⇔ 执行返回 false 且什么都没发。</li>
 * </ul>
 *
 * <p><b>为什么不用真 {@code PackageManager}</b>：它有 95 个抽象方法，JVM 上造不出替身。
 * 判据因此收在 {@link AvmEntryResolver.AvmEnv} 这个三方法的最小依赖面后面，
 * 单测只换数据来源、不换逻辑——被验的仍然是生产代码里那唯一一份判据。
 */
public class AvmEntryResolverTest {

    /**
     * 记录执行侧到底做了什么：Android 侧的两个出口都只在这里留下痕迹。
     *
     * <p><b>为什么记 Intent 对象而不记 {@code getAction()}</b>：JVM 上的 {@code android.jar}
     * 是桩，{@code Intent.getAction()} 恒返回 null（{@code returnDefaultValues = true} 只保证
     * 不抛，不保证有值）。所以这里只认「发了几个 / 是不是非 null 对象」，
     * action 字面量由 {@link #openProtocolIsTheEcarxAvmAction()} 从常量一侧钉死。
     */
    private static final class RecordingContext extends ContextWrapper {
        final List<Intent> sentBroadcasts = new ArrayList<Intent>();
        final List<Intent> startedActivities = new ArrayList<Intent>();
        boolean rejectStartActivity;

        RecordingContext() {
            super(null);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public String getPackageName() {
            return SELF;
        }

        @Override
        public void sendBroadcast(Intent intent) {
            sentBroadcasts.add(intent);
        }

        @Override
        public void startActivity(Intent intent) {
            if (rejectStartActivity) {
                throw new SecurityException("固件拒绝了这个启动 Intent");
            }
            startedActivities.add(intent);
        }
    }

    /** 可计数的假环境：在共用 {@link FakeAvmEnv} 之外多记两项查询次数。 */
    private static final class CountingEnv extends FakeAvmEnv {
        int launchQueries;
        int receiverQueries;
        String receiverAction;

        @Override
        public Intent launchIntentOf(String packageName) {
            launchQueries++;
            return super.launchIntentOf(packageName);
        }

        @Override
        public List<ResolveInfo> receiversOf(String action) {
            receiverQueries++;
            receiverAction = action;
            return super.receiversOf(action);
        }
    }

    private static final String SELF = "com.lykeke.launcher";
    private static final String AVM_PACKAGE = Camera360Controller.AVM_PACKAGES[0];
    private static final String VENDOR_PACKAGE = "com.somevendor.roundview";

    private CountingEnv env;
    private RecordingContext context;
    private Camera360Controller controller;

    @Before
    public void setUp() {
        env = new CountingEnv();
        context = new RecordingContext();
        controller = new Camera360Controller(context,
                new StorageRepository(new InMemorySharedPreferences()), null);
        controller.setDebounceMs(0L);
        env.install();
    }

    @After
    public void tearDown() {
        AvmEntryResolver.resetForTest();
    }

    // ---------------- 1. 四种组合（本轮核心） ----------------

    @Test
    public void broadcastReceiverAloneMakesItOpenableEvenWithoutAnyKnownPackage() {
        env.withExternalReceiver(VENDOR_PACKAGE);

        AvmEntry entry = AvmEntryResolver.resolveFor(context);

        assertEquals("只有外部接收方（包名一个都不认识）必须判可用——这正是「认协议不认包名」",
                AvmEntry.KIND_BROADCAST, entry.kind());
        assertTrue(entry.isOpenable());
        assertEquals("主判据查的就是这条协议", Camera360Controller.ACTION_OPEN_AVM,
                env.receiverAction);
        assertEquals("协议命中后不该再去翻包名线索", 0, env.launchQueries);
    }

    @Test
    public void launchIntentAloneMakesItOpenableWhenTheFirmwareIgnoresTheProtocol() {
        env.withLaunchableAvm();

        AvmEntry entry = AvmEntryResolver.resolveFor(context);

        assertEquals("固件不发/不接广播、只认启动 Intent 时，线索层就是唯一的路",
                AvmEntry.KIND_LAUNCH, entry.kind());
        assertTrue(entry.isOpenable());
        assertEquals(AVM_PACKAGE, entry.packageName());
    }

    @Test
    public void bothAbsentMeansNotOpenable() {
        AvmEntry entry = AvmEntryResolver.resolveFor(context);

        assertEquals(AvmEntry.KIND_NONE, entry.kind());
        assertFalse("两条路都不通就必须明确判不可用", entry.isOpenable());
        assertNull(entry.launchIntent());
        assertNull(entry.packageName());
    }

    @Test
    public void bothPresentStillMeansOpenableAndTheProtocolWins() {
        env.withExternalReceiver(VENDOR_PACKAGE);
        env.withLaunchableAvm();

        AvmEntry entry = AvmEntryResolver.resolveFor(context);

        assertTrue(entry.isOpenable());
        assertEquals("两边都在时必须走协议那条：协议是厂商自己声明的，包名只是猜",
                AvmEntry.KIND_BROADCAST, entry.kind());
        assertEquals("协议已命中，包名线索一次都不该问", 0, env.launchQueries);
    }

    // ---------------- 2. 排除本包（自问自答） ----------------

    @Test
    public void receiverInsideOurOwnPackageDoesNotCount() {
        env.withExternalReceiver(SELF);

        assertEquals("本包自己接自己的广播不叫探测，是自问自答——必须判不可用",
                AvmEntry.KIND_NONE, AvmEntryResolver.resolveFor(context).kind());
    }

    @Test
    public void selfReceiverDoesNotShadowARealExternalOne() {
        env.withExternalReceiver(SELF);
        env.withExternalReceiver(VENDOR_PACKAGE);

        assertEquals("清单里混着本包与外部包时，外部那条必须还能被认出来",
                AvmEntry.KIND_BROADCAST, AvmEntryResolver.resolveFor(context).kind());
    }

    @Test
    public void nullOrEmptyReceiverListIsNotOpenable() {
        assertFalse("null 清单按查不到处理",
                AvmEntryResolver.hasExternalReceiver(null, SELF));
        assertFalse(AvmEntryResolver.hasExternalReceiver(
                Collections.<ResolveInfo>emptyList(), SELF));
    }

    @Test
    public void entriesWithoutAnyOwnerPackageAreIgnored() {
        List<ResolveInfo> noOwner = new ArrayList<ResolveInfo>();
        noOwner.add(new ResolveInfo());
        assertFalse("说不出是谁的接收方条目不算数",
                AvmEntryResolver.hasExternalReceiver(noOwner, SELF));
    }

    @Test
    public void serviceReceiverIsRecognisedJustLikeAnActivityOne() {
        ResolveInfo viaService = new ResolveInfo();
        viaService.serviceInfo = new android.content.pm.ServiceInfo();
        viaService.serviceInfo.packageName = VENDOR_PACKAGE;
        List<ResolveInfo> list = new ArrayList<ResolveInfo>();
        list.add(viaService);

        assertTrue("有些固件把环视接收方声明成 Service，那条也得分得清是自己的还是别人的",
                AvmEntryResolver.hasExternalReceiver(list, SELF));
    }

    // ---------------- 3. 不靠包名模糊匹配 ----------------

    @Test
    public void aPackageWhoseNameMerelyContainsAvmIsNotAnEntry() {
        // 本机装的唯一「疑似环视」是个名字里带 avm 的陌生包，但它不在候选表里；
        // 协议也没人声明。模糊匹配式的实现（contains("avm")）在这里会误判成可用。
        AvmEntryResolver.resetForTest();
        new FakeAvmEnv() {
            @Override
            public Intent launchIntentOf(String packageName) {
                return "com.foo.roundview".equals(packageName) || "com.vendor.avm.helper"
                        .equals(packageName) ? new Intent() : null;
            }
        }.install();

        assertEquals("候选表里没有的包，哪怕名字里有 avm，也不许被当成环视入口",
                AvmEntry.KIND_NONE, AvmEntryResolver.resolveFor(context).kind());
        assertFalse("结论必须与「本机做不到」一致",
                KeyActionProbes.create(context).canToggle360Camera());
    }

    @Test
    public void aPackageInTheCandidateTableIsStillHonoured() {
        // 反向守：降级成线索不等于线索作废——候选表里能拉起的包仍然算一条路
        env.withLaunchableAvm();
        assertEquals(AvmEntry.KIND_LAUNCH, AvmEntryResolver.resolveFor(context).kind());
    }

    // ---------------- 4. 探测与执行共用同一判据（本轮验收第 4 条） ----------------

    @Test
    public void probeAndExecutionAgreeWhenOnlyTheProtocolWorks() {
        env.withExternalReceiver(VENDOR_PACKAGE);

        boolean probeSaysAvailable = KeyActionProbes.create(context).canToggle360Camera();
        boolean executed = controller.launchAvmCamera(context);

        assertTrue("探测说能用", probeSaysAvailable);
        assertTrue("执行就真的动了手", executed);
        assertEquals("动的手就是协议那一下", 1, context.sentBroadcasts.size());
        assertFalse("发出去的必须是一条真广播对象",
                context.sentBroadcasts.get(0) == null);
        assertTrue(context.startedActivities.isEmpty());
    }

    @Test
    public void probeAndExecutionAgreeWhenOnlyTheLaunchIntentWorks() {
        env.withLaunchableAvm();

        boolean probeSaysAvailable = KeyActionProbes.create(context).canToggle360Camera();
        boolean executed = controller.launchAvmCamera(context);

        assertTrue(probeSaysAvailable);
        assertTrue(executed);
        assertEquals("走线索层就该真的 startActivity 一次", 1,
                context.startedActivities.size());
        assertTrue("既然有启动入口，就不该再发广播", context.sentBroadcasts.isEmpty());
    }

    @Test
    public void probeAndExecutionAgreeWhenNeitherWorks() {
        boolean probeSaysAvailable = KeyActionProbes.create(context).canToggle360Camera();
        boolean executed = controller.launchAvmCamera(context);

        assertFalse("两条路都不通，探测必须说不可用", probeSaysAvailable);
        assertFalse("执行必须返回 false——不许「试过了就算成功」", executed);
        assertTrue("什么都没发出去", context.sentBroadcasts.isEmpty());
        assertTrue(context.startedActivities.isEmpty());
        assertFalse("失败时不许把自己标成「已打开」", controller.isCameraOpen());
    }

    @Test
    public void probeAndExecutionAgreeWhenTheOnlyReceiverIsOurselves() {
        env.withExternalReceiver(SELF);

        assertFalse("排除本包后不可用", KeyActionProbes.create(context).canToggle360Camera());
        assertFalse("执行侧也必须跟着不可用", controller.launchAvmCamera(context));
        assertTrue("更不许朝着自己发广播", context.sentBroadcasts.isEmpty());
    }

    @Test
    public void probeAndExecutionAskTheSameSingleQuestion() {
        env.withExternalReceiver(VENDOR_PACKAGE);

        KeyActionProbes.create(context).canToggle360Camera();
        int afterProbe = env.receiverQueries;
        controller.launchAvmCamera(context);

        assertEquals("探测问了 1 次协议", 1, afterProbe);
        assertEquals("执行再问 1 次协议——两边问的是同一条 action、同一份清单",
                2, env.receiverQueries);
        assertEquals(Camera360Controller.ACTION_OPEN_AVM, env.receiverAction);
    }

    /**
     * 协议字面量从常量一侧钉死：JVM 上读不到 {@code Intent.getAction()}，
     * 但「发的是哪个 action」这件事必须可查——执行侧直接引用
     * {@link Camera360Controller#ACTION_OPEN_AVM}，这里核对那个常量的字面值没被动过。
     */
    @Test
    public void openProtocolIsTheEcarxAvmAction() {
        assertEquals("com.ecarx.action.OPEN_AVM", Camera360Controller.ACTION_OPEN_AVM);
        assertEquals("com.ecarx.action.CLOSE_AVM", Camera360Controller.ACTION_CLOSE_AVM);
    }

    // ---------------- 5. 执行失败必须如实返回 false ----------------

    @Test
    public void startActivityBeingRejectedIsAFailureNotASuccess() {
        env.withLaunchableAvm();
        context.rejectStartActivity = true;

        assertFalse("启动 Intent 被固件拒绝就是失败，老代码在这里会「退回去发广播然后报成功」",
                controller.launchAvmCamera(context));
        assertTrue("失败路径不该偷偷发广播充当成功", context.sentBroadcasts.isEmpty());
        assertFalse(controller.isCameraOpen());
    }

    @Test
    public void aControllerWithNoContextAtAllCannotOpenOrClose() {
        // 真·没有上下文：构造时就给 null，方法里也没有可回落的那个字段。
        // 这条必须单独建一个控制器——给 launchAvmCamera(null) 传 null 只是「回落到构造时那份」，
        // 那种情况下 false 可能来自「没有接收方」而不是「没有上下文」，两者不是一回事。
        Camera360Controller orphan = new Camera360Controller(null,
                new StorageRepository(new InMemorySharedPreferences()), null);

        assertFalse("没有上下文就没有包管理器，只能算失败", orphan.launchAvmCamera(null));
        assertFalse("同一条口径也管关闭：没有上下文起不了桌面", orphan.closeAvmCamera(null));
    }

    @Test
    public void aControllerWithAContextFallsBackToItWhenTheArgumentIsNull() {
        env.withExternalReceiver(VENDOR_PACKAGE);

        // 传 null 不是「没有上下文」，而是「用构造时那份」——这是既有语义，本轮不改
        assertTrue("传 null 时应回落到构造时那个 Context 并真的动手",
                controller.launchAvmCamera(null));
        assertEquals(1, context.sentBroadcasts.size());
    }

    @Test
    public void closingWithAContextReallyBringsTheDesktopUp() {
        assertTrue("有上下文时关闭就是真的把桌面起了起来",
                controller.closeAvmCamera(context));
        assertEquals("起的是桌面（HOME）那一条", 1, context.startedActivities.size());
        assertFalse(controller.isCameraOpen());
    }

    @Test
    public void resolveWithoutAnyInputIsNotOpenable() {
        assertEquals("env 为 null 时不许抛，也不许乐观",
                AvmEntry.KIND_NONE, AvmEntryResolver.resolve(null).kind());
        assertEquals("结论名也只说 none，不带任何猜测",
                "none", AvmEntryResolver.resolve(null).kindName());
        assertEquals("null Context 也走同一条降级路径",
                AvmEntry.KIND_NONE, AvmEntryResolver.resolveFor(null).kind());
    }

    // ---------------- 6. 状态机仍然走通（换了判据，不换管线） ----------------

    @Test
    public void reverseGearOpensWhenTheProtocolIsAvailable() {
        env.withExternalReceiver(VENDOR_PACKAGE);

        controller.onGearChanged(Camera360Controller.GEAR_R);

        assertTrue("判据说能开，R 档管线就该真的把环视开起来", controller.isCameraOpen());
        assertEquals(Camera360Controller.GEAR_R, controller.getCurrentGear());
    }

    @Test
    public void reverseGearDoesNotPretendToOpenWhenNothingIsAvailable() {
        controller.onGearChanged(Camera360Controller.GEAR_R);

        assertEquals("档位状态照常推进", Camera360Controller.GEAR_R,
                controller.getCurrentGear());
        assertFalse("但没有可用的入口，就不许把「已打开」标成 true",
                controller.isCameraOpen());
    }

    /** 顺带核一下 {@link ActivityInfo} 那条分支没被写歪（本类里有两处取 owner 的写法）。 */
    @Test
    public void activityReceiverOwnerIsReadFromActivityInfo() {
        ResolveInfo info = new ResolveInfo();
        info.activityInfo = new ActivityInfo();
        info.activityInfo.packageName = VENDOR_PACKAGE;
        List<ResolveInfo> list = Collections.singletonList(info);

        assertTrue(AvmEntryResolver.hasExternalReceiver(list, SELF));
        assertFalse(AvmEntryResolver.hasExternalReceiver(list, VENDOR_PACKAGE));
    }
}
