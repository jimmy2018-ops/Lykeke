package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.PrivilegedEmbedder;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么这个类必须先测判定</b>：这条路上只有两种结果——「真嵌进去了」和
 * 「什么都没发生」。前者的判据要真机（有平台签名的车机才复现），后者是所有人都会踩到的。
 * 所以判定这一层必须能在这里穷举：<b>三种不能嵌的成因要说出三句不同的话</b>，
 * 说不出区别就会出现「用户对着一个自己签个名就能开的开关干瞪眼」。
 *
 * <p>覆盖：三态 × 版本边界（16 / 17 / 18 / 19 / 22 / 25 / 26 / 34）×
 * 「原因不空且互不相同」× 能力门 107 的接线 × domain 层零 android import。
 */
public class HostEmbedCapabilityTest {

    /** 版本边界样本：低于门槛 17、门槛本身、老车机的两档（19 / 22）、更高版本。 */
    private static final int[] SDK_SAMPLES = {16, 17, 18, 19, 22, 25, 26, 34};

    // ---------------- 1. 三态 ----------------

    /** 三件事都满足 → 可用，且原因必须是空串（界面据此不显示红字）。 */
    @Test
    public void everythingGrantedIsAvailable() {
        HostEmbedCapability capability = HostEmbedCapability.of(26, true, true);
        assertEquals(HostEmbedCapability.State.AVAILABLE, capability.state());
        assertTrue(capability.isAvailable());
        assertEquals("可用时原因必须是空串", "", capability.reason());
        assertEquals("available", capability.stateName());
    }

    /** <b>API &lt; 17 → 不支持</b>：连显示服务的门都没有，谈不上权限。 */
    @Test
    public void belowApi17IsUnsupported() {
        for (int sdk : new int[]{1, 15, 16}) {
            HostEmbedCapability capability = HostEmbedCapability.of(sdk, true, true);
            assertEquals("API " + sdk + " 上该判不支持",
                    HostEmbedCapability.State.UNSUPPORTED, capability.state());
            assertFalse(capability.isAvailable());
            assertNotNull(capability.reason());
            assertFalse("不可用时原因不能为空", capability.reason().trim().isEmpty());
        }
    }

    /** <b>API 17+ 但拿不到特权 → 权限不足</b>（不是「不支持」：这是他签名就能解决的一档）。 */
    @Test
    public void api17WithoutPrivilegeIsNoPrivilege() {
        for (int sdk : new int[]{17, 19, 22, 26, 34}) {
            HostEmbedCapability capability = HostEmbedCapability.of(sdk, false, true);
            assertEquals("API " + sdk + " 上缺特权该报「权限不足」",
                    HostEmbedCapability.State.NO_PRIVILEGE, capability.state());
            assertFalse(capability.isAvailable());
            assertTrue("要说清是平台签名的事：" + capability.reason(),
                    capability.reason().contains("平台签名"));
            assertEquals("no_privilege", capability.stateName());
        }
    }

    /** 版本够、特权也有，但这台车的显示栈建不出来 → 不支持（不是权限问题）。 */
    @Test
    public void grantedButNoDisplayStackIsUnsupported() {
        HostEmbedCapability capability = HostEmbedCapability.of(26, true, false);
        assertEquals(HostEmbedCapability.State.UNSUPPORTED, capability.state());
        assertFalse(capability.isAvailable());
        assertFalse("不该说成权限问题", capability.reason().contains("平台签名"));
        assertEquals("unsupported", capability.stateName());
    }

    // ---------------- 2. 边界与穷举 ----------------

    /**
     * 16 格全穷举：三态的每种组合都得落到恰好一个状态上，且版本那一维优先于其余两维。
     *
     * <p>「版本优先」是本类唯一有争议的顺序选择，必须有断言钉住：
     * 一个低版本车机上即便权限拿到了、显示栈也在，也仍然是「不支持」。
     */
    @Test
    public void allCombinationsFallIntoExactlyOneState() {
        int unsupported = 0;
        int noPrivilege = 0;
        int available = 0;
        for (int sdk : SDK_SAMPLES) {
            for (int mask = 0; mask < 4; mask++) {
                boolean holds = (mask & 1) != 0;
                boolean stack = (mask & 2) != 0;
                HostEmbedCapability capability = HostEmbedCapability.of(sdk, holds, stack);
                if (sdk < HostEmbedCapability.MIN_SDK) {
                    assertEquals("版本不够就是版本不够：sdk=" + sdk,
                            HostEmbedCapability.State.UNSUPPORTED, capability.state());
                } else if (!stack) {
                    assertEquals("没有显示栈：sdk=" + sdk,
                            HostEmbedCapability.State.UNSUPPORTED, capability.state());
                } else if (!holds) {
                    assertEquals("缺特权：sdk=" + sdk,
                            HostEmbedCapability.State.NO_PRIVILEGE, capability.state());
                } else {
                    assertEquals(HostEmbedCapability.State.AVAILABLE, capability.state());
                }
                // 逐格记账：三种状态必须都真的出现过，否则上面的分支里有一条是死代码
                if (capability.state() == HostEmbedCapability.State.AVAILABLE) {
                    available++;
                } else if (capability.state() == HostEmbedCapability.State.NO_PRIVILEGE) {
                    noPrivilege++;
                } else {
                    unsupported++;
                }
            }
        }
        assertTrue("三态都必须被覆盖到：可用 " + available, available > 0);
        assertTrue("三态都必须被覆盖到：缺特权 " + noPrivilege, noPrivilege > 0);
        assertTrue("三态都必须被覆盖到：不支持 " + unsupported, unsupported > 0);
    }

    /** 门槛常量与证据一致：{@code DisplayManager} 的 since 是 17。 */
    @Test
    public void minSdkMatchesThePlatformFact() {
        assertEquals("DisplayManager 的 since", 17, HostEmbedCapability.MIN_SDK);
        assertEquals(HostEmbedCapability.State.UNSUPPORTED,
                HostEmbedCapability.of(HostEmbedCapability.MIN_SDK - 1, true, true).state());
        assertEquals(HostEmbedCapability.State.AVAILABLE,
                HostEmbedCapability.of(HostEmbedCapability.MIN_SDK, true, true).state());
    }

    // ---------------- 3. 文案质量 ----------------

    /**
     * 三句原因必须互不相同，都不许出现技术术语。
     *
     * <p>这正是本类存在的理由：三种「不能嵌」在用户那里是三句不同的话。
     * 写成一句「不支持」就等于把「自己签个名就能开」和「这台车永远做不到」混成一件事。
     */
    @Test
    public void theThreeReasonsReadDifferently() {
        String version = HostEmbedCapability.of(16, true, true).reason();
        String display = HostEmbedCapability.of(26, true, false).reason();
        String privilege = HostEmbedCapability.of(26, false, true).reason();

        List<String> all = new ArrayList<String>();
        all.add(version);
        all.add(display);
        all.add(privilege);
        for (int i = 0; i < all.size(); i++) {
            assertNotNull(all.get(i));
            assertFalse("原因不能为空", all.get(i).trim().isEmpty());
            assertFalse("文案不得出现 API：" + all.get(i), all.get(i).contains("API"));
            assertFalse("文案不得出现 SDK：" + all.get(i), all.get(i).contains("SDK"));
            for (int j = i + 1; j < all.size(); j++) {
                assertNotEquals("两条不同的成因共用了同一句话：" + all.get(i),
                        all.get(i), all.get(j));
            }
        }
        assertTrue("版本那句要说「版本」", version.contains("版本"));
        assertTrue("授权那句要说「平台签名」", privilege.contains("平台签名"));
    }

    /** 差授权那两句（能力门文案与判定文案）指同一件事，且都点明「会整屏打开」。 */
    @Test
    public void privilegeReasonSaysWhatHappensInstead() {
        String fromJudge = HostEmbedCapability.reasonNoPrivilege();
        assertTrue("要告诉用户降级成什么：" + fromJudge, fromJudge.contains("整屏"));
        CapabilityGate gate = CapabilityGate.forTest(26);
        assertTrue("能力门那句也要说清降级路径",
                gate.reasonOf(ICapabilityGate.FEATURE_HOST_EMBED).contains("平台签名"));
    }

    // ---------------- 4. 能力门 107 的接线 ----------------

    /**
     * 107 号：只问探针、不看版本、不受车型档收窄。
     *
     * <p>三条缺一不可：
     * <ul>
     *   <li>若它落到版本段（{@code <= FEATURE_VERSION_LAST}）会被当成「比 SDK_INT」，
     *       有特权的车上也永远置灰；</li>
     *   <li>若它落进 100~104，用户选错车型档就会把「能不能嵌」关掉；</li>
     *   <li>探针没注入时必须 false——宁可置灰也不误放行。</li>
     * </ul>
     */
    @Test
    public void hostEmbedCapabilityIsProbeOnly() {
        assertEquals("编号 107", 107, ICapabilityGate.FEATURE_HOST_EMBED);
        assertTrue("不进版本能力段（那一段只比版本号）",
                ICapabilityGate.FEATURE_HOST_EMBED > ICapabilityGate.FEATURE_VERSION_LAST);
        assertTrue("不复用旧号", ICapabilityGate.FEATURE_HOST_EMBED
                > ICapabilityGate.FEATURE_NAV_BAR_REPLACE);

        for (int sdk : new int[]{17, 19, 22, 26, 34}) {
            assertTrue("API " + sdk + " 上有特权就该放行（与版本无关）",
                    CapabilityGate.forTest(sdk, new ProbeStub(true))
                            .can(ICapabilityGate.FEATURE_HOST_EMBED));
            assertFalse("API " + sdk + " 上没特权就该置灰",
                    CapabilityGate.forTest(sdk, new ProbeStub(false))
                            .can(ICapabilityGate.FEATURE_HOST_EMBED));
        }
        assertFalse("探针没注入时一律置灰", CapabilityGate.forTest(34)
                .can(ICapabilityGate.FEATURE_HOST_EMBED));
    }

    /** 车型档不许收窄它：选 CS11（五项平台能力全关）也照旧按探针答。 */
    @Test
    public void carModelTierNeverNarrowsHostEmbed() {
        CarModelGate gated = new CarModelGate(
                CapabilityGate.forTest(26, new ProbeStub(true)), CarModelTier.CS11);
        assertTrue("车型档与「能不能嵌」无关",
                gated.can(ICapabilityGate.FEATURE_HOST_EMBED));
        gated.retier(CarModelTier.E03);
        assertTrue(gated.can(ICapabilityGate.FEATURE_HOST_EMBED));
    }

    /** 正反两句文案不许一样，且都非空。 */
    @Test
    public void capabilityReasonDistinguishesYesFromNo() {
        String yes = CapabilityGate.forTest(26, new ProbeStub(true))
                .reasonOf(ICapabilityGate.FEATURE_HOST_EMBED);
        String no = CapabilityGate.forTest(26, new ProbeStub(false))
                .reasonOf(ICapabilityGate.FEATURE_HOST_EMBED);
        assertNotEquals("可用与不可用不能共用一句话", yes, no);
        assertFalse(yes.trim().isEmpty());
        assertFalse(no.trim().isEmpty());
        assertFalse(no.contains("API"));
        assertFalse(no.contains("SDK"));
    }

    // ---------------- 5. 降级实现是「一条策略」不是空壳 ----------------

    /**
     * 降级那一条路的真实落点：不是「不嵌就什么都不做」，而是 <b>{@code EmbedCardHost} 自己
     * 一路退回整屏打开</b>（{@code LauncherManager#launchApp} 那条唯一收口）。
     *
     * {@code pip/EmbedCardHost#openApp}——它先试内嵌，失败立刻转 {@link EmbedCardHost.FullScreen}。
     * 那条「一失败就整屏打开、绝不把卡片做成灰格子」的策略因此仍然在，只是不再有一个
     * 单独的第二实现；原先断言 {@code FallbackEmbedder} 恒不认领「已内嵌」的用例，
     * 现在改为断言本宿主<b>结构上</b>既有内嵌、也有整屏兜底，且两条路都在 {@code openApp} 里。
     */
    @Test
    public void hostFallbackOpensFullScreenInsteadOfDoingNothing() throws IOException {
        String source = new String(Files.readAllBytes(
                new File(repoRoot(), "app/src/main/java/com/lykeke/launcher/pip/EmbedCardHost.java")
                        .toPath()), Charset.forName("UTF-8"));
        String code = source.replaceAll("(?s)/\\*.*?\\*/", "");

        assertTrue("必须留一个整屏打开出口给降级态用",
                code.contains("public interface FullScreen"));
        assertTrue("嵌不进去必须自动转整屏打开，不能什么都不发生",
                code.contains("fullScreen != null && fullScreen.launch("));
        assertTrue("内嵌优先于整屏兜底（先试壳、再退整屏）",
                code.indexOf("embedInShell(pkg)") < code.indexOf("fullScreen.launch("));
        assertTrue("包名为空时两条路都不许走", code.contains("String pkg = clean(packageName);"));
        assertTrue("是否有别人画面挂在这里只看虚拟屏是否真活着",
                code.contains("virtualDisplay.isActive()"));

        assertFalse("第二套降级实现不许再回来（早期迭代已删）",
                new File(repoRoot(),
                        "app/src/main/java/com/lykeke/launcher/data/FallbackEmbedder.java").exists());
    }

    // ---------------- 6. 分层红线：domain 新增文件零 android import ----------------

    /**
     * domain 层的两个新文件<b>一个 android import 都不许有</b>。
     *
     * <p>这不是形式主义：{@link HostEmbedCapability} 的三态判定是这条路上唯一
     * 能在 JVM 里穷举的部分（真机复现要平台签名的车机）；一旦它 import
     * {@code android.*}，上面那些断言就全都跑不动了。
     */
    @Test
    public void domainFilesImportNothingFromAndroid() throws IOException {
        String[] files = {
                "app/src/main/java/com/lykeke/launcher/domain/HostEmbedCapability.java",
                "app/src/main/java/com/lykeke/launcher/domain/IHostEmbedder.java",
        };
        for (String path : files) {
            String source = new String(Files.readAllBytes(new File(repoRoot(), path).toPath()),
                    Charset.forName("UTF-8"));
            for (String line : source.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("import ")) {
                    continue;               // 注释里提到类型不算 import
                }
                assertFalse(path + " 不许 import android：" + trimmed,
                        trimmed.startsWith("import android"));
                assertFalse(path + " 不许 import 数据层实现：" + trimmed,
                        trimmed.contains("com.lykeke.launcher.data"));
            }
        }
    }

    /** 三态是枚举：三种状态一个不多一个不少（界面按它渲染三档，别偷偷加第四档）。 */
    @Test
    public void stateEnumHasExactlyThreeValues() {
        assertEquals(3, HostEmbedCapability.State.values().length);
        assertEquals(HostEmbedCapability.State.AVAILABLE,
                HostEmbedCapability.State.valueOf("AVAILABLE"));
        assertEquals(HostEmbedCapability.State.NO_PRIVILEGE,
                HostEmbedCapability.State.valueOf("NO_PRIVILEGE"));
        assertEquals(HostEmbedCapability.State.UNSUPPORTED,
                HostEmbedCapability.State.valueOf("UNSUPPORTED"));
    }

    /**
     * 特权实现必须实现完整契约，且<b>构造不碰系统</b>（{@code context == null} 时不崩）。
     *
     * <p>反射查方法而不是直接调用：这条断言要在 JVM 上跑，而
     * {@code PrivilegedEmbedder} 一被加载就会解析 {@code SurfaceView} 等 Android 类。
     * 本工程 {@code unitTests.returnDefaultValues = true}，那些类桩在，所以加载本身安全；
     * 这里只验「契约有没有漏方法」与「null Context 下判定不崩」。
     */
    @Test
    public void privilegedEmbedderHonoursTheContract() {
        for (Method method : PrivilegedEmbedder.class.getDeclaredMethods()) {
            assertNotNull(method.getName());
        }
        assertTrue("必须实现 IHostEmbedder",
                IHostEmbedder.class.isAssignableFrom(PrivilegedEmbedder.class));

        PrivilegedEmbedder noGate = new PrivilegedEmbedder(null, null, null);
        HostEmbedCapability capability = noGate.capability();
        assertNotNull(capability);
        assertFalse("门没注入时不许报可用", capability.isAvailable());
        assertFalse(noGate.isEmbedded());
        noGate.release();
        noGate.release();                   // 幂等：第二遍不许炸
        assertFalse(noGate.embed("com.example.app", null));   // 门没注入 ⇒ 一次系统调用都不发
        assertNotNull("失败要给原因", noGate.lastFailureReason());
        assertFalse(noGate.lastFailureReason().trim().isEmpty());
    }

    /**
     * 契约的方法数是<b>固定</b>的：五个，一个不多一个不少，且全是抽象方法。
     *
     * <p>用途是防止悄悄加方法——{@code IHostEmbedder} 的每个方法都要在两条实现里各写一遍，
     * 多加一个就会有一条实现忘记写、编译期才发现；而若是加了 {@code default} 方法，
     * 连编译期都不会红。这里把数目钉死，加方法的人必须同时改这条断言，
     * 也就必须同时想清楚三个角色（特权 / 降级 / 界面）各自怎么答。
     */
    @Test
    public void contractHasExactlyFiveAbstractMethods() {
        Method[] declared = IHostEmbedder.class.getDeclaredMethods();
        assertEquals(5, declared.length);
        for (Method method : declared) {
            assertTrue("接口方法必须是抽象的：" + method.getName(),
                    java.lang.reflect.Modifier.isAbstract(method.getModifiers()));
        }
    }

    // ---------------- 工具 ----------------

    /** 只回答 {@code hasHostEmbedPrivilege()} 的探针；其余一律「没有」。 */
    private static final class ProbeStub implements IPlatformProbe {

        private final boolean hostEmbedPrivilege;

        ProbeStub(boolean hostEmbedPrivilege) {
            this.hostEmbedPrivilege = hostEmbedPrivilege;
        }

        @Override
        public boolean hasHostEmbedPrivilege() {
            return hostEmbedPrivilege;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return false;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return null;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return false;
        }

        @Override
        public boolean hasAndroidCar() {
            return false;
        }

        @Override
        public boolean hasNaviBinder() {
            return false;
        }

        @Override
        public boolean hasOpenService() {
            return false;
        }

        @Override
        public boolean hasRadioService() {
            return false;
        }

        @Override
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return false;
        }

        @Override
        public int naviCastOutlet() {
            return NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "unknown";
        }

        @Override
        public PlatformType platformType() {
            return PlatformType.UNKNOWN;
        }
    }

    /** 仓库根：单测的工作目录是 module 目录（{@code lynkco-android}），兜一层父目录。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
