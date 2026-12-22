package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>这一套要钉住的三件事</b>：
 * <ol>
 *   <li><b>没权限时逐位不变</b>：{@code resolveFlags(false)} 必须<b>等于</b>
 *       这条是最要紧的——权限没拿到就改 flags，等于拿「新功能没生效」去换「原有功能坏掉」；</li>
 *   <li><b>有权限也只多一位</b>：{@code resolveFlags(true)} 比上面恰好多 {@code 1<<10}，
 *       那两位一个不动；</li>
 *   <li><b>能力门真把它当「只问探针」的一条</b>：探针说 true 就 true、说 false 就 false，
 *       与 {@code SDK_INT} 无关（用 19 与 35 两档各验一次，结论必须相同）。</li>
 * </ol>
 *
 * <p><b>为什么不用真 {@code DisplayManager}</b>：{@code createVirtualDisplay} 在 JVM 上是
 * 返回 null 的桩，拿它写不出任何有意义的断言。flags 的取值是一条纯算术，
 * 抽成 {@code resolveFlags} 之后就能在这里逐位验——真机上「系统到底接不接受这个位」
 * 是另一件事（本机无车机，未验，如实记在 docs 里）。
 */
public class TrustedDisplayFlagsTest {

    /** 平台定义：{@code VIRTUAL_DISPLAY_FLAG_PRESENTATION = 1 << 1}。 */
    private static final int FLAG_PRESENTATION = 1 << 1;

    /** 平台定义：{@code VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY = 1 << 3}。 */
    private static final int FLAG_OWN_CONTENT_ONLY = 1 << 3;

    /** 平台定义：{@code VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10}（@SystemApi，since=34）。 */
    private static final int FLAG_TRUSTED = 1 << 10;

    private static final int LEGACY = FLAG_PRESENTATION | FLAG_OWN_CONTENT_ONLY;

    // ---------------- 一、flags 算术 ----------------

    @Test
    public void withoutPrivilegeFlagsAreExactlyTheLegacyTwoBits() {
        int flags = AndroidVirtualDisplayHost.resolveFlags(false);
        assertEquals("没拿到 ADD_TRUSTED_DISPLAY 时 flags 必须与早期迭代逐位相同——"
                + "多一位是越权，少一位是原有功能倒退", LEGACY, flags);
        assertEquals("那两位各就各位", LEGACY, flags & LEGACY);
        assertEquals("不许出现 TRUSTED 位", 0, flags & FLAG_TRUSTED);
    }

    @Test
    public void withPrivilegeAddsExactlyOneBit() {
        int flags = AndroidVirtualDisplayHost.resolveFlags(true);
        assertEquals("有权限时恰好是老三样 + TRUSTED 一位", LEGACY | FLAG_TRUSTED, flags);
        assertNotEquals("与没权限时不能是同一个值，否则说明这个分支根本没生效",
                LEGACY, flags);
        assertEquals("新增的只有 TRUSTED 那一位", FLAG_TRUSTED, flags & ~LEGACY);
        assertEquals("原有两位一位都不许动", LEGACY, flags & LEGACY);
    }

    @Test
    public void flagsNeverCarryPublicOrSecureBits() {
        // PUBLIC 会把屏暴露给整个系统、SECURE 要 CAPTURE_SECURE_VIDEO_OUTPUT，
        // 两个都不是本条要的东西。写死在测试里，防止有人「顺手加一个」。
        int publicBit = 1;
        int secureBit = 1 << 2;
        for (boolean trusted : new boolean[]{false, true}) {
            int flags = AndroidVirtualDisplayHost.resolveFlags(trusted);
            assertEquals("不许带 PUBLIC 位", 0, flags & publicBit);
            assertEquals("不许带 SECURE 位", 0, flags & secureBit);
        }
    }

    // ---------------- 二、能力门路由 ----------------

    @Test
    public void gateFollowsProbeAndIgnoresSdkVersion() {
        ICapabilityGate allow19 = CapabilityGate.forTest(19, probe(true));
        ICapabilityGate allow35 = CapabilityGate.forTest(35, probe(true));
        assertTrue("探针说有就必须放行（API 19）",
                allow19.can(ICapabilityGate.FEATURE_TRUSTED_DISPLAY));
        assertTrue("探针说有就必须放行（API 35）——这条能力不看版本",
                allow35.can(ICapabilityGate.FEATURE_TRUSTED_DISPLAY));

        ICapabilityGate deny19 = CapabilityGate.forTest(19, probe(false));
        ICapabilityGate deny35 = CapabilityGate.forTest(35, probe(false));
        assertFalse("探针说没有就必须置灰（API 19）",
                deny19.can(ICapabilityGate.FEATURE_TRUSTED_DISPLAY));
        assertFalse("探针说没有就必须置灰（API 35）——高版本也不许替它放行",
                deny35.can(ICapabilityGate.FEATURE_TRUSTED_DISPLAY));
    }

    @Test
    public void missingProbeMeansDenied() {
        // 探针没注入（null）时必须收紧成 false —— 与 FEATURE_HOST_EMBED 同一口径
        ICapabilityGate gate = CapabilityGate.forTest(35, null);
        assertFalse("探针缺失时一律置灰，不误放行",
                gate.can(ICapabilityGate.FEATURE_TRUSTED_DISPLAY));
    }

    @Test
    public void defaultProbeMethodIsFalse() {
        // IPlatformProbe 的默认实现必须是 false：回答不了这个问题的实现
        // （测试替身、短命桩）一律收紧，不能靠「默认可用」蒙对。
        assertFalse("接口默认值必须是 false",
                new BareProbe().hasTrustedDisplayPrivilege());
    }

    @Test
    public void reasonTextSaysItIsNotAboutBuildingTheDisplay() {
        String no = CapabilityGate.forTest(19, probe(false))
                .reasonOf(ICapabilityGate.FEATURE_TRUSTED_DISPLAY);
        String yes = CapabilityGate.forTest(19, probe(true))
                .reasonOf(ICapabilityGate.FEATURE_TRUSTED_DISPLAY);
        assertTrue("没权限那句必须点明副屏其实还能用，只是不可信：" + no,
                no.contains("副屏") && no.contains("系统装饰"));
        assertTrue("有权限那句也要说清是什么被放开了：" + yes,
                yes.contains("副屏") && yes.contains("可信"));
        assertNotEquals("两句不许是同一句", no, yes);
    }

    // ---------------- 三、落点存在性（防止接缝被悄悄删掉） ----------------

    @Test
    public void createPathActuallyUsesResolveFlags() throws IOException {
        String src = read("app/src/main/java/com/lykeke/launcher/pip/AndroidVirtualDisplayHost.java");
        assertTrue("建屏那一步必须走 resolveFlags(trustedDisplay)，"
                + "否则前面所有断言都只在测一个没人调的函数",
                src.contains("resolveFlags(trustedDisplay)"));
        assertFalse("建屏那一步不许再直接传常量 FLAGS（那会把权限分支整个绕过）",
                src.contains("densityDpi(), surface, FLAGS)"));
    }

    @Test
    public void hostIsConstructedWithTheCapabilityVerdict() throws IOException {
        String src = read("app/src/main/java/com/lykeke/launcher/pip/EmbedCardHost.java");
        assertTrue("装配点必须把能力门结论传进平台宿主",
                src.contains("trustedDisplayAllowed()"));
        assertTrue("判据必须读能力门，不许在界面层直接查权限",
                src.contains("FEATURE_TRUSTED_DISPLAY"));
    }

    @Test
    public void manifestDeclaresThePermission() throws IOException {
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue("清单里必须有 ADD_TRUSTED_DISPLAY，否则平台签名也授不出来",
                manifest.contains("android.permission.ADD_TRUSTED_DISPLAY"));
    }

    // ---------------- 工具 ----------------

    /** 只关心「可信副屏」这一条的最小探针；其余走接口默认实现。 */
    private static IPlatformProbe probe(final boolean trusted) {
        return new BareProbe() {
            @Override
            public boolean hasTrustedDisplayPrivilege() {
                return trusted;
            }
        };
    }

    /** 空探针：所有带默认实现的方法都落到接口的默认值（即 false）。 */
    private static class BareProbe implements IPlatformProbe {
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

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(repoRoot(), path).toPath()),
                Charset.forName("UTF-8"));
    }

    private static File repoRoot() {
        File dir = new File(".").getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到工程根（settings.gradle）");
        }
        return dir;
    }
}
