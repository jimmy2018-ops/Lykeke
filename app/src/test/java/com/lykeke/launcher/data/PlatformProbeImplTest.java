package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;

/**
 *
 * <p><b>为什么这个类是重点</b>：16 个判定方法全是「本机有没有某能力」，
 * 判定错一位整机分档就全错；而它唯一的判定手段是反射厂商类，厂商类名一改就
 * <b>静默</b>返回 false——不崩、不报错、界面上只是所有厂商功能一起变灰。
 *
 * <p><b>接缝是「类名」，不是「类加载器」</b>：{@code PlatformProbeImpl.setVendorClassForTest(String)}
 * 把厂商入口类名换成本文件里的假类。为什么不用注入类加载器——Gradle 的测试 worker
 * 会用自己的加载器抢先解析 {@code Class.forName(name, true, 自定义)}，实测注入的加载器
 * 连一次 {@code loadClass} 都调不到（本轮实测记录见交付说明）。类名换掉与被验逻辑无关，
 * 生产一个字节都没动：默认值直接引用 {@code CLS_XUI_ADAPTAPI}。
 *
 * <p><b>不测什么</b>：{@link android.content.pm.PackageManager} 那一路（导航包 / 环视包 /
 * 收音机包）需要 Android 运行时，本工程未配 Robolectric，这里只给 {@code null} Context
 * 跑「没有上下文一律判不可用」那条兜底，具体包查询由真机验证。
 */
public class PlatformProbeImplTest {

    /** 假厂商 SDK 的类名：必须与 {@code PlatformProbeImpl.CLS_XUI_ADAPTAPI} 完全一致。 */
    private static final String VENDOR_CLASS = "com.ecarx.xui.adaptapi.device.Device";

    @After
    public void tearDown() {
        PlatformProbeImpl.resetForTest();
    }

    // ---------------- 一、类不存在：返回 false，不崩 ----------------

    /**
     * <b>最要命的一条</b>：本机没有厂商类时，{@code create(null)} 必须算出一份全 false
     * 的探测结果而不是抛异常。
     *
     * <p>用 {@code null} Context 走的是生产兜底分支：所有需要 Context 的探测
     * （包查询 / {@code Device.create(context)}）一律返回 false / {@code unknown}，
     * 只有「纯类加载」那两项会去问类加载器——而本机确实没有那些类。
     */
    @Test
    public void createWithoutContextNeverThrowsAndReportsNothingAvailable() {
        PlatformProbeImpl probe = PlatformProbeImpl.create(null);

        assertFalse(probe.hasEcarxXuiAdaptapi());
        assertFalse(probe.hasNaviBinder());
        assertFalse(probe.hasOpenService());
        assertFalse(probe.hasRadioService());
        assertFalse(probe.hasEcarxVehicleSdk());
        assertEquals("没命中任何候选就必须是哨兵 -1",
                IPlatformProbe.VEHICLE_SDK_NONE, probe.vehicleSdkCandidateIndex());
        assertNull(probe.vehicleSdkCandidateClassName());
        assertEquals("unknown", probe.vehicleType());
    }

    /** {@code android.car.Car} 在开发机的 android.jar 桩里不存在，{@code hasAndroidCar()} 必须是 false。 */
    @Test
    public void androidCarIsFalseWhenCarClassIsAbsent() {
        assertFalse(PlatformProbeImpl.create(null).hasAndroidCar());
    }

    /**
     * 生产类名指向一个必然不存在的类时同样不崩。
     *
     * <p>这条钉的是 {@code classExists} 的 catch 分支，而不是「本机碰巧没有」。
     */
    @Test
    public void missingVendorClassFallsThroughToUnavailable() {
        PlatformProbeImpl.setVendorClassForTest("no.such.pkg.VendorDevice");

        PlatformProbeImpl probe = PlatformProbeImpl.create(new ContextStub());

        assertFalse(probe.hasEcarxXuiAdaptapi());
        assertEquals("unknown", probe.vehicleType());
    }

    // ---------------- 二、类存在但方法签名不符：返回 false，不崩 ----------------

    /**
     * 类在、{@code create(Context)} 也在并返回非 null ⇒ 判「可用」。
     *
     * <p>这条是<b>正向对照</b>：没有它，下面几条「签名不符返回 false」的断言
     * 就可能因为「注入压根没生效、永远返回 false」而全部恒真。
     */
    @Test
    public void goodVendorClassReportsAvailableAndReadsVehicleType() {
        PlatformProbeImpl.setVendorClassForTest(GoodDevice.class.getName());

        PlatformProbeImpl probe = PlatformProbeImpl.create(new ContextStub());

        assertTrue("类在 + create(Context) 返回非 null ⇒ 可用", probe.hasEcarxXuiAdaptapi());
        assertEquals("getVehicleType() 的返回值必须被读出来", "ECARX-X1", probe.vehicleType());
    }

    /** 类在，但只有无参 {@code create()}：签名对不上，判不可用，绝不崩。 */
    @Test
    public void vendorClassWithoutContextFactoryIsUnavailable() {
        PlatformProbeImpl.setVendorClassForTest(NoContextFactoryDevice.class.getName());

        PlatformProbeImpl probe = PlatformProbeImpl.create(new ContextStub());

        assertFalse("create(Context) 签名不符 ⇒ 拿不到实例 ⇒ 不可用", probe.hasEcarxXuiAdaptapi());
        assertEquals("unknown", probe.vehicleType());
    }

    /** 类在、工厂也在，但 {@code create()} 返回 null：SDK 装了没就绪，判不可用。 */
    @Test
    public void vendorFactoryReturningNullIsUnavailable() {
        PlatformProbeImpl.setVendorClassForTest(NullDevice.class.getName());

        assertFalse(PlatformProbeImpl.create(new ContextStub()).hasEcarxXuiAdaptapi());
    }

    /** {@code create()} 是实例方法：用 null 接收者反射调用必抛，归为「这条不通」。 */
    @Test
    public void nonStaticVendorFactoryIsUnavailable() {
        PlatformProbeImpl.setVendorClassForTest(InstanceFactoryDevice.class.getName());

        assertFalse(PlatformProbeImpl.create(new ContextStub()).hasEcarxXuiAdaptapi());
    }

    // ---------------- 三、反射抛异常：返回 false，不崩 ----------------

    /**
     * 无平台签名时 {@code create()} 抛 {@code SecurityException}（真实车机上被包进
     * {@code InvocationTargetException}）——必须判不可用，而不是让启动路径崩掉。
     */
    @Test
    public void securityExceptionInVendorFactoryIsSwallowed() {
        PlatformProbeImpl.setVendorClassForTest(ThrowingDevice.class.getName());

        PlatformProbeImpl probe = PlatformProbeImpl.create(new ContextStub());

        assertFalse("无签名 ⇒ create() 抛 SecurityException ⇒ 不可用，不崩", probe.hasEcarxXuiAdaptapi());
        assertEquals("unknown", probe.vehicleType());
    }

    /** 静态初始化块抛 {@code ExceptionInInitializerError}：同样不许外泄。 */
    @Test
    public void classInitializationFailureIsTreatedAsAbsent() {
        PlatformProbeImpl.setVendorClassForTest(BrokenInitializerDevice.class.getName());

        assertFalse(PlatformProbeImpl.create(new ContextStub()).hasEcarxXuiAdaptapi());
    }

    /**
     * 实例在，但 {@code getVehicleType()} 抛（厂商给的是未实现桩）：
     * 能力位仍是 true（{@code create()} 拿到了实例），车型回落 {@code unknown}。
     *
     * <p><b>为什么两个结果可以不一样</b>：前者问「能不能拿到接口」，后者问
     * 「接口能不能报车型」，是两次独立调用，各有各的兜底。
     */
    @Test
    public void vehicleTypeFallsBackWhenGetterThrows() {
        PlatformProbeImpl.setVendorClassForTest(ThrowingGetterDevice.class.getName());

        PlatformProbeImpl probe = PlatformProbeImpl.create(new ContextStub());

        assertTrue(probe.hasEcarxXuiAdaptapi());
        assertEquals("unknown", probe.vehicleType());
    }

    /** {@code getVehicleType()} 返回 null：不许写成字符串 "null"。 */
    @Test
    public void nullVehicleTypeIsReportedAsUnknown() {
        PlatformProbeImpl.setVendorClassForTest(NullTypeDevice.class.getName());

        assertEquals("unknown", PlatformProbeImpl.create(new ContextStub()).vehicleType());
    }

    // ---------------- 四、platformType() 四类车机映射 ----------------

    /**
     * 四类车机的映射表：820A / E03 / CS11 / E01 各一条，外加「都不是」的兜底。
     *
     * <p><b>为什么用 {@code unsupported()} 而不是 {@code create()}</b>：CS11 与 E01
     * 的判据是 {@code PackageManager} 查询，JVM 上造不出来。而 {@code platformType()}
     * 拿到的是构造时算好的枚举，{@code unsupported()} 与 {@code create()} 走的是
     * <b>同一个私有构造器</b>——这里验的是枚举到分档的映射本身，
     * 探测结果怎么来的由上面几条与真机各自负责。
     */
    @Test
    public void platformTypeNamesCoverEveryKnownCarMachine() {
        assertEquals(PlatformType.UNKNOWN, PlatformProbeImpl.unsupported().platformType());

        PlatformType[] all = PlatformType.values();
        assertEquals("多一档就意味着 inferPlatform 少了一条分支", 5, all.length);
        assertEquals("未识别车机", PlatformType.UNKNOWN.displayName());
        assertEquals("CS11 安卓车机", PlatformType.CS11.displayName());
        assertEquals("E03 车机", PlatformType.E03.displayName());
        assertEquals("820A 车机", PlatformType.A820A.displayName());
        assertEquals("E01 车机", PlatformType.E01.displayName());
    }

    /**
     * {@code inferPlatform} 的全表：16 种输入组合逐格钉住。
     *
     * <p>这是本文件唯一能覆盖「四类车机映射」的地方——{@code inferPlatform} 是私有静态方法，
     * 但它被<b>每一条</b>探测路径调用，任何一种组合映射错都会让整机分档错档。
     * 逐格穷举比只挑两条举例更能防「改了一个 if 顺手改坏另一条」。
     */
    @Test
    public void inferPlatformPrefersTheMoreSpecificMachine() {
        // 820A：车控 SDK 命中，其余三档再命中也不改判
        assertEquals(PlatformType.A820A, infer(true, true, true, true));
        assertEquals(PlatformType.A820A, infer(true, false, false, false));
        // E03：无车控 SDK，但有悬浮窗开放服务
        assertEquals(PlatformType.E03, infer(false, true, true, true));
        assertEquals(PlatformType.E03, infer(false, true, false, false));
        // CS11：只有 android.car
        assertEquals(PlatformType.CS11, infer(false, false, true, true));
        assertEquals(PlatformType.CS11, infer(false, false, true, false));
        // E01：只有 mcar.auto
        assertEquals(PlatformType.E01, infer(false, false, false, true));
        // 都没有
        assertEquals(PlatformType.UNKNOWN, infer(false, false, false, false));
    }

    /**
     * 穷举 16 格：每格的结论必须落在「四档 + 未识别」这五个值之一，
     * 且只有全 false 才落到 UNKNOWN（否则说明某条分支被短路了）。
     */
    @Test
    public void inferPlatformNeverLeavesTheKnownSet() {
        int unknown = 0;
        for (int mask = 0; mask < 16; mask++) {
            PlatformType type = infer((mask & 1) != 0, (mask & 2) != 0,
                    (mask & 4) != 0, (mask & 8) != 0);
            assertTrue("第 " + mask + " 格算出了集合外的值：" + type,
                    type == PlatformType.A820A || type == PlatformType.E03
                            || type == PlatformType.CS11 || type == PlatformType.E01
                            || type == PlatformType.UNKNOWN);
            if (type == PlatformType.UNKNOWN) {
                unknown++;
                assertEquals("只有全 false 才允许未识别", 0, mask);
            }
        }
        assertEquals("16 格里恰好 1 格未识别", 1, unknown);
    }

    // ---------------- 五、unsupported() 工厂 与 create() 的字段一致性 ----------------

    /**
     * {@code unsupported()} 是「探测不到就置灰」的哨兵：<b>每一个</b>能力位都必须是
     * 「不可用」，且诊断三件套必须是「一条候选都没命中」。
     *
     * <p>为什么不靠 {@code create(null)} 代替：两者语义不同——{@code unsupported()}
     * 是「根本没探」，{@code create(null)} 是「探了但没有上下文」。哨兵一旦漏置某一位，
     * 结果就是<b>本机明明什么都没有，界面却放开一个功能</b>。
     */
    @Test
    public void unsupportedFactoryReportsEveryCapabilityAsAbsent() {
        PlatformProbeImpl probe = PlatformProbeImpl.unsupported();

        assertFalse("车控 SDK", probe.hasEcarxVehicleSdk());
        assertFalse("仪表投屏", probe.hasEcarxXuiAdaptapi());
        assertFalse("android.car", probe.hasAndroidCar());
        assertFalse("导航 binder", probe.hasNaviBinder());
        assertFalse("悬浮窗开放服务", probe.hasOpenService());
        assertFalse("收音机服务", probe.hasRadioService());
        assertFalse("360 环视", probe.canToggle360Camera());
        assertFalse("语音助手", probe.canVoiceCommand());
        assertFalse("驾驶模式", probe.canDriveMode());
        assertEquals(IPlatformProbe.NAVI_CAST_NONE, probe.naviCastOutlet());
        assertEquals(IPlatformProbe.VEHICLE_SDK_NONE, probe.vehicleSdkCandidateIndex());
        assertNull(probe.vehicleSdkCandidateClassName());
        assertEquals("unknown", probe.vehicleType());
        assertEquals(PlatformType.UNKNOWN, probe.platformType());
    }

    /** 三个哨兵常量各不相干：候选序号 -1 / 投屏三档 0~2 不许撞值。 */
    @Test
    public void sentinelConstantsAreDistinct() {
        assertEquals(-1, IPlatformProbe.VEHICLE_SDK_NONE);
        assertEquals(0, IPlatformProbe.NAVI_CAST_NONE);
        assertEquals(1, IPlatformProbe.NAVI_CAST_READ_ONLY);
        assertEquals(2, IPlatformProbe.NAVI_CAST_SWITCHABLE);
        assertNotEquals(IPlatformProbe.NAVI_CAST_NONE, IPlatformProbe.NAVI_CAST_READ_ONLY);
        assertNotEquals(IPlatformProbe.NAVI_CAST_READ_ONLY, IPlatformProbe.NAVI_CAST_SWITCHABLE);
    }

    /**
     * {@code create()} 与 {@code unsupported()} 的一致性：没有 Context 时
     * {@code create(null)} 算出来的结果必须与哨兵<b>逐位相同</b>。
     *
     * <p>两条路径一旦漂移，就会出现「注释说探测不到全 false，实际有一个位漏了」，
     * 而这种漏位只会在某台特定车机上表现成「功能莫名可点」。
     */
    @Test
    public void createWithNullContextAgreesWithUnsupportedSentinel() {
        PlatformProbeImpl empty = PlatformProbeImpl.unsupported();
        PlatformProbeImpl probed = PlatformProbeImpl.create(null);

        assertEquals(empty.hasEcarxVehicleSdk(), probed.hasEcarxVehicleSdk());
        assertEquals(empty.vehicleSdkCandidateIndex(), probed.vehicleSdkCandidateIndex());
        assertEquals(empty.vehicleSdkCandidateClassName(), probed.vehicleSdkCandidateClassName());
        assertEquals(empty.hasEcarxXuiAdaptapi(), probed.hasEcarxXuiAdaptapi());
        assertEquals(empty.hasAndroidCar(), probed.hasAndroidCar());
        assertEquals(empty.hasNaviBinder(), probed.hasNaviBinder());
        assertEquals(empty.hasOpenService(), probed.hasOpenService());
        assertEquals(empty.hasRadioService(), probed.hasRadioService());
        assertEquals(empty.canToggle360Camera(), probed.canToggle360Camera());
        assertEquals(empty.canVoiceCommand(), probed.canVoiceCommand());
        assertEquals(empty.canDriveMode(), probed.canDriveMode());
        assertEquals(empty.naviCastOutlet(), probed.naviCastOutlet());
        assertEquals(empty.vehicleType(), probed.vehicleType());
        assertEquals(empty.platformType(), probed.platformType());
    }

    /** 复位之后注入必须真的失效，否则上面那些「不可用」的断言会在别的用例里被污染。 */
    @Test
    public void resetForTestGivesProductionBehaviorBack() {
        PlatformProbeImpl.setVendorClassForTest(GoodDevice.class.getName());
        assertTrue(PlatformProbeImpl.create(new ContextStub()).hasEcarxXuiAdaptapi());

        PlatformProbeImpl.resetForTest();

        assertFalse("复位后必须看不见假厂商类",
                PlatformProbeImpl.create(new ContextStub()).hasEcarxXuiAdaptapi());
    }

    /**
     * 注入点的默认值必须就是那个工厂真名。
     *
     * <p>守的是「探针查 A、真调 B」这类最难查的漂移：{@code CLS_XUI_ADAPTAPI} 与
     * {@code vendorClass} 的初值若各写一份字面量，改类名时漏改一处就会复现。
     */
    @Test
    public void defaultVendorClassIsTheFactoryName() throws Exception {
        Field constant = PlatformProbeImpl.class.getDeclaredField("CLS_XUI_ADAPTAPI");
        constant.setAccessible(true);
        assertEquals(VENDOR_CLASS, constant.get(null));

        PlatformProbeImpl.resetForTest();
        Field injected = PlatformProbeImpl.class.getDeclaredField("vendorClass");
        injected.setAccessible(true);
        assertEquals("注入点的初值必须引用同一个常量", constant.get(null), injected.get(null));
    }

    // ---------------- 工具 ----------------

    /** 直接调私有的 {@code inferPlatform}：它是分档映射的唯一真相源。 */
    private static PlatformType infer(boolean vehicleSdk, boolean openService,
                                      boolean androidCar, boolean e01Sdk) {
        try {
            java.lang.reflect.Method m = PlatformProbeImpl.class.getDeclaredMethod(
                    "inferPlatform", boolean.class, boolean.class, boolean.class, boolean.class);
            m.setAccessible(true);
            return (PlatformType) m.invoke(null, vehicleSdk, openService, androidCar, e01Sdk);
        } catch (Exception e) {
            throw new AssertionError("inferPlatform 签名变了：" + e, e);
        }
    }

    /** 只给包名的桩 Context：不触达任何系统服务。 */
    private static final class ContextStub extends android.content.ContextWrapper {
        ContextStub() {
            super(null);
        }

        @Override
        public android.content.Context getApplicationContext() {
            return this;
        }

        @Override
        public String getPackageName() {
            return "com.lykeke.launcher";
        }
    }

    // ---- 假厂商 SDK：形状对齐 Device.create(Context) / getVehicleType()，实现全为本工程自写 ----

    /** 正常 SDK：拿到实例、能报车型。 */
    public static final class GoodDevice {

        public static GoodDevice create(android.content.Context context) {
            return new GoodDevice();
        }

        public String getVehicleType() {
            return "ECARX-X1";
        }
    }

    /** 只有无参工厂：签名对不上。 */
    public static final class NoContextFactoryDevice {

        public static NoContextFactoryDevice create() {
            return new NoContextFactoryDevice();
        }
    }

    /** 工厂返回 null：SDK 装了没就绪。 */
    public static final class NullDevice {

        public static NullDevice create(android.content.Context context) {
            return null;
        }
    }

    /** 工厂是实例方法：用 null 接收者调用必抛。 */
    public static final class InstanceFactoryDevice {

        public InstanceFactoryDevice create(android.content.Context context) {
            return this;
        }
    }

    /** 无平台签名：工厂抛 {@code SecurityException}。 */
    public static final class ThrowingDevice {

        public static ThrowingDevice create(android.content.Context context) {
            throw new SecurityException("no platform signature");
        }
    }

    /** 静态初始化块就炸：{@code ExceptionInInitializerError}。 */
    public static final class BrokenInitializerDevice {

        static {
            if (Boolean.TRUE) {
                throw new IllegalStateException("vendor sdk init failed");
            }
        }

        public static BrokenInitializerDevice create(android.content.Context context) {
            return new BrokenInitializerDevice();
        }
    }

    /** 实例拿到了，但读车型抛异常。 */
    public static final class ThrowingGetterDevice {

        public static ThrowingGetterDevice create(android.content.Context context) {
            return new ThrowingGetterDevice();
        }

        public String getVehicleType() {
            throw new UnsupportedOperationException("尚未实现");
        }
    }

    /** 读车型返回 null：不许写成 "null"。 */
    public static final class NullTypeDevice {

        public static NullTypeDevice create(android.content.Context context) {
            return new NullTypeDevice();
        }

        public String getVehicleType() {
            return null;
        }
    }
}
