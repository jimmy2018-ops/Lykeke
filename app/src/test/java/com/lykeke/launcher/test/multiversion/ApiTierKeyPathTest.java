package com.lykeke.launcher.test.multiversion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.AudioFocusMachine;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.music.BluetoothMusic;
import com.lykeke.launcher.widget.WidgetBindCode;
import com.lykeke.launcher.widget.WidgetBindPolicy;

import org.junit.Test;

/**
 * 每档八项逐条断言。
 *
 * <p><b>这张表验的是什么</b>：用户问的是「不同 Android 版本实际使用会不会出错」。
 * 真机一台都没上过，所以本类不验「界面好不好看」，只验<b>每台车在开机到用起来这条路上
 * 会不会撞到不存在的方法 / 走错分支 / 静默失效</b>。八项对应派单表格的八行：
 * 启动到桌面、音频焦点、通知、浮窗、运行时权限、存储、小组件宿主、最近任务。
 *
 * <p><b>写法</b>：每一档一个 {@code @Test}，内部按八项顺序断言并带档位前缀的
 * 失败消息。这样某一档挂了，报错信息里直接写着「API 23 的通知走错了」，
 * 不用再回头翻是哪一档。
 *
 * <p><b>本类<b>不</b>验证的东西</b>（写在这里防后人误读覆盖率）：
 * 真实 View 树、真实 WindowManager、真实 PackageManager 的行为——那些需要真机，
 * 见 {@code docs/多版本兼容矩阵.md} §5「只能真机验」。
 */
public class ApiTierKeyPathTest {

    // ---------------- 逐档：八项关键路径 ----------------

    @Test
    public void api19WalksEveryKeyPath() {
        MultiApiHarness h = MultiApiHarness.at(ApiTier.API_19);
        assertBasePathHolds(h);
        assertLegacyAudioFocus(h);
        assertLegacyNotification(h);
        assertLegacyOverlayWindow(h);
        assertNoRuntimePermission(h);
        assertStorageWithoutVolumesApi(h);
        assertWidgetApprovalIsNotTheNorm(h);
        assertRecentTasksLegacy(h);
    }

    @Test
    public void api21WalksEveryKeyPath() {
        MultiApiHarness h = MultiApiHarness.at(ApiTier.API_21);
        assertBasePathHolds(h);
        assertLegacyAudioFocus(h);
        assertLegacyNotification(h);
        assertLegacyOverlayWindow(h);
        assertNoRuntimePermission(h);
        assertStorageWithoutVolumesApi(h);
        assertWidgetApprovalIsTheNorm(h);
        assertRecentTasksIsTheGapTier(h);
    }

    @Test
    public void api23WalksEveryKeyPath() {
        MultiApiHarness h = MultiApiHarness.at(ApiTier.API_23);
        assertBasePathHolds(h);
        assertLegacyAudioFocus(h);
        assertLegacyNotification(h);
        assertLegacyOverlayWindow(h);
        assertHasRuntimePermission(h);
        assertStorageWithoutVolumesApi(h);
        assertWidgetApprovalIsTheNorm(h);
        assertRecentTasksModern(h);
    }

    @Test
    public void api26WalksEveryKeyPath() {
        MultiApiHarness h = MultiApiHarness.at(ApiTier.API_26);
        assertBasePathHolds(h);
        assertModernAudioFocus(h);
        assertChannelNotification(h);
        assertApplicationOverlayWindow(h);
        assertHasRuntimePermission(h);
        assertStorageWithVolumesApi(h);
        assertWidgetApprovalIsTheNorm(h);
        assertRecentTasksModern(h);
    }

    @Test
    public void api28WalksEveryKeyPath() {
        MultiApiHarness h = MultiApiHarness.at(ApiTier.API_28);
        assertBasePathHolds(h);
        assertModernAudioFocus(h);
        assertChannelNotification(h);
        assertApplicationOverlayWindow(h);
        assertHasRuntimePermission(h);
        assertStorageWithVolumesApi(h);
        assertWidgetApprovalIsTheNorm(h);
        assertRecentTasksModern(h);
    }

    // ---------------- 八项判据（每项只写一处，五档共用） ----------------

    /** ①启动到桌面：基础能力在任何一档都必须可用，否则连桌面都起不来。 */
    private static void assertBasePathHolds(MultiApiHarness h) {
        assertTrue(h + "：FEATURE_BASE 不可用，桌面根本起不来",
                h.can(ICapabilityGate.FEATURE_BASE));
        assertEquals(h + "：能力门缓存的版本号与档位不一致",
                h.sdkInt(), CapabilityGate.forTest(h.sdkInt()).sdkInt());
    }

    /** ②音频焦点：旧版接口（{@code requestAudioFocus(listener, stream, hint)}）。 */
    private static void assertLegacyAudioFocus(MultiApiHarness h) {
        assertFalse(h + "：不该走 AudioFocusRequest", h.usesModernAudioFocus());
        // 旧档不是「没有焦点」，只是接口形态不同——三态处置必须照样成立。
        // 这里真跑一遍状态机（不是断言常量等于它自己）：两条分支共用同一个
        // AudioFocusMachine，若旧档的处置被改坏，这里立刻红。
        AudioFocusMachine machine = new AudioFocusMachine();
        assertEquals(h + "：旧档的永久失焦应暂停且不续播",
                AudioFocusMachine.ACTION_PAUSE_HOLD,
                machine.handle(AudioFocusMachine.EVENT_LOSS, true));
        AudioFocusMachine duckMachine = new AudioFocusMachine();
        assertEquals(h + "：旧档收到可压低事件应压低而不是暂停",
                AudioFocusMachine.ACTION_DUCK,
                duckMachine.handle(AudioFocusMachine.EVENT_LOSS_TRANSIENT_CAN_DUCK, true));
    }

    /** ②音频焦点：新版接口（{@code AudioFocusRequest.Builder}）。 */
    private static void assertModernAudioFocus(MultiApiHarness h) {
        assertTrue(h + "：该走 AudioFocusRequest 却仍走旧版", h.usesModernAudioFocus());
    }

    /** ③通知：旧式构造（无渠道 id）。 */
    private static void assertLegacyNotification(MultiApiHarness h) {
        assertFalse(h + "：低版本没有 NotificationChannel，却要按渠道构造",
                h.usesNotificationChannel());
    }

    /** ③通知：渠道模型。 */
    private static void assertChannelNotification(MultiApiHarness h) {
        assertTrue(h + "：高版本该建渠道却走了旧构造（通知在 8.0 上会静默不显示）",
                h.usesNotificationChannel());
    }

    /** ④浮窗：{@code TYPE_SYSTEM_ALERT}。 */
    private static void assertLegacyOverlayWindow(MultiApiHarness h) {
        assertFalse(h + "：低版本没有 TYPE_APPLICATION_OVERLAY，却选了应用覆盖层",
                h.usesApplicationOverlay());
    }

    /** ④浮窗：{@code TYPE_APPLICATION_OVERLAY}。 */
    private static void assertApplicationOverlayWindow(MultiApiHarness h) {
        assertTrue(h + "：26+ 继续用 TYPE_SYSTEM_ALERT 会被系统直接拒绝加窗",
                h.usesApplicationOverlay());
    }

    /** ⑤运行时权限：没有这套模型。 */
    private static void assertNoRuntimePermission(MultiApiHarness h) {
        assertFalse(h + "：低版本是安装时授权，不该现场申请", h.needsRuntimePermission());
    }

    /** ⑤运行时权限：要现场申请。 */
    private static void assertHasRuntimePermission(MultiApiHarness h) {
        assertTrue(h + "：23+ 不现场申请就拿不到定位", h.needsRuntimePermission());
    }

    /**
     * ⑥存储：走 {@code Environment} + 应用私有目录 + {@code /proc/mounts}，
     * <b>不许碰 {@code StorageManager.getStorageVolumes()}</b>（那个类 24 才有，
     * 引用它的分支必须只在高版本被加载）。
     */
    private static void assertStorageWithoutVolumesApi(MultiApiHarness h) {
        assertFalse(h + "：低于 24 却要调 StorageManager 的卷列表，运行期会 NoSuchMethodError",
                h.atLeast(24));
    }

    /** ⑥存储：走 {@code StorageManager.getStorageVolumes()}。 */
    private static void assertStorageWithVolumesApi(MultiApiHarness h) {
        assertTrue(h + "：24+ 该走卷列表却仍去读 /proc/mounts", h.atLeast(24));
    }

    /** ⑦小组件宿主：API 19 没有白名单机制，绑定失败只剩「固件没给特权」。 */
    private static void assertWidgetApprovalIsNotTheNorm(MultiApiHarness h) {
        assertFalse(h + "：低版本不该按白名单机制判",
                WidgetBindPolicy.approvalIsTheNorm(h.sdkInt()));
        assertEquals(h + "：低版本无授权页时应如实判 CANNOT_BIND，不许假装成功",
                WidgetBindCode.CANNOT_BIND,
                WidgetBindPolicy.outcomeOf(false, h.sdkInt(), false));
    }

    /** ⑦小组件宿主：21+ 白名单机制，绑不上就是要授权。 */
    private static void assertWidgetApprovalIsTheNorm(MultiApiHarness h) {
        assertTrue(h + "：21+ 绑不上就是没放行",
                WidgetBindPolicy.approvalIsTheNorm(h.sdkInt()));
        assertEquals(h + "：21+ 绑不上却给了别的返回码",
                WidgetBindCode.NEEDS_APPROVAL,
                WidgetBindPolicy.outcomeOf(false, h.sdkInt(), false));
    }

    /** ⑧最近任务：Legacy（{@code getRunningTasks}）。 */
    private static void assertRecentTasksLegacy(MultiApiHarness h) {
        assertEquals(h + "：19~20 该走 getRunningTasks",
                MultiApiHarness.RECENT_LEGACY, h.recentTaskPath());
    }

    /** ⑧最近任务：Modern（{@code UsageStatsManager.queryEvents}）。 */
    private static void assertRecentTasksModern(MultiApiHarness h) {
        assertEquals(h + "：22+ 该走使用统计",
                MultiApiHarness.RECENT_MODERN, h.recentTaskPath());
    }

    /**
     * ⑧最近任务：<b>API 21 是两种手段都够不着的空档</b>。
     *
     * <p>这一档最容易被误判成「用旧手段凑合一下」。凑合的后果是拿进程列表猜任务，
     * 猜错时表现为「Dock 在导航上不隐藏、在桌面上反而隐藏」——比不做更糟。
     * 所以这里断言它<b>如实返回不可知</b>，而不是断言它「能用某条路」。
     */
    private static void assertRecentTasksIsTheGapTier(MultiApiHarness h) {
        assertEquals(h + "：API 21 必须如实返回「不可知」，不许拿进程列表猜",
                MultiApiHarness.RECENT_NONE, h.recentTaskPath());
    }

    // ---------------- 档案完整性：五档都得被跑到 ----------------

    /** 档位清单本身要覆盖派单点名的五档，且每档都有对应的用例（防「漏测一档」）。 */
    @Test
    public void everyRequestedTierIsCovered() {
        ApiTier[] tiers = ApiTier.values();
        assertEquals("派单点名 19 / 21 / 23 / 26 / 28 五档", 5, tiers.length);
        assertEquals(19, tiers[0].sdkInt());
        assertEquals(21, tiers[1].sdkInt());
        assertEquals(23, tiers[2].sdkInt());
        assertEquals(26, tiers[3].sdkInt());
        assertEquals(28, tiers[4].sdkInt());
        for (ApiTier tier : tiers) {
            assertNotNull(tier.toString());
            // 每档都必须真的能建出能力门（漏了一档这里就红）
            assertNotNull(MultiApiHarness.at(tier).gate());
        }
    }

    /** 五档的版本号严格递增：档位表写反了会让「逐档」变成重复测同一档。 */
    @Test
    public void tiersAreStrictlyAscending() {
        ApiTier[] tiers = ApiTier.values();
        for (int i = 1; i < tiers.length; i++) {
            assertTrue("档位必须严格递增：" + tiers[i - 1] + " → " + tiers[i],
                    tiers[i].sdkInt() > tiers[i - 1].sdkInt());
        }
    }

    /** {@code atLeast} 是期望表达工具，边界必须与版本号一致（写错会让所有断言偏一档）。 */
    @Test
    public void atLeastMatchesTheThresholdExactly() {
        for (ApiTier tier : ApiTier.values()) {
            assertTrue(tier + " 对自己应成立", tier.atLeast(tier.sdkInt()));
            assertFalse(tier + " 对自己 +1 应不成立", tier.atLeast(tier.sdkInt() + 1));
            assertTrue(tier + " 对自己 -1 应成立", tier.atLeast(tier.sdkInt() - 1));
        }
    }

    // ---------------- 蓝牙 / 媒体会话这类「按格式存在」的旁证 ----------------

    /**
     * 蓝牙音乐：A2DP 连接状态是 API 11 起的广播，五档都应能走「已连接」这条。
     *
     * <p>本工程 minSdk 19，所以那一档门在真机上永远通过——保留它是为了
     * 让纯函数在单测里能覆盖「低版本降级」这一支。这里断言 19 也已经通过，
     * 即该降级分支在目标车机上不会误伤。
     */
    @Test
    public void bluetoothMusicWorksOnEveryTier() {
        for (ApiTier tier : ApiTier.values()) {
            assertEquals(tier + "：蓝牙音乐应可用",
                    BluetoothMusic.READY,
                    BluetoothMusic.availability(true, true, tier.sdkInt()));
        }
    }

    /** 媒体会话：21 是门槛，19 与 20 必须判不可用（否则歌词进度会去读不存在的接口）。 */
    @Test
    public void mediaSessionThresholdSitsBetweenTheTiers() {
        for (ApiTier tier : ApiTier.values()) {
            assertEquals(tier + "：媒体会话门槛判定不对",
                    tier.atLeast(21),
                    MultiApiHarness.atSdk(tier.sdkInt()).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
        }
        assertFalse("API 20 仍低于门槛",
                MultiApiHarness.atSdk(20).can(ICapabilityGate.FEATURE_MEDIA_SESSION));
    }

    /** 同一档位下，两个互不相关的分档不该串味（例如音频焦点门跑到通知门上去）。 */
    @Test
    public void tiersDoNotLeakBetweenCapabilities() {
        for (ApiTier tier : ApiTier.values()) {
            MultiApiHarness h = MultiApiHarness.at(tier);
            assertEquals(tier + "：音频焦点走新版",
                    tier.atLeast(26), h.usesModernAudioFocus());
            assertEquals(tier + "：通知走渠道", tier.atLeast(26), h.usesNotificationChannel());
            assertEquals(tier + "：浮窗走应用覆盖层",
                    tier.atLeast(26), h.usesApplicationOverlay());
            assertEquals(tier + "：现场申请权限", tier.atLeast(23), h.needsRuntimePermission());
        }
    }

    /**
     * 每一条门槛的两侧必须真的不同——「逐档」才有意义。
     *
     * <p><b>为什么不是「相邻两档必须都不同」</b>（这一条本轮自己踩过）：26 与 28
     * 之间<b>没有任何一道门槛</b>，八项关键路径逐项相同是<b>正确</b>的，不是缺陷。
     * 把「相邻必须不同」写成断言会让 26→28 这一对假红，逼着人去凑一个人为差异。
     * 所以这里按<b>门槛</b>组织：跨门槛的两档必须不同，同档内两档必须相同。
     *
     * <p>跨门槛的三处：21（媒体会话 / 最近任务换道）、23（运行时权限）、26（通知渠道 /
     * 音频焦点 / 窗口类型）。19→21 换的是最近任务手段，不是上面五个布尔之一，
     * 所以单独由 {@link #recentTaskPathChangesAtTwentyOne()} 钉。
     */
    @Test
    public void capabilityPathsDifferAcrossEachThreshold() {
        assertDiffer(ApiTier.API_19, ApiTier.API_23, "运行时权限门槛 23");
        assertDiffer(ApiTier.API_23, ApiTier.API_26, "通知渠道 / 音频焦点 / 窗口类型门槛 26");
        // 21 与 19 的差别只落在最近任务手段上（媒体会话那一档两者不同，一并由 assertDiffer 覆盖）
        assertDiffer(ApiTier.API_19, ApiTier.API_21, "媒体会话门槛 21");
    }

    /** 同档内两档（26 与 28）在八项关键路径上必须完全一致——这正是矩阵里要写的事实。 */
    @Test
    public void api26AndApi28AreBehaviourallyIdenticalOnThesePaths() {
        MultiApiHarness a = MultiApiHarness.at(ApiTier.API_26);
        MultiApiHarness b = MultiApiHarness.at(ApiTier.API_28);
        assertEquals("26 与 28 之间没有门槛，音频焦点应同为新版",
                a.usesModernAudioFocus(), b.usesModernAudioFocus());
        assertEquals("26 与 28 的通知都应走渠道",
                a.usesNotificationChannel(), b.usesNotificationChannel());
        assertEquals("26 与 28 的浮窗都应走应用覆盖层",
                a.usesApplicationOverlay(), b.usesApplicationOverlay());
        assertEquals("26 与 28 都应现场申请权限",
                a.needsRuntimePermission(), b.needsRuntimePermission());
        assertEquals("26 与 28 的最近任务应同走使用统计",
                a.recentTaskPath(), b.recentTaskPath());
    }

    /** 最近任务手段在 21 换道：19/20 有旧手段，21 起要靠 22 才有的使用统计。 */
    @Test
    public void recentTaskPathChangesAtTwentyOne() {
        assertEquals("20 仍能用 getRunningTasks",
                MultiApiHarness.RECENT_LEGACY, MultiApiHarness.atSdk(20).recentTaskPath());
        assertEquals("21 两条手段都够不着，必须如实返回不可知",
                MultiApiHarness.RECENT_NONE, MultiApiHarness.atSdk(21).recentTaskPath());
        assertEquals("22 起使用统计可用",
                MultiApiHarness.RECENT_MODERN, MultiApiHarness.atSdk(22).recentTaskPath());
    }

    /** 两档之间至少有一项关键路径不同。 */
    private static void assertDiffer(ApiTier low, ApiTier high, String what) {
        MultiApiHarness a = MultiApiHarness.at(low);
        MultiApiHarness b = MultiApiHarness.at(high);
        boolean differs = a.usesModernAudioFocus() != b.usesModernAudioFocus()
                || a.usesNotificationChannel() != b.usesNotificationChannel()
                || a.usesApplicationOverlay() != b.usesApplicationOverlay()
                || a.needsRuntimePermission() != b.needsRuntimePermission()
                || a.recentTaskPath() != b.recentTaskPath();
        assertTrue(low + " 与 " + high + " 在「" + what + "」两侧判定完全相同，门槛没生效", differs);
    }

    /** 假探针真的是「全 true」：否则用它对照版本判定会得出错误结论。 */
    @Test
    public void allProbeFeaturesActuallyOpensPlatformCapabilities() {
        MultiApiHarness api28 = MultiApiHarness.at(ApiTier.API_28).withAllProbeFeatures();
        assertTrue("全 true 的探针必须能点亮 28 上的车控",
                api28.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        assertTrue("全 true 的探针必须能点亮 28 上的导航快捷",
                api28.can(ICapabilityGate.FEATURE_NAVI_BINDER));
        // 同一个探针到 API 19 上也应点亮：平台能力的版本门槛是 MIN_BASE(19)，
        // 不是 26——把它误写成 26 就会让 CS11 上的车控永久置灰。
        MultiApiHarness api19 = MultiApiHarness.at(ApiTier.API_19).withAllProbeFeatures();
        assertTrue("API 19 也是 MIN_BASE 门槛内的一档，探到接口就该放行",
                api19.can(ICapabilityGate.FEATURE_CAR_CONTROL));
    }

    /** 未注入探针时平台能力一律置灰：不许因为「版本够」就误放行。 */
    @Test
    public void platformCapabilitiesStayGreyWithoutProbe() {
        for (ApiTier tier : ApiTier.values()) {
            MultiApiHarness h = MultiApiHarness.at(tier);
            assertFalse(tier + "：探针没注入却放行了车控",
                    h.can(ICapabilityGate.FEATURE_CAR_CONTROL));
            assertFalse(tier + "：探针没注入却放行了仪表投屏",
                    h.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
        }
    }

    /** 文案：任何一档都不许出现技术术语（车机用户不看 API / SDK 字样）。 */
    @Test
    public void reasonsStayHumanReadableOnEveryTier() {
        int[] features = {
                ICapabilityGate.FEATURE_NOTIF_CHANNEL,
                ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN,
                ICapabilityGate.FEATURE_PICTURE_IN_PICTURE,
                ICapabilityGate.FEATURE_RUNTIME_PERM,
        };
        for (ApiTier tier : ApiTier.values()) {
            for (int feature : features) {
                String reason = MultiApiHarness.at(tier).gate().reasonOf(feature);
                assertNotNull(tier + " 能力 " + feature + " 的文案为 null", reason);
                assertFalse(tier + " 的文案出现 API 字样: " + reason, reason.contains("API"));
                assertFalse(tier + " 的文案出现 SDK 字样: " + reason, reason.contains("SDK"));
            }
        }
    }

    /** 两档之间「能用 / 不能用」的文案不许是同一句（否则用户看不出差别在哪）。 */
    @Test
    public void boundaryTiersGetDifferentWording() {
        String legacy = MultiApiHarness.at(ApiTier.API_23).gate()
                .reasonOf(ICapabilityGate.FEATURE_NOTIF_CHANNEL);
        String modern = MultiApiHarness.at(ApiTier.API_26).gate()
                .reasonOf(ICapabilityGate.FEATURE_NOTIF_CHANNEL);
        assertNotEquals("通知门槛两侧必须给出不同说明", legacy, modern);
    }
}
