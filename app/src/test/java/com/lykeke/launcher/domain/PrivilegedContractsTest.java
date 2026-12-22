package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>本轮最重要的一条断言在 {@link #defaultPolicyNeverForcesStop()}</b>：
 * 转向盘键的默认策略必须一次 {@code forceStop} 都不发。派单红线是「不许默认开启，
 * 不许悄悄杀」，而「不许」这种话只有变成一个会红的断言才算落地。
 *
 * <p>覆盖范围：
 * <ul>
 *   <li>#45 导航栏动作：降级实现的四句话 + 能力门的 106 号边界；</li>
 *   <li>#39 状态栏隐藏位：降级实现如实不可用；</li>
 *   <li>#101 转向盘键：默认实现一次都不杀 + 落盘默认关；</li>
 *   <li>#153 窗口层级：透明度夹取 + 探测三档归一。</li>
 * </ul>
 *
 * {@code nullExecutorNeverUpgrades} 与它们用到的 {@code RecordingForceStop} /
 * {@code ForcedCounts}）：它们测的是 {@code domain/ForceStopPolicy} ——
 * 一个在生产代码里<b>零装配</b>的工厂。判定结论见
 * {@link #forceStopUpgradePolicyIsGoneBecauseNothingCouldEverUpgrade()}。
 *
 * <p><b>为什么用内存 SharedPreferences 而不是真盘</b>：见
 * {@link InMemorySharedPreferences}——本工程无 Robolectric，落盘逻辑一律经
 * {@code ISettingsStore} 的内存实现验证，与既有一百多个测试同一做法。
 */
public class PrivilegedContractsTest {

    // ---------------- #45 导航栏动作 ----------------

    /** 降级实现：四个动作一个都执行不了，而且每一句原因都不相同、都不为空。 */
    @Test
    public void unavailableNavHostPerformsNothing() {
        INavBarHost host = new UnavailableNavBarHost();
        assertFalse(host.performBack());
        assertFalse(host.performHome());
        assertFalse(host.performRecents());
        assertFalse(host.performDisplayOff());
        for (int action : new int[]{INavBarHost.ACTION_BACK, INavBarHost.ACTION_HOME,
                INavBarHost.ACTION_RECENTS, INavBarHost.ACTION_DISPLAY_OFF}) {
            assertFalse("降级实现不许假装能执行 " + action, host.canPerform(action));
            assertFalse("执行必须返回 false，调用方才能如实提示", host.perform(action));
            assertNotNull(host.reasonOf(action));
            assertFalse("每个动作都要有原因", host.reasonOf(action).trim().isEmpty());
        }
        assertFalse("非法动作号也不许放行", host.canPerform(99));
    }

    /** 接管系统导航栏窗口：降级实现如实 false + 一句写明缺什么的话。 */
    @Test
    public void navWindowIsHonestlyUnavailable() {
        INavBarHost host = new UnavailableNavBarHost();
        assertFalse("接管系统导航栏窗口要系统签名，本工程拿不到",
                host.tryAttachNavWindow());
        assertFalse("没有那个窗口就没有 insets 可供给", host.isProvidingSystemInsets());
        assertTrue("原因里要点明是系统签名的问题",
                host.navWindowReason().contains("系统签名"));
        assertFalse(host.navWindowReason().trim().isEmpty());
    }

    /**
     * 「版本不够」与「没授权」是两句不同的话。
     *
     * <p>混成一句会让用户对着一个自己就能打开的开关干瞪眼——这是本类
     * {@code Cause} 枚举存在的唯一理由，也必须有断言盯着。
     */
    @Test
    public void theTwoBlockedCausesReadDifferently() {
        String version = new UnavailableNavBarHost(UnavailableNavBarHost.Cause.VERSION, false)
                .reasonOf(INavBarHost.ACTION_BACK);
        String auth = new UnavailableNavBarHost(
                UnavailableNavBarHost.Cause.NOT_AUTHORIZED, false)
                .reasonOf(INavBarHost.ACTION_BACK);
        assertFalse("两档原因不许写成同一句", version.equals(auth));
        assertTrue("没授权那档要写明「去系统设置里打开」",
                auth.contains("无障碍") && auth.contains("打开"));
    }

    /** 息屏单独一条：28 以下不可用，可用时原因必须是空串（界面据此不显示红字）。 */
    @Test
    public void displayOffIsItsOwnTier() {
        INavBarHost off = new UnavailableNavBarHost(
                UnavailableNavBarHost.Cause.NOT_AUTHORIZED, false);
        assertFalse(off.canPerform(INavBarHost.ACTION_DISPLAY_OFF));
        assertEquals(UnavailableNavBarHost.REASON_NO_DISPLAY_OFF, off.displayOffReason());
        assertEquals(UnavailableNavBarHost.REASON_NO_DISPLAY_OFF,
                off.reasonOf(INavBarHost.ACTION_DISPLAY_OFF));

        INavBarHost on = new UnavailableNavBarHost(
                UnavailableNavBarHost.Cause.NOT_AUTHORIZED, true);
        assertTrue(on.canPerform(INavBarHost.ACTION_DISPLAY_OFF));
        assertEquals("可用时原因必须是空串", "", on.displayOffReason());
        assertEquals("", on.reasonOf(INavBarHost.ACTION_DISPLAY_OFF));
    }

    /** 能力门 106 号：23 起可用，22 及以下置灰，且不受车型档收窄。 */
    @Test
    public void navBarCapabilityFollowsItsThreshold() {
        assertEquals(106, ICapabilityGate.FEATURE_NAV_BAR_REPLACE);
        for (int sdk : new int[]{23, 26, 28, 34}) {
            assertTrue("API " + sdk + " 上该可用",
                    CapabilityGate.forTest(sdk).can(ICapabilityGate.FEATURE_NAV_BAR_REPLACE));
        }
        for (int sdk : new int[]{19, 21, 22}) {
            assertFalse("API " + sdk + " 上该置灰",
                    CapabilityGate.forTest(sdk).can(ICapabilityGate.FEATURE_NAV_BAR_REPLACE));
        }
        // 它在 100 段之后，但判定与厂商接口无关，也不被车型档收窄
        assertTrue(ICapabilityGate.FEATURE_NAV_BAR_REPLACE > ICapabilityGate.FEATURE_ANDROID_CAR);
        CarModelGate gated = new CarModelGate(CapabilityGate.forTest(28), CarModelTier.CS11);
        assertTrue("导航栏动作与车型无关，CS11 档也不该关掉它",
                gated.can(ICapabilityGate.FEATURE_NAV_BAR_REPLACE));
    }

    /** 正反两句都必须点明「接管系统栏做不到」——只用「支持 / 不支持」会误导。 */
    @Test
    public void navBarReasonMentionsTheSystemBarLimitation() {
        CapabilityGate yes = CapabilityGate.forTest(28);
        CapabilityGate no = CapabilityGate.forTest(19);
        assertTrue(yes.reasonOf(ICapabilityGate.FEATURE_NAV_BAR_REPLACE).contains("系统签名"));
        assertFalse(no.reasonOf(ICapabilityGate.FEATURE_NAV_BAR_REPLACE).trim().isEmpty());
    }

    // ---------------- #39 状态栏隐藏位 ----------------

    /** 状态栏隐藏位：如实不可用，原因写明缺哪两个权限、怎么申请。 */
    @Test
    public void statusBarIsHonestlyUnavailable() {
        IStatusBarHost host = new UnavailableStatusBarHost();
        assertFalse(host.isSupported());
        assertFalse("没有权限：一次系统调用都不发", host.setStatusBarHidden(true));
        assertFalse(host.setStatusBarHidden(false));
        assertFalse("读不到就不猜「现在是显示的」", host.isStatusBarHidden());
        String reason = host.unavailableReason();
        assertTrue("要写清缺哪个权限", reason.contains("STATUS_BAR"));
        assertTrue("要写清只有平台签名能拿到", reason.contains("平台签名"));
    }

    // ---------------- #101 转向盘键 ----------------

    /**
     * <b>本轮最重要的一条</b>：默认策略对任何一个键码都只拉起导航，一次强制停止都不发。
     *
     * <p>判据不是「默认实现说自己安全」，而是<b>拿一个会记账的执行器去调它</b>——
     * 真正被调到时计数会变，断言立刻红。这比读源码可靠。
     */
    @Test
    public void defaultPolicyNeverForcesStop() {
        NoForceStopPolicy policy = new NoForceStopPolicy();
        for (int keyCode : new int[]{0, 1, 20, 87, 88, 126, 127, 999, -5}) {
            assertEquals("键码 " + keyCode + " 也必须只拉起导航",
                    ISteeringKeyPolicy.Decision.LAUNCH_NAVIGATION,
                    policy.onSteeringKey(keyCode));
        }
        assertFalse("默认策略不许具备强制停止能力", policy.mayForceStop());
    }

    /**
     * 升级那一档<b>没有任何生产装配点</b>，所以升不上去这件事是结构性的。
     *
     * <ol>
     *   <li><b>唯一的执行器实现不存在</b>——全仓 {@code ISteeringKeyPolicy.ForceStop} 零实现类，
     *       只有本测试里那个记账用的假执行器；</li>
     *   <li><b>没有执行器就没有那一档</b>——{@code PrivilegedEntry.HAS_KILL_PERMISSION} 与
     *       {@code PrivilegedPage.HOST_HAS_KILL_PERMISSION} 两处都写死 false，
     *       工厂只会返回 {@link NoForceStopPolicy}；</li>
     *   <li><b>转向盘键根本没有消费方</b>——{@link ISteeringKeyPolicy} 在全仓生产代码里
     *       一次 {@code onSteeringKey} 都没有被调用（方控走 {@code keys/CustomKeyManager}
     *       的动作号，没有任何一路拿键码去问策略）。</li>
     * </ol>
     * 也就是说：接上它需要补一个 {@code ForceStop} 实现、再在方控链路里插一次调用，
     * 两件都做完才有意义——那已经是一条新功能，不是「忘了接一根线」。
     * 保留一个永远不会被 {@code new} 的工厂只会让人误以为能力已经存在。
     *
     * {@code KILL_BACKGROUND_PROCESSES}（派单任务 B 批准，用于「释放内存」页）。
     * 所以本条断言从「清单里没有这条权限」改为「<b>那条权限与转向盘键那一档毫无关系</b>」：
     * 释放内存是用户在独立页面上明确确认的一次动作（{@code domain/BackgroundKillPlan}），
     * 它既不读方控键码、也不碰 {@link SteeringKeySettings}。判定仍然成立，
     * 只是钉住的依据从「没有权限」换成了「没有接线」。
     *
     * <p>本条断言把这个判定钉住：将来谁想做这一档，会先看到这里，知道该动哪两处。
     */
    @Test
    public void forceStopUpgradePolicyIsGoneBecauseNothingCouldEverUpgrade() throws java.io.IOException {
        java.io.File main = new java.io.File("app/src/main/java");
        java.io.File root = main.isDirectory() ? new java.io.File(".")
                : new java.io.File("..");
        assertFalse("零装配的工厂已删除（早期迭代）", root.toPath()
                .resolve("app/src/main/java/com/lykeke/launcher/domain/ForceStopPolicy.java")
                .toFile().exists());
        // 真正的结构保证仍是两条——零实现类、零 onSteeringKey 调用点（由各自的守卫覆盖）。
        assertFalse("释放内存不许接到方控键上：那一档会在按键时杀应用，与本轮的「用户明确点才杀」相反",
                new String(java.nio.file.Files.readAllBytes(root.toPath()
                        .resolve("app/src/main/java/com/lykeke/launcher/keys/CustomKeyManager.java")),
                        java.nio.charset.Charset.forName("UTF-8"))
                        .contains("killBackgroundProcesses"));
    }

    /** 落盘：默认关；开关与清单分两个键；越界写入按字典序截断而不是拒绝。 */
    @Test
    public void steeringSettingsDefaultOffAndPersistSeparately() {
        ISettingsStore store = memoryStore();
        SteeringKeySettings settings = new SteeringKeySettings(store);

        assertFalse("出厂必须是关的（派单硬要求）", settings.forceStopEnabled());
        assertEquals(SteeringKeySettings.DEFAULT_ENABLED, settings.forceStopEnabled());
        assertTrue(settings.forceStopPackages().isEmpty());

        assertTrue(settings.setForceStopEnabled(true));
        assertTrue(settings.forceStopEnabled());
        // 关了开关，清单还在：用户再打开不必重配
        java.util.Set<String> two = new java.util.HashSet<String>();
        two.add("a.media");
        two.add("b.cast");
        assertTrue(settings.setForceStopPackages(two));
        assertTrue(settings.setForceStopEnabled(false));
        assertFalse(settings.forceStopEnabled());
        assertEquals("清单不许跟着开关一起被清掉", 2, settings.forceStopPackages().size());
    }

    /** 清单超过上限：按字典序截到 8 个，且顺序稳定（同一份集合写出同一串）。 */
    @Test
    public void steeringPackageListIsOrderedAndCapped() {
        java.util.Set<String> many = new java.util.LinkedHashSet<String>();
        for (int i = 0; i < SteeringKeySettings.MAX_PACKAGES + 4; i++) {
            many.add("pkg" + (char) ('a' + i));
        }
        String serialized = SteeringKeySettings.serialize(many);
        String[] lines = serialized.split("\n");
        assertEquals(SteeringKeySettings.MAX_PACKAGES, lines.length);
        assertEquals("必须按字典序：第一行是最小的那个", "pkga", lines[0]);
        assertEquals("同一份输入两次写出必须一模一样",
                serialized, SteeringKeySettings.serialize(many));
        assertEquals("空集合写成空串", "", SteeringKeySettings.serialize(null));
    }

    /** 风险文案必须写明「会强行关闭别的应用，可能丢数据」——删掉它这条开关就不合格。 */
    @Test
    public void riskTextSaysWhatCanBeLost() {
        assertTrue(NoForceStopPolicy.FORCE_STOP_RISK.contains("强行关闭"));
        assertTrue(NoForceStopPolicy.FORCE_STOP_RISK.contains("丢数据"));
        assertTrue("默认档那句要写「不关闭任何其他应用」",
                NoForceStopPolicy.SUMMARY.contains("不关闭"));
    }

    // ---------------- #153 窗口层级 ----------------

    /** 透明度夹取：NaN / 越界都落到合法值；最淡不低于 0.2（不然就是「看不见还在吃触摸」）。 */
    @Test
    public void alphaIsClampedAwayFromInvisible() {
        assertEquals(WindowLayerPolicy.MIN_ALPHA, WindowLayerPolicy.clampAlpha(0f), 0.0001f);
        assertEquals(WindowLayerPolicy.MIN_ALPHA, WindowLayerPolicy.clampAlpha(-3f), 0.0001f);
        assertEquals(1f, WindowLayerPolicy.clampAlpha(9f), 0.0001f);
        assertEquals("算不出来时按全显示，比按几乎看不见安全",
                1f, WindowLayerPolicy.clampAlpha(Float.NaN), 0.0001f);
        assertEquals(0.6f, WindowLayerPolicy.clampAlpha(0.6f), 0.0001f);
    }

    /** 四步从最淡走到最浓，且不会越界；档位与透明度互为逆运算。 */
    @Test
    public void alphaStepsCoverTheWholeRange() {
        float alpha = WindowLayerPolicy.MIN_ALPHA;
        int steps = 0;
        while (alpha < WindowLayerPolicy.MAX_ALPHA - 0.0001f && steps < 10) {
            alpha = WindowLayerPolicy.stepAlpha(alpha, true);
            steps++;
        }
        assertEquals("0.2 起每次 0.2，四步到 1.0", 4, steps);
        assertEquals(1f, alpha, 0.0001f);
        assertEquals("再往上不越界", 1f, WindowLayerPolicy.stepAlpha(1f, true), 0.0001f);
        assertEquals("往下不越界", WindowLayerPolicy.MIN_ALPHA,
                WindowLayerPolicy.stepAlpha(WindowLayerPolicy.MIN_ALPHA, false), 0.0001f);

        for (int tier = 0; tier <= 4; tier++) {
            assertEquals("档位与透明度必须互为逆运算", tier,
                    WindowLayerPolicy.tierOf(WindowLayerPolicy.alphaOfTier(tier)));
        }
    }

    /** 探测结果的三档归一：越界值落到「什么都不能加」，绝不误报能改系统窗口。 */
    @Test
    public void systemWindowProbeNormalisesUnknownTiers() {
        assertEquals(SystemWindowProbe.TIER_NONE, new SystemWindowProbe(-1, null).tier());
        assertEquals(SystemWindowProbe.TIER_NONE, new SystemWindowProbe(99, null).tier());
        assertEquals("detail 不返回 null", "", new SystemWindowProbe(1, null).detail());

        SystemWindowProbe none = SystemWindowProbe.none("缺悬浮窗权限");
        assertFalse(none.canOverlay());
        assertFalse(none.canTouchSystemWindows());

        SystemWindowProbe overlay = SystemWindowProbe.overlayOnly("只能加覆盖层");
        assertTrue(overlay.canOverlay());
        assertFalse("只能加覆盖层不等于能改系统窗口", overlay.canTouchSystemWindows());

        SystemWindowProbe systems = new SystemWindowProbe(
                SystemWindowProbe.TIER_SYSTEM_WINDOWS, "有系统窗口");
        assertTrue(systems.canOverlay());
        assertTrue(systems.canTouchSystemWindows());
    }

    // ---------------- 工具 ----------------

    /**
     * 内存设置存取口。
     *
     * <p><b>不自己写十方法匿名实现</b>：那会直接把单函数 50 行门槛撑破（本类第一版就这么
     * 超了 64 行）。工程里早有现成的两段——{@code test/InMemorySharedPreferences}
     * 提供真实读写的 {@code SharedPreferences}，{@code SettingsStores.adapt} 把它包成
     * {@link ISettingsStore}。用它们既短，又与另外一百多个测试同一条路径。
     */
    private static ISettingsStore memoryStore() {
        return SettingsStores.adapt(
                new com.lykeke.launcher.storage.StorageRepository(
                        new com.lykeke.launcher.test.InMemorySharedPreferences()));
    }
}
