package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.IHvacWriteChannel.HvacWrite;

import org.junit.Before;
import org.junit.Test;

/**
 * 写通路实现的单测（纯 JVM，不加载任何厂商 jar）。
 *
 * <p>本类守的是 {@code climate/HvacController} 落地时依赖的三条承诺：
 * <ol>
 *   <li>通路没开时<b>一次也不碰 SDK</b>，且回一条说清卡在哪一步的人话原因；</li>
 *   <li>通路开了但字段找不到方法时，说清「哪个字段、找不到方法」，不是一句「失败」；</li>
 *   <li>真调抛异常时分成「权限不足」与「调用失败」两档，调用方据此能分开处理。</li>
 * </ol>
 *
 * <p>实例来源通过包私有构造注入假 SDK；生产构造一个字都不为测试放宽。
 */
public class HvacWriteChannelImplTest {

    @Before
    public void setUp() {
        VendorWriteProbe.resetForTest();
        FakeApi.reset();
    }

    // ---------------- 通路没开 ----------------

    @Test
    public void closedChannelRejectsAndSaysWhy() {
        VendorWriteProbe.installForTest(VendorWriteProbe.Verdict.reject(
                VendorWriteProbe.Stage.NO_METHOD, "找不到写方法：power"));

        HvacWriteChannelImpl channel = new HvacWriteChannelImpl(null, instanceOf(), FAKE_CLASSES);
        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_POWER, 0));

        assertFalse(channel.isOpen());
        assertNotNull("拒写必须给原因，不能返回 null 假装写成了", failure);
        assertTrue("原因要带上探测结论：" + failure, failure.contains("写通路未开启"));
        assertTrue("还得说清卡在哪：" + failure, failure.contains("找不到写方法"));
        assertEquals("通路没开时一次也不许碰 SDK", 0, FakeApi.calls);
    }

    @Test
    public void neverProbedChannelRejects() {
        HvacWriteChannelImpl channel = new HvacWriteChannelImpl(null, instanceOf(), FAKE_CLASSES);
        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_POWER, 0));

        assertNotNull(failure);
        assertTrue(failure.contains("写通路未开启"));
    }

    // ---------------- 入参校验 ----------------

    @Test
    public void nullWriteIsRejectedWithoutTouchingSdk() {
        HvacWriteChannelImpl channel = openChannel();

        assertEquals("写请求为空", channel.send(null));
        assertEquals(0, FakeApi.calls);
    }

    @Test
    public void unknownFieldIsRejectedWithoutTouchingSdk() {
        HvacWriteChannelImpl channel = openChannel();

        String failure = channel.send(new HvacWrite(999, 0));

        assertTrue("越界字段要说清编号：" + failure, failure.contains("999"));
        assertEquals(0, FakeApi.calls);
    }

    @Test
    public void openChannelWritesCurrentValue() {
        HvacWriteChannelImpl channel = openChannel();

        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_AC, 1));

        assertNull("写成功必须返回 null（没有原因可带）", failure);
        assertEquals(1, FakeApi.calls);
        assertEquals(Boolean.TRUE, FakeApi.lastArgument);
    }

    /**
     *
     * <p>这不是在测 {@code argumentFor} 本身——本用例走的是
     * {@link HvacWriteChannelImpl#send} 全链路：找方法 → 装箱 → invoke 到假 SDK 的
     * {@code setTemp(float)}。若哪一天有人把调用点的参数改回 {@code write.value()}，
     * 这里收到的就是 225.0f 而不是 22.5f，立刻红。
     */
    @Test
    public void driverTemperatureIsDividedByTenOnTheRealPath() {
        HvacWriteChannelImpl channel = openChannel();

        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_TEMP_DRIVER, 225));

        assertNull(failure);
        assertEquals(1, FakeApi.calls);
        assertEquals("0.1 ℃ 整数下发前必须换算成摄氏度：225 → 22.5",
                22.5f, ((Float) FakeApi.lastArgument).floatValue(), 0.001f);
    }

    @Test
    public void passengerTemperatureIsDividedByTenOnTheRealPath() {
        HvacWriteChannelImpl channel = openChannel();

        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_TEMP_PASSENGER, 185));

        assertNull(failure);
        assertEquals(18.5f, ((Float) FakeApi.lastArgument).floatValue(), 0.001f);
    }

    @Test
    public void openChannelReportsMissingMethodForUnmappedField() {
        HvacWriteChannelImpl channel = openChannel();

        // 10 = 后除霜：候选方法名在假 SDK 上一个都不存在
        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_DEFROST_REAR, 1));

        assertTrue("要说清是哪个字段找不到方法：" + failure, failure.contains("找不到方法"));
        assertTrue(failure.contains("defrostRear"));
        assertEquals("找不到方法就别调", 0, FakeApi.calls);
    }

    @Test
    public void securityExceptionBecomesPermissionReason() {
        HvacWriteChannelImpl channel = openChannel();
        FakeApi.denyWrite = true;

        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_AC, 1));

        assertTrue("权限要单独一档：" + failure, failure.contains("权限不足"));
    }

    @Test
    public void otherThrowBecomesCallFailed() {
        HvacWriteChannelImpl channel = openChannel();
        FakeApi.brokenWrite = true;

        String failure = channel.send(new HvacWrite(HvacWrite.FIELD_AC, 1));

        assertTrue("要说调用失败：" + failure, failure.contains("调用失败"));
        assertTrue("还要带异常类名便于排查：" + failure, failure.contains("IllegalStateException"));
    }

    @Test
    public void missingInstanceIsReported() {
        HvacWriteChannelImpl channel = new HvacWriteChannelImpl(null,
                new HvacWriteChannelImpl.InstanceResolver() {
                    @Override
                    public Object vehicleApi() {
                        return null;
                    }
                }, FAKE_CLASSES);
        VendorWriteProbe.installLiveForTest(VendorWriteProbe.Verdict.pass("a.B", "setAc"));

        assertEquals("取不到车控实例", channel.send(new HvacWrite(HvacWrite.FIELD_AC, 1)));
    }

    // ---------------- 脚手架 ----------------

    /** 假候选类名：生产候选表里全是真厂商类名，开发机上必然一条都加载不到。 */
    private static final String[] FAKE_CLASSES = {FakeApi.class.getName()};

    /** 开一条真写通路（探针装成「四步全过」），实例来源用假 SDK。 */
    private static HvacWriteChannelImpl openChannel() {
        VendorWriteProbe.installLiveForTest(VendorWriteProbe.Verdict.pass(
                FakeApi.class.getName(), "setAc"));
        return new HvacWriteChannelImpl(null, instanceOf(), FAKE_CLASSES);
    }

    /** 假 SDK 工厂。 */
    private static HvacWriteChannelImpl.InstanceResolver instanceOf() {
        return new HvacWriteChannelImpl.InstanceResolver() {
            @Override
            public Object vehicleApi() {
                return new FakeApi();
            }
        };
    }

    /** 假 SDK：认开关量、AC 与两个温度字段，其余字段故意没有方法。 */
    public static final class FakeApi {

        static int calls;
        static Object lastArgument;
        static boolean denyWrite;
        static boolean brokenWrite;

        public void setPower(boolean on) {
            calls++;
            lastArgument = Boolean.valueOf(on);
        }

        public void setAc(boolean on) {
            calls++;
            if (denyWrite) {
                throw new SecurityException("denied");
            }
            if (brokenWrite) {
                throw new IllegalStateException("service died");
            }
            lastArgument = Boolean.valueOf(on);
        }

        public void setTemp(float celsius) {
            calls++;
            if (denyWrite) {
                throw new SecurityException("denied");
            }
            lastArgument = Float.valueOf(celsius);
        }

        public void setTempPassenger(float celsius) {
            calls++;
            lastArgument = Float.valueOf(celsius);
        }

        static void reset() {
            calls = 0;
            lastArgument = null;
            denyWrite = false;
            brokenWrite = false;
        }
    }
}
