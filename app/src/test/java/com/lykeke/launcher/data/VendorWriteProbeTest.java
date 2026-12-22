package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.IHvacWriteChannel.HvacWrite;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;

/**
 * 写能力探测器的四步判定单测（纯 JVM，不加载任何厂商 jar）。
 *
 * <p><b>本轮必须覆盖的四条降级路径</b>（派单 §五.4）：
 * <ol>
 *   <li>类不存在 → {@link Stage#NO_METHOD}，原因说「找不到写方法」；</li>
 *   <li>方法不存在 → 同上，但类在；</li>
 *   <li>权限不足 → {@link Stage#NO_PERMISSION}；</li>
 *   <li>调用抛 {@code SecurityException} → {@link Stage#SECURITY}。</li>
 * </ol>
 *
 * <p>接缝是包私有的 {@link VendorWriteProbe#run}：它收候选类名、权限判定与实例来源三个依赖，
 * 于是开发机上也能把四步走全。生产签名一个字都不为测试放宽。
 *
 * <p>假 SDK 是本文件里的静态嵌套类，形状照 {@code VehicleAPI.get(Context)} 那一族，
 * 类名、包名、实现全部本工程自写，不是厂商代码。
 */
public class VendorWriteProbeTest {

    /** 一条绝对不存在的类名。 */
    private static final String NO_SUCH_CLASS = "no.such.pkg.NoSuchVehicleApi";

    /** 探测用的写请求：空调总开关，值 0（写回原值语义）。 */
    private static final HvacWrite WRITE =
            new HvacWrite(HvacWrite.FIELD_POWER, 0);

    @Before
    public void setUp() {
        VendorWriteProbe.resetForTest();
        VendorWriteProbe.probeRuns = 0;
        ProbeLog.reset();
    }

    // ---------------- 四种降级路径 ----------------

    @Test
    public void missingClassStopsAtNoMethod() {
        VendorWriteProbe.Verdict verdict = run(new String[]{NO_SUCH_CLASS}, granted(true), FakeApi.class);

        assertEquals("类不存在就是找不到方法，绝不该外抛线程里的 NoClassDefFoundError",
                VendorWriteProbe.Stage.NO_METHOD, verdict.stage);
        assertFalse("通路不能因为「试过了」就算开", verdict.liveVerified);
        assertTrue("原因里必须写清卡在写方法这一层：" + verdict.reason,
                verdict.reason.contains("找不到写方法"));
    }

    @Test
    public void missingMethodStopsAtNoMethod() {
        // 类在，但它没有任何写方法（只有 get）
        VendorWriteProbe.Verdict verdict = run(
                new String[]{NoWriterApi.class.getName()}, granted(true), NoWriterApi.class);

        assertEquals(VendorWriteProbe.Stage.NO_METHOD, verdict.stage);
        assertFalse(verdict.liveVerified);
    }

    @Test
    public void missingPermissionStopsAtNoPermission() {
        VendorWriteProbe.Verdict verdict = run(
                new String[]{FakeApi.class.getName()}, granted(false), FakeApi.class);

        assertEquals("权限没过就不该进第 ④ 步", VendorWriteProbe.Stage.NO_PERMISSION, verdict.stage);
        assertEquals("权限没过时一次也不许真调", 0, ProbeLog.invokeCount);
        assertTrue(verdict.reason.contains("权限不足"));
    }

    @Test
    public void securityExceptionDuringCallIsReported() {
        VendorWriteProbe.Verdict verdict = run(new String[]{DeniedApi.class.getName()},
                granted(true), DeniedApi.class);

        assertEquals("运行时被拒要单独一档，不能和「方法不存在」混成一句",
                VendorWriteProbe.Stage.SECURITY, verdict.stage);
        assertEquals(1, ProbeLog.invokeCount);
        assertTrue("原因要说权限不足：" + verdict.reason, verdict.reason.contains("权限不足"));
    }

    // ---------------- 第 ④ 步的四条其余结局 ----------------

    @Test
    public void liveWriteNotRequestedStopsAtStaticOnly() {
        VendorWriteProbe.Verdict verdict = VendorWriteProbe.run(
                new String[]{FakeApi.class.getName()}, WRITE, false, true,
                granted(true), instanceOf(FakeApi.class));

        assertEquals(VendorWriteProbe.Stage.STATIC_ONLY, verdict.stage);
        assertEquals("没被要求真调就一次都不许真调", 0, ProbeLog.invokeCount);
    }

    @Test
    public void missingParkingConfirmationRefusesLiveWrite() {
        VendorWriteProbe.Verdict verdict = VendorWriteProbe.run(
                new String[]{FakeApi.class.getName()}, WRITE, true, false,
                granted(true), instanceOf(FakeApi.class));

        assertEquals("行驶状态未知必须按行驶处理：宁可测不出", VendorWriteProbe.Stage.NOT_PARKED,
                verdict.stage);
        assertEquals("驻车没确证时一次也不许真调", 0, ProbeLog.invokeCount);
    }

    @Test
    public void missingInstanceStopsAtNoInstance() {
        VendorWriteProbe.Verdict verdict = VendorWriteProbe.run(
                new String[]{FakeApi.class.getName()}, WRITE, true, true,
                granted(true), null);

        assertEquals(VendorWriteProbe.Stage.NO_INSTANCE, verdict.stage);
        assertEquals(0, ProbeLog.invokeCount);
    }

    @Test
    public void unexpectedThrowFromCallIsReported() {
        VendorWriteProbe.Verdict verdict = run(new String[]{BrokenApi.class.getName()},
                granted(true), BrokenApi.class);

        assertEquals(VendorWriteProbe.Stage.CALL_FAILED, verdict.stage);
        assertTrue("原因里带异常类名便于排查：" + verdict.reason,
                verdict.reason.contains("IllegalStateException"));
    }

    @Test
    public void badFieldStopsAtBadRequest() {
        VendorWriteProbe.Verdict verdict = VendorWriteProbe.run(
                new String[]{FakeApi.class.getName()}, new HvacWrite(999, 0), true, true,
                granted(true), instanceOf(FakeApi.class));

        assertEquals(VendorWriteProbe.Stage.BAD_REQUEST, verdict.stage);
        assertEquals(0, ProbeLog.invokeCount);
    }

    // ---------------- 全过 ----------------

    @Test
    public void allFourStepsPassOpensTheChannel() {
        VendorWriteProbe.Verdict verdict = run(new String[]{FakeApi.class.getName()},
                granted(true), FakeApi.class);

        assertEquals(VendorWriteProbe.Stage.PASSED, verdict.stage);
        assertTrue(verdict.liveVerified);
        assertEquals(FakeApi.class.getName(), verdict.className);
        assertEquals("setPower", verdict.methodName);
        assertEquals(1, ProbeLog.invokeCount);
    }

    @Test
    public void writesBackTheCurrentValueOnly() {
        // 旧实现把值写死 0，空调开着时这一下会真的把车上的空调关掉，而这条用例当时
        // 断言的是 Boolean.FALSE —— 等于把缺陷固化成「预期行为」。现在改断言「下发值 == 调用方给的值」，
        // 并且当前值取 true，于是「写死 0」这条通路一旦回来，本用例立刻红。
        HvacWrite realValue = new HvacWrite(HvacWrite.FIELD_POWER, 1);

        VendorWriteProbe.Verdict verdict = VendorWriteProbe.run(
                new String[]{FakeApi.class.getName()}, realValue, true, true,
                granted(true), instanceOf(FakeApi.class));

        assertEquals(VendorWriteProbe.Stage.PASSED, verdict.stage);
        assertEquals("第 ④ 步必须写调用方给的当前值，不许自己编一个新值",
                Boolean.TRUE, ProbeLog.lastArgument);
        assertFalse("写死的 0 会装箱成 Boolean.FALSE，与当前值 true 对不上",
                Boolean.FALSE.equals(ProbeLog.lastArgument));
        assertEquals(1, ProbeLog.invokeCount);
    }

    @Test
    public void writesBackWhateverCurrentValueTheCallerGave() {
        // 同一份逻辑换个数再验一次：证明下发值跟着入参走，不是碰巧等于常量。
        VendorWriteProbe.run(new String[]{FakeApi.class.getName()},
                new HvacWrite(HvacWrite.FIELD_POWER, 0), true, true,
                granted(true), instanceOf(FakeApi.class));

        assertEquals(Boolean.FALSE, ProbeLog.lastArgument);
        assertEquals(1, ProbeLog.invokeCount);
    }

    // ---------------- 候选表与参数类型 ----------------

    @Test
    public void triesEveryCandidateUntilOneHasTheMethod() {
        VendorWriteProbe.Verdict verdict = run(
                new String[]{NO_SUCH_CLASS, NoWriterApi.class.getName(), FakeApi.class.getName()},
                granted(true), FakeApi.class);

        assertEquals(VendorWriteProbe.Stage.PASSED, verdict.stage);
        assertEquals("命中的必须是第三条，诊断页显示才不会张冠李戴",
                FakeApi.class.getName(), verdict.className);
    }

    @Test
    public void temperatureMethodGetsFloatInCelsiusNotTenths() throws Exception {
        Method method = FakeApi.class.getMethod("setTemp", float.class);

        Object argument = VendorWriteMethod.argumentFor(method,
                new HvacWrite(HvacWrite.FIELD_TEMP_DRIVER, 225));

        assertTrue("反射不做隐式装箱：float 形参必须收到 Float，否则 invoke 必炸",
                argument instanceof Float);
        assertEquals("0.1 ℃ 整数必须 ÷10 成摄氏度：225 → 22.5，不是 225",
                22.5f, ((Float) argument).floatValue(), 0.001f);
        assertFalse("下发 225 ℃ 会把车里的温度改坏",
                Math.abs(((Float) argument).floatValue() - 225f) < 0.001f);
    }

    @Test
    public void passengerTemperatureIsConvertedTheSameWay() throws Exception {
        Method method = FakeApi.class.getMethod("setTempPassenger", float.class);

        Object argument = VendorWriteMethod.argumentFor(method,
                new HvacWrite(HvacWrite.FIELD_TEMP_PASSENGER, 180));

        assertEquals("副驾温度与主驾同一口径：180 → 18.0",
                18.0f, ((Float) argument).floatValue(), 0.001f);
    }

    @Test
    public void fanSpeedIsNotDividedByTen() throws Exception {
        // 反例守卫：档位类字段命中 int 形参，不许被温度换算误伤（7 档不能变成 0.7 档）。
        Method method = FakeApi.class.getMethod("setFanSpeed", int.class);

        Object argument = VendorWriteMethod.argumentFor(method,
                new HvacWrite(HvacWrite.FIELD_FAN_SPEED, 7));

        assertEquals(Integer.valueOf(7), argument);
    }

    @Test
    public void booleanMethodGetsBoxedBoolean() throws Exception {
        Method method = FakeApi.class.getMethod("setPower", boolean.class);

        Object argument = VendorWriteMethod.argumentFor(method,
                new HvacWrite(HvacWrite.FIELD_POWER, 1));

        assertTrue(argument instanceof Boolean);
        assertEquals(Boolean.TRUE, argument);
    }

    @Test
    public void findMethodHandlesNullClassName() {
        assertNull("空类名不是异常，是「这条候选不通」", VendorWriteMethod.find(null, 4));
    }

    @Test
    public void findMethodReturnsNullForOutOfRangeField() {
        assertNull("越界字段不许抛 ArrayIndexOutOfBounds",
                VendorWriteMethod.find(FakeApi.class.getName(), 999));
    }

    // ---------------- 缓存与读法 ----------------

    @Test
    public void staticCacheMakesSecondProbeSkipProbing() {
        VendorWriteProbe.probe(null, WRITE, false);
        VendorWriteProbe.probe(null, WRITE, false);

        assertEquals("没有上下文不下结论，也就一次都不该探", 0, VendorWriteProbe.probeRuns);
    }

    @Test
    public void noContextGivesNoContextVerdict() {
        VendorWriteProbe.Verdict verdict = VendorWriteProbe.probe(null, WRITE, true);

        assertEquals(VendorWriteProbe.Stage.NO_CONTEXT, verdict.stage);
        assertFalse(VendorWriteProbe.isOpen());
    }

    @Test
    public void isOpenOnlyTrustsLiveVerdict() {
        VendorWriteProbe.installForTest(VendorWriteProbe.Verdict.reject(
                VendorWriteProbe.Stage.STATIC_ONLY, "a.Fake.VehicleAPI", "setPower", ""));
        assertFalse("静态三步全过也不算开——签名叫得应不等于调得动", VendorWriteProbe.isOpen());

        VendorWriteProbe.installLiveForTest(VendorWriteProbe.Verdict.pass(
                "a.Fake.VehicleAPI", "setPower"));
        assertTrue(VendorWriteProbe.isOpen());
        assertEquals("a.Fake.VehicleAPI", VendorWriteProbe.resolvedClassName());
        assertEquals("setPower", VendorWriteProbe.methodName());
        assertEquals("", VendorWriteProbe.reason());
    }

    @Test
    public void resetDropsBothCaches() {
        VendorWriteProbe.installLiveForTest(VendorWriteProbe.Verdict.pass("a.B", "setPower"));
        assertTrue(VendorWriteProbe.isOpen());

        VendorWriteProbe.resetForTest();

        assertFalse("重置必须真的丢掉旧结论", VendorWriteProbe.isOpen());
        assertNull(VendorWriteProbe.methodName());
        assertEquals("", VendorWriteProbe.reason());
    }

    // ---------------- 脚手架 ----------------

    /** 走完整四步：候选类 → 方法 → 权限（真）→ 驻车（真）→ 真调。 */
    private static VendorWriteProbe.Verdict run(String[] classNames,
                                                VendorWriteProbe.PermissionCheck permission,
                                                Class<?> apiType) {
        return VendorWriteProbe.run(classNames, WRITE, true, true, permission, instanceOf(apiType));
    }

    /** 权限判定：给一个固定的真假。 */
    private static VendorWriteProbe.PermissionCheck granted(final boolean value) {
        return new VendorWriteProbe.PermissionCheck() {
            @Override
            public boolean granted() {
                return value;
            }
        };
    }

    /** 实例来源：new 一个假的 SDK 对象，形状对齐 VehicleAPI 那一族。 */
    private static VendorWriteProbe.InstanceSource instanceOf(final Class<?> apiType) {
        return new VendorWriteProbe.InstanceSource() {
            @Override
            public Object vehicleApi() {
                try {
                    return apiType.newInstance();
                } catch (Throwable t) {
                    return null;
                }
            }
        };
    }

    /** 假 SDK 真调打点。用例之间由 {@code @Before} 归零。 */
    static final class ProbeLog {
        static int invokeCount;
        static Object lastArgument;

        private ProbeLog() {
        }

        static void reset() {
            invokeCount = 0;
            lastArgument = null;
        }
    }

    /** 正常 SDK：有 {@code setPower(boolean)}。 */
    public static final class FakeApi {

        public FakeApi() {
        }

        public void setPower(boolean on) {
            ProbeLog.invokeCount++;
            ProbeLog.lastArgument = Boolean.valueOf(on);
        }

        public void setTemp(float c) {
            ProbeLog.invokeCount++;
            ProbeLog.lastArgument = Float.valueOf(c);
        }

        public void setTempPassenger(float c) {
            ProbeLog.invokeCount++;
            ProbeLog.lastArgument = Float.valueOf(c);
        }

        public void setFanSpeed(int level) {
            ProbeLog.invokeCount++;
            ProbeLog.lastArgument = Integer.valueOf(level);
        }
    }

    /** 类在但没有写方法（只有读）。 */
    public static final class NoWriterApi {

        public NoWriterApi() {
        }

        public String getPower() {
            return "off";
        }
    }

    /** 有写方法，但一调就抛 {@code SecurityException}（模拟无平台签名）。 */
    public static final class DeniedApi {

        public DeniedApi() {
        }

        public void setPower(boolean on) {
            ProbeLog.invokeCount++;
            throw new SecurityException("no platform signature");
        }
    }

    /** 有写方法，但一调就抛别的东西。 */
    public static final class BrokenApi {

        public BrokenApi() {
        }

        public void setPower(boolean on) {
            ProbeLog.invokeCount++;
            throw new IllegalStateException("service died");
        }
    }
}
